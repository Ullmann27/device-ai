package at.heinz.deviceai.documents.studio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The four sample documents, one per template: they must pass every rule, and their pages are written to the build
 * directory so that they can be printed to PDF on the desk (see `proben-drucken.js` beside this file) and looked at.
 * A green run here says the pages are sound – not that they look good; that is judged on the printed page.
 */
class StudioSampleDocumentsTest {
    private val output = File(StudioTestSupport.assets.absoluteFile.parentFile!!.parentFile!!.parentFile!!, "build/continuum-documents-proben")

    @Test fun everyTemplateHasOneSample() {
        assertEquals(StudioTemplate.entries.toSet(), StudioSamples.all.map { it.template }.toSet())
        assertEquals(StudioTemplate.entries.size, StudioSamples.all.size)
    }

    @Test fun theSamplesPassEveryRuleAndPrintNothingDifferently() {
        StudioSamples.all.forEach { sample ->
            assertEquals(sample.template.label, emptyList<StudioProblem>(), StudioRules.problems(sample))
            assertEquals(sample.template.label, emptyList<String>(), StudioTestSupport.page(sample).notes)
        }
        assertEquals(emptyList<StudioLegalCheck.Finding>(), StudioLegalCheck.findings(StudioSamples.legal))
    }

    @Test fun theSamplesSayThatTheyAreMadeUp() {
        StudioSamples.all.forEach { sample ->
            val html = StudioTestSupport.page(sample).html
            assertTrue(sample.template.label, "Muster" in html)
        }
    }

    @Test fun theSamplesShowWhatATemplateCanHold() {
        fun kinds(document: StudioDocument) = document.blocks.filterIsInstance<StudioBlock.Chart>().map { it.chart.kind }.toSet()
        assertEquals(StudioChart.Kind.entries.toSet(), kinds(StudioSamples.report))
        assertTrue(StudioSamples.report.blocks.any { it is StudioBlock.Table } && StudioSamples.report.blocks.any { it is StudioBlock.KeyFigures })
        assertTrue(StudioSamples.presentation.blocks.count { it is StudioBlock.Heading && it.level == 1 } >= 7)
        assertTrue(StudioSamples.presentation.blocks.any { it is StudioBlock.Image })
        assertTrue(StudioSamples.project.blocks.first() is StudioBlock.Image)
        assertEquals(2, StudioSamples.project.blocks.count { it is StudioBlock.Image && !it.wide })
        assertTrue(StudioSamples.legal.blocks.first() is StudioBlock.LegalCaption)
    }

    @Test fun thePicturesOfTheSamplesAreRealPngFiles() {
        val pictures = StudioSamples.all.flatMap { it.blocks }.filterIsInstance<StudioBlock.Image>()
        assertEquals(4, pictures.size)
        pictures.forEach { picture ->
            assertTrue(picture.image.matchesFormat())
            assertTrue(picture.image.bytes.size in 2_000..StudioRules.MAX_IMAGE_BYTES)
        }
        // Drawn the same way every time, so that a page does not change between two runs.
        val small = StudioSamples.picture(64, 40, 0x0000ff, 0x000000, 3)
        assertTrue(small.contentEquals(StudioSamples.picture(64, 40, 0x0000ff, 0x000000, 3)))
        assertFalse("the seed changes the drawing", small.contentEquals(StudioSamples.picture(64, 40, 0x0000ff, 0x000000, 4)))
        // The file is a well-formed PNG: every chunk carries its length and a matching checksum, and the pixels unpack to the stated size.
        var at = 8
        val kinds = ArrayList<String>()
        var packed = ByteArray(0)
        while (at < small.size) {
            val length = java.nio.ByteBuffer.wrap(small, at, 4).int
            val kind = String(small, at + 4, 4, Charsets.US_ASCII)
            val sum = java.util.zip.CRC32().apply { update(small, at + 4, 4 + length) }
            assertEquals("checksum of $kind", sum.value.toInt(), java.nio.ByteBuffer.wrap(small, at + 8 + length, 4).int)
            if (kind == "IHDR") {
                assertEquals(64, java.nio.ByteBuffer.wrap(small, at + 8, 4).int)
                assertEquals(40, java.nio.ByteBuffer.wrap(small, at + 12, 4).int)
            }
            if (kind == "IDAT") packed = small.copyOfRange(at + 8, at + 8 + length)
            kinds += kind
            at += 12 + length
        }
        assertEquals(listOf("IHDR", "IDAT", "IEND"), kinds)
        assertEquals(small.size, at)
        val unpacker = java.util.zip.Inflater().apply { setInput(packed) }
        val rows = ByteArray(40 * (1 + 64 * 3) + 1)
        assertEquals(40 * (1 + 64 * 3), unpacker.inflate(rows))
        assertTrue(unpacker.finished())
        // Top row is the first colour, the bottom row is darkened ground of the second.
        assertEquals(listOf(0, 0, 0xFC), listOf(rows[1].toInt() and 0xFF, rows[2].toInt() and 0xFF, rows[3].toInt() and 0xFF))
    }

    @Test fun thePagesAreWrittenForPrintingOnTheDesk() {
        val base = "file://" + StudioTestSupport.studioAssets.toURI().rawPath.let { if (it.endsWith("/")) it else "$it/" }
        // A checkout path with unusual characters cannot be a base address; then there is nothing to write here.
        assumeTrue(Regex("file:///[A-Za-z0-9/._~%-]{1,400}/").matches(base))
        output.mkdirs()
        StudioSamples.all.forEach { sample ->
            val page = StudioTestSupport.page(sample, base)
            StudioTestSupport.parse(page.html)
            val file = File(output, sample.template.id + ".html")
            file.writeText(page.html, Charsets.UTF_8)
            assertEquals(page.html, file.readText(Charsets.UTF_8))
            assertTrue(page.html.contains("<base href=\"$base\"/>"))
        }
        assertEquals(StudioTemplate.entries.map { it.id + ".html" }.sorted(), output.list()!!.filter { it.endsWith(".html") }.sorted())
    }
}
