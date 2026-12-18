package at.heinz.deviceai.understanding

import org.junit.Assert.*
import org.junit.Test

class OwnerQuestionClarityTest {

    private fun ask(text: String, hint: String? = null) = OwnerQuestionClarity.assess(text, hint)

    @Test fun ownerExampleBroadAutoAsksBack() {
        val r = ask("Wie funktioniert ein Auto?")
        assertTrue(r is QuestionClarity.AskBack)
        val q = (r as QuestionClarity.AskBack).question
        assertTrue(q.contains("Antrieb"))
        assertTrue(q.contains("Äußere"))
        assertEquals("genau ein Fragezeichen", 1, q.count { it == '?' })
        assertTrue(q.length <= 200)
    }

    @Test fun namedFacetIsClear() {
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert der Motor vom Auto?"))
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert ein Auto mit Benzin?"))
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert das Internet mit dem Router genau?"))
    }

    @Test fun facetBySubstringOfLongWordIsClear() {
        // "lackierung" is a >=6-letter facet word contained in the token.
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert beim Auto die Speziallackierung?"))
    }

    @Test fun commandsAndStatementsAreClear() {
        assertSame(QuestionClarity.Clear, ask("Öffne WhatsApp"))
        assertSame(QuestionClarity.Clear, ask("Starte das Auto-Radio"))
        assertSame(QuestionClarity.Clear, ask("Mein Auto ist kaputt."))
        assertSame(QuestionClarity.Clear, ask("Zeig mir den Computer-Ordner"))
    }

    @Test fun unknownTopicIsClear() {
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert WhatsApp?"))
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert eine Waschmaschine?"))
    }

    @Test fun topicNounMustBeAWholeWord() {
        // "Automatik" / "Autobahn" must not be read as the topic "Auto".
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert die Automatik?"))
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert die Autobahn-Maut?"))
    }

    @Test fun kiPhraseAndAbbreviationAskBack() {
        val a = ask("Erklär mir, wie künstliche Intelligenz funktioniert.")
        assertTrue(a is QuestionClarity.AskBack)
        assertTrue((a as QuestionClarity.AskBack).question.contains("Training"))
        val b = ask("Wie funktioniert KI?")
        assertTrue(b is QuestionClarity.AskBack)
    }

    @Test fun assumeWhenCallerSuppliesAFacet() {
        val r = ask("Wie funktioniert ein Auto?", "Antrieb")
        assertTrue(r is QuestionClarity.Assume)
        val s = (r as QuestionClarity.Assume).spokenAssumption
        assertTrue(s.contains("Antrieb"))
        assertEquals("Annahme ist keine Frage", 0, s.count { it == '?' })
        assertTrue(s.length <= 200)
    }

    @Test fun irrelevantHintIsIgnoredAndAsksBack() {
        val r = ask("Wie funktioniert ein Auto?", "Pizza")
        assertTrue(r is QuestionClarity.AskBack)
    }

    @Test fun hintThatIsAFacetOfAnotherTopicIsIgnored() {
        // "Router" is an internet facet, not an auto facet -> no assumption for an auto question.
        val r = ask("Wie funktioniert ein Auto?", "Router")
        assertTrue(r is QuestionClarity.AskBack)
    }

    @Test fun blankAndOversizedAreClear() {
        assertSame(QuestionClarity.Clear, ask("   "))
        assertSame(QuestionClarity.Clear, ask("Wie funktioniert ein Auto? " + "x".repeat(700)))
    }

    @Test fun hostileHintWithControlCharsAndQuestionMarkDoesNotLeakQuestion() {
        val r = ask("Wie funktioniert ein Auto?", "Antrieb??\n\t")
        assertTrue(r is QuestionClarity.Assume)
        val s = (r as QuestionClarity.Assume).spokenAssumption
        assertEquals(0, s.count { it == '?' })
        assertFalse(s.any { it.isISOControl() })
    }

    @Test fun overlongHintIsTruncatedButStillMatchesLeadingFacet() {
        val r = ask("Wie funktioniert ein Auto?", "Antrieb " + "y".repeat(100))
        assertTrue(r is QuestionClarity.Assume)
    }

    @Test fun deterministic() {
        assertEquals(ask("Wie funktioniert ein Auto?"), ask("Wie funktioniert ein Auto?"))
    }

    @Test fun austrianSpellingStillDetected() {
        val r = ask("Wie funktioniert a Auto?")
        assertTrue(r is QuestionClarity.AskBack)
    }
}
