package at.heinz.deviceai.duewatch

import at.heinz.deviceai.avatar.stagecraft.FigureWishes
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.codingagents.CodingAgentOrderParser
import at.heinz.deviceai.cognitive.OwnerComputerIntentParser
import at.heinz.deviceai.cognitive.OwnerCorrectionIntent
import at.heinz.deviceai.cognitive.OwnerDocumentIntent
import at.heinz.deviceai.deepclean.DeepCleanCommands
import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueRemedy
import at.heinz.deviceai.duewatch.law.DueUnit
import at.heinz.deviceai.gmail.OwnerMailCommands
import at.heinz.deviceai.media.hub.MediaWishes
import at.heinz.deviceai.phone.PhoneWishes
import at.heinz.deviceai.routines.OwnerRoutineCommands
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.smarthome.HomeCommandParser
import at.heinz.deviceai.understanding.OwnerQuestionClarity
import at.heinz.deviceai.voice.dialog.SpokenControl
import at.heinz.deviceai.worldview.WorldQuestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import kotlin.reflect.KClass

/** The sentences of § 3 of the specification. Names and cases are made up. */
class DueWishesTest {

    private fun parse(text: String) = DueWishes.parse(text)

    private val examples: List<Pair<String, KClass<out DueWish>>> = listOf(
        // F1 – paper and event.
        "Ich habe heute einen Beschluss vom Bezirksgericht bekommen." to DueWish.NewDeadline::class,
        "Mir wurde am Montag ein Urteil zugestellt." to DueWish.NewDeadline::class,
        "Ich hab einen gelben Zettel vom Gericht im Postkasten gehabt, abholbereit ab Montag." to DueWish.NewDeadline::class,
        "Ich hab einen gelben Zettel vom Gericht, abholbereit ab Montag" to DueWish.NewDeadline::class,
        "Ich habe gestern einen RSa-Brief abgeholt." to DueWish.NewDeadline::class,
        "Heute ist ein Bescheid von der Bezirkshauptmannschaft gekommen, Beschwerde vier Wochen." to DueWish.NewDeadline::class,
        "Ich habe über JustizOnline einen Beschluss bekommen." to DueWish.NewDeadline::class,
        "Ich habe einen Zahlungsbefehl bekommen, Einspruch vier Wochen." to DueWish.NewDeadline::class,
        "Mir wurde ein Urteil zugestellt, bis wann muss ich Berufung erheben?" to DueWish.NewDeadline::class,
        // F2 – an order to compute.
        "Berechne meine Frist." to DueWish.NewDeadline::class,
        "Kannst du mir die Frist ausrechnen?" to DueWish.NewDeadline::class,
        "Bis wann muss ich den Rekurs einbringen?" to DueWish.NewDeadline::class,
        "Rekurs vierzehn Tage, zugestellt am 18. Dezember – wann ist der letzte Tag?" to DueWish.NewDeadline::class,
        "Rekurs, vierzehn Tage" to DueWish.NewDeadline::class,
        "Wann endet meine Frist?" to DueWish.NewDeadline::class,
        // F3 – a fixed day.
        "Ich habe eine Frist bis 15. Jänner." to DueWish.FixedDeadline::class,
        "Die Frist für die Stellungnahme endet am 8. Jänner." to DueWish.FixedDeadline::class,
        // V1 – remind me.
        "Erinnere mich morgen um neun an den Anruf beim Installateur." to DueWish.Remind::class,
        "Erinner mich am Freitag an die Vignette." to DueWish.Remind::class,
        "Erinnere mich in zwei Wochen daran, die Winterreifen zu wechseln." to DueWish.Remind::class,
        "Kannst du mich übermorgen an das Paket erinnern?" to DueWish.Remind::class,
        "Continuum, erinnere mich Ende Jänner an die Steuererklärung." to DueWish.Remind::class,
        "Erinnere mich an die Vignette." to DueWish.Remind::class,
        "Erinnere mich morgen, Anna anzurufen." to DueWish.Remind::class,
        // Recurring (coordinator decision: taken, answered honestly).
        "Erinnere mich jeden Morgen um 7 Uhr ans Wassertrinken" to DueWish.Recurring::class,
        "Erinnere mich jeden Montag an den Müll" to DueWish.Recurring::class,
        // V2 – a sentence of the owner, asked back.
        "Ich muss bis Freitag noch die Unterlagen abgeben." to DueWish.NoteDue::class,
        "Bis Montag muss ich die Rechnung zahlen." to DueWish.NoteDue::class,
        // § 3.4 lists, the calculation, the calendar.
        "Welche Fristen laufen?" to DueWish.ListAll::class,
        "Zeig mir meine Fristen" to DueWish.ListAll::class,
        "Zeig mir alle Fristen und Vorhaben" to DueWish.ListAll::class,
        "Was habe ich mir vorgenommen?" to DueWish.ListAll::class,
        "Welche Vorhaben habe ich?" to DueWish.ListAll::class,
        "Was ist fällig?" to DueWish.ListAll::class,
        "Was läuft bei mir ab?" to DueWish.ListAll::class,
        "Wie lange habe ich noch für den Rekurs?" to DueWish.ListAll::class,
        "Wie hast du das gerechnet?" to DueWish.Explain::class,
        "Zeig mir den Rechenweg" to DueWish.Explain::class,
        "Zeig mir den Rechenweg für den Rekurs" to DueWish.Explain::class,
        "Rechne mir das nochmal vor" to DueWish.Explain::class,
        "Steht der Rekurs im Kalender?" to DueWish.CalendarCheck::class,
        "Prüf, ob die Vignette im Kalender steht" to DueWish.CalendarCheck::class,
        // § 3.5 keeping the list.
        "Die Frist für den Rekurs ist erledigt" to DueWish.Done::class,
        "Das Vorhaben Vignette ist erledigt" to DueWish.Done::class,
        "Erledigt: Vignette" to DueWish.Done::class,
        "Hak die Vignette ab" to DueWish.Done::class,
        "Verschieb das Vorhaben Vignette auf Montag" to DueWish.Move::class,
        "Verschieb die Frist Rekurs auf Montag" to DueWish.Move::class,
        "Lösch die Frist Rekurs" to DueWish.Delete::class,
        "Lösch das Vorhaben Vignette" to DueWish.Delete::class,
        "Lösch alle Fristen und Vorhaben" to DueWish.DeleteAll::class,
        "Rechne die Frist neu" to DueWish.Recalc::class,
        "Rechne die Frist Rekurs neu" to DueWish.Recalc::class,
    )

    /** § 3.7 and § 3.1: refused, each belongs to another area or to the model. */
    private val counterExamples = listOf(
        "Merk dir, dass ich am 3. Mai Geburtstag habe", "Merk dir, dass Anna Tee mag", "Was steht heute an?",
        "Welche Termine habe ich diese Woche?", "Habe ich diese Woche etwas vergessen?", "Was steht heute in meinem Kalender?",
        "Was ist noch offen?", "Routine alle 30 Minuten: prüfe den Akku", "In vierzehn Tagen fahr ich nach Graz",
        "Navigiere nach Graz", "Wie spät ist es?", "Lies den Fehlerspeicher vom Auto aus", "Ruf Anna an",
        "Schick Max eine Mail: Der Termin passt", "Was steht in § 222 ZPO?", "Was ist ein Rekurs?", "Öffne die Akte Beispiel",
        "Such in der Akte nach Widersprüchen", "Was steht da wegen Fristen?", "Fass meine wichtigsten Mails zusammen",
        "Zeig mir meine Erinnerungen", "Ich habe einen Brief bekommen", "Ich habe die Mail abgeschickt",
        "Erinnerst du dich an gestern?", "Ich muss morgen früh raus, hast du Tipps zum Einschlafen?",
        "Spiel das neueste Video von Kurzgesagt auf YouTube", "Wie wird das Wetter morgen?", "Schalte den Fernseher ein",
        "Systemcheck", "Wo ist Anna?", "Erinnere mich nicht mehr daran", "Erinnere mich immer wenn ich heimkomme ans Licht",
        "Verschieb die Vignette auf Montag", "Ich habe das Paket abgeholt", "Wie lange brauche ich noch?",
        "Lösch die Vignette", "Erledigt", "Was bedeutet Rekurs?", "Hast du meine Frist?",
    )

    @Test fun everyExampleGivesItsWish() {
        assertTrue(examples.size >= 30)
        for ((sentence, type) in examples) {
            val wish = parse(sentence)
            assertTrue("„$sentence“ → $wish, erwartet ${type.simpleName}", wish != null && type.isInstance(wish))
        }
    }

    @Test fun everyCounterExampleIsRefused() {
        assertTrue(counterExamples.size >= 30)
        for (sentence in counterExamples) assertNull("„$sentence“ gehört nicht dem Wächter", parse(sentence))
    }

    @Test fun theFactsOfTheSentences() {
        val slip = (parse("Ich hab einen gelben Zettel vom Gericht, abholbereit ab Montag") as DueWish.NewDeadline).facts
        assertEquals(DueDelivery.DEPOSITED, slip.delivery)
        assertEquals(DueAuthority.COURT_UNSURE, slip.authority)
        assertTrue(slip.dayText!!.contains("ab Montag"))
        assertNull(slip.length)

        val fetched = (parse("Ich habe gestern einen RSa-Brief abgeholt.") as DueWish.NewDeadline).facts
        assertEquals(DueDelivery.DEPOSITED, fetched.delivery)
        assertTrue(fetched.pickedUp)
        assertNull("der Abholtag ist nicht der Zustelltag", fetched.dayText)

        val notice = (parse("Heute ist ein Bescheid von der Bezirkshauptmannschaft gekommen, Beschwerde vier Wochen.") as DueWish.NewDeadline).facts
        assertEquals(DueAuthority.AUTHORITY, notice.authority)
        assertEquals(4 to DueUnit.WEEKS, notice.length)
        assertEquals(DueRemedy.OTHER, notice.remedy)
        assertEquals("Beschwerde", notice.remedyName)
        assertNull(notice.delivery)

        val online = (parse("Ich habe über JustizOnline einen Beschluss bekommen.") as DueWish.NewDeadline).facts
        assertEquals(DueDelivery.ELECTRONIC, online.delivery)

        val order = (parse("Ich habe einen Zahlungsbefehl bekommen, Einspruch vier Wochen.") as DueWish.NewDeadline).facts
        assertEquals(DueAuthority.COURT_CIVIL, order.authority)
        assertEquals(DueRemedy.OTHER, order.remedy)

        val rekurs = (parse("Rekurs, vierzehn Tage") as DueWish.NewDeadline).facts
        assertEquals(14 to DueUnit.DAYS, rekurs.length)
        assertEquals(DueRemedy.APPEAL_LIKE, rekurs.remedy)
        assertEquals("Rekurs", rekurs.remedyName)

        val tax = (parse("Ich habe einen Bescheid vom Finanzamt bekommen") as DueWish.NewDeadline).facts
        assertTrue(tax.outOfScope)
        val support = (parse("Ich habe ein Urteil wegen Unterhalt bekommen, Berufung vier Wochen") as DueWish.NewDeadline).facts
        assertEquals(true, support.exception)
        assertEquals(DueRemedy.APPEAL_LIKE, support.remedy)
    }

    @Test fun theAnswersToTheQuestions() {
        assertEquals(DueDelivery.PERSONAL, DueWishes.facts("persönlich übernommen").delivery)
        assertEquals(DueDelivery.DEPOSITED, DueWishes.facts("hinterlegt mit gelbem Zettel").delivery)
        assertEquals(DueDelivery.PLAIN_MAIL, DueWishes.facts("einfach im Postkasten").delivery)
        assertEquals(DueDelivery.ELECTRONIC, DueWishes.facts("elektronisch").delivery)
        assertEquals(DueDelivery.ELECTRONIC, DueWishes.facts("über JustizOnline").delivery)
        assertTrue(DueWishes.facts("weiß ich nicht").deliveryUnknown)
        assertEquals(14 to DueUnit.DAYS, DueWishes.facts("Rekurs, vierzehn Tage").length)
        assertEquals(DueRemedy.UNSURE, DueWishes.facts("Rechtsmittel binnen vier Wochen").remedy)
        assertEquals(DueRemedy.APPEAL_LIKE, DueWishes.facts("Berufungsbeantwortung, vier Wochen").remedy)
        assertEquals(DueRemedy.OTHER, DueWishes.facts("Klagebeantwortung, vier Wochen").remedy)
    }

    @Test fun theWordsOfAReminderStayTheOwners() {
        fun remind(text: String) = parse(text) as DueWish.Remind
        assertEquals("den Anruf beim Installateur", remind("Erinnere mich morgen um neun an den Anruf beim Installateur.").what)
        assertEquals("die Vignette", remind("Erinner mich am Freitag an die Vignette.").what)
        assertEquals("die Winterreifen zu wechseln", remind("Erinnere mich in zwei Wochen daran, die Winterreifen zu wechseln.").what)
        assertEquals("das Paket", remind("Kannst du mich übermorgen an das Paket erinnern?").what)
        assertEquals("die Steuererklärung", remind("Continuum, erinnere mich Ende Jänner an die Steuererklärung.").what)
        assertEquals("Anna anzurufen", remind("Erinnere mich morgen, Anna anzurufen.").what)
        assertEquals("die Vignette", remind("Jarvis, erinnere mich morgen an die Vignette").what)
        assertEquals("den Anruf beim Installateur", remind("Erinnere mich morgen um 9 an den Anruf beim Installateur").what)
        assertEquals("die Vignette", remind("Erinnere mich am 4. Jänner an die Vignette").what)
        val untimed = remind("Erinnere mich an die Vignette.")
        assertNull(untimed.whenText)
        assertTrue(remind("Erinnere mich morgen an die Vignette").whenText != null)
        // The stage's separators never reach the list.
        assertEquals("die Vignette und Pickerl", remind("Erinnere mich morgen an die Vignette | und [Pickerl]").what)
        val recurring = parse("Erinnere mich jeden Morgen um 7 Uhr ans Wassertrinken") as DueWish.Recurring
        assertEquals("Wassertrinken", recurring.what)
        assertEquals(DueCadence.DAILY, recurring.cadence)
        val monday = parse("Erinnere mich jeden Montag an den Müll") as DueWish.Recurring
        assertEquals(DayOfWeek.MONDAY, monday.weekday)
        assertEquals(DueCadence.WEEKLY, monday.cadence)
        assertEquals(DueCadence.SHORT, (parse("Erinnere mich alle 30 Minuten ans Trinken") as DueWish.Recurring).cadence)
        val note = parse("Ich muss bis Freitag noch die Unterlagen abgeben.") as DueWish.NoteDue
        assertEquals("die Unterlagen abgeben", note.what)
        assertEquals("Freitag", note.dayText)
    }

    @Test fun referencesAndFilters() {
        assertEquals(DueWish.ListAll(DueFilter.DEADLINES), parse("Welche Fristen laufen?"))
        assertEquals(DueWish.ListAll(DueFilter.PLANS), parse("Was habe ich mir vorgenommen?"))
        assertEquals(DueWish.ListAll(DueFilter.ALL), parse("Was ist fällig?"))
        assertEquals(DueWish.ListAll(DueFilter.ALL, "Rekurs"), parse("Wie lange habe ich noch für den Rekurs?"))
        assertEquals(DueWish.Explain("Rekurs"), parse("Zeig mir den Rechenweg für den Rekurs"))
        assertEquals(DueWish.Explain(null), parse("Wie hast du das gerechnet?"))
        assertEquals(DueWish.CalendarCheck("Rekurs"), parse("Steht der Rekurs im Kalender?"))
        assertEquals(DueWish.Done("Rekurs", DueKind.DEADLINE), parse("Die Frist für den Rekurs ist erledigt"))
        assertEquals(DueWish.Done("Vignette"), parse("Hak die Vignette ab"))
        assertEquals(DueWish.Move("Vignette", "Montag", DueKind.PLAN), parse("Verschieb das Vorhaben Vignette auf Montag"))
        assertEquals(DueWish.Move("Rekurs", "Montag", DueKind.DEADLINE), parse("Verschieb die Frist Rekurs auf Montag"))
        assertEquals(DueWish.Delete("Rekurs", DueKind.DEADLINE), parse("Lösch die Frist Rekurs"))
        assertEquals(DueWish.DeleteAll(DueFilter.ALL), parse("Lösch alle Fristen und Vorhaben"))
        assertEquals(DueWish.DeleteAll(DueFilter.PLANS), parse("Lösch alle Vorhaben"))
        assertEquals(DueWish.Recalc(null), parse("Rechne die Frist neu"))
        assertEquals(DueWish.Recalc("Rekurs"), parse("Rechne die Frist Rekurs neu"))
        val fixed = parse("Die Frist für die Stellungnahme endet am 8. Jänner.") as DueWish.FixedDeadline
        assertEquals("Stellungnahme", fixed.title)
    }

    @Test fun anAssistantNameTooLongTextAndPurity() {
        assertTrue(parse("Jarvis, erinnere mich morgen an die Vignette") is DueWish.Remind)
        assertTrue(DueWishes.parse("Max, erinnere mich morgen an die Vignette", "Max") is DueWish.Remind)
        assertNull(parse("Erinnere mich morgen an " + "die Vignette und ".repeat(20)))
        val sentence = "Erinnere mich morgen um neun an den Anruf beim Installateur."
        assertEquals(parse(sentence), parse(sentence))
    }

    @Test fun noOtherAreaTakesTheSentencesOfTheWatch() {
        val others: List<Pair<String, (String) -> Boolean>> = listOf(
            "handy" to { s -> PhoneWishes.parse(s) != null },
            "zuhause" to { s -> HomeCommandParser.parse(s) != null },
            "medien" to { s -> MediaWishes.parse(s) != null },
            "weltblick" to { s -> WorldQuestions.parse(s) != null },
            "avatar" to { s -> FigureWishes.parse(s) != null },
            "computer" to { s -> OwnerComputerIntentParser.parse(s) !is OwnerComputerIntentParser.Result.NotComputerCommand },
            "briefing" to { s -> ContinuumBriefingCommands.parse(s) != null },
            "senden" to { s -> OwnerSendIntentParser.parse(s) != null },
            "mail" to { s -> OwnerMailCommands.standalone(s, null) != null },
            "dokumente" to { s -> OwnerDocumentIntent.parse(s) != null },
            "coding" to { s -> CodingAgentOrderParser.parse(s, null, emptyList()) != null },
            "speicher" to { s -> DeepCleanCommands.parse(s) != null },
            "korrektur" to { s -> OwnerCorrectionIntent.parse(s) != null },
            "routinen" to { s -> OwnerRoutineCommands.parse(s) != null },
            "stimme" to { s -> SpokenControl.parse(s) != null },
            "verstehen" to { s -> OwnerQuestionClarity.wideQuestion(s) != null },
        )
        val taken = examples.map { it.first }.flatMap { sentence ->
            others.filter { (_, takes) -> takes(sentence) }.map { "„$sentence“ → ${it.first}" }
        }
        assertTrue("Andere Gebiete nehmen Sätze des Wächters:\n" + taken.joinToString("\n"), taken.isEmpty())
    }
}
