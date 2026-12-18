package at.heinz.deviceai.smarthome

import at.heinz.deviceai.media.hub.MediaReference
import java.util.Locale

/**
 * DIAL (DIscovery And Launch) for starting a YouTube video on the television, as LG's own open implementation uses
 * it: Connect SDK for Android, `DIALService` (Copyright LG Electronics, Apache License 2.0,
 * https://github.com/ConnectSDK/Connect-SDK-Android-Core). Facts taken from it, no code copied: the search target
 * `urn:dial-multiscreen-org:service:dial:1`; the device description's response header `Application-URL`; a launch is
 * a POST to `<Application-URL><app name>` with the parameters as a text body (`text/plain; charset="utf-8"`), answered
 * 201 (with `Location`) or 200; YouTube's app name „YouTube“ and its parameters `pairingCode=<uuid>&v=<video>&t=<s>`
 * from `launchYouTube`.
 *
 * Samsung does not document DIAL for its televisions: nicht offiziell, am Gerät zu bestätigen. Only the television's
 * own address is ever contacted – an Application-URL naming another host, a secure or a query address is refused.
 * Pure message code: nothing is connected here.
 */
internal object DialMessages {
    const val TARGET = "urn:dial-multiscreen-org:service:dial:1"
    const val YOUTUBE = "YouTube"
    const val CONTENT_TYPE = "text/plain; charset=\"utf-8\""
    /** HomeHttp keeps header names in lower case. */
    const val HEADER = "application-url"

    private val APP_NAME = Regex("[A-Za-z0-9]{1,40}")
    private val PAIRING = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    /** The application root the television names in its description, only on its own address and over plain HTTP. */
    fun applicationUrl(header: String?, television: LocalIpv4): SsdpLocation? {
        val location = SsdpMessages.location(header?.trim()) ?: return null
        if (location.secure || location.address != television || location.path.contains('?')) return null
        return if (location.path.endsWith("/")) location else location.copy(path = location.path + "/")
    }

    /** The path that launches [app] below [root]. */
    fun appPath(root: SsdpLocation, app: String): String {
        require(APP_NAME.matches(app)) { "Not an app name." }
        return root.path + app
    }

    /** YouTube's launch parameters for [video], as the SDK sends them (the start with one decimal). */
    fun youTubeBody(video: MediaReference.YouTubeVideo, pairingCode: String): String {
        require(PAIRING.matches(pairingCode)) { "Not a pairing code." }
        return String.format(Locale.US, "pairingCode=%s&v=%s&t=%.1f", pairingCode, video.videoId, video.startSeconds.toDouble())
    }

    /** The content id LG's YouTube app takes in a launch, the same parameters after the video id (SDK `launchYouTube`). */
    fun youTubeContentId(video: MediaReference.YouTubeVideo, pairingCode: String): String {
        require(PAIRING.matches(pairingCode)) { "Not a pairing code." }
        return String.format(Locale.US, "%s&pairingCode=%s&t=%.1f", video.videoId, pairingCode, video.startSeconds.toDouble())
    }

    /** 201 Created (a new instance) and 200 OK (the running app took it) both mean the television started it. */
    fun started(status: Int): Boolean = status == 201 || status == 200
}
