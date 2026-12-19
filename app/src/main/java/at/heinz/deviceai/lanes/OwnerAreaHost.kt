package at.heinz.deviceai.lanes

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import org.json.JSONObject

/**
 * The one surface every area lane (handy, zuhause, auto, medien, navigation, akte, dokumente, coding, avatar,
 * weltblick) may use of the Activity. It is implemented once, in AgentActivity (OwnerAreaAdapter); a lane never sees
 * the Activity itself. Everything a lane does to the outside goes through this host, so a test drives a lane with a
 * fake host and no Android.
 *
 * Threading: every method is called on the UI thread and calls its callbacks on the UI thread, except the `work` of
 * [runJob], which runs on the single local work lane.
 */
internal interface OwnerAreaHost {
    val sessionId: String
    /** The owner's turn counter; a callback whose turn is no longer current must not answer. */
    val ownerTurn: Long
    val assistantName: String?
    /** The application context, for the area's Android executors (intents, system services, sockets). */
    val context: Context

    /** Monotonic clock (elapsedRealtime). */
    fun nowMillis(): Long

    /** Takes the owner's sentence out of the input field and shows it as his turn. */
    fun acceptOwnerTurn(request: String)

    /** A reply to the owner's turn that did not come from the model: shown and spoken. */
    fun reply(request: String, text: String)

    /**
     * A reply that repeats the owner's private device data or other people's words (call log, SMS): shown in the chat
     * but not kept in its history, spoken only with the device voice, and never part of the model's context (only the
     * owner's sentence with a fixed label is); the cloud brain refuses a later request that carries it. The default
     * exists for test hosts only; the Activity overrides it.
     */
    fun replyPrivate(request: String, text: String) = reply(request, text)

    /** A later report of the lane (shown and spoken), e.g. when a background read is done. */
    fun say(text: String)

    /**
     * A [reply] whose text carries display directives of the holo deck, each on a line of its own ([[D1 zahl | …]],
     * [[TAFEL | …]], see ui/Command03HoloScript): they become the deck's displays as the voice reaches the text after
     * them; the rest is shown and spoken like [reply]. The default (test hosts) only takes the directives out.
     */
    fun replyWithDisplays(request: String, text: String) = reply(request, at.heinz.deviceai.ui.Command03HoloScript.parse(text).text)

    /**
     * [replyWithDisplays] for an area whose owner sentence must stay out of the model's context (area wächter, see
     * duewatch/OwnerDueLane): [heading] only titles the holo deck, as the request does in [replyWithDisplays]; the
     * reply goes without a request, so the app records nothing of the turn. The default (test hosts) is
     * [replyWithDisplays] with an empty request.
     */
    fun replyWithDisplaysUnrecorded(heading: String, text: String) = replyWithDisplays("", text)

    /** One line of the work log ("TELEFON · Wählfeld geöffnet"). */
    fun activity(line: String)

    /** true when no job occupies the single work lane and nothing else is being handled. */
    fun idle(): Boolean

    /** Runs [action] on the UI thread after what is being handled now. */
    fun later(action: () -> Unit)

    /** Runs [action] on the UI thread after about [millis]. */
    fun afterMillis(millis: Long, action: () -> Unit)

    /** The owner's internet mode; a lane that would go online and finds it off says so and does nothing. */
    fun internetMode(): InternetAccessMode

    /** Asks the owner for one bounded web read (the app's existing consent dialog). [completed] gets null when refused. */
    fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                   completed: (ApprovedWebResearchSession?) -> Unit)

    /**
     * [confirmWeb] for a question whose yes holds longer than the one request: [scope] is the sentence that says how
     * long and for what (dialog and chat show it instead of the app's "Gilt nur für diese Anfrage …"). Null keeps
     * that sentence. The default (test hosts) asks like [confirmWeb].
     */
    fun confirmWebScoped(call: WebToolRequest, explanation: String?, scope: String?, notGranted: String?,
                         completed: (ApprovedWebResearchSession?) -> Unit) = confirmWeb(call, explanation, notGranted, completed)

    /**
     * Counts the owner's switches of the internet mode (cognitive/InternetConsentPolicy.modeRevision): a yes that
     * should hold until the next switch keeps the number it was given at. The default (test hosts) never switches.
     */
    fun internetModeRevision(): Long = 0L

    /**
     * Runs [read] inside the approved [session] on the single work lane, through the app's ToolGate. [read] gets a
     * `fetch(label, url)` that does one bounded GET, restricted to [allowedHosts] (lower case), without redirects; it
     * may call it several times (place search, then the shops around it). [done] is always called on the UI thread,
     * with the value or the failure; a revoked grant or a changed conversation is a failure.
     */
    fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                    read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit)

    /** A short local job on the single work lane with a visible step; no model. [done] is always called. */
    fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit)

    /**
     * The document studio's device side (area dokumente): the chat's result, the model path of the document desk,
     * the stage preview and Android's print dialog. Null where it is not connected; the lane then says so.
     */
    fun documentStudio(): at.heinz.deviceai.documents.studio.StudioDevice? = null

    /**
     * [replyPrivate] with display directives like [replyWithDisplays]: the case file's findings are words of others
     * from the owner's papers, so they stay on the device (device voice, not kept, not in the model's context) while
     * the deck shows them. The default (test hosts) only takes the directives out.
     */
    fun replyPrivateWithDisplays(request: String, text: String) =
        replyPrivate(request, at.heinz.deviceai.ui.Command03HoloScript.parse(text).text)

    /** The documents read in this conversation, oldest first (the conversation keeps at most six). Reading only. */
    fun sessionDocuments(): List<OwnerAreaDocument> = emptyList()

    /** Whether [OwnerAreaDeviceJob.generate] can answer now. */
    fun deviceModel(): OwnerAreaDeviceModel = OwnerAreaDeviceModel.NOT_LOADED

    /**
     * A job on the single work lane that reads documents of this conversation page by page and may ask the model ON
     * THE DEVICE ([OwnerAreaDeviceJob]); nothing of it goes online or to the cloud brain. STOP ends it. [done] is
     * always called on the UI thread; a stop or a changed conversation is a CancellationException. Default: refused.
     */
    fun <T> runDeviceJob(request: String, label: String, work: (OwnerAreaDeviceJob) -> T, done: (Result<T>) -> Unit) =
        done(Result.failure(IllegalStateException("Dieser Host hat keine Gerätearbeit")))

    /**
     * Puts a named record into the stage snapshot (null removes it). Keys belong to the areas: "figure" (avatar),
     * "rest" (wärme), "worldPins"/"worldMarks" (weltblick), "carReport" (auto). The page reads them; a key the page
     * does not know is ignored there.
     */
    fun stage(key: String, payload: JSONObject?)

    /**
     * What the avatar's figure lane reads of the stage: the last snapshot, the narrow layout and the installed figure
     * (avatar/stagecraft/FigureStage). Null on a host without the stage; the figure then keeps the head.
     */
    fun figureStage(): at.heinz.deviceai.avatar.stagecraft.FigureStage? = null

    /**
     * The standing large display of the holo deck: a navigation or computer display (kinds "navigation" and
     * "computer" of holo-deck.js). It stands until replaced or removed with null; an answer's own large display or
     * hologram stands in front of it.
     */
    fun panel(display: JSONObject?)

    /** Starts an activity of Android or another app from the Activity. @return false when nothing can handle it. */
    fun launch(intent: Intent): Boolean

    /**
     * The stage's cinema screen (media area): YouTube's embedded player over the screen's place. Null when the app
     * shows no stage with a cinema screen; a host without one need not implement it.
     */
    fun cinema(): at.heinz.deviceai.media.hub.CinemaSurface? = null

    /** Asks Android for runtime [permissions]; [done] gets true when all are granted. */
    fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit)

    /**
     * [requestPermissions] that tells a refusal from a question Android never showed: Android asks one permission
     * question at a time, and while one of the app's questions is still open another is not asked at all
     * ([PermissionAnswer.BUSY]) – nobody refused anything, and the lane says so. The default (test hosts) knows no
     * open question.
     */
    fun askPermissions(permissions: Array<String>, done: (PermissionAnswer) -> Unit) =
        requestPermissions(permissions) { granted -> done(if (granted) PermissionAnswer.GRANTED else PermissionAnswer.REFUSED) }

    /** true when [permission] is granted right now. */
    fun hasPermission(permission: String): Boolean
}

/** Android's answer to a permission question of a lane ([OwnerAreaHost.askPermissions]). */
internal enum class PermissionAnswer {
    /** Every asked permission is granted. */
    GRANTED,
    /** The owner did not grant them (or Android dropped the question). */
    REFUSED,
    /** Another permission question of the app was still open, so this one was not asked: no refusal. */
    BUSY
}
