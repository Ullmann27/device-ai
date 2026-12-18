package at.heinz.deviceai.phone

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.localmodel.DeviceLocalOnlyText
import at.heinz.deviceai.sending.OwnerContactPhone
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The phone lane with a fake host and a fake phone: no Android. All names, numbers and texts here are invented.
 * Checked throughout: nothing leaves the phone without the owner's yes to a question that names recipient and number,
 * short and premium-rate numbers only ever get the dialer or a draft, read results never go the public reply way.
 */
class OwnerPhoneLaneTest {
    private class FakeHost : OwnerAreaHost {
        override var sessionId = "s1"
        override var ownerTurn = 1L
        override var assistantName: String? = null
        override val context: Context get() = error("no Android in host tests")
        var clock = 1_000_000L
        val accepted = mutableListOf<String>()
        val replies = mutableListOf<String>()
        val privateReplies = mutableListOf<String>()
        val said = mutableListOf<String>()
        val activities = mutableListOf<String>()
        val granted = mutableSetOf<String>()
        var grantOnRequest = true
        val requested = mutableListOf<List<String>>()
        /** When true, jobs wait in [jobs] until the test runs them. */
        var holdJobs = false
        val jobs = mutableListOf<() -> Unit>()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()

        override fun nowMillis() = clock
        // As in the Activity: accepting the owner's sentence shows it as his turn and counts the turn.
        override fun acceptOwnerTurn(request: String) { accepted += request; ownerTurn++ }
        override fun reply(request: String, text: String) { replies += text }
        override fun replyPrivate(request: String, text: String) { privateReplies += text }
        override fun say(text: String) { said += text }
        override fun activity(line: String) { activities += line }
        override fun idle() = true
        /** false: the Activity is gone, so [later] runs nothing (as the Activity's own check does). */
        var alive = true
        override fun later(action: () -> Unit) { if (alive) action() }
        override fun afterMillis(millis: Long, action: () -> Unit) { timers += millis to action }
        override fun internetMode() = InternetAccessMode.OFF
        override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                                completed: (ApprovedWebResearchSession?) -> Unit) { error("the phone lane never goes online") }
        override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                                 read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) {
            error("the phone lane never goes online")
        }
        override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {
            val job = { done(runCatching(work)) }
            if (holdJobs) jobs += job else job()
        }
        override fun stage(key: String, payload: JSONObject?) { error("the phone lane has no stage record") }
        override fun panel(display: JSONObject?) { error("the phone lane has no panel") }
        override fun launch(intent: Intent): Boolean = error("the phone lane starts through its device")
        override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) {
            requested += permissions.toList()
            if (grantOnRequest) granted += permissions
            done(grantOnRequest)
        }
        /** Android shows another permission question (of another lane) right now; a new one is not asked. */
        var otherQuestionOpen = false
        override fun askPermissions(permissions: Array<String>, done: (PermissionAnswer) -> Unit) {
            if (!otherQuestionOpen) return super.askPermissions(permissions, done)
            requested += permissions.toList()
            done(PermissionAnswer.BUSY)
        }
        override fun hasPermission(permission: String) = permission in granted
        fun last() = replies.last()
    }

    private class FakePhone : PhoneDevice {
        var installation: PhoneInstallation = CUSTOMER
        var installationFails = false
        var state = PhoneCallState.IDLE
        val started = mutableListOf<PhoneLaunch>()
        var startWorks = true
        var opened = mutableListOf<String>()
        var openWorks = true
        var contacts: List<OwnerContactPhone> = emptyList()
        var contactsFail = false
        var calls: List<PhoneCallEntry> = emptyList()
        val callLogAsked = mutableListOf<Pair<PhoneCallFilter, Int>>()
        var inbox: List<PhoneSmsEntry> = emptyList()
        val inboxAsked = mutableListOf<Pair<Boolean, Int>>()
        var parts: Int? = 1
        val sent = mutableListOf<Pair<String, String>>()
        var report: ((PhoneSmsOutcome) -> Unit)? = null
        var answerWorks = true
        var endWorks = true
        var answered = 0
        var ended = 0

        override fun installation(): PhoneInstallation = if (installationFails) error("package manager gone") else installation
        override fun callState() = state
        override fun now(): ZonedDateTime = NOW
        override fun start(launch: PhoneLaunch): Boolean { if (startWorks) started += launch; return startWorks }
        override fun openCallLog(): Boolean { opened += "calls"; return openWorks }
        override fun openMessages(): Boolean { opened += "messages"; return openWorks }
        override fun contacts(): List<OwnerContactPhone> = if (contactsFail) error("provider gone") else contacts
        override fun callLog(filter: PhoneCallFilter, limit: Int): List<PhoneCallEntry> { callLogAsked += filter to limit; return calls }
        override fun smsInbox(unreadOnly: Boolean, limit: Int): List<PhoneSmsEntry> { inboxAsked += unreadOnly to limit; return inbox }
        override fun smsParts(text: String) = parts
        override fun sendSms(number: PhoneNumber, text: String, done: (PhoneSmsOutcome) -> Unit) {
            sent += number.dial to text
            report = done
        }
        override fun answerCall(): Boolean { answered++; return answerWorks }
        override fun endCall(): Boolean { ended++; return endWorks }
    }

    private lateinit var host: FakeHost
    private lateinit var phone: FakePhone
    private lateinit var lane: OwnerPhoneLane

    @Before fun setUp() {
        host = FakeHost()
        phone = FakePhone()
        lane = OwnerPhoneLane(host, phone)
        DeviceLocalOnlyText.clear()
    }

    @After fun tearDown() = DeviceLocalOnlyText.clear()

    private fun full() { phone.installation = FULL }
    private fun say(sentence: String): Boolean = lane.handle(sentence)
    private fun answer(sentence: String): Boolean = lane.answer(sentence)
    private val anna = OwnerContactPhone(1, "Anna Beispiel", "0660 1234567", "+436601234567", mobile = true)
    private val annaTwo = OwnerContactPhone(2, "Anna Muster", "0664 7654321", "+436647654321", mobile = true)

    // ── Dialling ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theCustomerEditionOpensTheDialerWithTheNumberAndCallsNobody() {
        assertTrue(say("Wähl 0660 1234567"))
        assertEquals(listOf("Wähl 0660 1234567"), host.accepted)
        val launch = phone.started.single()
        assertEquals(PhoneActions.ACTION_DIAL, launch.action)
        assertEquals("tel:06601234567", launch.uri)
        assertEquals("Die Wähltastatur ist offen, mit der Nummer 06601234567. Auf Anrufen tippst du selbst.", host.last())
        assertFalse(lane.awaitingAnswer())
        assertTrue(host.requested.isEmpty())
    }

    @Test fun theFullEditionAsksBeforeItCallsAndCallsOnlyAfterYes() {
        full()
        assertTrue(say("Wähl 0660 1234567"))
        assertEquals("Soll ich 06601234567 jetzt direkt anrufen?", host.last())
        assertTrue(phone.started.isEmpty())
        assertTrue(lane.awaitingAnswer())
        assertTrue(answer("Ja"))
        assertEquals(listOf(listOf(PhonePermissions.CALL_PHONE)), host.requested)
        val launch = phone.started.single()
        assertEquals(PhoneActions.ACTION_CALL, launch.action)
        assertEquals("tel:06601234567", launch.uri)
        assertEquals("Ich rufe 06601234567 an.", host.last())
        assertFalse(lane.awaitingAnswer())
        // The yes is used up: a second one calls nobody.
        assertFalse(answer("Ja"))
        assertEquals(1, phone.started.size)
    }

    @Test fun noOrSomethingElseCallsNobody() {
        full()
        say("Wähl 0660 1234567")
        assertTrue(answer("Nein"))
        assertEquals("Gut, ich rufe nicht an.", host.last())
        assertTrue(phone.started.isEmpty())
        say("Wähl 0660 1234567")
        assertTrue(answer("Doch nicht."))
        say("Wähl 0660 1234567")
        for (unclear in listOf("Ja?", "Vielleicht", "Wie spät ist es?", "Ja, aber erst morgen", "Ruf Anna an"))
            assertFalse(unclear, answer(unclear))
        assertTrue(phone.started.isEmpty())
        assertTrue(answer("Ruf an"))
        assertEquals(PhoneActions.ACTION_CALL, phone.started.single().action)
    }

    @Test fun aRefusedCallPermissionCallsNobodyAndSaysWhereToGrantIt() {
        full()
        host.grantOnRequest = false
        say("Wähl 0660 1234567")
        assertTrue(answer("Ja"))
        assertTrue(phone.started.isEmpty())
        assertTrue(host.last(), host.last().startsWith("Für „Direkt anrufen“ fehlt die Android-Berechtigung Telefon (Anrufe starten)."))
        assertTrue(host.last(), host.last().endsWith("Ausgeführt habe ich nichts."))
    }

    @Test fun aCallPermissionQuestionWhileAndroidAsksAnotherOneIsNoRefusal() {
        full()
        host.otherQuestionOpen = true
        say("Wähl 0660 1234567")
        assertTrue(answer("Ja"))
        assertEquals(listOf(listOf(PhonePermissions.CALL_PHONE)), host.requested)
        assertTrue(phone.started.isEmpty())
        assertTrue(host.last(), host.last().startsWith("Android fragt gerade schon nach einer anderen Freigabe"))
        assertFalse(host.last(), host.last().contains("fehlt die Android-Berechtigung"))
        assertTrue(host.last(), host.last().endsWith("Ausgeführt habe ich nichts."))
    }

    @Test fun aContactsQuestionWhileAndroidAsksAnotherOneIsNoRefusal() {
        phone.contacts = listOf(anna)
        host.otherQuestionOpen = true
        say("Wähl die Nummer von Anna")
        assertEquals(listOf(listOf("android.permission.READ_CONTACTS")), host.requested)
        assertTrue(phone.started.isEmpty())
        assertTrue(host.last(), host.last().startsWith("Android fragt gerade schon nach einer anderen Freigabe"))
        assertFalse(host.last(), host.last().contains("Ohne Zugriff auf deine Kontakte"))
        assertTrue(host.last(), host.last().endsWith("Angerufen habe ich niemanden."))
        // Once that question is answered, the same sentence asks and looks up as before.
        host.otherQuestionOpen = false
        say("Wähl die Nummer von Anna")
        assertEquals("tel:+436601234567", phone.started.single().uri)
    }

    @Test fun shortAndPremiumNumbersOnlyEverGetTheDialer() {
        full()
        for ((sentence, uri) in listOf("Wähl die Nummer 112" to "tel:112", "Wähl 0900 123456" to "tel:0900123456",
            "Wähl +43 900 123456" to "tel:+43900123456")) {
            phone.started.clear()
            assertTrue(sentence, say(sentence))
            assertFalse(sentence, lane.awaitingAnswer())
            val launch = phone.started.single()
            assertEquals(sentence, PhoneActions.ACTION_DIAL, launch.action)
            assertEquals(sentence, uri, launch.uri)
            assertTrue(host.last(), host.last().startsWith("Kurznummern, Notrufe und kostenpflichtige Mehrwertnummern rufe ich nicht direkt an."))
            assertTrue(host.last(), host.last().endsWith("Auf Anrufen tippst du selbst."))
        }
        assertTrue(host.requested.isEmpty())
    }

    @Test fun aNameIsLookedUpInTheAddressBookAfterAskingForContacts() {
        phone.contacts = listOf(anna)
        assertTrue(say("Wähl die Nummer von Anna"))
        assertEquals(listOf(listOf("android.permission.READ_CONTACTS")), host.requested)
        assertEquals("tel:+436601234567", phone.started.single().uri)
        assertEquals("Die Wähltastatur ist offen, mit der Nummer Anna Beispiel (+436601234567). Auf Anrufen tippst du selbst.", host.last())
        full()
        phone.started.clear()
        say("Wähl die Nummer von Anna")
        assertEquals("Soll ich Anna Beispiel (+436601234567) jetzt direkt anrufen?", host.last())
        assertEquals(1, host.requested.size)
    }

    @Test fun twoMatchesMeanAQuestionAndThePickDecides() {
        full()
        phone.contacts = listOf(anna, annaTwo)
        say("Wähl die Nummer von Anna")
        assertEquals("Zu „Anna“ gibt es mehrere passende Nummern: Anna Beispiel, Anna Muster. Welche meinst du?", host.last())
        assertTrue(phone.started.isEmpty())
        assertFalse(answer("Egal"))
        assertTrue(answer("Die zweite"))
        assertEquals("Soll ich Anna Muster (+436647654321) jetzt direkt anrufen?", host.last())
        assertTrue(answer("Ja"))
        assertEquals("tel:+436647654321", phone.started.single().uri)
    }

    @Test fun nobodyFoundOrNoContactsMeansNothingDone() {
        phone.contacts = listOf(anna)
        say("Wähl die Nummer von Bert")
        assertEquals("Im Adressbuch finde ich niemanden zu „Bert“. Angerufen habe ich niemanden.", host.last())
        host.granted.clear()
        host.grantOnRequest = false
        say("Wähl die Nummer von Anna")
        assertEquals("Ohne Zugriff auf deine Kontakte finde ich „Anna“ nicht. Du kannst mir auch die Nummer sagen. " +
            "Angerufen habe ich niemanden.", host.last())
        host.grantOnRequest = true
        phone.contactsFail = true
        say("Wähl die Nummer von Anna")
        assertEquals("Das Adressbuch konnte ich gerade nicht lesen. Angerufen habe ich niemanden.", host.last())
        assertTrue(phone.started.isEmpty())
    }

    @Test fun aStoredNumberWithAServiceCodeIsRefusedNotStripped() {
        full()
        phone.contacts = listOf(OwnerContactPhone(3, "Anna Beispiel", "*31#0660 1234567", null, mobile = true))
        say("Wähl die Nummer von Anna")
        assertTrue(host.last(), host.last().startsWith("Die gespeicherte Nummer von Anna Beispiel verwende ich so nicht: " +
            PhoneNumberProblem.SERVICE_CODE.sentence))
        assertTrue(phone.started.isEmpty())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun aLateAddressBookResultOfAnOldOrderIsDropped() {
        host.holdJobs = true
        host.granted += "android.permission.READ_CONTACTS"
        phone.contacts = listOf(anna)
        say("Wähl die Nummer von Anna")
        lane.reset()
        host.jobs.single().invoke()
        assertTrue(phone.started.isEmpty())
        assertTrue(host.replies.isEmpty())
    }

    @Test fun whatTheDeviceCannotDoIsSaidPlainly() {
        phone.startWorks = false
        say("Wähl 0660 1234567")
        assertEquals("Auf diesem Gerät nimmt keine Telefon-App die Nummer an. Angerufen habe ich niemanden.", host.last())
        phone.installation = CUSTOMER.copy(telephony = false)
        say("Wähl 0660 1234567")
        assertEquals("„Wähltastatur mit einer Nummer öffnen“ geht auf diesem Gerät nicht: Es kann nicht telefonieren und " +
            "keine SMS senden. Angerufen habe ich niemanden.", host.last())
        // When the installation cannot be read, only what needs nothing is offered.
        phone.installation = FULL
        phone.installationFails = true
        phone.startWorks = true
        say("Wähl 0660 1234567")
        assertEquals(PhoneActions.ACTION_DIAL, phone.started.single().action)
        assertFalse(lane.awaitingAnswer())
    }

    // ── SMS ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theCustomerEditionOpensADraftAndSendsNothing() {
        phone.contacts = listOf(anna)
        assertTrue(say("Schreib Anna eine SMS: Komme später"))
        val launch = phone.started.single()
        assertEquals(PhoneActions.ACTION_SENDTO, launch.action)
        assertEquals("smsto:+436601234567", launch.uri)
        assertEquals(mapOf(PhoneActions.EXTRA_SMS_BODY to "Komme später"), launch.extras)
        assertEquals("Der SMS-Entwurf an Anna Beispiel (+436601234567) ist offen: „Komme später“. Auf Senden tippst du selbst.", host.last())
        assertTrue(phone.sent.isEmpty())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun theFullEditionShowsEverythingAndSendsOnlyAfterYes() {
        full()
        assertTrue(say("Schick eine SMS an 0660 1234567: Bin gleich da"))
        assertEquals("SMS an 06601234567 senden: „Bin gleich da“. Das kann je nach Tarif und Länge etwas kosten. Soll ich sie senden?",
            host.last())
        assertTrue(phone.sent.isEmpty())
        assertTrue(answer("Ja, schick sie ab"))
        assertEquals(listOf(listOf(PhonePermissions.SEND_SMS)), host.requested)
        assertEquals(listOf("06601234567" to "Bin gleich da"), phone.sent)
        assertEquals("Ich sende die SMS an 06601234567.", host.last())
        assertTrue(host.said.isEmpty())
        phone.report!!(PhoneSmsOutcome.Sent)
        assertEquals("Die SMS an 06601234567 ist gesendet.", host.said.last())
        assertFalse(answer("Ja"))
        assertEquals(1, phone.sent.size)
    }

    @Test fun whatAndroidReportsAboutTheSmsIsSaidAsItIs() {
        full()
        say("Schick eine SMS an 0660 1234567: Bin gleich da")
        answer("Senden")
        phone.report!!(PhoneSmsOutcome.Failed(PhoneSmsResults.reason(2)))
        assertEquals("Die SMS an 06601234567 wurde nicht gesendet: der Mobilfunk ist ausgeschaltet, zum Beispiel im Flugmodus.",
            host.said.last())
        say("Schick eine SMS an 0660 1234567: Bin gleich da")
        answer("Ja")
        phone.report!!(PhoneSmsOutcome.Unknown)
        assertEquals("Ob die SMS an 06601234567 gesendet wurde, hat Android nicht gemeldet. Schau bitte in der SMS-App nach.",
            host.said.last())
    }

    @Test fun aReportAfterTheScreenIsGoneReachesNoClosedScreen() {
        full()
        say("Schick eine SMS an 0660 1234567: Bin gleich da")
        answer("Ja")
        assertEquals(1, phone.sent.size)
        host.alive = false
        phone.report!!(PhoneSmsOutcome.Sent)
        assertTrue(host.said.isEmpty())
    }

    @Test fun aLongSmsSaysIntoHowManyPartsItGoes() {
        full()
        phone.parts = 3
        say("Schick eine SMS an 0660 1234567: Bin gleich da")
        assertTrue(host.last(), host.last().endsWith("Sie geht in 3 Teilen hinaus. Soll ich sie senden?"))
    }

    @Test fun noToAnSmsSendsNothing() {
        full()
        say("Schick eine SMS an 0660 1234567: Bin gleich da")
        assertTrue(answer("Nein"))
        assertEquals("Gut, die SMS sende ich nicht.", host.last())
        say("Schick eine SMS an 0660 1234567: Bin gleich da")
        assertFalse(answer("Ja?"))
        assertFalse(answer("Schick sie morgen"))
        assertTrue(phone.sent.isEmpty())
    }

    @Test fun shortAndPremiumNumbersOnlyEverGetADraft() {
        full()
        for ((sentence, uri) in listOf("Schick eine SMS an 0900 123456: Gewinnspiel" to "smsto:0900123456",
            "Schick eine SMS an 0828 12: Start" to "smsto:082812")) {
            phone.started.clear()
            assertTrue(sentence, say(sentence))
            assertFalse(sentence, lane.awaitingAnswer())
            assertEquals(sentence, uri, phone.started.single().uri)
            assertTrue(host.last(), host.last().startsWith("An Kurznummern und kostenpflichtige Mehrwertnummern sende ich keine SMS selbst."))
        }
        assertTrue(phone.sent.isEmpty())
    }

    @Test fun aMissingRecipientAndTextAreAskedFor() {
        assertTrue(say("Schreib eine SMS"))
        assertEquals("An wen soll die SMS gehen? Sag mir einen Namen aus deinem Adressbuch oder eine Nummer.", host.last())
        assertFalse(answer("Ja"))
        assertTrue(lane.awaitingAnswer())
        assertTrue(answer("0660 1234567"))
        assertEquals("Was soll in der SMS an 06601234567 stehen?", host.last())
        // A question or an order to Continuum is not the message.
        assertFalse(answer("Wie wird das Wetter?"))
        assertFalse(answer("Zeig mir die Anrufliste"))
        assertTrue(answer("bin gleich da"))
        assertEquals("smsto:06601234567", phone.started.single().uri)
        assertEquals("Bin gleich da", phone.started.single().extras[PhoneActions.EXTRA_SMS_BODY])
    }

    @Test fun nameAndTextWithoutSeparatorAreSplitByTheAddressBook() {
        phone.contacts = listOf(anna)
        assertTrue(say("Schreib eine SMS an Anna ich komme später"))
        assertEquals("Ich komme später", phone.started.single().extras[PhoneActions.EXTRA_SMS_BODY])
        assertTrue(say("Schick eine SMS an 0660 1234567 komme 5 Minuten später"))
        assertTrue(host.last(), host.last().startsWith("Wo die Nummer endet und der Text beginnt, ist nicht eindeutig."))
        assertTrue(say("Schreib eine SMS an Bert ich komme"))
        assertTrue(host.last(), host.last().startsWith("Am Anfang von „Bert ich komme“ finde ich keinen Namen aus deinem Adressbuch."))
        assertEquals(1, phone.started.size)
    }

    @Test fun aRecipientNoCancelsTheSms() {
        say("Schreib eine SMS")
        assertTrue(answer("Nein"))
        assertEquals("Gut, ich schreibe keine SMS.", host.last())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun anOrderOrQuestionToContinuumIsNoRecipient() {
        phone.contacts = listOf(anna)
        say("Schreib eine SMS")
        val asked = host.replies.size
        // Spoken without a question mark, or an order of another lane: never looked up as a name.
        for (other in listOf("Starte YouTube", "Fass das zusammen", "Such Pizzerien in der Nähe", "Lösche den Entwurf",
            "Speichere das Dokument", "Sag Hallo", "Wie spät ist es", "Was gibt es Neues"))
            assertFalse(other, answer(other))
        assertTrue(host.requested.isEmpty())
        assertEquals(asked, host.replies.size)
        assertTrue(answer("Anna"))
        assertEquals("Was soll in der SMS an Anna Beispiel (+436601234567) stehen?", host.last())
    }

    // ── Call log and SMS inbox ──────────────────────────────────────────────────────────────────────────────────

    @Test fun theCustomerEditionOpensThePhoneAppsOwnLists() {
        assertTrue(say("Zeig mir die verpassten Anrufe"))
        assertEquals("Die Anrufliste selbst lesen darf ich in dieser Installation nicht. Ich habe sie dir in der Telefon-App geöffnet.",
            host.last())
        assertTrue(say("Lies mir die neuen SMS vor"))
        assertEquals("SMS selbst lesen darf ich in dieser Installation nicht. Ich habe dir die SMS-App geöffnet.", host.last())
        assertEquals(listOf("calls", "messages"), phone.opened)
        phone.openWorks = false
        say("Habe ich neue SMS?")
        assertEquals("SMS selbst lesen darf ich in dieser Installation nicht, und die SMS-App ließ sich nicht öffnen.", host.last())
        assertTrue(phone.callLogAsked.isEmpty() && phone.inboxAsked.isEmpty())
        assertTrue(host.requested.isEmpty())
        assertTrue(host.privateReplies.isEmpty())
    }

    @Test fun theFullEditionReadsTheCallLogOnTheDeviceOnly() {
        full()
        phone.calls = listOf(PhoneCallEntry("Anna Beispiel", "+436601234567", PhoneCallKind.MISSED,
            NOW.minusMinutes(30).toInstant().toEpochMilli(), 0))
        assertTrue(say("Wer hat versucht, mich anzurufen?"))
        assertEquals(listOf(listOf(PhonePermissions.READ_CALL_LOG)), host.requested)
        assertEquals(listOf(PhoneCallFilter.MISSED to 10), phone.callLogAsked)
        assertEquals("Verpasste Anrufe, neueste zuerst:\n• Anna Beispiel, heute um 14:30", host.privateReplies.single())
        // Nothing of it goes the public way (model context, cloud voice).
        assertTrue(host.replies.isEmpty())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun theFullEditionReadsSmsOnTheDeviceOnlyAndKeepsThemFromTheCloud() {
        full()
        val body = "Bin gleich da, bring bitte das Ladekabel mit"
        phone.inbox = listOf(PhoneSmsEntry("Anna Beispiel", body, NOW.minusMinutes(5).toInstant().toEpochMilli(), read = false))
        assertTrue(say("Lies mir die neuen SMS vor"))
        assertEquals(listOf(true to 5), phone.inboxAsked)
        assertEquals("Ungelesene SMS, neueste zuerst:\n• Von Anna Beispiel, heute um 14:55: „$body“", host.privateReplies.single())
        assertTrue(host.replies.isEmpty())
        assertTrue(DeviceLocalOnlyText.carriedIn("Fass zusammen: $body"))
    }

    @Test fun aRefusedReadPermissionReadsNothing() {
        full()
        host.grantOnRequest = false
        say("Zeig mir die Anrufliste")
        assertTrue(phone.callLogAsked.isEmpty())
        assertTrue(host.last(), host.last().startsWith("Für „Anrufliste lesen“ fehlt die Android-Berechtigung Anrufliste."))
        assertTrue(host.last(), host.last().endsWith("Gelesen habe ich nichts."))
        say("Lies mir meine SMS vor")
        assertTrue(phone.inboxAsked.isEmpty())
        assertTrue(host.privateReplies.isEmpty())
    }

    @Test fun aLateReadOfAnOldOrderIsDropped() {
        full()
        host.granted += PhonePermissions.READ_CALL_LOG
        host.holdJobs = true
        say("Zeig mir die Anrufliste")
        say("Wähl 0660 1234567")
        host.jobs.single().invoke()
        assertTrue(host.privateReplies.isEmpty())
        assertEquals("Soll ich 06601234567 jetzt direkt anrufen?", host.last())
    }

    // ── Answering and ending a call ─────────────────────────────────────────────────────────────────────────────

    @Test fun withoutACallThereIsNothingToAnswerOrEnd() {
        for (installation in listOf(CUSTOMER, FULL)) {
            phone.installation = installation
            for (sentence in listOf("Geh ran", "Leg auf")) {
                assertTrue(say(sentence))
                assertEquals("Gerade läuft kein Telefonat, und es klingelt auch nichts.", host.last())
                assertFalse(lane.awaitingAnswer())
            }
        }
        phone.state = PhoneCallState.UNKNOWN
        say("Leg auf")
        assertTrue(host.last(), host.last().startsWith("Ob gerade telefoniert wird, kann ich auf diesem Gerät nicht sicher feststellen."))
        phone.state = PhoneCallState.IN_APP_CALL
        say("Leg auf")
        assertTrue(host.last(), host.last().startsWith("Gerade läuft ein Gespräch über eine App, kein Telefonanruf."))
        assertEquals(0, phone.answered + phone.ended)
    }

    @Test fun theCustomerEditionLeavesTheButtonToTheOwner() {
        phone.state = PhoneCallState.RINGING
        say("Geh ran")
        assertEquals("„Anruf annehmen oder beenden“ ist in dieser Installation nicht enthalten. Bitte tipp selbst auf den Knopf am Bildschirm.",
            host.last())
        assertFalse(lane.awaitingAnswer())
        assertEquals(0, phone.answered)
    }

    @Test fun answeringAsksFirstAndChecksAgainWhetherItWorked() {
        full()
        phone.state = PhoneCallState.RINGING
        say("Geh ran")
        assertEquals("Soll ich den Anruf annehmen?", host.last())
        assertEquals(0, phone.answered)
        assertTrue(answer("Ja"))
        assertEquals(listOf(listOf(PhonePermissions.ANSWER_PHONE_CALLS)), host.requested)
        assertEquals(1, phone.answered)
        assertEquals("Ich nehme den Anruf an.", host.last())
        val (delay, check) = host.timers.single()
        assertEquals(OwnerPhoneLane.ANSWER_CHECK_MILLIS, delay)
        check()
        assertEquals("Der Anruf klingelt noch; Android hat ihn nicht angenommen. Bitte tipp selbst auf Annehmen.", host.said.single())
        phone.state = PhoneCallState.IN_CALL
        check()
        assertEquals(1, host.said.size)
    }

    @Test fun endingAsksFirstAndSaysWhatHappened() {
        full()
        phone.state = PhoneCallState.IN_CALL
        say("Leg auf")
        assertEquals("Soll ich das Telefonat beenden?", host.last())
        assertTrue(answer("Leg auf"))
        assertEquals(1, phone.ended)
        assertEquals("Aufgelegt.", host.last())
        phone.state = PhoneCallState.RINGING
        say("Lehn den Anruf ab")
        assertEquals("Soll ich den klingelnden Anruf ablehnen?", host.last())
        assertTrue(answer("Ja"))
        assertEquals("Abgelehnt.", host.last())
        say("Geh ran")
        assertTrue(answer("Nein"))
        assertEquals("Gut, ich nehme nicht ab.", host.last())
        assertEquals(0, phone.answered)
        phone.state = PhoneCallState.IN_CALL
        say("Geh ran")
        assertEquals("Gerade klingelt kein Anruf.", host.last())
    }

    @Test fun aCallThatEndedMeanwhileIsNotTouched() {
        full()
        phone.state = PhoneCallState.IN_CALL
        say("Leg auf")
        phone.state = PhoneCallState.IDLE
        assertTrue(answer("Ja"))
        assertEquals("Das Telefonat ist schon beendet.", host.last())
        phone.state = PhoneCallState.RINGING
        say("Geh ran")
        phone.state = PhoneCallState.IN_CALL
        assertTrue(answer("Ja"))
        assertEquals("Es klingelt nicht mehr.", host.last())
        assertEquals(0, phone.answered + phone.ended)
        phone.state = PhoneCallState.IN_CALL
        phone.endWorks = false
        say("Leg auf")
        answer("Ja")
        assertEquals("Android hat den Anruf nicht beendet. Bitte tipp selbst auf Auflegen.", host.last())
    }

    // ── Questions ───────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aQuestionExpiresWithTimeAndWithTheConversation() {
        full()
        say("Wähl 0660 1234567")
        host.clock += OwnerPhoneLane.MAX_ANSWER_MILLIS + 1
        assertFalse(lane.awaitingAnswer())
        assertFalse(answer("Ja"))
        say("Wähl 0660 1234567")
        host.sessionId = "s2"
        assertFalse(answer("Ja"))
        say("Wähl 0660 1234567")
        lane.reset()
        assertFalse(answer("Ja"))
        assertTrue(phone.started.isEmpty())
    }

    @Test fun aTurnAnEarlierLaneTookEndsTheQuestionSoALaterYesDoesNothing() {
        full()
        // „Soll ich … anrufen?“, then the owner's next turn went elsewhere (capabilities, a routine, an incoming
        // message, another lane's question): his following „Ja“ is not the answer and must never call.
        say("Wähl 0660 1234567")
        assertTrue(lane.awaitingAnswer())
        host.ownerTurn++
        assertFalse(lane.awaitingAnswer())
        assertFalse(answer("Ja"))
        // The same for sending an SMS and for answering a call.
        say("Schick eine SMS an 0660 1234567: Bin gleich da")
        host.ownerTurn++
        assertFalse(answer("Ja, schick sie ab"))
        phone.state = PhoneCallState.RINGING
        say("Geh ran")
        host.ownerTurn++
        assertFalse(answer("Ja"))
        assertTrue(phone.started.isEmpty())
        assertTrue(phone.sent.isEmpty())
        assertEquals(0, phone.answered)
        // The owner's own next turn is the answer, also across several questions of one order.
        phone.contacts = listOf(anna, annaTwo)
        say("Schreib eine SMS")
        assertTrue(answer("Anna"))
        assertTrue(answer("Die erste"))
        assertTrue(answer("Bin gleich da"))
        assertTrue(answer("Ja"))
        assertEquals(listOf("+436601234567" to "Bin gleich da"), phone.sent)
    }

    @Test fun theSwitchHandsTheAnswerToTheLaneAndAnOtherSentenceDropsTheQuestion() {
        full()
        val lanes = OwnerAreaLanes(listOf(lane))
        assertTrue(lanes.handle("Wähl 0660 1234567"))
        assertFalse(lanes.serve("Wie spät ist es?"))
        assertFalse(lane.awaitingAnswer())
        assertFalse(lanes.serve("Ja"))
        assertTrue(lanes.handle("Wähl 0660 1234567"))
        assertTrue(lanes.serve("Ja"))
        assertEquals(PhoneActions.ACTION_CALL, phone.started.single().action)
    }

    // ── Recognition and wiring ──────────────────────────────────────────────────────────────────────────────────

    @Test fun theLaneTakesPhoneOrdersOnly() {
        for (sentence in listOf("Wähl 0660 1234567", "Wähl die Nummer von Anna", "Schreib Anna eine SMS: Komme später",
            "Zeig mir die verpassten Anrufe", "Lies mir die neuen SMS vor", "Geh ran", "Leg auf", "Jarvis, leg auf"))
            assertTrue(sentence, lane.accepts(sentence))
        host.assistantName = "Friday"
        assertTrue(lane.accepts("Friday, leg auf"))
        // Neighbour areas and the lanes that run earlier keep their sentences.
        for (sentence in listOf("Ruf Anna an", "Ruf die 0660 1234567 an", "Schreib Anna auf WhatsApp, ich komme später",
            "Fass mir die Nachrichten zusammen", "Lies mir die Nachricht vor", "Schalte den Fernseher ein", "Schalte auf Kanal 4",
            "Wähl die 101", "Wie viel Sprit habe ich noch?", "Starte das Auto", "Spiel Musik auf YouTube", "Nächstes Lied",
            "Navigiere nach Wien", "Öffne meine Akte", "Erstelle ein Dokument über den Urlaub", "Programmiere mir eine App",
            "Zeig mir die Avatar-Figur", "Wo ist der Stephansdom?", "Wie wird das Wetter morgen?", "Welche Termine habe ich heute?",
            "Wähl Anna", "Ja", "Nein", "Stopp"))
            assertFalse(sentence, lane.accepts(sentence))
        assertFalse(lane.handle("Ruf Anna an"))
        assertTrue(host.accepted.isEmpty() && host.replies.isEmpty())
    }

    @Test fun theRegistryCarriesThePhoneLaneAndBuildingItTouchesNoAndroid() {
        val lanes = OwnerAreaLanes(OwnerAreaRegistry.lanes(host))
        assertTrue(OwnerIntentLane.PHONE in lanes.lanes)
        assertEquals(OwnerIntentLane.PHONE, lanes.winner("Wähl 0660 1234567"))
        assertEquals(OwnerIntentLane.PHONE, lanes.winner("Zeig mir die verpassten Anrufe"))
        assertNull(lanes.winner("Ruf Anna an"))
        assertNull(lanes.winner("Erklär mir die Relativitätstheorie"))
    }

    companion object {
        private val NOW: ZonedDateTime = ZonedDateTime.of(2026, 12, 18, 15, 0, 0, 0, ZoneId.of("Europe/Vienna"))
        private const val READ_CONTACTS = "android.permission.READ_CONTACTS"
        private val CUSTOMER = PhoneInstallation(setOf(READ_CONTACTS), emptySet(), listenerDeclared = false,
            accessOn = emptySet(), telephony = true)
        private val FULL = PhoneInstallation(PhoneAbilities.overlayPermissions + READ_CONTACTS, emptySet(),
            listenerDeclared = true, accessOn = emptySet(), telephony = true)
    }
}
