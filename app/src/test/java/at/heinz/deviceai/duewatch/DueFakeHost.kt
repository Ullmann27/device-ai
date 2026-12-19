package at.heinz.deviceai.duewatch

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.CancellationException

/** A host without Android (pattern CarFakeHost): everything the lane says, shows, asks and starts is recorded. */
internal class DueFakeHost : OwnerAreaHost {
    override var sessionId: String = "sitzung-1"
    override val ownerTurn: Long get() = turns
    var turns = 0L
    override val assistantName: String? = null
    override val context: Context get() = error("kein Android im Test")
    var now = 1_000_000L
    /** The work lane reports that the conversation changed; the work does not run. */
    var cancelJobs = false
    val granted = mutableSetOf<String>()
    /** The owner's answer to Android's permission dialog. */
    var permissionAnswer = true
    val asked = mutableListOf<List<String>>()

    val accepted = mutableListOf<String>()
    /** Everything shown and spoken, in order (with the displays already taken out). */
    val replies = mutableListOf<String>()
    /** What the lane handed over with its displays, before the stage took them out. */
    val withDisplays = mutableListOf<String>()
    /** The request each answer was handed over with – what the app would keep of it in the model's context. */
    val requests = mutableListOf<String>()
    /** The request of each answer with displays: the heading of the holo deck (AgentActivity.presentHoloAnswer). */
    val displayRequests = mutableListOf<String>()
    val said = mutableListOf<String>()
    val log = mutableListOf<String>()
    val jobs = mutableListOf<String>()

    override fun nowMillis(): Long = now
    override fun acceptOwnerTurn(request: String) { accepted += request; turns++ }
    override fun reply(request: String, text: String) {
        requests += request
        replies += text
    }
    override fun replyWithDisplays(request: String, text: String) {
        withDisplays += text
        displayRequests += request
        super.replyWithDisplays(request, text)
    }
    /** The deck's heading of each answer with displays handed over without a request (screen only, never recorded). */
    val headings = mutableListOf<String>()
    override fun replyWithDisplaysUnrecorded(heading: String, text: String) {
        headings += heading
        super.replyWithDisplaysUnrecorded(heading, text)
    }
    override fun say(text: String) { said += text }
    override fun activity(line: String) { log += line }
    override fun idle(): Boolean = true
    override fun later(action: () -> Unit) = action()
    override fun afterMillis(millis: Long, action: () -> Unit) = error("Der Wächter hat keinen Zeitgeber")
    override fun internetMode(): InternetAccessMode = InternetAccessMode.OFF
    override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                            completed: (ApprovedWebResearchSession?) -> Unit) = error("Der Wächter geht nicht ins Internet")
    override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                             read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) =
        error("Der Wächter geht nicht ins Internet")

    override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {
        jobs += label
        if (cancelJobs) done(Result.failure(CancellationException("Sitzung gewechselt"))) else done(runCatching(work))
    }

    override fun stage(key: String, payload: JSONObject?) = error("Der Wächter legt nichts auf die Bühne außer seinen Anzeigen")
    override fun panel(display: JSONObject?) = error("Der Wächter hat keine stehende Tafel")
    override fun launch(intent: Intent): Boolean = error("Der Wächter startet den Kalender nur über seinen Port")
    override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) {
        asked += permissions.toList()
        if (permissionAnswer) granted += permissions
        done(permissionAnswer)
    }
    override fun hasPermission(permission: String): Boolean = permission in granted
}

/** The book in memory; a [text] that is no book is read as broken. Every write is counted, [failWrites] fails them. */
internal class FakeDueStore(var text: String? = null) : DueStore {
    var writes = 0
    var deletes = 0
    var failWrites = false
    override fun read(): String? = text
    override fun write(text: String) {
        if (failWrites) throw java.io.IOException("Speicher voll")
        writes++
        this.text = text
    }
    override fun delete() {
        deletes++
        text = null
    }
}

/** The calendar: records every proposal; [found] answers the read-back (null = cannot be read). */
internal class FakeDueCalendar : DueCalendarPort {
    val opened = mutableListOf<CalendarDraft>()
    val looked = mutableListOf<Pair<String, LocalDate>>()
    var opens = true
    var found: (String, LocalDate) -> CalendarFind? = { _, day -> CalendarFind.FoundOn(day) }
    override fun open(d: CalendarDraft): Boolean {
        if (!opens) return false
        opened += d
        return true
    }
    override fun find(marker: String, day: LocalDate): CalendarFind? {
        looked += marker to day
        return found(marker, day)
    }
}
