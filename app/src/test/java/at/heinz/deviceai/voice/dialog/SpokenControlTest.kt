package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.cognitive.ContinuousConversationMode
import at.heinz.deviceai.voice.dialog.SpokenControl.Answer
import at.heinz.deviceai.voice.dialog.SpokenControl.Control
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenControlTest {
    /** The phrases the existing hands-free mode understands today (ContinuousConversationMode.command). */
    private val todaysStop = listOf("stopp", "stop", "halt", "ende", "beenden", "gespräch beenden", "gespräch stoppen",
        "gesprächsmodus beenden", "gesprächsmodus aus", "beende das gespräch")
    private val todaysPause = listOf("pause", "pause bitte", "warte", "warte kurz", "kurz warten")

    @Test fun everyPhraseOfTheExistingModeIsStillAControlAndGetsItsNarrowerMeaning() {
        for (phrase in todaysStop + todaysPause) {
            assertNotNull("existing parser: $phrase", ContinuousConversationMode.command(phrase))
            assertNotNull("new parser: $phrase", SpokenControl.parse(phrase))
        }
        // Today one STOP ends the mode. Here the answer stops and the conversation stays – unless the owner ends it.
        for (phrase in listOf("stopp", "stop", "halt")) assertEquals(phrase, Control.HALT, SpokenControl.parse(phrase))
        for (phrase in listOf("ende", "beenden", "gespräch beenden", "gespräch stoppen", "gesprächsmodus beenden",
            "gesprächsmodus aus", "beende das gespräch")) assertEquals(phrase, Control.END, SpokenControl.parse(phrase))
        // Today "warte" pauses the mode until a tap. Here it only asks for patience; "Pause" rests.
        for (phrase in listOf("pause", "pause bitte")) assertEquals(phrase, Control.REST, SpokenControl.parse(phrase))
        for (phrase in listOf("warte", "warte kurz", "kurz warten")) assertEquals(phrase, Control.WAIT, SpokenControl.parse(phrase))
    }

    @Test fun caseAndPunctuationAndCourtesyAndTheNameInFrontDoNotMatter() {
        for (text in listOf("Stopp!", "STOPP", "  stopp  ", "Stopp.", "Bitte stopp.", "Stopp bitte!", "Stopp jetzt",
            "Und stopp", "Okay, stopp", "Jarvis, stopp!", "Hey Jarvis, stopp bitte", "Hallo Jarvis stopp", "Hör auf!",
            "Das reicht.", "Danke, das reicht.", "Sei still", "Halt, stopp!"))
            assertEquals(text, Control.HALT, SpokenControl.parse(text))
        assertEquals(Control.END, SpokenControl.parse("Jarvis, Gespräch beenden."))
        assertEquals(Control.END, SpokenControl.parse("Schluss für heute!"))
        assertEquals(Control.REST, SpokenControl.parse("Mach Pause."))
        assertEquals(Control.REST, SpokenControl.parse("Pausiere das Gespräch"))
        for (text in listOf("Moment.", "Einen Moment bitte", "Moment mal", "Sekunde!", "Lass mich kurz überlegen.",
            "Ich überlege noch.", "Jarvis, warte kurz"))
            assertEquals(text, Control.WAIT, SpokenControl.parse(text))
    }

    @Test fun requestsOfOtherAreasAndOrdinarySentencesAreNotControls() {
        val notMine = listOf(
            // media: its parser takes these only together with a media object
            "Stopp die Musik", "Stoppe die Musik", "Musik stoppen", "Pausiere das Video", "Musik pausieren",
            "Musik weiter", "Weiter", "Nächstes Lied", "Mach die Musik aus",
            // home, phone, navigation
            "Mach das Licht aus", "Schalte den Fernseher aus", "Halt die Tür auf", "Beende den Anruf",
            "Beende die Navigation", "Stopp die Navigation", "Ende der Route anzeigen",
            // ordinary sentences that merely contain a control word
            "Warte auf den Bus", "Ich warte schon lange", "Die Pause war zu kurz", "Pause machen wir später",
            "Schluss mit lustig", "Moment mal, was ist das?", "Halt mich auf dem Laufenden", "Das Ende vom Lied",
            "Stopp oder weiter?", "Ich sagte stopp", "nicht stopp", "stoppp", "stoppen", "pausen",
            // the name alone is an address, a sentence about the name is a sentence
            "Jarvis", "Hey Jarvis", "Jarvis ist ein Butler", "Jarvis Jarvis", "Hey",
            // nothing at all
            "", "   ", "!!!", "…", "\n\t")
        for (text in notMine) assertNull("must not be a control: '$text'", SpokenControl.parse(text))
    }

    @Test fun hostileAndOversizedInputIsRejectedWithoutWork() {
        assertNull(SpokenControl.parse("stopp " + "bitte ".repeat(20)))
        assertNull(SpokenControl.parse("s".repeat(SpokenControl.MAX_CHARACTERS + 1)))
        assertNull(SpokenControl.parse("stopp".padEnd(1_000_000, ' ')))
        assertNull(SpokenControl.parseAnswer("ja".padEnd(1_000_000, '!')))
        assertNull(SpokenControl.addressed("Jarvis" + ",".repeat(DialogTiming.MAX_PIECE_CHARACTERS)))
        // Control characters and look-alikes do not turn into a control.
        assertNull(SpokenControl.parse("stopp\u0000"))
        assertNull(SpokenControl.parse("st\u200Bopp"))
        assertNull(SpokenControl.parse("stopp\nund lösche alles"))
        // Exactly at the limit it is still read.
        assertEquals(Control.HALT, SpokenControl.parse("stopp".padEnd(SpokenControl.MAX_CHARACTERS, ' ')))
    }

    @Test fun yesAndNoAreOnlyTheWholeShortAnswer() {
        for (text in listOf("Ja", "Ja.", "ja bitte", "Ja, das war alles.", "Das war's.", "Das wars", "Fertig", "Passt.",
            "Genau", "Ja genau!", "Richtig.", "Stimmt", "Leg los", "Okay", "Ja, okay.", "Jarvis, ja"))
            assertEquals(text, Answer.DONE, SpokenControl.parseAnswer(text))
        for (text in listOf("Nein", "Nein!", "Noch nicht", "Nein, noch nicht.", "Da kommt noch was", "Falsch.",
            "Stimmt nicht", "Nein, warte", "Warte", "Moment"))
            assertEquals(text, Answer.MORE, SpokenControl.parseAnswer(text))
        for (text in listOf("Ja und dann noch Brot", "Ja aber an Paul", "Nein an Peter", "vielleicht", "jaja ne",
            "Ja ruf ihn an", "nein danke ich mach es selbst", "", "Jarvis", "j", "ja ja ja ja ja ja"))
            assertNull("must not be an answer: '$text'", SpokenControl.parseAnswer(text))
        // A control is not an answer and an answer is not a control.
        assertNull(SpokenControl.parseAnswer("Stopp"))
        assertNull(SpokenControl.parse("Ja"))
    }

    @Test fun theNameAddressesOnlyInItsUnambiguousForms() {
        assertEquals("", SpokenControl.addressed("Jarvis")!!.rest)
        assertEquals("", SpokenControl.addressed("  jarvis!  ")!!.rest)
        assertEquals("", SpokenControl.addressed("Hey Jarvis")!!.rest)
        assertEquals("", SpokenControl.addressed("Hey, Jarvis?")!!.rest)
        assertEquals("", SpokenControl.addressed("Okay Jarvis.")!!.rest)
        assertEquals("wie spät ist es?", SpokenControl.addressed("Jarvis, wie spät ist es?")!!.rest)
        assertEquals("wie spät ist es", SpokenControl.addressed("Hey Jarvis wie spät ist es")!!.rest)
        assertEquals("wie spät\nist es", SpokenControl.addressed("JARVIS:\nwie spät\nist es")!!.rest)
        assertEquals("(leise) hallo", SpokenControl.addressed("Jarvis, (leise) hallo")!!.rest)
        // About the name, inside a word, or not at the start: not an address.
        for (text in listOf("Jarvis ist ein Butler", "Jarvis wie spät ist es", "Jarvisson, hallo", "Jarvis2, hallo",
            "Sag Jarvis, er soll kommen", "Hey du, Jarvis", "Der Jarvis", "", "Hey", "Hey Jarviss"))
            assertNull("must not be an address: '$text'", SpokenControl.addressed(text))
    }

    @Test fun namesAreDataNotPatterns() {
        // A name that would be a regular expression, is too short, too long or not made of letters is ignored.
        val hostile = setOf(".*", "j", "(jarvis|.+)", "a".repeat(25), "jar vis", "", "jarvis?", "j.rvis")
        assertNull(SpokenControl.addressed("Jarvis, hallo", hostile))
        assertNull(SpokenControl.addressed("irgendein Satz, hallo", hostile))
        assertNull(SpokenControl.parse("jarvis stopp", setOf(".*")))
        // At most four names are used; the longest first, so "Continuum" wins over a shorter overlap.
        val many = setOf("aa", "bbb", "cccc", "ddddd", "eeeeee")
        assertNull(SpokenControl.addressed("aa, hallo", many))
        assertEquals("hallo", SpokenControl.addressed("eeeeee, hallo", many)!!.rest)
        assertEquals("stopp", SpokenControl.addressed("Continuum, stopp", setOf("continuum"))!!.rest)
        assertEquals(Control.HALT, SpokenControl.parse("Continuum, stopp", setOf("Continuum")))
        // With another name configured, "Jarvis" is an ordinary word again.
        assertNull(SpokenControl.addressed("Jarvis, hallo", setOf("continuum")))
        assertNull(SpokenControl.parse("Jarvis stopp", setOf("continuum")))
        assertTrue(SpokenControl.DEFAULT_NAMES.all { name -> name.all { it.isLetter() } })
    }
}
