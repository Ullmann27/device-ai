package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.ContinuumWorkerChatCommand
import at.heinz.deviceai.ContinuumWorkerChatRouter
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.codingagents.CodingAgentOrderParser
import at.heinz.deviceai.cognitive.OwnerChatIntentRouter
import at.heinz.deviceai.cognitive.OwnerChatLocalIntent
import at.heinz.deviceai.cognitive.OwnerCorrectionIntent
import at.heinz.deviceai.cognitive.OwnerDeskCorrection
import at.heinz.deviceai.cognitive.OwnerGreetingSwitchCommand
import at.heinz.deviceai.cognitive.OwnerLibraryCommand
import at.heinz.deviceai.cognitive.OwnerMissionPlanner
import at.heinz.deviceai.cognitive.OwnerNameCommand
import at.heinz.deviceai.cognitive.OwnerPageJobCommand
import at.heinz.deviceai.cognitive.OwnerPageSummaryCommand
import at.heinz.deviceai.cognitive.OwnerSharedWorkCommand
import at.heinz.deviceai.cognitive.OwnerToneCommand
import at.heinz.deviceai.routines.OwnerRoutineCommands
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.systemintelligence.SystemIntelligenceCommands
import at.heinz.deviceai.voice.VoiceCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The sentences of the area „Akte“ – and the sentences of every neighbour that must never be taken for them. */
class CaseFileWishesTest {
    private fun parse(text: String, name: String? = null) = CaseFileWishes.parse(text, name)

    private val quote = "Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt."

    /** The owner's sentences of this area, as the task names them and as they are said. */
    private val mine = listOf(
        "Leg eine Akte aus den Dokumenten an",
        "Lege bitte eine Akte aus den gelesenen Dokumenten an",
        "Erstelle eine Akte aus den PDFs",
        "Kannst du mir eine Akte aus den Schriftsätzen anlegen?",
        "Werte die Akte aus",
        "Leg die Akte neu an",
        "Zeig mir die Akte",
        "Was steht in der Akte?",
        // Counter-check: the other overview, contradiction, time line and quote sentences of this area as well.
        "Fass die Akte zusammen",
        "Wie sieht die Akte aus?",
        "Gibt es Widersprüche?",
        "Wo widersprechen sich die Parteien?",
        "Zeig mir die Chronologie der Ereignisse",
        "Kannst du mir bitte dieses Zitat prüfen?",
        "Zeig mir die Widersprüche",
        "Gibt es Widersprüche in der Akte?",
        "Such in der Akte nach Widersprüchen",
        "Welche Aussagen widersprechen sich?",
        "Stell die Aussagen der Parteien gegenüber",
        "Mach eine Zeitleiste",
        "Mach eine Zeitleiste der Akte",
        "Erstelle eine Zeitleiste aus den Dokumenten",
        "Prüf dieses Zitat",
        "Prüf dieses Zitat: „$quote“",
        "Steht „mangelfrei übergeben wurde“ wörtlich in der Klagebeantwortung?",
        "Wo steht „Die Übergabe fand erst am 24.02.2031 statt“?",
        "Such die Fundstelle für „mit gebrochener Vordergabel übernommen“")

    @Test
    fun buildsTheFileOnlyWhenAFileIsNamed() {
        listOf("Leg eine Akte aus den Dokumenten an", "Lege bitte eine Akte aus den gelesenen Dokumenten an",
            "Erstelle eine Akte aus den PDFs", "Kannst du mir eine Akte aus den Schriftsätzen anlegen?", "Werte die Akte aus",
            "Leg die Akte neu an").forEach { assertEquals(it, CaseFileWish.Build(), parse(it)) }
    }

    @Test
    fun overviewContradictionsAndTimeline() {
        listOf("Zeig mir die Akte", "Was steht in der Akte?", "Fass die Akte zusammen", "Wie sieht die Akte aus?")
            .forEach { assertEquals(it, CaseFileWish.Overview(), parse(it)) }
        assertEquals(CaseFileWish.Contradictions(explicit = false), parse("Zeig mir die Widersprüche"))
        assertEquals(CaseFileWish.Contradictions(explicit = false), parse("Gibt es Widersprüche?"))
        assertEquals(CaseFileWish.Contradictions(explicit = true), parse("Gibt es Widersprüche in der Akte?"))
        // The sentence of the shared list of board 029 (AreaRecognizerOverlapTest): taken by no other area.
        assertEquals(CaseFileWish.Contradictions(explicit = true), parse("Such in der Akte nach Widersprüchen"))
        assertEquals(CaseFileWish.Contradictions(explicit = false), parse("Such nach Widersprüchen"))
        assertEquals(CaseFileWish.Contradictions(explicit = true), parse("Welche Aussagen widersprechen sich?"))
        assertEquals(CaseFileWish.Contradictions(explicit = true), parse("Wo widersprechen sich die Parteien?"))
        assertEquals(CaseFileWish.Contradictions(explicit = true), parse("Stell die Aussagen der Parteien gegenüber"))
        assertEquals(CaseFileWish.Timeline(explicit = false), parse("Mach eine Zeitleiste"))
        assertEquals(CaseFileWish.Timeline(explicit = false), parse("Zeig mir die Chronologie der Ereignisse"))
        assertEquals(CaseFileWish.Timeline(explicit = true), parse("Mach eine Zeitleiste der Akte"))
        assertEquals(CaseFileWish.Timeline(explicit = true), parse("Erstelle eine Zeitleiste aus den Dokumenten"))
    }

    @Test
    fun theAssistantsNameAndGreetingsAreNoPartOfTheWish() {
        assertEquals(CaseFileWish.Contradictions(explicit = false), parse("Continuum, zeig mir die Widersprüche", "Continuum"))
        assertEquals(CaseFileWish.Timeline(explicit = false), parse("Hey Continuum, mach eine Zeitleiste", "Continuum"))
        assertEquals(CaseFileWish.Build(), parse("Bitte leg eine Akte aus den Dokumenten an"))
    }

    @Test
    fun theQuoteIsTakenAsSaid() {
        assertEquals(CaseFileWish.Quote(null, explicit = false), parse("Prüf dieses Zitat"))
        assertEquals(CaseFileWish.Quote(null, explicit = false), parse("Kannst du mir bitte dieses Zitat prüfen?"))
        assertEquals(CaseFileWish.Quote(quote, explicit = false), parse("Prüf dieses Zitat: „$quote“"))
        assertEquals(CaseFileWish.Quote(quote, explicit = false), parse("Prüfe mal das Zitat \"$quote\""))
        assertEquals(CaseFileWish.Quote("Die Übergabe fand erst am 24.02.2031 statt", explicit = true),
            parse("Prüf mal das Zitat in der Klage: „Die Übergabe fand erst am 24.02.2031 statt“"))
        assertEquals(CaseFileWish.Quote("mangelfrei übergeben wurde", explicit = true),
            parse("Steht „mangelfrei übergeben wurde“ wörtlich in der Klagebeantwortung?"))
        assertEquals(CaseFileWish.Quote("Die Übergabe fand erst am 24.02.2031 statt", explicit = false),
            parse("Wo steht „Die Übergabe fand erst am 24.02.2031 statt“?"))
        assertEquals(CaseFileWish.Quote("der Kaufpreis wurde nicht bezahlt", explicit = true),
            parse("Prüf, ob „der Kaufpreis wurde nicht bezahlt“ in der Klage steht"))
        assertEquals(CaseFileWish.Quote("mit gebrochener Vordergabel übernommen", explicit = true),
            parse("Such die Fundstelle für „mit gebrochener Vordergabel übernommen“"))
        // Unquoted and spoken: the words without „in der Klage“ at the end.
        assertEquals(CaseFileWish.Quote("der Kaufpreis wurde bis heute nicht bezahlt", explicit = true),
            parse("Wo steht der Kaufpreis wurde bis heute nicht bezahlt in der Klage?"))
    }

    @Test
    fun theAnswerToWhichQuoteIsThePassage() {
        assertEquals("Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00.",
            CaseFileWishes.passage("„Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00.“"))
        assertEquals("Die Übergabe fand erst am 24.02.2031 statt",
            CaseFileWishes.passage("Das Zitat lautet: Die Übergabe fand erst am 24.02.2031 statt"))
        assertNull(CaseFileWishes.passage("Wie spät ist es jetzt eigentlich?"))
        assertNull(CaseFileWishes.passage("ja"))
        assertNull(CaseFileWishes.passage("Der Satz"))
        assertNull(CaseFileWishes.passage(""))
    }

    /** The counter-examples of the neighbour areas and of everyday speech: none of them is a wish of this area. */
    @Test
    fun neighboursAndEverydaySentencesAreNotTaken() {
        listOf(
            // handy
            "Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Lies mir die letzte SMS vor",
            "Wer hat mich heute angerufen?",
            // zuhause, fernseher
            "Schalte den Fernseher ein", "Mach das Licht im Wohnzimmer an", "Öffne YouTube am Fernseher",
            // auto, navigation
            "Wie ist der Reifendruck?", "Navigiere nach Graz", "Wo steht mein Auto?", "Bring mich nach Hause",
            // mail, computer, suche im netz – „nach“ alone makes no sentence of this area
            "Such in Gmail nach Rechnung", "Such im Internet nach Widersprüchen", "Such nach Widersprüchen im Netz",
            "Such in der Akte bei JustizOnline nach Widersprüchen", "Such nach der Akte X",
            // medien
            "Spiel Akte X auf YouTube", "Zeig mir Akte X auf Netflix", "Spiel das Lied Widerspruch",
            // dokumente
            "Öffne das PDF Klage", "Fass Seite 2 zusammen", "Schreib einen Schriftsatz an das Gericht",
            "Erstelle eine PDF über den Kaufvertrag",
            // recht im netz (JustizOnline gehört nicht zu dieser Spur)
            "Öffne JustizOnline", "Hol den Akt aus JustizOnline und werte ihn aus", "Lade den Akt aus JustizOnline herunter",
            "Fass mir die Akte von JustizOnline zusammen", "Was steht in der Akte bei JustizOnline?", "Was steht in § 266 ZPO?",
            // coding, avatar, welt-blick, wetter, kalender, nachrichten
            "Schreib mir eine Kotlin-Funktion", "Dreh die Figur nach links", "Wo ist der Eiffelturm?",
            "Wie wird das Wetter morgen?", "Was steht morgen im Kalender?", "Fass mir die Nachrichten zusammen",
            // everyday sentences with the area's words
            "Der zweite Akt des Stücks war langweilig", "Was ist ein Akt im Theater?", "Mach eine Zeitleiste vom Zweiten Weltkrieg",
            "Erstelle eine Zeitleiste meines Lebens", "Zeig mir die Zeitleiste der Weltgeschichte", "Gib mir ein Zitat von Goethe",
            "Prüf das Zitat von Einstein", "Prüf dieses Zitat von Einstein: „Phantasie ist wichtiger als Wissen“",
            "Prüf, ob das Zitat „Phantasie ist wichtiger als Wissen“ wirklich von Einstein stammt",
            "Ich widerspreche dir", "Leg einen Widerspruch gegen den Bescheid ein", "Widersprüche in der Relativitätstheorie",
            "Zeig mir die Widersprüche in der Relativitätstheorie", "Was sind Widersprüche?", "Wie spät ist es?", "Ja", "Stopp", "",
            // Counter-check: questions about how to do it or about the assistant's own words are no orders.
            "Wie mache ich eine Zeitleiste?", "Wie finde ich Widersprüche?", "Wie erstelle ich eine Chronologie?",
            "Was ist eine Zeitleiste?", "Zeig mir die Widersprüche in deiner Antwort", "Kannst du Zitate prüfen?",
            "Prüf das Zitat aus dem Internet: „Phantasie ist wichtiger als Wissen“"
        ).forEach { assertNull(it, parse(it)) }
        // A named file or paper keeps the question a wish of this area.
        assertEquals(CaseFileWish.Contradictions(explicit = true), parse("Wie finde ich die Widersprüche in der Akte?"))
    }

    /**
     * The routes in front of the area switch (AgentActivity.sendCurrentInput) must not take the sentences of this
     * area, or the lane would never see them.
     */
    @Test
    fun noEarlierRouteTakesTheSentencesOfThisArea() {
        mine.forEach { text ->
            assertNull(text, VoiceCommands.parse(text, "Continuum"))
            assertFalse(text, OwnerCorrectionIntent.interruptsWork(text))
            assertNull(text, OwnerCorrectionIntent.parse(text))
            assertNull(text, CodingAgentOrderParser.parse(text, "Continuum", emptyList()))
            assertNotEquals(text, OwnerChatLocalIntent.CAPABILITIES, OwnerChatIntentRouter.route(text))
            assertNotEquals(text, ContinuumWorkerChatCommand.ChiefStatus, ContinuumWorkerChatRouter.parse(text))
            assertNull(text, OwnerRoutineCommands.parse(text))
            assertFalse(text, SystemIntelligenceCommands.isCachePreviewRequest(text))
            assertFalse(text, SystemIntelligenceCommands.isDiagnosisRequest(text))
            assertNull(text, OwnerToneCommand.parse(text))
            assertNull(text, OwnerNameCommand.parse(text))
            assertNull(text, OwnerGreetingSwitchCommand.parse(text))
            assertNull(text, OwnerSharedWorkCommand.parse(text))
            assertNull(text, OwnerMissionPlanner.plan(text))
            assertNull(text, OwnerLibraryCommand.parseOpen(text))
            assertNull(text, OwnerPageJobCommand.parse(text))
            assertNull(text, OwnerPageSummaryCommand.parse(text))
            assertNull(text, OwnerDeskCorrection.parse(text))
            assertNull(text, OwnerSendIntentParser.parse(text))
            assertNull(text, ContinuumBriefingCommands.parse(text))
        }
    }
}
