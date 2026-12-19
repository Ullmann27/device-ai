package at.heinz.deviceai.phone

import at.heinz.deviceai.briefing.ContinuumBriefingCommand
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.cognitive.OwnerComputerIntentParser
import at.heinz.deviceai.sending.OwnerSendIntentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All names and numbers here are invented. */
class PhoneWishesTest {
    private fun write(sentence: String, assistantName: String? = null): PhoneWish.SmsWrite =
        PhoneWishes.parse(sentence, assistantName) as? PhoneWish.SmsWrite ?: error("no SMS order: $sentence -> " + PhoneWishes.parse(sentence, assistantName))

    private fun assertWrite(sentence: String, name: String?, number: String?, unsplit: String?, text: String?) {
        val wish = write(sentence)
        assertEquals(sentence, name, wish.name)
        assertEquals(sentence, number, wish.number?.dial)
        assertEquals(sentence, unsplit, wish.unsplit)
        assertEquals(sentence, text, wish.text)
        assertTrue(sentence, listOfNotNull(wish.name, wish.number, wish.unsplit).size <= 1)
    }

    private val callLogSentences = mapOf(
        "Zeig mir die verpassten Anrufe" to PhoneCallFilter.MISSED,
        "Lies mir bitte die verpassten Anrufe vor." to PhoneCallFilter.MISSED,
        "Nenn mir mal meine entgangenen Anrufe" to PhoneCallFilter.MISSED,
        "Welche Anrufe habe ich verpasst?" to PhoneCallFilter.MISSED,
        "Hab ich Anrufe verpasst?" to PhoneCallFilter.MISSED,
        "Habe ich einen Anruf verpasst" to PhoneCallFilter.MISSED,
        "Verpasste Anrufe" to PhoneCallFilter.MISSED,
        "Wer hat versucht, mich anzurufen?" to PhoneCallFilter.MISSED,
        "Wer hat versucht mich zu erreichen" to PhoneCallFilter.MISSED,
        "Wer hat angerufen?" to PhoneCallFilter.INCOMING,
        "Wer hat mich zuletzt angerufen?" to PhoneCallFilter.INCOMING,
        "Wen habe ich zuletzt angerufen?" to PhoneCallFilter.OUTGOING,
        "Wen hab ich angerufen" to PhoneCallFilter.OUTGOING,
        "Zeig mir die Anrufliste" to PhoneCallFilter.ALL,
        "Anrufliste" to PhoneCallFilter.ALL,
        "Lies mir meine letzten Anrufe vor" to PhoneCallFilter.ALL,
        "Mit wem habe ich zuletzt telefoniert?" to PhoneCallFilter.ALL,
        "  ZEIG   MIR   DIE   ANRUFLISTE  !" to PhoneCallFilter.ALL)

    private val smsReadSentences = mapOf(
        "Lies mir die neuen SMS vor" to true,
        "Zeig mir meine ungelesenen SMS" to true,
        "Habe ich neue SMS?" to true,
        "Hab ich eine neue SMS bekommen?" to true,
        "Ungelesene SMS vorlesen" to true,
        "Lies mir meine SMS vor" to false,
        "Zeig mir bitte die letzten SMS" to false,
        "Welche SMS habe ich bekommen?" to false)

    private val answerSentences = listOf("Geh ran", "Geh bitte ran!", "Heb ab", "Nimm den Anruf an", "Anruf annehmen", "geh ans telefon")
    private val endSentences = listOf("Leg auf", "Leg bitte auf.", "Auflegen", "Beende den Anruf", "Anruf beenden",
        "Lehn den Anruf ab", "Anruf ablehnen")

    private val writeSentences = listOf(
        "Schreib Anna eine SMS: Komme später",
        "Schick meinem Vater bitte eine kurze SMS, dass ich später komme",
        "Sende eine SMS an +43 660 1234567: Bin gleich da",
        "Schreib eine SMS an Anna, dass ich im Stau stehe",
        "Schreib Anna eine SMS ich komme später",
        "Schreib eine SMS an Anna mit dem Text bin gleich da",
        "Schreib eine SMS an Anna",
        "Schreib eine SMS",
        "SMS an Anna: Komme später")

    @Test fun theCallLogIsAskedForInFixedForms() {
        for ((sentence, filter) in callLogSentences) assertEquals(sentence, PhoneWish.CallLog(filter), PhoneWishes.parse(sentence))
    }

    @Test fun readingSmsIsAskedForInFixedForms() {
        for ((sentence, unread) in smsReadSentences) assertEquals(sentence, PhoneWish.SmsInbox(unread), PhoneWishes.parse(sentence))
    }

    @Test fun answeringAndEndingACallIsTheWholeUtteranceOrNothing() {
        for (sentence in answerSentences) assertEquals(sentence, PhoneWish.CallControl(PhoneCallCommand.ANSWER), PhoneWishes.parse(sentence))
        for (sentence in endSentences) assertEquals(sentence, PhoneWish.CallControl(PhoneCallCommand.END), PhoneWishes.parse(sentence))
        for (sentence in listOf("Leg auf den Tisch", "Leg nicht auf", "Leg niemals auf", "Geh ran an die Arbeit", "Heb ab und sag hallo",
            "Leg auf und ruf Anna an", "Leg auf, wenn er nervt", "Soll ich auflegen?", "Er hat aufgelegt", "Geh nicht ran", "Ran",
            "Auflegen?", "Leg auf?", "Geh ran?", "Anruf annehmen ?"))
            assertNull(sentence, PhoneWishes.parse(sentence))
    }

    @Test fun theAssistantsNameInFrontChangesNothing() {
        assertEquals(PhoneWish.CallControl(PhoneCallCommand.END), PhoneWishes.parse("Jarvis, leg auf"))
        assertEquals(PhoneWish.CallLog(PhoneCallFilter.ALL), PhoneWishes.parse("Hey Continuum zeig die Anrufliste"))
        assertEquals(PhoneWish.CallControl(PhoneCallCommand.END), PhoneWishes.parse("Friday, leg auf", "Friday"))
        assertNull(PhoneWishes.parse("Friday, leg auf"))
        assertEquals("Anna", write("Jarvis, schick Anna eine SMS: Bin da").name)
        // A hostile configured name is ignored, not executed as a pattern.
        assertEquals(PhoneWish.CallControl(PhoneCallCommand.END), PhoneWishes.parse("Leg auf", "(.*)+" + "x".repeat(1_000_000)))
        assertEquals(PhoneWish.CallControl(PhoneCallCommand.END), PhoneWishes.parse("Leg auf", ".*"))
    }

    @Test fun anSmsOrderNamesItsRecipientAndCarriesTheOwnersWords() {
        assertWrite("Schreib Anna eine SMS: Komme später", "Anna", null, null, "Komme später")
        assertWrite("schreib anna eine sms: hallo", "anna", null, null, "Hallo")
        assertWrite("Schick dem Thomas eine SMS: Passt", "dem Thomas", null, null, "Passt")
        assertWrite("Bitte schreib Anna eine SMS: danke dir", "Anna", null, null, "Danke dir")
        assertWrite("Schick Anna per SMS: Komme später", "Anna", null, null, "Komme später")
        assertWrite("Schreib eine SMS an meinen Vater: Komme später", "meinen Vater", null, null, "Komme später")
        assertWrite("Sende eine SMS an +43 660 1234567: Bin gleich da", null, "+436601234567", null, "Bin gleich da")
        assertWrite("Schick 0660 1234567 eine SMS: Bin gleich da", null, "06601234567", null, "Bin gleich da")
        assertWrite("SMS an Anna: Komme später", "Anna", null, null, "Komme später")
        assertWrite("Schreib jetzt eine SMS an Anna: Hallo", "Anna", null, null, "Hallo")
        assertWrite("Schick Anna jetzt gleich eine SMS: Bin da", "Anna", null, null, "Bin da")
        assertWrite("Schreib eine SMS an Anna mit dem Text bin gleich da", "Anna", null, null, "Bin gleich da")
        assertWrite("Schreib Anna eine SMS mit dem Text: bin gleich da", "Anna", null, null, "Bin gleich da")
        // The text behind the first separator is his text, whatever stands in it.
        assertWrite("Schreib Anna eine SMS: Einkauf: Brot, Milch – nicht vergessen, dass wir Gäste haben",
            "Anna", null, null, "Einkauf: Brot, Milch – nicht vergessen, dass wir Gäste haben")
        assertWrite("Schreib Anna eine SMS: schreib mir auf WhatsApp", "Anna", null, null, "Schreib mir auf WhatsApp")
        // Directly dictated behind the word: a „nicht“ inside the text is text.
        assertWrite("Schreib Anna eine SMS ich komme später", "Anna", null, null, "Ich komme später")
        assertWrite("Schreib Anna eine SMS ich komme heute nicht", "Anna", null, null, "Ich komme heute nicht")
    }

    @Test fun aReportedClauseBecomesTheTextOnlyThroughTheExistingMinimalTransformation() {
        assertWrite("Schick meinem Vater bitte eine kurze SMS, dass ich später komme", "meinem Vater", null, null, "Ich komme später")
        assertWrite("Schreib eine SMS an Anna, dass ich im Stau stehe", "Anna", null, null, "Ich stehe im Stau")
        assertWrite("Schreib Anna eine SMS dass wir unterwegs sind", "Anna", null, null, "Wir sind unterwegs")
        // Anything that would need rephrasing leaves the text open: he is asked, nothing is invented.
        assertWrite("Schreib Anna eine SMS, dass sie mich anrufen soll", "Anna", null, null, null)
        assertWrite("Schreib eine SMS an Anna, dass ich komme, wenn ich fertig bin", "Anna", null, null, null)
        assertWrite("Schreib Anna eine SMS, dass ich sie später anrufe", "Anna", null, null, null)
    }

    @Test fun whatIsMissingStaysOpen() {
        assertWrite("Schreib eine SMS", null, null, null, null)
        assertWrite("Schick bitte eine kurze SMS.", null, null, null, null)
        assertWrite("Schreib eine SMS an Anna", "Anna", null, null, null)
        assertWrite("Schick Anna eine SMS.", "Anna", null, null, null)
        assertWrite("SMS an Anna", "Anna", null, null, null)
        assertWrite("Schick eine SMS an 0660 1234567", null, "06601234567", null, null)
        // Without anything between recipient and text only the contacts can tell where the name ends.
        assertWrite("Schreib eine SMS an Anna Beispiel", null, null, "Anna Beispiel", null)
        assertWrite("Schreib eine SMS an Anna ich komme später", null, null, "Anna ich komme später", null)
        assertWrite("Schick eine SMS an 0660 1234567 komme 5 Minuten später", null, null, "0660 1234567 komme 5 Minuten später", null)
    }

    @Test fun aNegatedOrOtherwiseUnclearOrderIsNotTaken() {
        for (sentence in listOf("Schick keine SMS an Anna", "Schreib Anna keine SMS", "Schreib Anna nicht eine SMS: hallo",
            "Schreib Anna bitte niemals eine SMS", "Schick Anna eine SMS nicht", "Schreib eine SMS an nicht Anna: hallo",
            "Schreib mir eine SMS", "Schreib ihr eine SMS: Hallo", "Schick Anna und Ben eine SMS: Hallo", "Schick allen eine SMS: Hallo",
            "Schreib eine SMS an Anna und Ben: Hallo", "Schreib eine SMS an die Gruppe Familie: Hallo", "Schick der eine SMS: Hallo",
            "Schick eine SMS an *21#: Hallo", "Schick eine SMS an +43: Hallo", "Schick eine SMS an 0660 1234567 8901 2345 6789: Hallo",
            "Schick Anna<script> eine SMS: Hallo", "Schick " + "A".repeat(61) + " eine SMS: Hallo",
            // What stands in front of the word is no person.
            "Schick die letzte SMS an Anna weiter", "Schick die SMS an Anna weiter", "Schreib später eine SMS an Anna",
            "Schreib morgen eine SMS: Hallo", "Schreib sofort eine SMS: Hallo", "Schreib Anna SMS: Hallo",
            "Schreib Anna eine SMS an Ben: Hallo",
            "Schick eins zwei drei vier fünf sechs eine SMS: Hallo"))
            assertNull(sentence, PhoneWishes.parse(sentence))
    }

    @Test fun sentencesAboutSmsAreNoOrders() {
        for (sentence in listOf("Was kostet eine SMS?", "Wie schreibe ich eine SMS?", "Ich habe eine SMS an Anna geschrieben",
            "SMS an Anna Beispiel schreiben ist mühsam", "SMS an Anna, dass ich komme", "SMS", "Eine SMS", "Die SMS war lang",
            "Kannst du SMS?", "Anna hat mir eine SMS geschrieben", "Schreibst du mir eine SMS?", "Lösch die SMS", "Lösche die Anrufliste",
            "Lies mir die SMS von Anna vor", "Lies mir die neuen SMS von heute vor", "Zeig mir die verpassten Anrufe von heute",
            "Zeig mir die verpassten Anrufe von Anna", "Zeig mir nicht die verpassten Anrufe", "Öffne die Anrufliste",
            "Schreib in der SMS-App eine Notiz", "Schreib mir ein PDF über SMS-Betrug", "Schreib auf, dass ich Anna eine SMS schicken muss",
            "Schreib Anna: schick mir eine SMS"))
            assertNull(sentence, PhoneWishes.parse(sentence))
    }

    /** Sentences other lanes and areas own (board decision: two recognizers taking the same sentence is an error). */
    @Test fun theNeighboursSentencesAreNotTaken() {
        val neighbours = listOf(
            // existing call lane (opens the dialer)
            "Ruf Anna an", "Ruf die 0660 1234567 an", "Kannst du Anna anrufen", "Anna anrufen", "Ruf den Notruf an",
            // existing sending lane (WhatsApp, mail)
            "Schreib Anna auf WhatsApp, ich komme später", "Schick Anna eine WhatsApp: bin gleich da",
            "Sag Anna auf WhatsApp, dass ich später komme", "Schreib Anna eine Mail: Hallo", "Schreib Anna auf WhatsApp eine SMS",
            "Schreib Anna auf WhatsApp: schick mir eine SMS", "Schreib Anna eine SMS ich melde mich auf WhatsApp",
            // existing app lanes
            "Öffne die SMS-App", "Öffne SMS", "Öffne WhatsApp", "Suche in WhatsApp nach Anna", "SMS öffnen",
            // existing incoming-message dialogue and briefing
            "Lies mir die Nachricht vor", "Lies mir die neuen Nachrichten vor", "Ja, lies vor", "Antworte ihr: Passt",
            "Was steht heute an?", "Wie wird das Wetter?", "Welche Termine habe ich heute?",
            // media
            "Spiel Bohemian Rhapsody auf Spotify", "Spiel Musik", "Pause", "Weiter", "Nächstes Lied", "Such auf YouTube nach Katzen",
            // home
            "Schalte den Fernseher ein", "Schalte auf 4", "Starte Netflix auf dem Fernseher", "Mach lauter", "Ton aus",
            // coding, documents, world view, navigation, car, voice
            "Programmiere mir eine App, die SMS verschickt", "Schreib mir ein PDF über meinen Tag", "Schreib einen Brief an Anna",
            "Wo ist der nächste Supermarkt?", "Navigiere nach Wien", "Wie viel Sprit habe ich noch?", "Stopp", "Sei still",
            // small talk
            "Wie spät ist es?", "Erzähl mir einen Witz", "Danke", "Ja", "Nein")
        for (sentence in neighbours) assertNull(sentence, PhoneWishes.parse(sentence))
    }

    /** The same split seen from the other side, against the recognizers that exist in this code base. */
    @Test fun theExistingLanesDoNotTakeThePhoneSentences() {
        val mine = callLogSentences.keys + smsReadSentences.keys + answerSentences + endSentences + writeSentences
        for (sentence in mine) {
            assertTrue(sentence, PhoneWishes.parse(sentence) != null)
            assertNull(sentence, OwnerSendIntentParser.parse(sentence))
            assertNull(sentence, ContinuumBriefingCommands.parse(sentence))
            assertEquals(sentence, OwnerComputerIntentParser.Result.NotComputerCommand, OwnerComputerIntentParser.parse(sentence))
        }
        // And theirs stay theirs.
        assertTrue(ContinuumBriefingCommands.parse("Ruf Anna an") is ContinuumBriefingCommand.Call)
        assertNull(PhoneWishes.parse("Ruf Anna an"))
        assertTrue(OwnerSendIntentParser.parse("Schreib Anna auf WhatsApp: ich komme später") is OwnerSendIntentParser.Result.Order)
        assertNull(PhoneWishes.parse("Schreib Anna auf WhatsApp: ich komme später"))
    }

    /**
     * The one known overlap: the existing app-operation lane reads „schreib/schreibe/sende/schicke … per SMS …“ as its
     * own message order and answers that the app is not connected – a refusal, never a plan. The switch therefore
     * has to ask this recognizer first. („Schick …“ without the final e is not one of that lane's verbs.)
     */
    @Test fun theOneKnownOverlapWithTheAppOperationLaneIsARefusalThere() {
        for (verb in listOf("Schreib", "Schreibe", "Sende", "Schicke")) {
            val sentence = "$verb Anna per SMS: Komme später"
            val wish = PhoneWishes.parse(sentence) as PhoneWish.SmsWrite
            assertEquals(sentence, "Anna", wish.name)
            assertEquals(sentence, "Komme später", wish.text)
            assertTrue(sentence, OwnerComputerIntentParser.parse(sentence) is OwnerComputerIntentParser.Result.Unsupported)
            assertNull(sentence, OwnerSendIntentParser.parse(sentence))
            assertNull(sentence, ContinuumBriefingCommands.parse(sentence))
        }
        val short = "Schick Anna per SMS: Komme später"
        assertTrue(PhoneWishes.parse(short) is PhoneWish.SmsWrite)
        assertEquals(OwnerComputerIntentParser.Result.NotComputerCommand, OwnerComputerIntentParser.parse(short))
        assertNull(OwnerSendIntentParser.parse(short))
    }

    private fun dial(sentence: String): PhoneWish.Dial =
        PhoneWishes.parse(sentence) as? PhoneWish.Dial ?: error("no dial order: $sentence -> " + PhoneWishes.parse(sentence))

    private val dialSentences = listOf("Wähl 0660 1234567", "Wähle bitte +43 660 1234567.", "Waehl mal die Nummer 0660/1234567 bitte",
        "Wähl die Nummer 112", "Wähl die Nummer von Anna", "Wähle bitte die Nummer von meinem Vater")

    @Test fun dialingANumberIsTheWholeUtteranceOrNothing() {
        assertEquals("06601234567", dial("Wähl 0660 1234567").number?.dial)
        assertEquals("+436601234567", dial("Wähle bitte +43 660 1234567.").number?.dial)
        assertEquals("06601234567", dial("Waehl mal die Nummer 0660/1234567 bitte").number?.dial)
        // A short number only with the word „Nummer“: „Wähl die 101“ may mean a TV channel.
        assertEquals("112", dial("Wähl die Nummer 112").number?.dial)
        assertEquals("Anna", dial("Wähl die Nummer von Anna").name)
        assertEquals("meinem Vater", dial("Wähle bitte die Nummer von meinem Vater").name)
        assertEquals("06601234567", dial("Wähl die Nummer von 0660 1234567").number?.dial)
        assertEquals("Anna", dial("Jarvis, wähl die Nummer von Anna").name)
        for (sentence in dialSentences) {
            val wish = dial(sentence)
            assertTrue(sentence, (wish.name == null) != (wish.number == null))
        }
        for (sentence in listOf("Wähl 112", "Wähl die 101", "Wähl Anna", "Wähl den zweiten", "Wähl 0660 1234567?",
            "Wählst du 0660 1234567", "Wähl die Nummer von Anna nicht", "Wähl nicht 0660 1234567", "Wähl die Nummer *21#",
            "Wähl 0660 1234567 und sag hallo", "Wähl die Nummer von mir", "Wähl die Nummer von Anna und Ben",
            "Wähl eine Farbe", "Wähl das zweite Lied", "Wähl die Nummer", "Wähl die Nummer von", "Wähl die Nummer 0660 12*34",
            "Wähl die Nummer von Anna, wenn sie Zeit hat", "Wähl " + "1".repeat(16), "Wähle Option 2", "Wähl Kanal 4"))
            assertNull(sentence, PhoneWishes.parse(sentence))
        assertEquals("Dial(recipient=name)", dial("Wähl die Nummer von Anna").toString())
        assertEquals("Dial(recipient=number)", dial("Wähl 0660 1234567").toString())
    }

    @Test fun theDialSentencesBelongToNoOtherLane() {
        for (sentence in dialSentences) {
            assertNull(sentence, OwnerSendIntentParser.parse(sentence))
            assertNull(sentence, ContinuumBriefingCommands.parse(sentence))
            assertEquals(sentence, OwnerComputerIntentParser.Result.NotComputerCommand, OwnerComputerIntentParser.parse(sentence))
        }
    }

    /**
     * The neighbour areas' own recognizers, seen from the phone's side: none of them takes a phone order. The mission
     * planner runs before the area switch, so a sentence it took would never reach the phone lane.
     */
    @Test fun theNeighbourAreasRecognizersDoNotTakeThePhoneSentences() {
        val mine = callLogSentences.keys + smsReadSentences.keys + answerSentences + endSentences + writeSentences + dialSentences
        for (sentence in mine) {
            assertNull(sentence, at.heinz.deviceai.smarthome.HomeCommandParser.parse(sentence))
            assertNull(sentence, at.heinz.deviceai.media.hub.MediaWishes.parse(sentence))
            assertNull(sentence, at.heinz.deviceai.avatar.stagecraft.FigureWishes.parse(sentence))
            assertNull(sentence, at.heinz.deviceai.worldview.WorldQuestions.parse(sentence))
            assertNull(sentence, at.heinz.deviceai.cognitive.OwnerMissionPlanner.plan(sentence))
        }
    }

    @Test fun theAnswerToWhoGetsTheSmsIsANameOrANumberAndNothingElse() {
        assertEquals("Anna" to null, PhoneWishes.recipientAnswer("Anna"))
        assertEquals("Anna Beispiel" to null, PhoneWishes.recipientAnswer("An Anna Beispiel."))
        assertEquals("meinem Vater" to null, PhoneWishes.recipientAnswer("meinem Vater"))
        assertEquals("Anna" to null, PhoneWishes.recipientAnswer("Jarvis, Anna"))
        assertEquals("06601234567", PhoneWishes.recipientAnswer("0660 1234567")?.second?.dial)
        for (answer in listOf(null, "", "Ja", "Nein", "Ok", "Niemandem", "Egal", "Abbrechen", "Wie wird das Wetter?", "Anna?",
            "Schreib Anna", "Nicht Anna", "Keinem", "Anna und Ben", "mir", "*21#", "Anna\u202e", "A".repeat(81),
            "Ruf Anna an", "Zeig mir die Anrufliste"))
            assertNull(answer, PhoneWishes.recipientAnswer(answer))
    }

    @Test fun hostileAndOversizedInputIsNoOrder() {
        assertNull(PhoneWishes.parse(null))
        for (input in listOf("", " ", "a", "ab", "\n\n\n", "Leg\nauf", "Leg\tauf", "Leg auf\u0000", "Leg auf\u202e", "\u202eLeg auf",
            "Leg\u200b auf", "Schreib Anna\u202e eine SMS: Hallo", "Schreib Anna eine SMS: Hallo\u0000", "Schreib Anna eine SMS: Hallo\nWelt",
            "Schreib Anna eine SMS: \ud83d", "x".repeat(1_000_000), "Leg auf" + " ".repeat(1_000_000),
            "Schreib Anna eine SMS: " + "x".repeat(PhoneWishes.MAX_TEXT)))
            assertNull(input.take(30), PhoneWishes.parse(input))
        // Outer whitespace within the bound is not part of the order.
        assertEquals(PhoneWish.CallControl(PhoneCallCommand.END), PhoneWishes.parse("  Leg auf \n"))
        // Exactly at the bound the order is read; whether the text fits an SMS is decided where the action is built.
        val head = "Schreib Anna eine SMS: "
        val longest = write(head + "x".repeat(PhoneWishes.MAX_TEXT - head.length))
        assertEquals(PhoneWishes.MAX_TEXT - head.length, longest.text!!.length)
        assertTrue(PhoneActions.smsDraft("0660 1234567", longest.text!!) is PhoneActionResult.Refused)
    }

    @Test fun inputBuiltToMakeThePatternsWorkHardStillEndsQuickly() {
        val started = System.nanoTime()
        for (input in listOf("Schreib " + "bitte ".repeat(190) + "x", "Schreib " + "a ".repeat(590) + "sms",
            "Schreib " + "sms ".repeat(290), "Schick " + "eine kurze ".repeat(100) + "sms an", "SMS an " + ": ".repeat(590),
            "Schreib eine SMS an " + "dass ".repeat(230), "Zeig " + "mir ".repeat(18), "Schreib eine SMS an " + "0".repeat(1_100)))
            PhoneWishes.parse(input)
        assertTrue(System.nanoTime() - started < 5_000_000_000L)
    }

    @Test fun nothingPrivateShowsInDebugText() {
        val text = write("Schreib Anna eine SMS: Geheimer Inhalt").toString() + write("Schick eine SMS an 0660 1234567").toString() +
            write("Schreib eine SMS an Anna Beispiel").toString()
        for (secret in listOf("Anna", "Geheimer", "0660")) assertTrue(text, !text.contains(secret))
    }

    @Test fun aWishBecomesACheckedActionOnlyThroughTheFactory() {
        val wish = write("Sende eine SMS an +43 660 1234567: Bin gleich da")
        val action = (PhoneActions.smsDraft(wish.number!!.dial, wish.text!!) as PhoneActionResult.Ready).action as PhoneAction.SmsDraft
        assertEquals("smsto:+436601234567", action.launch.uri)
        assertEquals("Bin gleich da", action.text)
    }
}
