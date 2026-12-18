package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.cognitive.NewsSourceRef
import at.heinz.deviceai.cognitive.OwnerDeliverable
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioBridgeTest {
    private val day = LocalDate.of(2026, 12, 18)

    private fun deliverable(vararg paragraphs: String, title: String = "Wochenbericht", note: String? = null,
                            sources: List<NewsSourceRef> = emptyList()) =
        OwnerDeliverable(OwnerDeliverable.Kind.RESEARCH, title, day, paragraphs.toList(), sources, note)

    private fun StudioBlock.plain(): String = when (this) {
        is StudioBlock.Paragraph -> text.plain
        is StudioBlock.Heading -> text
        else -> error("no single text")
    }

    // ── A finished piece of work of a chat ───────────────────────────────────────────────────────────────────────

    @Test fun aDeliverableKeepsTitleDateTextNoteAndSources() {
        val sources = listOf(NewsSourceRef("Musterblatt", "Erste Schlagzeile", "https://example.org/1"),
            NewsSourceRef("Tagesmuster", "Zweite Schlagzeile", "https://example.org/2"),
            NewsSourceRef("Musterblatt", "Erste Schlagzeile, noch einmal", "https://example.org/1"))
        val document = StudioBridge.of(deliverable("Erster Absatz.", "Zweiter Absatz.", note = "Zusammenfassung des lokalen Modells", sources = sources))
        assertEquals(StudioTemplate.REPORT, document.template)
        assertEquals("Wochenbericht", document.title)
        assertEquals(day, document.date)
        assertEquals("Zusammenfassung des lokalen Modells", document.subtitle)
        assertNull("the studio invents no author", document.author)
        assertNull(document.reference)
        assertEquals(listOf(StudioBlock.Paragraph("Erster Absatz."), StudioBlock.Paragraph("Zweiter Absatz."),
            StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("Musterblatt", "Erste Schlagzeile", "https://example.org/1"),
                StudioBlock.Sources.Entry("Tagesmuster", "Zweite Schlagzeile", "https://example.org/2")))), document.blocks)
        assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
    }

    @Test fun theSmallMarkupBecomesHeadingsAndLists() {
        val document = StudioBridge.of(deliverable("# Wochenbericht\n\nEinleitung über\nzwei Zeilen.", "- eins\n- zwei\n* drei",
            "1. erstens\n2) zweitens", "## Abschnitt\nText danach", "- allein"), StudioTemplate.PROJECT_FOLDER)
        assertEquals(StudioTemplate.PROJECT_FOLDER, document.template)
        assertEquals(listOf(
            StudioBlock.Paragraph("Einleitung über zwei Zeilen."),
            StudioBlock.Bullets(listOf(StudioText.of("eins"), StudioText.of("zwei"), StudioText.of("drei"))),
            // A numbered item keeps the number it was written with and is not numbered a second time.
            StudioBlock.Bullets(listOf(StudioText.of("1. erstens"), StudioText.of("2) zweitens")), StudioBlock.Bullets.Marker.NONE),
            StudioBlock.Heading("Abschnitt"),
            StudioBlock.Paragraph("Text danach"),
            StudioBlock.Bullets(listOf(StudioText.of("allein")))), document.blocks)
    }

    @Test fun aFirstHeadingThatRepeatsTheTitleIsNotPrintedTwice() {
        assertEquals(listOf("Text"), StudioBridge.of(deliverable("# WOCHENBERICHT\nText")).blocks.map { it.plain() })
        assertEquals(listOf("Anderer Titel", "Text"), StudioBridge.of(deliverable("# Anderer Titel\nText")).blocks.map { it.plain() })
        // Only the first heading is looked at.
        assertEquals(listOf("Text", "Wochenbericht"), StudioBridge.of(deliverable("Text\n# Wochenbericht")).blocks.map { it.plain() })
    }

    @Test fun aLongNoteIsPrintedInFullAsTheFirstParagraphInItalics() {
        val note = "Diese Anmerkung ist länger als eine Zeile unter dem Titel fassen kann. ".repeat(6).trim()
        assertTrue(note.length > StudioRules.MAX_LINE)
        val document = StudioBridge.of(deliverable("Text", note = note))
        assertNull(document.subtitle)
        val first = document.blocks.first() as StudioBlock.Paragraph
        assertEquals(listOf(StudioText.Run(note, StudioText.Emphasis.ITALIC)), first.text.runs)
        assertEquals("Text", document.blocks[1].plain())
        assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
    }

    @Test fun aBlankNoteLeavesNoTrace() {
        val document = StudioBridge.of(deliverable("Text", note = " \u200B "))
        assertNull(document.subtitle)
        assertEquals(1, document.blocks.size)
    }

    @Test fun anOverlongParagraphIsContinuedNotCutOrRefused() {
        val sentence = "Dieser Satz steht für einen sehr langen Abschnitt ohne Absatz. "
        val long = sentence.repeat(60_000 / sentence.length)
        assertTrue(long.length > 2 * StudioRules.MAX_TEXT)
        val document = StudioBridge.of(deliverable(long))
        assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
        val parts = document.blocks.map { it.plain() }
        // 952 sentences of 63 characters: 317 whole sentences fit a paragraph, the last one stands alone.
        assertEquals(listOf(317, 317, 317, 1), parts.map { part -> part.count { it == '.' } })
        assertTrue(parts.all { it.length <= StudioRules.MAX_TEXT && it.endsWith(".") })
        assertEquals(long.trim(), parts.joinToString(" "))
    }

    @Test fun aHeadingLongerThanAHeadingLineIsPrintedInFullInBold() {
        val heading = "Wort ".repeat(80).trim()
        assertTrue(heading.length > StudioRules.MAX_LINE)
        val document = StudioBridge.of(deliverable("Davor", "# $heading", "Danach"))
        assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
        val bold = document.blocks[1] as StudioBlock.Paragraph
        assertEquals(listOf(StudioText.Run(heading, StudioText.Emphasis.STRONG)), bold.text.runs)
    }

    @Test fun aVeryLongListIsSplitIntoListsOfAllowedLength() {
        val items = (1..450).joinToString("\n") { "- Punkt $it" }
        val document = StudioBridge.of(deliverable(items))
        assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
        val lists = document.blocks.filterIsInstance<StudioBlock.Bullets>()
        assertEquals(listOf(200, 200, 50), lists.map { it.items.size })
        assertEquals((1..450).map { "Punkt $it" }, lists.flatMap { list -> list.items.map { it.plain } })
    }

    @Test fun aDeliverableAtTheBoundsOfTheExistingLayoutStillFitsTheStudio() {
        // The existing text layout takes up to 60,000 characters and 40 sources.
        val paragraphs = Array(30) { "Absatz ${it + 1}. " + "Text ".repeat(390) }
        val sources = List(40) { NewsSourceRef("Quelle ${it + 1}", "Titel ${it + 1}", "https://example.org/${it + 1}") }
        val document = StudioBridge.of(deliverable(*paragraphs, sources = sources))
        assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
        assertEquals(40, (document.blocks.last() as StudioBlock.Sources).entries.size)
        assertTrue(StudioHtmlRenderer.render(document, StudioTestSupport.styles(document.template)) is StudioRender.Page)
    }

    @Test fun hostileContentOfADeliverableIsOnlyText() {
        StudioTestSupport.HOSTILE.forEach { hostile ->
            if (hostile.isBlank() || StudioMarkup.clean(hostile).isEmpty()) return@forEach
            val document = StudioBridge.of(deliverable(hostile, "# $hostile", "- $hostile", title = hostile.take(100), note = hostile,
                sources = listOf(NewsSourceRef(hostile, hostile, hostile))))
            if (StudioRules.problems(document).isNotEmpty()) return@forEach
            val page = StudioTestSupport.page(document)
            val dom = StudioTestSupport.parse(page.html)
            assertEquals(0, StudioTestSupport.elements(dom).count { it.tagName in setOf("script", "iframe", "object", "link") })
            assertEquals(0, StudioTestSupport.byTag(dom, "a").size)
            assertEquals(0, StudioTestSupport.byTag(dom, "img").size)
        }
    }

    // ── „Dokument erstellen“ ─────────────────────────────────────────────────────────────────────────────────────

    @Test fun titleAndContentOfTheDocumentToolBecomeADocument() {
        val document = StudioBridge.ofMarkup("  Einkaufsliste\t ", day, "# Einkaufsliste\nFür Samstag:\n- Brot\n- Milch", StudioTemplate.REPORT)
        assertNotNull(document)
        assertEquals("Einkaufsliste", document!!.title)
        assertEquals(day, document.date)
        assertEquals(listOf(StudioBlock.Paragraph("Für Samstag:"), StudioBlock.Bullets(listOf(StudioText.of("Brot"), StudioText.of("Milch")))), document.blocks)
        assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
    }

    @Test fun withoutTitleOrContentThereIsNoDocument() {
        assertNull(StudioBridge.ofMarkup("", day, "Text"))
        assertNull(StudioBridge.ofMarkup(" \u200B\t", day, "Text"))
        assertNull(StudioBridge.ofMarkup("Titel", day, ""))
        assertNull(StudioBridge.ofMarkup("Titel", day, " \n\n "))
        // A content that only repeats the title has nothing below the title either.
        assertNull(StudioBridge.ofMarkup("Titel", day, "# Titel"))
    }

    // ── Splitting ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun textIsSplitAfterASentenceWhereThereIsOne() {
        assertEquals(listOf("kurz"), StudioBridge.chunks("  kurz  ", 20))
        assertEquals(emptyList<String>(), StudioBridge.chunks("   ", 20))
        assertEquals(listOf("Eins zwei.", "Drei vier.", "Fünf sechs sieben."), StudioBridge.chunks("Eins zwei. Drei vier. Fünf sechs sieben.", 20))
        assertEquals(listOf("Er sagte: „Halt!“", "Dann ging er."), StudioBridge.chunks("Er sagte: „Halt!“ Dann ging er.", 22))
    }

    @Test fun withoutASentenceEndTextIsSplitBetweenWordsAndOtherwiseHard() {
        assertEquals(listOf("eins zwei drei", "vier fünf sechs"), StudioBridge.chunks("eins zwei drei vier fünf sechs", 18))
        assertEquals(listOf("a".repeat(20), "a".repeat(20), "a".repeat(10)), StudioBridge.chunks("a".repeat(50), 20))
    }

    @Test fun aSplitNeverCutsACharacterInHalf() {
        val faces = "\uD83D\uDE00".repeat(15)
        val parts = StudioBridge.chunks(faces, 7)
        assertEquals(listOf(6, 6, 6, 6, 6), parts.map { it.length })
        assertTrue(parts.all { StudioMarkup.clean(it) == it })
        assertEquals(faces, parts.joinToString(""))
    }

    @Test fun everyCharacterSurvivesTheSplit() {
        var seed = 7L
        fun next(bound: Int): Int { seed = seed * 6364136223846793005L + 1442695040888963407L; return ((seed ushr 33) % bound).toInt() }
        val alphabet = listOf("a", "bc", "Wort", "länger", ".", "!", "?", "…", " ", " ", " ", "\uD83D\uDE00", "“", ")", "1")
        repeat(300) {
            val text = buildString { repeat(20 + next(400)) { append(alphabet[next(alphabet.size)]) } }
            val limit = 2 + next(60)
            val parts = StudioBridge.chunks(text, limit)
            assertTrue("a part is longer than $limit", parts.all { it.length <= limit && it.isNotEmpty() })
            assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
            parts.forEach { part ->
                part.forEachIndexed { index, char ->
                    if (char.isHighSurrogate()) assertTrue("half a character at the end of a part", index + 1 < part.length && part[index + 1].isLowSurrogate())
                    if (char.isLowSurrogate()) assertTrue("half a character at the start of a part", index > 0 && part[index - 1].isHighSurrogate())
                }
            }
        }
    }

    @Test fun theLimitMustLeaveRoomForOneCharacter() {
        assertThrows(IllegalArgumentException::class.java) { StudioBridge.chunks("abc", 1) }
        assertEquals(listOf("ab", "c"), StudioBridge.chunks("abc", 2))
    }
}
