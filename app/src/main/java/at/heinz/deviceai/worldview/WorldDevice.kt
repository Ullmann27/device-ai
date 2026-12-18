package at.heinz.deviceai.worldview

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import at.heinz.deviceai.media.hub.MediaLaunch
import java.util.Locale

/**
 * The owner's address book as far as this area may look into it: only to tell a person from a place ("wo ist Anna").
 * It is read on the device only when the owner already granted the contacts to the app; this area never asks for
 * that permission, keeps nothing and sends nothing.
 */
internal interface WorldContacts {
    /** true: a contact's name holds every word of [name]; false: none does; null: the contacts cannot be read. */
    fun isContact(name: String): Boolean?
}

/** The same rule as the send lane's recipient search: every word asked for is a word of the contact's name. */
internal object WorldContactNames {
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    fun tokens(name: String): List<String> = name.lowercase(Locale.GERMAN).replace(separators, " ").trim()
        .split(' ').filter { it.isNotEmpty() }

    fun matches(asked: List<String>, displayName: String): Boolean =
        asked.isNotEmpty() && tokens(displayName).let { words -> asked.all { it in words } }
}

/** One position of the device: where, how exact (metres) and when (elapsedRealtime). */
internal data class WorldFix(val point: GeoPoint, val accuracyMetres: Double, val atMillis: Long)

/** How looking for the position started. */
internal enum class LocateStart { STARTED, OFF, UNAVAILABLE, NO_PERMISSION }

/** The device's own position, once, on the UI thread. */
internal interface WorldPosition {
    /** Starts looking; [onFix] is called at most once (possibly at once, from a fresh last position). */
    fun locate(onFix: (WorldFix) -> Unit): LocateStart
    /** Stops looking; nothing is reported afterwards. */
    fun stop()
}

/** The area's settings that outlive the app process. */
internal interface WorldSettings {
    /** The owner decided once to use the public map services (their usage policies ask for a deliberate use). */
    var servicesAccepted: Boolean
    /** Place search and shop search; settings, because both operators ask that an app can be moved elsewhere. */
    val placeEndpoint: MapEndpoint
    val shopEndpoint: MapEndpoint
}

/** Contacts through Android's own name filter, only with the contacts permission already granted. */
internal class AndroidWorldContacts(private val context: Context) : WorldContacts {
    override fun isContact(name: String): Boolean? {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val asked = WorldContactNames.tokens(name)
        if (asked.isEmpty()) return false
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(name.trim().take(60)))
        return try {
            context.contentResolver.query(uri, arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { rows ->
                var seen = 0
                var found = false
                while (!found && seen < MAX_ROWS && rows.moveToNext()) {
                    seen++
                    found = WorldContactNames.matches(asked, rows.getString(0).orEmpty())
                }
                found
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val MAX_ROWS = 50
    }
}

/**
 * The position through Android's LocationManager (no Play services). With only the approximate permission Android
 * gives an approximate position (on newer versions a few kilometres); the precise one is used only when the owner
 * already granted it to the app elsewhere (navigation). The position stays on the device; what leaves it for a
 * search is rounded ([GeoPoint.coarse]).
 */
internal class AndroidWorldPosition(private val context: Context) : WorldPosition {
    private var manager: LocationManager? = null
    private val listeners = ArrayList<LocationListener>()
    /**
     * Ends a search that nobody ended: the screen that asked may be gone before its own timer ran (its timers do not
     * run then), and a registered location request keeps the radios and the receiver busy.
     */
    private var watchdog: Handler? = null
    private val giveUp = Runnable { stop() }

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun locate(onFix: (WorldFix) -> Unit): LocateStart {
        stop()
        val locations = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return LocateStart.UNAVAILABLE
        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!fine && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) return LocateStart.NO_PERMISSION
        val enabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) locations.isLocationEnabled
            else listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .any { provider -> runCatching { locations.isProviderEnabled(provider) }.getOrDefault(false) }
        if (!enabled) return LocateStart.OFF
        return try {
            val available = locations.allProviders
            val providers = buildList {
                if (LocationManager.NETWORK_PROVIDER in available && locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                    add(LocationManager.NETWORK_PROVIDER)
                if (fine && LocationManager.GPS_PROVIDER in available && locations.isProviderEnabled(LocationManager.GPS_PROVIDER))
                    add(LocationManager.GPS_PROVIDER)
            }
            if (providers.isEmpty()) return LocateStart.OFF
            val now = SystemClock.elapsedRealtime()
            val known = providers.mapNotNull { provider -> runCatching { locations.getLastKnownLocation(provider) }.getOrNull() }
                .mapNotNull(::fix).filter { now - it.atMillis in 0..FRESH_MILLIS }.minByOrNull { it.accuracyMetres }
            if (known != null) {
                onFix(known)
                return LocateStart.STARTED
            }
            var delivered = false
            manager = locations
            for (provider in providers) {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (delivered) return
                        val fix = fix(location) ?: return
                        delivered = true
                        stop()
                        onFix(fix)
                    }
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                    @Deprecated("Deprecated in Android")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                }
                listeners += listener
                locations.requestLocationUpdates(provider, UPDATE_MILLIS, 0f, listener, Looper.getMainLooper())
            }
            (watchdog ?: Handler(Looper.getMainLooper()).also { watchdog = it }).postDelayed(giveUp, GIVE_UP_MILLIS)
            LocateStart.STARTED
        } catch (_: SecurityException) {
            stop()
            LocateStart.NO_PERMISSION
        } catch (_: IllegalArgumentException) {
            stop()
            LocateStart.UNAVAILABLE
        }
    }

    override fun stop() {
        watchdog?.removeCallbacks(giveUp)
        val locations = manager
        val running = listeners.toList()
        manager = null
        listeners.clear()
        if (locations != null) running.forEach { listener -> runCatching { locations.removeUpdates(listener) } }
    }

    private fun fix(location: Location): WorldFix? {
        val point = GeoPoint.of(location.latitude, location.longitude) ?: return null
        return WorldFix(point, if (location.hasAccuracy()) location.accuracy.toDouble() else UNKNOWN_ACCURACY,
            location.elapsedRealtimeNanos / 1_000_000)
    }

    companion object {
        const val UPDATE_MILLIS = 1_000L
        /** A search still running after this long is ended here (the lane itself gives up after 20 seconds). */
        const val GIVE_UP_MILLIS = 30_000L
        /** A last position at most this old is taken as it is (ten minutes). */
        const val FRESH_MILLIS = 600_000L
        const val UNKNOWN_ACCURACY = 2_000.0
    }
}

internal class AndroidWorldSettings(context: Context) : WorldSettings {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override var servicesAccepted: Boolean
        get() = preferences.getBoolean(SERVICES_ACCEPTED, false)
        set(value) { preferences.edit().putBoolean(SERVICES_ACCEPTED, value).apply() }

    override val placeEndpoint: MapEndpoint
        get() = preferences.getString(PLACE_ENDPOINT, null)?.let(MapEndpoint::of)
            ?: requireNotNull(MapEndpoint.of(MapEndpoint.PUBLIC_NOMINATIM))

    override val shopEndpoint: MapEndpoint
        get() = preferences.getString(SHOP_ENDPOINT, null)?.let(MapEndpoint::of)
            ?: requireNotNull(MapEndpoint.of(MapEndpoint.PRIVATE_COFFEE_OVERPASS))

    companion object {
        const val PREFERENCES = "continuum_worldview"
        const val SERVICES_ACCEPTED = "map_services_accepted"
        const val PLACE_ENDPOINT = "place_endpoint"
        const val SHOP_ENDPOINT = "shop_endpoint"
    }
}

/** The media area's handover ([at.heinz.deviceai.media.hub.MediaHandover]) as an Android intent. */
internal object AndroidWorldOpen {
    fun intent(launch: MediaLaunch): Intent = Intent(launch.action, Uri.parse(launch.uri)).apply {
        if (launch.packageName.isNotEmpty()) setPackage(launch.packageName)
        launch.extras.forEach { (key, value) -> putExtra(key, value) }
    }
}
