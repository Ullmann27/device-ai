package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.documents.studio.StudioTestSupport.classes
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The files that ship in the app for the document studio: style sheets, fonts and their licence. */
class StudioAssetsTest {
    private val directory: File = StudioTestSupport.studioAssets
    private val sheetNames = listOf(StudioTemplate.BASE_STYLESHEET) + StudioTemplate.entries.map { it.stylesheet }
    private val sheets: Map<String, String> = sheetNames.associateWith { File(directory, it).readText(Charsets.UTF_8) }

    private fun withoutComments(css: String) = css.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private val serif = mapOf(
        "SourceSerif4-Regular.ttf" to "e5a4ee6a3d87bb9024796be390c6771e2a0eb1883dae25effaf57ca01668e24b",
        "SourceSerif4-It.ttf" to "9d2950a8f1da66e21502c35d646a1d2148e79f9ea43fd2158cf02f5232e7f430",
        "SourceSerif4-Semibold.ttf" to "36db62940cb5728b12b1802476dc7fcf4c6c519a7bdd476ba23a4e555fc4655f",
        "SourceSerif4-Bold.ttf" to "7cf4f4e1ad74f45058d5bc61716b82560442fbdcd9d3654d2dea96bf6c683d86")

    @Test fun theAssetDirectoryHoldsExactlyTheSheetsAndFontsOfTheStudio() {
        assertEquals((sheetNames + "fonts").sorted(), directory.list()!!.sorted())
        assertEquals((serif.keys + listOf("OFL-SourceSerif4.txt", "FONTS.txt")).sorted(), File(directory, "fonts").list()!!.sorted())
    }

    @Test fun everySheetIsPlainAsciiWithoutMarkupCharacters() {
        sheets.forEach { (name, css) ->
            assertTrue("$name is empty", css.length > 200)
            assertTrue("$name holds a character outside ASCII", css.all { it == '\n' || it.code in 0x20..0x7E })
            // The page is parsed as XML as well as HTML; the renderer refuses a sheet with these two.
            assertFalse("$name contains a less-than sign", '<' in css)
            assertFalse("$name contains an ampersand", '&' in css)
            assertEquals("$name: braces are balanced", css.count { it == '{' }, css.count { it == '}' })
            assertEquals("$name: quotes are balanced", 0, withoutComments(css).count { it == '"' } % 2)
        }
    }

    @Test fun noSheetLoadsAnythingFromOutsideTheApp() {
        sheets.forEach { (name, css) ->
            val code = withoutComments(css).lowercase()
            listOf("http:", "https:", "//", "@import", "@namespace", "expression(", "javascript:", "data:", "attr(", "image-set(", "-moz-binding", "behavior:").forEach {
                assertFalse("$name contains $it", it in code)
            }
            Regex("url\\(([^)]*)\\)").findAll(code).forEach { match ->
                assertTrue("$name: unexpected address ${match.value}", Regex("\"(\\.\\./)?fonts/[a-z0-9-]+\\.ttf\"").matches(match.groupValues[1]))
            }
        }
        assertEquals("only the base sheet declares fonts", listOf(StudioTemplate.BASE_STYLESHEET), sheets.filter { "url(" in it.value }.keys.toList())
    }

    @Test fun thePrintSheetsHoldNoMotionNoFilterAndNothingFixedToAScreen() {
        sheets.forEach { (name, css) ->
            val code = withoutComments(css).lowercase()
            listOf("animation", "transition", "@keyframes", "filter", "will-change", "position: fixed", "position:fixed", "100vw", "100vh", "@media screen").forEach {
                assertFalse("$name contains $it", it in code)
            }
            assertFalse("$name moves something with transform", Regex("(^|[^-a-z])transform\\s*:").containsMatchIn(code))
        }
    }

    @Test fun everyFontOfTheSheetsIsBundledWithTheApp() {
        val css = withoutComments(sheets.getValue(StudioTemplate.BASE_STYLESHEET))
        val addresses = Regex("url\\(\"([^\"]+)\"\\)").findAll(css).map { it.groupValues[1] }.toList()
        assertEquals(11, addresses.size)
        assertEquals(addresses.size, addresses.toSet().size)
        addresses.forEach { address ->
            val file = File(directory, address).canonicalFile
            assertTrue("$address leaves the asset directory", file.path.startsWith(StudioTestSupport.assets.canonicalPath + File.separator))
            assertTrue("$address is missing", file.isFile)
            val head = file.inputStream().use { it.readNBytes(4) }
            assertEquals("$address is not a TrueType file", listOf<Byte>(0, 1, 0, 0), head.toList())
            assertTrue("$address is suspiciously small", file.length() > 20_000)
        }
        // Every face a sheet asks for by name is declared.
        val declared = Regex("font-family: \"([^\"]+)\"; font-weight").findAll(css).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("Manrope", "Space Grotesk", "Source Serif 4"), declared)
        sheets.values.forEach { sheet ->
            Regex("\"(Manrope|Space Grotesk|Source Serif 4|[A-Z][A-Za-z0-9 ]+)\"\\s*,").findAll(withoutComments(sheet)).forEach { match ->
                val family = match.groupValues[1]
                assertTrue("font $family is used but neither bundled nor a system fallback", family in declared || family in setOf("Noto Sans", "Noto Serif"))
            }
        }
    }

    @Test fun theSerifFontIsUnchangedAndCarriesItsLicence() {
        serif.forEach { (name, expected) -> assertEquals(name, expected, sha256(File(directory, "fonts/$name"))) }
        val licence = File(directory, "fonts/OFL-SourceSerif4.txt").readText(Charsets.UTF_8)
        // What the licence asks to be shipped with the fonts: copyright statement, licence notice, licence text.
        assertTrue("Copyright 2014 - 2023 Adobe" in licence)
        assertTrue("Reserved Font Name" in licence)
        assertTrue("SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007" in licence)
        assertTrue("PERMISSION & CONDITIONS" in licence || "PERMISSION AND CONDITIONS" in licence.uppercase())
        val notice = File(directory, "fonts/FONTS.txt").readText(Charsets.UTF_8)
        serif.forEach { (name, sum) -> assertTrue("$name is not listed with its checksum", "$name SHA256 $sum" in notice) }
        assertTrue("https://github.com/adobe-fonts/source-serif" in notice)
    }

    @Test fun everyTemplateSheetDeclaresThePageSizeOfItsTemplate() {
        StudioTemplate.entries.forEach { template ->
            val css = withoutComments(sheets.getValue(template.stylesheet))
            val first = Regex("@page\\s*\\{\\s*size:\\s*([0-9.]+)mm\\s+([0-9.]+)mm;").find(css)
            assertTrue("${template.stylesheet} starts with no page size", first != null && css.trimStart().startsWith("@page"))
            assertEquals(template.widthMm, first!!.groupValues[1].toDouble(), 0.0)
            assertEquals(template.heightMm, first.groupValues[2].toDouble(), 0.0)
            // The running line and the page number sit in margin boxes; the renderer only fills in the text.
            assertTrue(css.contains("@bottom-left { content: \"\";"))
            assertTrue(css.contains("@bottom-right { content:") && css.contains("counter(page)") && css.contains("counter(pages)"))
            assertTrue("colours are printed as designed", sheets.getValue(StudioTemplate.BASE_STYLESHEET).contains("print-color-adjust: exact"))
        }
        assertEquals(16.0 / 9.0, StudioTemplate.PRESENTATION.widthMm / StudioTemplate.PRESENTATION.heightMm, 0.001)
        assertEquals(listOf(210.0 to 297.0), StudioTemplate.entries.filter { it != StudioTemplate.PRESENTATION }.map { it.widthMm to it.heightMm }.distinct())
    }

    @Test fun everyClassAPageUsesIsKnownToItsSheets() {
        val everyBlock = StudioDocument(StudioTemplate.REPORT, "Titel", LocalDate.of(2026, 12, 18), listOf(
            StudioBlock.Heading("a", 1), StudioBlock.Heading("b", 2), StudioBlock.Heading("c", 3),
            StudioBlock.Bullets(listOf(StudioText.of("x")), StudioBlock.Bullets.Marker.NUMBER),
            StudioBlock.Bullets(listOf(StudioText.of("x")), StudioBlock.Bullets.Marker.NONE),
            StudioBlock.PageBreak, StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("Q", "T", "nicht verlinkbar")))), "Untertitel", "Verfasser", "Zeichen")
        val caption = StudioBlock.LegalCaption("Gericht", listOf(StudioBlock.LegalCaption.Party("Rolle", "Name", "Ort", "Beruf", "Datum", "Vertreter")),
            "Sache", "Klage", "1 C 1/26 x", "Vermerk")
        val submission = listOf(StudioBlock.LegalRequests("Anträge", listOf(StudioText.of("x"))),
            StudioBlock.LegalEnclosures(listOf(StudioBlock.LegalEnclosures.Enclosure("./A", "x", true))),
            StudioBlock.LegalEnclosures(List(StudioHtmlRenderer.KEPT_TOGETHER_ROWS + 1) { StudioBlock.LegalEnclosures.Enclosure("./$it", "x", false) }),
            StudioBlock.LegalSignature("Ort", "Name", "Rolle"))
        val plainLegal = everyBlock.copy(template = StudioTemplate.LEGAL_BRIEF, blocks = everyBlock.blocks + submission)
        val documents = StudioSamples.all + StudioTemplate.entries.map { everyBlock.copy(template = it) } + plainLegal +
            plainLegal.copy(blocks = listOf(caption) + plainLegal.blocks) +
            StudioSamples.project.copy(blocks = StudioSamples.project.blocks.drop(1))
        // Hooks without a rule of their own: they are addressed through their parent or only structure the page.
        val structural = setOf("st", "st-body", "st-cover-text", "st-slide-body", "st-split-text", "st-image-half", "st-source-title",
            "st-legal-requests", "st-legal-who", "st-slide-split") + StudioChart.Kind.entries.map { "st-chart-" + it.name.lowercase() } +
            (1..StudioRules.MAX_FIGURES).map { "st-figures-$it" }
        documents.forEach { document ->
            val known = sheets.getValue(StudioTemplate.BASE_STYLESHEET) + "\n" + sheets.getValue(document.template.stylesheet)
            val dom = StudioTestSupport.parse(StudioTestSupport.page(document).html)
            val used = StudioTestSupport.elements(dom).flatMap { it.classes() }.toSet()
            assertTrue(used.all { it == "st" || it.startsWith("st-") })
            val unknown = used.filter { name -> name !in structural && !Regex("\\." + Regex.escape(name) + "(?![A-Za-z0-9_-])").containsMatchIn(known) }
            assertEquals("${document.template}: classes without a rule in their sheets", emptyList<String>(), unknown)
        }
    }
}
