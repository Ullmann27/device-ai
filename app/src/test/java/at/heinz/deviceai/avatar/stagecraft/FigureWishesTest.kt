package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The owner's word about the figure: taken only when it is exactly one clear wish, refused otherwise. */
class FigureWishesTest {
    private fun all(expected: OwnerWish?, vararg sentences: String) {
        for (sentence in sentences) assertEquals(sentence, expected, FigureWishes.parse(sentence))
    }

    @Test fun takesTheWishForTheWholeFigure() = all(OwnerWish.BODY,
        "Zeig dich ganz",
        "zeig dich ganz!",
        "Zeig dich bitte ganz.",
        "Zeig dich mal komplett",
        "Zeige dich mir bitte vollständig",
        "Zeig dich in voller Größe",
        "ZEIG DICH IN VOLLER GROESSE",
        "Zeig dich als ganze Figur",
        "Zeig dich mit deinem ganzen Körper",
        "Zeig dich als Ganzkörper",
        "Zeig mir deinen Körper",
        "Zeige mir bitte deinen ganzen Körper",
        "Ich will dich ganz sehen",
        "Ich möchte deinen ganzen Körper sehen",
        "Kannst du dich ganz zeigen?",
        "Continuum, zeig dich ganz, ich will die Gesten sehen")

    @Test fun takesTheWishForTheHeadOnly() = all(OwnerWish.HEAD,
        "Zeig nur deinen Kopf",
        "Zeig dich nur als Kopf",
        "Zeig dich wieder nur mit Kopf.",
        "Nur dein Kopf reicht",
        "Nur dein Kopf genügt mir",
        "Bleib du nur mit deinem Kopf da",
        "Geh wieder zurück zu deinem Kopf",
        "Schalte zurück auf deinen Kopf",
        "Ich will nur noch deinen Kopf sehen")

    @Test fun takesTheWordThatGivesTheDecisionBack() = all(OwnerWish.AUTO,
        "Entscheide wieder selbst, wie du dich zeigst",
        "Entscheide selbst, ob Kopf oder Körper",
        "Entscheide bitte selber, wann du deinen Körper zeigst",
        "Bestimme automatisch, wie du erscheinst",
        "Wähle wieder allein zwischen Kopf und Ganzkörper")

    @Test fun refusesQuestionsAndNegations() = all(null,
        "Warum zeigst du dich ganz?",
        "Wie zeigst du dich ganz?",
        "Wann zeigst du nur deinen Kopf?",
        "Was passiert, wenn du dich ganz zeigst",
        "Zeig dich nicht ganz",
        "Zeig nie nur deinen Kopf",
        "Zeig dich ohne deinen Körper",
        "Zeig dich ganz statt nur deinen Kopf",
        "Zeig keinen Körper, zeig nur deinen Kopf",
        "Entscheide nicht selbst, wie du dich zeigst")

    @Test fun refusesWhatOnlySoundsAlike() = all(null,
        "Ich habe dich ganz vergessen",
        "Ich kann dich ganz gut sehen",
        "Ich mag dich ganz",
        "Zeig dich ganz entspannt",
        "Du hast dich ganz gezeigt",
        "Dein Kopf ist schön",
        "Dreh deinen Kopf nur ein wenig",
        "Dreh deinen Kopf wieder zurück",
        "Schüttle nur deinen Kopf",
        "Nick wieder nur mit deinem Kopf",
        "Zeig mit deinem Finger nur auf den Kopf",
        "Beweg deinen Körper",
        "Entscheide selbst",
        "Entscheide selbst, was du kochst",
        "ganz",
        "Kopf",
        "Körper")

    @Test fun refusesABodyOrAHeadThatIsNotItsOwn() = all(null,
        // Holograms and scenes of the stage.
        "Zeig mir den menschlichen Körper",
        "Zeig mir den ganzen Körper als Hologramm",
        "Zeig mir nur den Kopf der Statue",
        "Zeig den ganzen Motor",
        "Zeig mir das Herz ganz groß",
        "Wechsle wieder zum Kopf",
        // Sentences of the neighbouring areas.
        "Zeig mir das Video von gestern",
        "Spiel Musik von Queen",
        "Schalte den Fernseher ein",
        "Ruf die Werkstatt an",
        "Lies mir die Nachricht vor",
        "Programmiere mir ein Spiel",
        "Schreib mir einen Bericht als PDF",
        "Navigiere nach Wien",
        "Zeig mir deinen Kalender",
        "Zeig mir deine Aufgaben ganz")

    @Test fun aWishThatDoesNotAddressTheAssistantItselfIsLeftToTheModel() = all(null,
        // Real wishes, but said without "dich" or "dein": they could as well mean a hologram, so they are not taken.
        "Nur den Kopf bitte",
        "Ganzkörper bitte",
        "Bleib bitte nur als Kopf, dein Körper lenkt mich ab",
        "Geh zurück zum Kopf")

    @Test fun twoDifferentWishesInOneSentenceAreNone() = all(null,
        "Zeig dich ganz. Zeig nur deinen Kopf.",
        "Zeig nur deinen Kopf, zeig dich ganz")

    @Test fun theSameWishTwiceIsOne() {
        assertEquals(OwnerWish.BODY, FigureWishes.parse("Zeig dich ganz, zeig dich komplett"))
    }

    @Test fun refusesEmptyOversizedAndHostileText() {
        assertNull(FigureWishes.parse(null))
        all(null, "", " ", "\n\n", "?!.,;:", "\u0000", "\u0000zeig\u0000dich\u0000", "💥", "zeig dich ganz".reversed())
        val exact = "Zeig dich ganz" + " ".repeat(FigureWishes.MAX_CHARS - 14)
        assertEquals(FigureWishes.MAX_CHARS, exact.length)
        assertEquals(OwnerWish.BODY, FigureWishes.parse(exact))
        assertNull(FigureWishes.parse("$exact "))
        assertNull(FigureWishes.parse("Zeig dich ganz ".repeat(100_000)))
        assertNull(FigureWishes.parse("a".repeat(5_000_000)))
        // Text built to make a careless pattern run long stays short work: it is bounded before it is read.
        assertNull(FigureWishes.parse("dich " + "bitte ".repeat(25) + "x"))
        assertNull(FigureWishes.parse("nur " + "wieder ".repeat(21) + "kop"))
        // Letters that only look like the words are not the words.
        all(null, "Zeig dıch ganz", "Zeig dich gаnz", "Zeig d\u200Bich ganz")
    }

    // Cross-check 18.12.2026: remarks and questions about the figure were taken as orders – some with the opposite
    // meaning („Ich entscheide selbst …“ became „decide yourself again“, „Ich kann nur deinen Kopf sehen“ pinned the head).
    @Test fun refusesWhatTheOwnerSaysAboutTheFigureInsteadOfOrderingIt() = all(null,
        "Ich entscheide selbst, wie du dich zeigst",
        "Ich bestimme selbst, ob du Kopf oder Körper zeigst",
        "Ich wähle selbst, wie du erscheinst",
        "Du zeigst immer nur deinen Kopf",
        "Bisher zeigst du nur deinen Kopf",
        "Du zeigst dich ganz",
        "Ich kann nur deinen Kopf sehen",
        "Man kann nur deinen Kopf sehen",
        "Schade, dass man nur deinen Kopf sehen kann",
        "Er kann dich ganz sehen",
        "Wir sehen nur deinen Kopf",
        "Die Leute sehen dich ganz",
        "Die Bilder zeigen nur deinen Kopf",
        "Ich gehe wieder zurück zu deinem Kopf",
        "Ich kann dich ganz sehen",
        "Jetzt kann ich dich ganz sehen",
        "Bisher kannst du nur deinen Kopf zeigen",
        "Du kannst nur deinen Kopf zeigen")

    @Test fun refusesQuestionsThatDoNotStartWithAQuestionWord() = all(null,
        "Zeigst du immer nur deinen Kopf?",
        "Zeigst du dich ganz?",
        "Kannst du dich ganz zeigen oder nur als Kopf?",
        "Zeigst du dich ganz oder bleibst du beim Kopf?",
        "Ob du nur deinen Kopf zeigen kannst",
        "Wenn du nur deinen Kopf zeigen willst",
        "Falls du dich ganz zeigen kannst")

    @Test fun refusesTheHeadOfSomethingElseEvenWhenItIsTheAssistants() = all(null,
        "Zeig mir nur den Kopf deiner Statue",
        "Zeig mir nur den Kopf von deinem Modell")

    @Test fun keepsTheWishesThatAreSaidAsAWishOrARequest() {
        all(OwnerWish.BODY, "Lass mich dich ganz sehen", "Kann ich dich ganz sehen?", "Ich würde gern deinen ganzen Körper sehen",
            "Könntest du dich ganz zeigen?", "Bitte kannst du dich ganz zeigen", "Jarvis zeig dich ganz",
            "Zeig dich ganz, damit ich dich sehen kann", "Ich bitte dich, zeig dich ganz")
        all(OwnerWish.HEAD, "Darf ich nur deinen Kopf sehen?", "Kannst du mir nur deinen Kopf zeigen?",
            "Hey Continuum zeig nur deinen Kopf", "Continuum schalte zurück auf deinen Kopf", "Ich will nur deinen Kopf sehen bitte",
            "Wenn du willst, zeig nur deinen Kopf")
        all(OwnerWish.AUTO, "Also entscheide wieder selbst, wie du dich zeigst", "Wähle selbst, wie du erscheinst")
    }

    @Test fun writingAndPunctuationDoNotMatter() {
        all(OwnerWish.BODY, "  zeig   dich\tganz  ", "Zeig dich – ganz", "zeig dich in voller grösse", "Zeig dich in voller Groeße")
        all(OwnerWish.HEAD, "NUR DEIN KOPF REICHT", "nur dein kopf reicht…")
        all(OwnerWish.AUTO, "entscheide wieder selbst wie du dich zeigst")
    }
}
