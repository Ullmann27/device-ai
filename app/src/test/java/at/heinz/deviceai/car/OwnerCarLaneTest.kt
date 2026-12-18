package at.heinz.deviceai.car

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/** A plug end that runs [onRead] before its [at]-th read: the owner's STOP arriving while the work thread reads. */
internal class CarLinkStoppedWhileReading(private val inner: CarLink, private val at: Int, private val onRead: () -> Unit) :
    CarLink by inner {
    private var reads = 0

    override fun read(waitMs: Long): String {
        if (++reads == at) onRead()
        return inner.read(waitMs)
    }
}

/** A host without Android: everything the lane says, shows and starts is recorded. */
internal class CarFakeHost : OwnerAreaHost {
    override var sessionId: String = "sitzung-1"
    override val ownerTurn: Long get() = turns
    var turns = 0L
    override val assistantName: String? = null
    override val context: Context get() = error("kein Android im Test")
    var now = 1_000_000L
    var busy = false
    /** Jobs wait until [runJobs]; otherwise they run at once, like a free work lane. */
    var holdJobs = false
    /** The work lane reports that the conversation changed; the work does not run. */
    var cancelJobs = false
    val granted = mutableSetOf<String>()
    /** The owner's answer to Android's permission dialog; null keeps the dialog open until [answerPermission]. */
    var permissionAnswer: Boolean? = true
    val asked = mutableListOf<List<String>>()
    private var openDialog: ((Boolean) -> Unit)? = null
    private val held = mutableListOf<() -> Unit>()

    val accepted = mutableListOf<String>()
    val replies = mutableListOf<String>()
    /** What the lane handed over with its displays, before the stage took them out. */
    val withDisplays = mutableListOf<String>()
    val said = mutableListOf<String>()
    val log = mutableListOf<String>()
    val jobs = mutableListOf<String>()
    val staged = mutableMapOf<String, JSONObject?>()

    override fun nowMillis(): Long = now
    override fun acceptOwnerTurn(request: String) { accepted += request; turns++ }
    override fun reply(request: String, text: String) { replies += text }
    override fun replyWithDisplays(request: String, text: String) {
        withDisplays += text
        super.replyWithDisplays(request, text)
    }
    /** What the lane handed over privately with its displays: device voice, not kept, not in the model's context. */
    val privately = mutableListOf<String>()
    override fun replyPrivateWithDisplays(request: String, text: String) { privately += text }
    override fun say(text: String) { said += text }
    override fun activity(line: String) { log += line }
    override fun idle(): Boolean = !busy
    override fun later(action: () -> Unit) = action()
    override fun afterMillis(millis: Long, action: () -> Unit) = action()
    override fun internetMode(): InternetAccessMode = InternetAccessMode.OFF
    override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                            completed: (ApprovedWebResearchSession?) -> Unit) = error("Das Auto geht nicht ins Internet")
    override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                             read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) =
        error("Das Auto geht nicht ins Internet")

    override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {
        jobs += label
        if (busy) {
            done(Result.failure(IllegalStateException("Ein anderer Auftrag läuft bereits")))
            return
        }
        val job = {
            if (cancelJobs) done(Result.failure(CancellationException("Sitzung gewechselt"))) else done(runCatching(work))
        }
        if (holdJobs) held += job else job()
    }

    fun runJobs() {
        val waiting = held.toList()
        held.clear()
        waiting.forEach { it() }
    }

    override fun stage(key: String, payload: JSONObject?) { staged[key] = payload }
    override fun panel(display: JSONObject?) = error("Das Auto hat keine Tafel für sich")
    override fun launch(intent: Intent): Boolean = error("Das Auto startet keine App")
    override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) {
        asked += permissions.toList()
        val answer = permissionAnswer
        if (answer == null) openDialog = done else done(answer)
    }

    fun answerPermission(granted: Boolean) {
        val dialog = openDialog ?: error("kein Dialog offen")
        openDialog = null
        dialog(granted)
    }

    /** Android shows another permission question (of another lane) right now; a new one is not asked. */
    var otherQuestionOpen = false

    override fun askPermissions(permissions: Array<String>, done: (PermissionAnswer) -> Unit) {
        if (!otherQuestionOpen) return super.askPermissions(permissions, done)
        asked += permissions.toList()
        done(PermissionAnswer.BUSY)
    }

    override fun hasPermission(permission: String): Boolean = permission in granted
}

class OwnerCarLaneTest {
    private val host = CarFakeHost()
    private val clock = TestCarClock()
    private val obd = CarAdapterCandidate("OBDII", "00:11:22:33:44:55", classic = true)
    private val vlink = CarAdapterCandidate("V-LINK", "00:11:22:33:44:66", classic = true)
    private val headset = CarAdapterCandidate("Kopfhörer", "00:11:22:33:44:77", classic = true)
    private val links = mutableListOf<ScriptedCarLink>()
    private val port = FakeCarPort(paired = listOf(headset, obd), opener = { link(ConstructedAdapter()) })
    private var readouts = 0
    private val lane = OwnerCarLane(host, portFactory = { port }, readout = { readouts++; CarReadout(clock = { clock.now }) })

    private fun link(adapter: ConstructedAdapter): ScriptedCarLink = ScriptedCarLink(adapter, clock).also { links += it }

    private fun everythingWrittenIsARead() {
        for (link in links) for (text in link.adapter.written) {
            val admission = CarCommandGuard.admit(text.dropLast(1))
            assertTrue(text, admission is CarCommandGuard.Admission.Allowed)
            val command = (admission as CarCommandGuard.Admission.Allowed).command
            assertTrue(text, command is CarCommand.Adapter || command.service in setOf(0x01, 0x03, 0x07, 0x09, 0x0A))
        }
    }

    @Test fun theOnePairedPlugIsReadAndTheFindingIsAnswered() {
        assertTrue(lane.accepts("Lies die Fehler vom Auto aus"))
        assertTrue(lane.handle("Lies die Fehler vom Auto aus"))
        assertEquals(listOf("Lies die Fehler vom Auto aus"), host.accepted)
        assertEquals(listOf(obd), port.opened)
        assertEquals(listOf(OwnerCarLane.JOB_LABEL), host.jobs)
        val shown = host.withDisplays.single()
        assertTrue(shown, shown.lines().any { it.startsWith("[[D2 liste | Fehlercodes | P0133 gespeichert") })
        val heard = host.replies.single()
        assertFalse(heard, heard.contains("[["))
        assertTrue(heard, heard.startsWith("Ich habe die Fehlerspeicher über „OBDII“ ausgelesen."))
        assertTrue(heard, heard.contains("Gemeldet ist ein Fehlercode – gespeichert: P0133."))
        assertTrue(heard, heard.endsWith(CarAnswers.NOTHING_CHANGED))
        val record = host.staged.getValue(CarStageRecord.KEY)!!
        assertEquals("faults", record.getString("wish"))
        assertEquals("read", record.getString("state"))
        assertEquals(listOf("AUTO · liest über „OBDII“ · nur lesen",
            "AUTO · ausgelesen · 1 Fehlercode(s) · 0 Livewert(e) · nichts geschrieben"), host.log)
        assertEquals("the connection is closed after the read", 1, links.single().closed)
        everythingWrittenIsARead()
        assertTrue(host.said.isEmpty())
    }

    @Test fun everyWishReadsItsOwnScope() {
        for ((sentence, wish) in listOf("Wie ist der Zustand vom Auto?" to "report", "Zeig die Livewerte" to "live",
                "Welche Fahrgestellnummer hat das Auto?" to "vin", "Verbinde dich mit dem Auto" to "connect")) {
            assertTrue(sentence, lane.handle(sentence))
            assertEquals(sentence, wish, host.staged.getValue(CarStageRecord.KEY)!!.getString("wish"))
        }
        assertEquals(4, links.size)
        assertTrue(links.all { it.closed == 1 })
        assertTrue(links[2].adapter.written.contains("0902\r"))
        assertFalse(links[0].adapter.written.contains("0902\r"))
        assertTrue(host.replies[3], host.replies[3].endsWith(CarAnswers.CONNECT_CLOSING))
        assertTrue(host.replies[2], host.replies[2].contains("1D4…3456"))
        assertFalse(host.replies[2].contains("1D4GP00R55B123456"))
        everythingWrittenIsARead()
    }

    @Test fun withoutAPairedPlugItSaysSoAndSearchesNothing() {
        port.paired = listOf(headset)
        assertTrue(lane.handle("Lies die Fehler vom Auto aus"))
        assertEquals(listOf(CarAnswers.NO_ADAPTER), host.replies)
        assertTrue(host.replies.single().startsWith("Ich finde keinen gekoppelten OBD-Stecker"))
        assertTrue(port.opened.isEmpty())
        assertTrue(host.jobs.isEmpty())
        assertNull(host.staged[CarStageRecord.KEY])
    }

    @Test fun noBluetoothOrBluetoothOff() {
        port.radio = CarRadio.NONE
        lane.handle("Verbinde dich mit dem Auto")
        port.radio = CarRadio.OFF
        lane.handle("Verbinde dich mit dem Auto")
        assertEquals(listOf(CarAnswers.NO_BLUETOOTH, CarAnswers.BLUETOOTH_OFF), host.replies)
        assertEquals("the paired list is not even asked", 0, port.pairedAsked)
        assertTrue(port.opened.isEmpty())
    }

    @Test fun theNearbyDevicesPermissionIsAskedFirst() {
        port.needed = listOf(AndroidObdTransport.CONNECT_PERMISSION)
        host.permissionAnswer = false
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(listOf("android.permission.BLUETOOTH_CONNECT")), host.asked)
        assertEquals(listOf(CarAnswers.PERMISSION_DENIED), host.replies)
        assertEquals("nothing of Bluetooth is touched without the permission", 0, port.radioAsked)

        host.permissionAnswer = true
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(obd), port.opened)

        // Granted earlier: no dialog.
        host.granted += AndroidObdTransport.CONNECT_PERMISSION
        lane.handle("Zeig die Livewerte")
        assertEquals(2, host.asked.size)
        assertEquals(2, port.opened.size)
    }

    @Test fun aPermissionAnswerAfterAnotherSentenceDoesNothing() {
        port.needed = listOf(AndroidObdTransport.CONNECT_PERMISSION)
        host.permissionAnswer = null
        lane.handle("Lies die Fehler vom Auto aus")
        host.turns++
        host.answerPermission(true)
        assertTrue(host.replies.isEmpty())
        assertEquals(0, port.radioAsked)
        assertTrue(port.opened.isEmpty())
    }

    @Test fun aPermissionQuestionWhileAndroidAsksAnotherOneIsNoRefusal() {
        port.needed = listOf(AndroidObdTransport.CONNECT_PERMISSION)
        host.otherQuestionOpen = true
        lane.handle("Lies die Fehler vom Auto aus")
        val reply = host.replies.single()
        assertNotEquals(CarAnswers.PERMISSION_DENIED, reply)
        assertTrue(reply, reply.startsWith("Android fragt gerade schon nach einer anderen Freigabe"))
        assertFalse(reply, reply.contains("Ohne die Erlaubnis"))
        assertEquals("nothing of Bluetooth is touched while the question waits", 0, port.radioAsked)
        assertTrue(port.opened.isEmpty())

        // Once the other question is answered, the same sentence asks and reads as before.
        host.otherQuestionOpen = false
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(obd), port.opened)
    }

    @Test fun aRefusedListOfPairedDevicesIsThePermission() {
        port.pairedFails = SecurityException("BLUETOOTH_CONNECT")
        lane.handle("Lies die Fehler vom Auto aus")
        port.pairedFails = IllegalStateException("Bluetooth-Dienst weg")
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(CarAnswers.PERMISSION_DENIED, CarAnswers.RADIO_TROUBLE), host.replies)
        assertTrue(port.opened.isEmpty())
    }

    @Test fun aLowEnergyOnlyPlugIsNamedAndNotTried() {
        port.paired = listOf(CarAdapterCandidate("OBDII BLE", "00:11:22:33:44:88", classic = false))
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(CarAnswers.lowEnergyOnly("OBDII BLE")), host.replies)
        assertTrue(port.opened.isEmpty())
    }

    @Test fun severalPlugsAskWhichAndTheAnswerPicksAndIsRemembered() {
        port.paired = listOf(obd, headset, vlink)
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(CarAnswers.whichAdapter(listOf("OBDII", "V-LINK"))), host.replies)
        assertTrue(lane.awaitingAnswer())
        assertTrue(port.opened.isEmpty())

        val lanes = OwnerAreaLanes(listOf(lane))
        assertTrue(lanes.serve("Continuum, den zweiten"))
        assertFalse(lane.awaitingAnswer())
        assertEquals(listOf(vlink), port.opened)
        assertEquals("the answer is the owner's turn", "Continuum, den zweiten", host.accepted.last())
        assertTrue(host.replies.last(), host.replies.last().startsWith("Ich habe die Fehlerspeicher über „V-LINK“ ausgelesen."))

        // Chosen once: the same plug again, without asking.
        lane.handle("Zeig die Livewerte")
        assertEquals(listOf(vlink, vlink), port.opened)
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun aNoOrAnotherSentenceEndsTheQuestion() {
        port.paired = listOf(obd, vlink)
        lane.handle("Lies die Fehler vom Auto aus")
        assertTrue(lane.answer("Nein"))
        assertEquals(CarAnswers.DECLINED, host.replies.last())
        assertFalse(lane.awaitingAnswer())

        lane.handle("Lies die Fehler vom Auto aus")
        val lanes = OwnerAreaLanes(listOf(lane))
        assertFalse(lanes.serve("Wie wird das Wetter morgen?"))
        assertFalse(lane.awaitingAnswer())
        assertTrue(port.opened.isEmpty())
    }

    @Test fun theQuestionDoesNotOutliveItsTimeOrItsConversation() {
        port.paired = listOf(obd, vlink)
        lane.handle("Lies die Fehler vom Auto aus")
        host.now += OwnerCarLane.QUESTION_MS + 1
        assertFalse(lane.awaitingAnswer())
        assertFalse(lane.answer("den ersten"))

        lane.handle("Lies die Fehler vom Auto aus")
        host.sessionId = "sitzung-2"
        assertFalse(lane.awaitingAnswer())
        assertTrue(port.opened.isEmpty())

        lane.handle("Lies die Fehler vom Auto aus")
        lane.reset()
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun clearingIsNotBuiltAndNothingIsTouched() {
        assertTrue(lane.accepts("Lösch die Fehler im Auto"))
        assertTrue(lane.handle("Lösch die Fehler im Auto"))
        assertEquals(listOf(CarAnswers.CLEAR_NOT_BUILT), host.replies)
        assertEquals(0, port.permissionsAsked)
        assertEquals(0, port.radioAsked)
        assertTrue(port.opened.isEmpty())
        assertTrue(host.jobs.isEmpty())
    }

    @Test fun aBusyWorkLaneIsSaidAndNothingIsSent() {
        host.busy = true
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(CarAnswers.BUSY), host.replies)
        assertTrue(port.opened.isEmpty())
        assertEquals(0, readouts)
        host.busy = false
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(obd), port.opened)
    }

    @Test fun oneReadAtATime() {
        host.holdJobs = true
        lane.handle("Lies die Fehler vom Auto aus")
        lane.handle("Zeig die Livewerte")
        assertEquals(CarAnswers.ALREADY_READING, host.replies.single())
        host.runJobs()
        assertEquals(1, port.opened.size)
        assertEquals(1, readouts)
        // The owner spoke in between: the first read's result comes as a later sentence, without displays.
        assertTrue(host.withDisplays.isEmpty())
        assertTrue(host.said.single(), host.said.single().startsWith(CarAnswers.LATER + "Ich habe die Fehlerspeicher"))
        // Free again: the next wish reads, in its own turn, with its displays.
        host.holdJobs = false
        lane.handle("Zeig die Livewerte")
        assertEquals(2, port.opened.size)
        assertEquals(1, host.withDisplays.size)
    }

    @Test fun aResultAfterAnotherSentenceIsSaidWithoutDisplays() {
        host.holdJobs = true
        lane.handle("Lies die Fehler vom Auto aus")
        host.turns++
        host.runJobs()
        assertTrue(host.withDisplays.isEmpty())
        val later = host.said.single()
        assertTrue(later, later.startsWith(CarAnswers.LATER + "Ich habe die Fehlerspeicher"))
        assertFalse(later, later.contains("[["))
        assertEquals("read", host.staged.getValue(CarStageRecord.KEY)!!.getString("state"))
    }

    @Test fun theWholeVehicleNumberStaysOnTheDevice() {
        // Asked for explicitly, the whole number identifies the car and its keeper: it is the private reply – shown with
        // the deck and the device voice, not kept in the chat, not in the model's context, never with a cloud voice.
        assertTrue(lane.handle("Sag mir die ganze Fahrgestellnummer vom Auto"))
        val direct = host.privately.single()
        assertTrue(direct, direct.contains("Die Fahrgestellnummer lautet 1D4GP00R55B123456."))
        assertTrue(host.withDisplays.isEmpty())
        assertTrue(host.replies.none { it.contains("1D4GP00R55B123456") })
        // The stage record keeps only the shortened number.
        assertEquals("1D4…3456", host.staged.getValue(CarStageRecord.KEY)!!.getString("vin"))

        // A result that comes after another sentence is a later report in the chat: only the shortened number.
        host.privately.clear()
        host.holdJobs = true
        lane.handle("Sag mir die ganze Fahrgestellnummer vom Auto")
        host.turns++
        host.runJobs()
        assertTrue(host.privately.isEmpty())
        val later = host.said.single()
        assertTrue(later, later.startsWith(CarAnswers.LATER + "Die Fahrgestellnummer lautet gekürzt 1D4…3456."))
        assertFalse(later, later.contains("1D4GP00R55B123456"))
        assertTrue(later, later.contains("nur als direkte Antwort"))
        assertTrue(host.replies.none { it.contains("1D4GP00R55B123456") })
    }

    @Test fun onlyAWholeNumberThatWasReadIsPrivate() {
        // The private path (device voice, not kept, not in the model's context) is for the number itself. A read that
        // failed, or a car that did not report the number, is an ordinary answer: kept in the chat with its displays.
        port.opener = { throw IOException("Zeitlimit beim Verbinden") }
        assertTrue(lane.handle("Sag mir die ganze Fahrgestellnummer vom Auto"))
        assertTrue(host.privately.isEmpty())
        assertTrue(host.replies.single(), host.replies.single().startsWith("Ich erreiche den Stecker „OBDII“ nicht."))

        port.opener = { link(ConstructedAdapter(overrides = mapOf("0902" to "NO DATA\r\r>"))) }
        assertTrue(lane.handle("Sag mir die ganze Fahrgestellnummer vom Auto"))
        assertTrue(host.privately.isEmpty())
        assertTrue(host.withDisplays.last(), host.withDisplays.last().contains("Die Fahrgestellnummer hat das Auto nicht gemeldet."))

        // The number itself stays private.
        port.opener = { link(ConstructedAdapter()) }
        assertTrue(lane.handle("Sag mir die ganze Fahrgestellnummer vom Auto"))
        assertTrue(host.privately.single(), host.privately.single().contains("Die Fahrgestellnummer lautet 1D4GP00R55B123456."))
    }

    @Test fun anotherConversationEndsTheReadWithoutCallingItAStop() {
        // AgentActivity resets the area lanes when another chat is opened (the chat is already the new one then):
        // the read ends as after STOP, but nobody said STOP – the log says what happened.
        host.holdJobs = true
        lane.handle("Lies die Fehler vom Auto aus")
        host.sessionId = "sitzung-2"
        lane.reset()
        host.runJobs()
        assertTrue("nothing is opened", port.opened.isEmpty())
        assertTrue(host.replies.isEmpty())
        assertTrue(host.said.isEmpty())
        assertEquals("AUTO · Gespräch gewechselt · Auslesen beendet · keine Verbindung mehr offen · nichts geschrieben",
            host.log.last())
        assertTrue(host.log.none { it.contains("STOPP") })

        // The owner's STOP came first and the change of conversation after it: the STOP ended the read.
        lane.handle("Lies die Fehler vom Auto aus")
        lane.reset()
        host.sessionId = "sitzung-3"
        lane.reset()
        host.runJobs()
        assertEquals("AUTO · mit STOPP beendet · keine Verbindung mehr offen · nichts geschrieben", host.log.last())
    }

    @Test fun aChangedConversationDropsTheResult() {
        host.cancelJobs = true
        lane.handle("Lies die Fehler vom Auto aus")
        assertTrue(host.replies.isEmpty())
        assertTrue(host.said.isEmpty())
        host.cancelJobs = false
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(1, host.withDisplays.size)
    }

    @Test fun theOwnersStopBeforeTheReadStartsSendsNothingToThePlug() {
        host.holdJobs = true
        lane.handle("Lies die Fehler vom Auto aus")
        lane.reset()
        host.runJobs()
        assertTrue("nothing is opened after STOP", port.opened.isEmpty())
        assertTrue(host.replies.isEmpty())
        assertTrue(host.said.isEmpty())
        assertNull(host.staged[CarStageRecord.KEY])
        assertEquals("AUTO · mit STOPP beendet · keine Verbindung mehr offen · nichts geschrieben", host.log.last())
        // Free again: the next wish reads, with its displays.
        host.holdJobs = false
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(obd), port.opened)
        assertEquals(1, host.withDisplays.size)
    }

    @Test fun theOwnersStopDuringTheReadEndsItAndClosesTheConnection() {
        // The STOP arrives while the work thread waits for the plug (here: before its sixth read, in the setup).
        port.opener = { CarLinkStoppedWhileReading(link(ConstructedAdapter()), at = 6) { lane.reset() } }
        lane.handle("Lies die Fehler vom Auto aus")
        val link = links.single()
        assertTrue("the connection is closed", link.closed >= 1)
        assertFalse("the read ended early: ${link.adapter.written}", "03\r" in link.adapter.written)
        assertTrue(host.replies.isEmpty())
        assertTrue(host.withDisplays.isEmpty())
        assertTrue(host.said.isEmpty())
        assertNull(host.staged[CarStageRecord.KEY])
        assertEquals("AUTO · mit STOPP beendet · keine Verbindung mehr offen · nichts geschrieben", host.log.last())
        everythingWrittenIsARead()
        // The lane is free again.
        port.opener = { link(ConstructedAdapter()) }
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals(1, host.withDisplays.size)
        assertEquals(1, links.last().closed)
    }

    @Test fun theOwnersStopReachesTheAreaLanes() {
        // AgentActivity's owner STOP (button, „■“ while busy, the stage's STOP) calls OwnerAreaLanes.reset(); without
        // it a read under way would keep the plug connected and the work lane taken after STOP.
        val main = listOf(File("src/main/java/at/heinz/deviceai"), File("app/src/main/java/at/heinz/deviceai")).first { it.isDirectory }
        val activity = File(main, "AgentActivity.kt").readText()
        val start = activity.indexOf("    private fun cancelLocalRequest() {")
        assertTrue("owner STOP not found", start >= 0)
        val body = activity.substring(start, activity.indexOf("\n    }\n", start))
        assertTrue(body, body.contains("ownerAreaLanes.reset()"))
    }

    @Test fun aPlugThatDoesNotAnswerIsNamed() {
        port.opener = { throw IOException("Zeitlimit beim Verbinden") }
        lane.handle("Lies die Fehler vom Auto aus")
        assertTrue(host.replies.single(), host.replies.single().startsWith("Ich erreiche den Stecker „OBDII“ nicht."))
        val record = host.staged.getValue(CarStageRecord.KEY)!!
        assertEquals("failed", record.getString("state"))
        assertEquals("no_connection", record.getString("reason"))
        assertEquals("AUTO · nicht ausgelesen · Stecker nicht erreicht", host.log.last())
    }

    @Test fun aSilentPlugIsNoELM327() {
        port.opener = { link(ConstructedAdapter(overrides = mapOf("ATZ" to null))) }
        lane.handle("Lies die Fehler vom Auto aus")
        assertEquals("Mit „OBDII“ verbunden. Am anderen Ende hat sich kein ELM327-Stecker gemeldet.", host.replies.single())
        assertEquals(1, links.single().closed)
    }

    @Test fun aBrokenReadIsAFailureNotASilence() {
        val failing = OwnerCarLane(host, portFactory = { port }, readout = { error("kaputt") })
        failing.handle("Lies die Fehler vom Auto aus")
        assertEquals(listOf(CarAnswers.FAILED), host.replies)
    }

    @Test fun theAddressIsTakenOffAndOtherSentencesAreNotTaken() {
        assertTrue(lane.accepts("Continuum, lies die Fehler vom Auto aus"))
        assertTrue(lane.accepts("Hey Jarvis, wie ist der Zustand vom Auto?"))
        assertFalse(lane.accepts("Ruf Anna an"))
        assertFalse(lane.handle("Wie wird das Wetter morgen?"))
        assertTrue(host.accepted.isEmpty())
        assertTrue(host.replies.isEmpty())
    }

    @Test fun theLaneIsRegisteredAndBuildingItTouchesNoAndroid() {
        val lanes = OwnerAreaLanes(OwnerAreaRegistry.lanes(CarFakeHost()))
        assertTrue(OwnerIntentLane.CAR in lanes.lanes)
        for (sentence in listOf("Lies die Fehler vom Auto aus", "Wie ist der Zustand vom Auto?", "Zeig die Livewerte",
                "Welche Fahrgestellnummer", "Verbinde dich mit dem Auto", "Lösch die Fehler im Auto")) {
            assertEquals(sentence, OwnerIntentLane.CAR, lanes.winner(sentence))
        }
        for (sentence in listOf("Ruf Anna an", "Schreib Anna auf WhatsApp, dass das Auto Fehler hat", "Schalte den Fernseher ein",
                "Spiel im Auto Musik von Spotify", "Navigiere nach Hause", "Wo ist das Auto?", "Fass mir die Nachrichten zusammen",
                "Wie wird das Wetter morgen?", "Welche Termine habe ich heute?", "Zeig mir die Akte", "Starte die Figur")) {
            assertNotEquals(sentence, OwnerIntentLane.CAR, lanes.winner(sentence))
        }
        assertTrue("no conflicts with the car lane", lanes.conflicts.none { OwnerIntentLane.CAR in it.second })
    }
}
