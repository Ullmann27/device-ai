package at.heinz.deviceai.media.hub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.view.KeyEvent

/**
 * What the media lane does on the phone itself. Everything here is local and needs no permission: asking Android
 * whether an app takes a handover (the app holds QUERY_ALL_PACKAGES, so every installed app is visible), starting it,
 * a media key for whatever plays, and the media volume. Reading what another app plays would need notification access
 * and is not here.
 */
internal interface MediaDevice {
    data class Level(val now: Int, val max: Int)

    /** true when an app on the phone takes [launch]. */
    fun canStart(launch: MediaLaunch): Boolean

    /** The name of the app that would take [launch] ("Spotify"), or null when none or unknown. */
    fun appName(launch: MediaLaunch): String?

    /** Starts [launch]; false when Android refused it. */
    fun start(launch: MediaLaunch): Boolean

    /** true when some app plays audio right now. */
    fun playing(): Boolean

    /** One press (down and up) of the media key [keyCode]; it goes to the app that plays or played last. */
    fun mediaKey(keyCode: Int): Boolean

    /** One step louder or quieter on the media stream; the level afterwards, null when the volume cannot be changed. */
    fun stepVolume(up: Boolean): Level?
}

/**
 * [launcher] starts an activity from the Activity ([at.heinz.deviceai.lanes.OwnerAreaHost.launch]); [context] is the
 * application context for the package manager and the audio service.
 */
internal class AndroidMediaDevice(private val context: Context, private val launcher: (Intent) -> Boolean) : MediaDevice {
    private val audio: AudioManager? get() = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** [launch] as an Android intent; null when it names an app that is not installed. */
    private fun intent(launch: MediaLaunch): Intent? {
        if (launch.action == MediaHandover.ACTION_MAIN) {
            if (launch.packageName.isEmpty()) return null
            return context.packageManager.getLaunchIntentForPackage(launch.packageName)
        }
        val intent = Intent(launch.action)
        if (launch.uri.isNotEmpty()) intent.data = Uri.parse(launch.uri)
        if (launch.packageName.isNotEmpty()) intent.setPackage(launch.packageName)
        if (launch.action == MediaHandover.ACTION_VIEW) intent.addCategory(Intent.CATEGORY_BROWSABLE)
        launch.extras.forEach { (key, value) ->
            // Spotify's guide passes the referrer as a Uri ("android-app://<package>").
            if (key == MediaHandover.EXTRA_REFERRER) intent.putExtra(Intent.EXTRA_REFERRER, Uri.parse(value))
            else intent.putExtra(key, value)
        }
        return intent
    }

    @Suppress("DEPRECATION")
    private fun resolve(launch: MediaLaunch): android.content.pm.ResolveInfo? = runCatching {
        intent(launch)?.let { context.packageManager.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY) }
    }.getOrNull()

    override fun canStart(launch: MediaLaunch): Boolean = resolve(launch) != null

    override fun appName(launch: MediaLaunch): String? {
        val info = resolve(launch)?.activityInfo ?: return null
        // Android's chooser stands for "several apps"; it has no name of its own worth saying.
        if (info.packageName == "android") return null
        return runCatching { info.applicationInfo?.loadLabel(context.packageManager)?.toString() }.getOrNull()
            ?.take(40)?.ifBlank { null }
    }

    override fun start(launch: MediaLaunch): Boolean {
        val intent = runCatching { intent(launch) }.getOrNull() ?: return false
        return launcher(intent)
    }

    override fun playing(): Boolean = runCatching { audio?.isMusicActive == true }.getOrDefault(false)

    override fun mediaKey(keyCode: Int): Boolean {
        val manager = audio ?: return false
        return runCatching {
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            true
        }.getOrDefault(false)
    }

    override fun stepVolume(up: Boolean): MediaDevice.Level? {
        val manager = audio ?: return null
        return runCatching {
            if (manager.isVolumeFixed) null
            else {
                manager.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                MediaDevice.Level(manager.getStreamVolume(AudioManager.STREAM_MUSIC),
                    manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            }
        }.getOrNull()
    }
}
