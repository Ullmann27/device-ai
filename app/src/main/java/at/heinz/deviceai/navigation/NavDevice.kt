package at.heinz.deviceai.navigation

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import at.heinz.deviceai.notifications.BackgroundGermanVoice
import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.MapEndpoint

/** How starting the position updates went. */
internal enum class PositionStart { STARTED, NO_PERMISSION, GPS_OFF, UNAVAILABLE }

/** The device's position, about once a second, on the UI thread. */
internal interface NavPositionSource {
    fun start(onFix: (NavFix) -> Unit): PositionStart
    fun stop()
}

/** The owner's navigation settings that outlive the app process. */
internal interface NavSettings {
    /** The owner decided once to use the public Nominatim search (its usage policy asks for a deliberate decision). */
    var placeSearchAccepted: Boolean
    /** Route service and place search; kept as settings because both operators ask that apps can switch them. */
    val routeEndpoint: MapEndpoint
    val placeEndpoint: MapEndpoint
}

/** Speech while Continuum is not in front (split screen, another app on top). */
internal interface NavBackgroundVoice {
    fun say(text: String)
    fun release()
}

/**
 * The last position of a running navigation, for other areas (Welt-Blick asked for the position as a pure value:
 * place, age, accuracy). Kept in memory only and cleared when the navigation ends; nothing is stored or sent.
 */
internal object NavPositionBoard {
    @Volatile private var last: NavFix? = null

    fun publish(fix: NavFix) { last = fix }
    fun clear() { last = null }

    /** The position if it is at most [maxAgeMillis] old at [nowMillis] (elapsedRealtime). */
    fun current(nowMillis: Long, maxAgeMillis: Long = 60_000): NavFix? =
        last?.takeIf { nowMillis - it.atMillis in 0..maxAgeMillis }
}

/**
 * GPS through Android's LocationManager (no Play services): updates every second while a navigation runs, on the
 * main looper. Location is read on the device only; it leaves it only as the start of a route request the owner
 * allowed. Android throttles location for apps that are not in front unless a foreground service runs – none is
 * declared, so guidance is meant for Continuum on the screen (also in split screen).
 */
internal class AndroidNavPosition(private val context: Context) : NavPositionSource {
    private var manager: LocationManager? = null
    private var listener: LocationListener? = null

    override fun start(onFix: (NavFix) -> Unit): PositionStart {
        stop()
        val locations = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return PositionStart.UNAVAILABLE
        if (!locations.allProviders.contains(LocationManager.GPS_PROVIDER)) return PositionStart.UNAVAILABLE
        if (!locations.isProviderEnabled(LocationManager.GPS_PROVIDER)) return PositionStart.GPS_OFF
        val updates = object : LocationListener {
            override fun onLocationChanged(location: Location) { fix(location)?.let(onFix) }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            @Deprecated("Deprecated in Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        return try {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, UPDATE_MILLIS, 0f, updates, Looper.getMainLooper())
            manager = locations
            listener = updates
            locations.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { known ->
                fix(known)?.takeIf { SystemClock.elapsedRealtime() - it.atMillis <= FRESH_MILLIS }?.let(onFix)
            }
            PositionStart.STARTED
        } catch (_: SecurityException) {
            PositionStart.NO_PERMISSION
        } catch (_: IllegalArgumentException) {
            PositionStart.UNAVAILABLE
        }
    }

    override fun stop() {
        val locations = manager
        val updates = listener
        manager = null
        listener = null
        if (locations != null && updates != null) runCatching { locations.removeUpdates(updates) }
    }

    private fun fix(location: Location): NavFix? {
        val point = GeoPoint.of(location.latitude, location.longitude) ?: return null
        // A mock-location app can hand over NaN or negative values; rounding them for the display would throw.
        fun usable(present: Boolean, value: Float): Double? =
            value.toDouble().takeIf { present && it.isFinite() && it >= 0.0 }
        return NavFix(
            point = point,
            accuracyMeters = usable(location.hasAccuracy(), location.accuracy) ?: 50.0,
            speedMps = usable(location.hasSpeed(), location.speed),
            bearing = usable(location.hasBearing(), location.bearing),
            atMillis = location.elapsedRealtimeNanos / 1_000_000)
    }

    companion object {
        const val UPDATE_MILLIS = 1_000L
        const val FRESH_MILLIS = 15_000L
    }
}

internal class AndroidNavSettings(context: Context) : NavSettings {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override var placeSearchAccepted: Boolean
        get() = preferences.getBoolean(PLACE_SEARCH_ACCEPTED, false)
        set(value) { preferences.edit().putBoolean(PLACE_SEARCH_ACCEPTED, value).apply() }

    override val routeEndpoint: MapEndpoint
        get() = preferences.getString(ROUTE_ENDPOINT, null)?.let(MapEndpoint::of)
            ?: MapEndpoint.of(ValhallaRoutes.PUBLIC_ENDPOINT)!!

    override val placeEndpoint: MapEndpoint
        get() = preferences.getString(PLACE_ENDPOINT, null)?.let(MapEndpoint::of)
            ?: MapEndpoint.of(MapEndpoint.PUBLIC_NOMINATIM)!!

    companion object {
        const val PREFERENCES = "continuum_navigation"
        const val PLACE_SEARCH_ACCEPTED = "place_search_accepted"
        const val ROUTE_ENDPOINT = "route_endpoint"
        const val PLACE_ENDPOINT = "place_endpoint"
    }
}

/** The drive's own offline German voice (navigation guidance audio), shared kind with DriveBackgroundAnnouncer. */
internal class AndroidNavBackgroundVoice(private val context: Context) : NavBackgroundVoice {
    private var voice: BackgroundGermanVoice? = null

    override fun say(text: String) {
        val speaker = voice ?: BackgroundGermanVoice(context.applicationContext,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, "continuum-navigation-").also { voice = it }
        speaker.say(text)
    }

    override fun release() {
        voice?.release()
        voice = null
    }
}
