package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.documents.studio.StudioChart.Kind
import at.heinz.deviceai.documents.studio.StudioChart.Series
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class StudioChartSvgTest {
    private fun chart(kind: Kind, categories: List<String>, vararg rows: List<Double?>, unit: String? = null, title: String = "Diagramm") =
        StudioChart(kind, title, categories, rows.mapIndexed { index, values -> Series("Reihe ${index + 1}", values) }, unit)

    private fun names(count: Int) = List(count) { "K${it + 1}" }

    private fun problems(chart: StudioChart) = StudioChartRules.problems(chart)

    private fun assertRefused(chart: StudioChart, part: String) {
        val found = problems(chart)
        assertTrue("expected „$part“, got $found", found.any { part in it })
        assertThrows(IllegalArgumentException::class.java) { StudioChartSvg.draw(chart) }
    }

    /** One drawing, parsed: every mark with its numbers. */
    private class Drawn(val drawing: StudioChartSvg.Drawing) {
        val root: Element = StudioTestSupport.parse(drawing.svg).documentElement
        val all: List<Element> = StudioTestSupport.elements(root)
        val width: Double
        val height: Double
        init {
            val box = root.getAttribute("viewBox").split(' ').map { it.toDouble() }
            assertEquals(listOf(0.0, 0.0), box.take(2))
            width = box[2]; height = box[3]
        }
        fun of(tag: String) = all.filter { it.tagName == tag }
        val fills get() = of("path").filter { it.getAttribute("fill") != "none" }
        val strokes get() = of("path").filter { it.getAttribute("fill") == "none" }
        val texts get() = of("text")
        fun text(kind: String) = texts.filter { it.getAttribute("class") == kind }.map { it.textContent }
        val labels get() = texts.filter { !it.hasAttribute("class") }.map { it.textContent }
    }

    private fun drawn(chart: StudioChart, size: StudioChartSvg.Size = StudioChartSvg.Size.WIDE) = Drawn(StudioChartSvg.draw(chart, size))

    private val number = Regex("-?\\d+(\\.\\d+)?")

    /** Pairs of coordinates of a path. Only M, L, H, V, Q and Z are ever written. */
    private fun points(path: String): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        var x = 0.0
        var y = 0.0
        Regex("([MLHVQZ])([^MLHVQZ]*)").findAll(path).forEach { match ->
            val values = number.findAll(match.groupValues[2]).map { it.value.toDouble() }.toList()
            when (match.groupValues[1]) {
                "M", "L" -> { x = values[0]; y = values[1]; out += x to y }
                "H" -> { x = values[0]; out += x to y }
                "V" -> { y = values[0]; out += x to y }
                "Q" -> { out += values[0] to values[1]; x = values[2]; y = values[3]; out += x to y }
                "Z" -> Unit
                else -> error("unexpected path command")
            }
        }
        return out
    }

    /**
     * Everything a drawing must be whatever the data: well-formed, no script, every number plain and finite, every
     * mark inside the drawing area, text in ink colours only.
     */
    private fun assertSound(drawn: Drawn) {
        val allowedTags = setOf("title", "line", "path", "circle", "rect", "text")
        val inks = setOf(StudioChartSvg.INK, StudioChartSvg.MUTED, StudioChartSvg.SURFACE, "#0b0b0b")
        assertEquals("svg", drawn.root.tagName)
        assertEquals("img", drawn.root.getAttribute("role"))
        assertTrue(drawn.root.getAttribute("aria-label").isNotEmpty())
        assertTrue(drawn.width > 0 && drawn.height > 0)
        fun inside(x: Double, y: Double, what: String) {
            assertTrue("$what: x=$x outside 0..${drawn.width}", x >= -0.01 && x <= drawn.width + 0.01)
            assertTrue("$what: y=$y outside 0..${drawn.height}", y >= -0.01 && y <= drawn.height + 0.01)
        }
        drawn.all.forEach { element ->
            assertTrue("unexpected element ${element.tagName}", element.tagName in allowedTags)
            val attributes = element.attributes
            for (index in 0 until attributes.length) {
                val name = attributes.item(index).nodeName
                val value = attributes.item(index).nodeValue
                assertFalse("event attribute $name", name.startsWith("on"))
                assertFalse("address in $name", name == "href" || name == "style" || "url(" in value)
                if (name in setOf("x", "y", "x1", "y1", "x2", "y2", "cx", "cy", "r", "rx", "width", "height"))
                    assertTrue("$name=$value is not a plain number", number.matches(value))
                if (name == "d") assertTrue("path data $value", Regex("[MLHVQZ0-9.,\\- ]+").matches(value))
            }
            when (element.tagName) {
                "line" -> {
                    inside(element.getAttribute("x1").toDouble(), element.getAttribute("y1").toDouble(), "line")
                    inside(element.getAttribute("x2").toDouble(), element.getAttribute("y2").toDouble(), "line")
                }
                "path" -> points(element.getAttribute("d")).forEach { inside(it.first, it.second, "path") }
                "circle" -> {
                    val r = element.getAttribute("r").toDouble()
                    val cx = element.getAttribute("cx").toDouble()
                    val cy = element.getAttribute("cy").toDouble()
                    inside(cx - r, cy - r, "circle"); inside(cx + r, cy + r, "circle")
                }
                "rect" -> {
                    val x = element.getAttribute("x").toDouble()
                    val y = element.getAttribute("y").toDouble()
                    assertTrue(element.getAttribute("width").toDouble() > 0)
                    inside(x, y, "rect")
                    inside(x + element.getAttribute("width").toDouble(), y + element.getAttribute("height").toDouble(), "rect")
                }
                "text" -> {
                    assertTrue("text in a colour that is not an ink: " + element.getAttribute("fill"), element.getAttribute("fill") in inks)
                    val x = element.getAttribute("x").toDouble()
                    val y = element.getAttribute("y").toDouble()
                    inside(x, y, "text „${element.textContent}“")
                    val size = if (element.getAttribute("class") == "st-share") StudioChartSvg.SHARE_FONT else StudioChartSvg.FONT
                    val wide = StudioChartSvg.textWidth(element.textContent, size)
                    val (from, to) = when (element.getAttribute("text-anchor")) {
                        "start" -> x to x + wide
                        "end" -> x - wide to x
                        else -> x - wide / 2 to x + wide / 2
                    }
                    assertTrue("text „${element.textContent}“ leaves the drawing: $from..$to of ${drawn.width}", from >= -0.5 && to <= drawn.width + 0.5)
                    assertTrue(element.textContent.isNotEmpty())
                }
            }
        }
    }

    // ── Rules ────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aChartNeedsTitleCategoriesAndValues() {
        assertEquals(emptyList<String>(), problems(chart(Kind.COLUMN, names(3), listOf(1.0, 2.0, 3.0))))
        assertRefused(chart(Kind.COLUMN, names(1), listOf(1.0), title = " "), "Der Titel des Diagramms fehlt")
        assertRefused(chart(Kind.COLUMN, names(1), listOf(1.0), title = "t".repeat(StudioChartRules.MAX_TITLE + 1)), "Der Titel des Diagramms ist länger")
        assertRefused(chart(Kind.COLUMN, emptyList(), emptyList()), "braucht mindestens 1 Kategorie")
        assertRefused(chart(Kind.SHARE, names(1), listOf(1.0)), "Ein Anteilsbalken braucht mindestens 2 Teile")
        assertRefused(StudioChart(Kind.LINE, "x", names(2), emptyList()), "keine Datenreihe")
        assertRefused(chart(Kind.LINE, names(3), listOf(1.0, 2.0)), "Die Datenreihe hat 2 Werte, es gibt aber 3 Kategorien")
        assertRefused(chart(Kind.LINE, names(2), listOf(1.0, 2.0), listOf(1.0)), "Datenreihe 2 hat 1 Werte")
        assertRefused(chart(Kind.LINE, names(2), listOf(null, null)), "Die Datenreihe enthält keinen Wert")
        assertRefused(chart(Kind.COLUMN, listOf("A", " "), listOf(1.0, 2.0)), "Eine Kategorie hat keinen Namen")
        assertRefused(chart(Kind.COLUMN, listOf("A", "n".repeat(StudioChartRules.MAX_LABEL + 1)), listOf(1.0, 2.0)), "Ein Kategoriename ist länger")
        assertRefused(chart(Kind.COLUMN, names(1), listOf(1.0), unit = "u".repeat(StudioChartRules.MAX_UNIT + 1)), "Die Einheit ist länger")
        assertRefused(chart(Kind.COLUMN, names(1), listOf(1.0)).copy(note = "n".repeat(StudioChartRules.MAX_NOTE + 1)), "Die Anmerkung zum Diagramm ist länger")
    }

    @Test fun everyKindHasItsOwnBounds() {
        Kind.entries.forEach { kind ->
            val most = StudioChartRules.maxCategories(kind)
            val rows = StudioChartRules.maxSeries(kind)
            val full = StudioChart(kind, "voll", names(most), List(if (kind == Kind.COLUMN) 2 else rows) { Series("R$it", List(most) { 1.0 + it }) })
            assertEquals("$kind at its bounds", emptyList<String>(), problems(full))
            assertRefused(full.copy(categories = names(most + 1), series = full.series.map { it.copy(values = List(most + 1) { 1.0 }) }), "fasst höchstens $most Kategorien")
            assertRefused(full.copy(series = List(rows + 1) { Series("R$it", List(most) { 1.0 }) }), "fasst höchstens $rows Datenreihe")
        }
        // Four rows of columns are allowed, but not with so many categories that the columns become hairs.
        assertRefused(chart(Kind.COLUMN, names(24), List(24) { 1.0 }, List(24) { 1.0 }, List(24) { 1.0 }), "Das wären 72 Säulen")
        assertEquals(emptyList<String>(), problems(chart(Kind.COLUMN, names(12), List(12) { 1.0 }, List(12) { 1.0 }, List(12) { 1.0 }, List(12) { 1.0 })))
    }

    @Test fun valuesMustBeNumbersWithinReach() {
        assertRefused(chart(Kind.COLUMN, names(2), listOf(1.0, Double.NaN)), "der keine Zahl ist")
        assertRefused(chart(Kind.LINE, names(2), listOf(1.0, Double.POSITIVE_INFINITY)), "der keine Zahl ist")
        assertRefused(chart(Kind.BAR, names(2), listOf(1.0, Double.NEGATIVE_INFINITY)), "der keine Zahl ist")
        assertRefused(chart(Kind.COLUMN, names(2), listOf(1.0, 1.1e15)), "jenseits von einer Billiarde")
        assertRefused(chart(Kind.COLUMN, names(2), listOf(1.0, -1.1e15)), "jenseits von einer Billiarde")
        assertRefused(chart(Kind.COLUMN, names(2), listOf(1e-7, -1e-9)), "zu klein für eine lesbare Achse")
        assertRefused(chart(Kind.COLUMN, names(2), listOf(Double.MIN_VALUE, 0.0)), "zu klein für eine lesbare Achse")
        assertEquals(emptyList<String>(), problems(chart(Kind.COLUMN, names(2), listOf(1e15, -1e15))))
        assertEquals(emptyList<String>(), problems(chart(Kind.COLUMN, names(2), listOf(1e-6, 0.0))))
        assertEquals(emptyList<String>(), problems(chart(Kind.COLUMN, names(2), listOf(0.0, 0.0))))
    }

    @Test fun sharesMustBeWholeAndNotNegative() {
        assertRefused(chart(Kind.SHARE, names(3), listOf(1.0, null, 2.0)), "Bei Anteilen braucht jeder Teil einen Wert")
        assertRefused(chart(Kind.SHARE, names(2), listOf(1.0, -2.0)), "Anteile können nicht negativ sein")
        assertRefused(chart(Kind.SHARE, names(2), listOf(0.0, 0.0)), "ergeben zusammen null")
    }

    @Test fun severalRowsNeedNames() {
        val unnamed = StudioChart(Kind.LINE, "x", names(2), listOf(Series("A", listOf(1.0, 2.0)), Series(" ", listOf(1.0, 2.0))))
        assertRefused(unnamed, "braucht jede einen Namen")
        assertEquals(emptyList<String>(), problems(StudioChart(Kind.LINE, "x", names(2), listOf(Series("", listOf(1.0, 2.0))))))
        assertRefused(StudioChart(Kind.LINE, "x", names(2), listOf(Series("n".repeat(StudioChartRules.MAX_LABEL + 1), listOf(1.0, 2.0)))), "Der Name einer Datenreihe ist länger")
    }

    // ── Axis ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theAxisTakesRoundStepsThatEncloseTheData() {
        assertEquals(listOf(0.0, 20.0, 40.0, 60.0, 80.0, 100.0), StudioAxis.of(3.0, 97.0, includeZero = true).ticks)
        assertEquals(listOf("0", "20", "40", "60", "80", "100"), StudioAxis.of(3.0, 97.0, includeZero = true).labels)
        assertEquals(listOf(-10.0, -5.0, 0.0, 5.0, 10.0), StudioAxis.of(-7.0, 9.0, includeZero = true).ticks)
        assertEquals(listOf("\u221210", "\u22125", "0", "5", "10"), StudioAxis.of(-7.0, 9.0, includeZero = true).labels)
        assertEquals(listOf(40.0, 45.0, 50.0, 55.0, 60.0), StudioAxis.of(41.0, 58.0, includeZero = false).ticks)
    }

    @Test fun decimalStepsCarryNoBinaryNoise() {
        val axis = StudioAxis.of(0.0, 0.3, includeZero = true)
        assertEquals(listOf("0", "0,1", "0,2", "0,3"), axis.labels)
        assertEquals(listOf(0.0, 0.1, 0.2, 0.3), axis.ticks)
        assertEquals(listOf("0", "0,05", "0,10", "0,15", "0,20", "0,25"), StudioAxis.of(0.0, 0.21, includeZero = true).labels)
        assertEquals(listOf("0", "0,000002", "0,000004", "0,000006"), StudioAxis.of(0.0, 0.000006, includeZero = true).labels)
    }

    @Test fun largeAxesAreWrittenShortInOneStyle() {
        assertEquals(listOf("0", "5\u00A0Tsd.", "10\u00A0Tsd.", "15\u00A0Tsd."), StudioAxis.of(0.0, 12_500.0, includeZero = true).labels)
        assertEquals(listOf("0", "0,5\u00A0Mio.", "1,0\u00A0Mio.", "1,5\u00A0Mio.", "2,0\u00A0Mio."), StudioAxis.of(0.0, 1_900_000.0, includeZero = true).labels)
        assertEquals(listOf("0", "2\u00A0Mrd.", "4\u00A0Mrd.", "6\u00A0Mrd.", "8\u00A0Mrd."), StudioAxis.of(0.0, 7.5e9, includeZero = true).labels)
        assertEquals("1.000\u00A0Bio.", StudioAxis.of(0.0, 1e15, includeZero = true).labels.last())
        // Below ten thousand the numbers are written out.
        assertEquals(listOf("0", "2.000", "4.000", "6.000", "8.000"), StudioAxis.of(0.0, 7_900.0, includeZero = true).labels)
    }

    @Test fun theShortFormIsOnlyUsedWhereItStillTellsTicksApart() {
        // 1.500.000 … 1.500.040: „1,50 Mio.“ on every tick would say nothing, thousands still do.
        val fine = StudioAxis.of(1_500_000.0, 1_500_040.0, includeZero = false)
        assertEquals(listOf("1.500,00\u00A0Tsd.", "1.500,01\u00A0Tsd.", "1.500,02\u00A0Tsd.", "1.500,03\u00A0Tsd.", "1.500,04\u00A0Tsd."), fine.labels)
        val finer = StudioAxis.of(1_500_000.0, 1_500_004.0, includeZero = false)
        assertEquals(listOf("1.500.000", "1.500.001", "1.500.002", "1.500.003", "1.500.004"), finer.labels)
        val coarse = StudioAxis.of(1_500_000.0, 1_540_000.0, includeZero = false)
        assertEquals(listOf("1,50\u00A0Mio.", "1,51\u00A0Mio.", "1,52\u00A0Mio.", "1,53\u00A0Mio.", "1,54\u00A0Mio."), coarse.labels)
    }

    @Test fun noStepIsFinerThanALabelCanPrint() {
        val tiny = StudioAxis.of(-2.9e-6, -2.27e-6, includeZero = false)
        assertEquals(listOf("\u22120,000003", "\u22120,000002"), tiny.labels)
        val close = StudioAxis.of(5.0000001, 5.0000002, includeZero = false)
        assertEquals(listOf("5,000000", "5,000001"), close.labels)
    }

    @Test fun aFlatRowStillGetsASpan() {
        assertEquals(listOf(0.0, 0.2, 0.4, 0.6, 0.8, 1.0), StudioAxis.of(0.0, 0.0, includeZero = true).ticks)
        val flat = StudioAxis.of(50.0, 50.0, includeZero = false)
        assertTrue(flat.min < 50.0 && flat.max > 50.0)
        val negative = StudioAxis.of(-3.0, -3.0, includeZero = false)
        assertTrue(negative.min < -3.0 && negative.max > -3.0)
    }

    @Test fun theAxisHoldsForEveryMagnitude() {
        // A fixed pseudo-random walk over fifteen orders of magnitude, both signs, with and without the zero line.
        var seed = 20261218L
        fun next(): Double { seed = seed * 6364136223846793005L + 1442695040888963407L; return ((seed ushr 11).toDouble() / (1L shl 53).toDouble()) }
        repeat(4_000) { round ->
            val magnitude = Math.pow(10.0, -6.0 + 21.0 * next())
            val a = (next() * 2 - 1) * magnitude
            val b = (next() * 2 - 1) * magnitude * (if (round % 7 == 0) 1e-3 else 1.0)
            val low = minOf(a, b).coerceIn(-1e15, 1e15)
            val high = maxOf(a, b).coerceIn(-1e15, 1e15)
            val zero = round % 2 == 0
            val axis = StudioAxis.of(low, high, includeZero = zero)
            val what = "axis for $low..$high zero=$zero: ${axis.ticks}"
            assertTrue(what, axis.ticks.size in 2..13)
            assertTrue(what, axis.ticks.zipWithNext().all { (first, second) -> second > first })
            assertTrue(what, axis.min <= low && axis.max >= high)
            if (zero) assertTrue(what, axis.min <= 0.0 && axis.max >= 0.0)
            assertTrue(what, axis.ticks.all { it.isFinite() })
            assertEquals(what, axis.ticks.size, axis.labels.size)
            assertEquals(what, axis.labels.size, axis.labels.toSet().size)
            assertTrue(what, axis.labels.none { "E" in it || it.isEmpty() || it.length > 30 })
            // Even steps: the same distance between all neighbours.
            val steps = axis.ticks.zipWithNext().map { (first, second) -> second - first }
            assertTrue(what, steps.all { abs(it - steps[0]) <= abs(steps[0]) * 1e-9 })
        }
    }

    @Test fun valuesBesideAMarkFollowTheStyleOfTheirAxis() {
        val plain = StudioAxis.of(0.0, 900.0, includeZero = true)
        assertEquals("812,5", plain.valueLabel(812.5, 1))
        assertEquals("\u221240", plain.valueLabel(-40.0, 0))
        assertEquals("0,0", plain.valueLabel(0.0, 1))
        val short = StudioAxis.of(0.0, 2_400_000.0, includeZero = true)
        // The axis reads „0,5 Mio.“, „1,0 Mio.“ …; a value beside a mark is one decimal finer, without trailing zeros.
        assertEquals("1,23\u00A0Mio.", short.valueLabel(1_234_567.0, 0))
        assertEquals("2\u00A0Mio.", short.valueLabel(2_000_000.0, 2))
        assertEquals("0,45\u00A0Mio.", short.valueLabel(450_000.0, 0))
        assertEquals("\u22121,5\u00A0Mio.", short.valueLabel(-1_500_000.0, 0))
        // Nothing is not „0 Mio.“ – and what rounds to nothing in the short form is nothing there, too.
        assertEquals("0", short.valueLabel(0.0, 0))
        assertEquals("0", short.valueLabel(40.0, 0))
        val thousands = StudioAxis.of(0.0, 18_000.0, includeZero = true)
        assertEquals("12,3\u00A0Tsd.", thousands.valueLabel(12_345.0, 0))
    }

    // ── Columns ──────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun columnsStandOnTheZeroLineWithARoundedDataEndOnly() {
        val drawn = drawn(chart(Kind.COLUMN, listOf("Jänner", "Februar", "März"), listOf(40.0, 100.0, 70.0)))
        assertSound(drawn)
        assertEquals(3, drawn.fills.size)
        assertTrue(drawn.fills.all { it.getAttribute("fill") == StudioChartSvg.SERIES[0] })
        val zero = drawn.of("line").single { it.getAttribute("stroke") == StudioChartSvg.AXIS }.getAttribute("y1").toDouble()
        drawn.fills.forEach { path ->
            val data = path.getAttribute("d")
            val all = points(data)
            // First and last point sit on the zero line: a square foot.
            assertEquals(zero, all.first().second, 0.011)
            assertEquals(zero, all.last().second, 0.011)
            assertEquals("two rounded corners at the data end", 2, data.count { it == 'Q' })
            val xs = all.map { it.first }
            assertTrue("a column is never thicker than 24 units", xs.max() - xs.min() <= 24.01)
            assertTrue(all.minOf { it.second } < zero)
        }
        // Heights are proportional to the values.
        val heights = drawn.fills.map { path -> zero - points(path.getAttribute("d")).minOf { it.second } }
        assertEquals(heights[1] * 0.4, heights[0], 0.02)
        assertEquals(heights[1] * 0.7, heights[2], 0.02)
        assertEquals(listOf("40", "100", "70"), drawn.text("st-value"))
        assertEquals(listOf("Jänner", "Februar", "März"), drawn.labels)
        assertEquals(emptyList<StudioChartSvg.LegendEntry>(), drawn.drawing.legend)
    }

    @Test fun rowsOfColumnsKeepTheirColourAndATwoUnitGap() {
        val drawn = drawn(chart(Kind.COLUMN, names(4), listOf(1.0, 2.0, 3.0, 4.0), listOf(4.0, 3.0, 2.0, 1.0), listOf(2.0, 2.0, 2.0, 2.0)))
        assertSound(drawn)
        assertEquals(12, drawn.fills.size)
        assertEquals(List(4) { StudioChartSvg.SERIES.take(3) }.flatten(), drawn.fills.map { it.getAttribute("fill") })
        val first = drawn.fills.take(3).map { path -> points(path.getAttribute("d")).map { it.first } }
        assertEquals(2.0, first[1].min() - first[0].max(), 0.011)
        assertEquals(2.0, first[2].min() - first[1].max(), 0.011)
        assertEquals(listOf("Reihe 1", "Reihe 2", "Reihe 3"), drawn.drawing.legend.map { it.label })
        assertTrue(drawn.drawing.legend.all { it.detail == null })
        assertEquals(StudioChartSvg.SERIES.take(3), drawn.drawing.legend.map { it.color })
        // Several rows: no value on every column.
        assertEquals(emptyList<String>(), drawn.text("st-value"))
    }

    @Test fun aRowKeepsItsColourWhenAnotherRowHasNoValues() {
        val drawn = drawn(chart(Kind.COLUMN, names(2), listOf(1.0, null), listOf(null, 5.0)))
        assertSound(drawn)
        assertEquals(listOf(StudioChartSvg.SERIES[0], StudioChartSvg.SERIES[1]), drawn.fills.map { it.getAttribute("fill") })
    }

    @Test fun negativeColumnsHangBelowTheZeroLine() {
        val drawn = drawn(chart(Kind.COLUMN, names(3), listOf(-20.0, 30.0, -5.0)))
        assertSound(drawn)
        val zero = drawn.of("line").single { it.getAttribute("stroke") == StudioChartSvg.AXIS }.getAttribute("y1").toDouble()
        val ends = drawn.fills.map { path -> points(path.getAttribute("d")).map { it.second } }
        assertTrue(ends[0].max() > zero && ends[0].min() >= zero - 0.011)
        assertTrue(ends[1].min() < zero && ends[1].max() <= zero + 0.011)
        assertTrue(ends[2].max() > zero)
        assertEquals(listOf("\u221220", "30", "\u22125"), drawn.text("st-value"))
    }

    @Test fun missingAndZeroValuesAreNotDrawnAsColumns() {
        val drawn = drawn(chart(Kind.COLUMN, names(4), listOf(5.0, null, 0.0, 2.0)))
        assertSound(drawn)
        assertEquals(2, drawn.fills.size)
        // The zero is a measurement and is printed; the missing value is not.
        assertEquals(listOf("5", "0", "2"), drawn.text("st-value"))
    }

    @Test fun allZeroAndSingleValueColumnsAreDrawable() {
        assertSound(drawn(chart(Kind.COLUMN, names(3), listOf(0.0, 0.0, 0.0))))
        val one = drawn(chart(Kind.COLUMN, names(1), listOf(7.0)))
        assertSound(one)
        assertEquals(1, one.fills.size)
        assertSound(drawn(chart(Kind.COLUMN, names(1), listOf(-7.0))))
    }

    @Test fun extremeColumnValuesStayInsideTheDrawing() {
        listOf(listOf(1e15, -1e15, 5e14), listOf(1e-6, 2e-6, 0.0), listOf(1e15, 1.0, -1.0), listOf(0.1 + 0.2, 0.3, 1.0 / 3.0),
            listOf(999_999.99, 1_000_000.0, 1_000_000.01), listOf(-0.0, 0.0, 1.0)).forEach { values ->
            StudioChartSvg.Size.entries.forEach { size -> assertSound(drawn(chart(Kind.COLUMN, names(3), values, unit = "€"), size)) }
        }
    }

    @Test fun fullAndCrowdedColumnChartsStayReadable() {
        val full = drawn(chart(Kind.COLUMN, List(24) { "Kalenderwoche ${it + 1}" }, List(24) { it * 3.5 }, List(24) { 80.0 - it }))
        assertSound(full)
        assertEquals(47, full.fills.size)
        // 24 long names cannot all be printed; some are skipped, none overlaps.
        assertTrue(full.labels.size in 2..23)
        val compact = drawn(chart(Kind.COLUMN, List(12) { "Kategorie mit langem Namen ${it + 1}" }, List(12) { 1.0 + it }), StudioChartSvg.Size.COMPACT)
        assertSound(compact)
    }

    // ── Lines ────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aLineIsTwoUnitsThinWithRingedMarkers() {
        val drawn = drawn(chart(Kind.LINE, names(5), listOf(10.0, 12.0, 9.0, 15.0, 14.0)))
        assertSound(drawn)
        val line = drawn.strokes.single()
        assertEquals("2", line.getAttribute("stroke-width"))
        assertEquals(StudioChartSvg.SERIES[0], line.getAttribute("stroke"))
        assertEquals(5, points(line.getAttribute("d")).size)
        assertEquals(1, line.getAttribute("d").count { it == 'M' })
        val markers = drawn.of("circle")
        assertEquals(5, markers.size)
        assertTrue(markers.all { it.getAttribute("r") == "4" && it.getAttribute("stroke") == StudioChartSvg.SURFACE && it.getAttribute("stroke-width") == "2" })
        // One row whose end is at the right edge: the last value is named there.
        assertEquals(listOf("14"), drawn.text("st-value"))
    }

    @Test fun aMissingValueBreaksTheLineInsteadOfBridgingIt() {
        val drawn = drawn(chart(Kind.LINE, names(6), listOf(1.0, 2.0, null, 4.0, 5.0, 6.0)))
        assertSound(drawn)
        val data = drawn.strokes.single().getAttribute("d")
        assertEquals(2, data.count { it == 'M' })
        assertEquals(5, points(data).size)
        assertEquals(5, drawn.of("circle").size)
    }

    @Test fun aValueWithoutNeighboursIsStillShownAsAPoint() {
        val drawn = drawn(chart(Kind.LINE, names(5), listOf(1.0, null, 3.0, null, 5.0)))
        assertSound(drawn)
        assertEquals("no stroke can be drawn through single points", 0, drawn.strokes.size)
        assertEquals(3, drawn.of("circle").size)
        val single = drawn(chart(Kind.LINE, names(1), listOf(3.0)))
        assertSound(single)
        assertEquals(1, single.of("circle").size)
    }

    @Test fun manyPointsAreDrawnWithoutAMarkerOnEachOne() {
        val drawn = drawn(chart(Kind.LINE, List(120) { "Tag ${it + 1}" }, List(120) { Math.sin(it / 9.0) * 40 }, List(120) { 20.0 + it / 4.0 }))
        assertSound(drawn)
        assertEquals(2, drawn.strokes.size)
        assertEquals(2, drawn.of("circle").size)
        assertEquals(120, points(drawn.strokes[0].getAttribute("d")).size)
        assertTrue("category names are thinned out", drawn.labels.size in 2..30)
        assertEquals(listOf("Reihe 1", "Reihe 2"), drawn.drawing.legend.map { it.label })
    }

    @Test fun lineRowsKeepTheFixedColourOrder() {
        val rows = Array(6) { row -> List(4) { index -> row * 10.0 + index } }
        val drawn = drawn(chart(Kind.LINE, names(4), *rows))
        assertSound(drawn)
        assertEquals(StudioChartSvg.SERIES.take(6), drawn.strokes.map { it.getAttribute("stroke") })
        assertEquals(StudioChartSvg.SERIES.take(6), drawn.drawing.legend.map { it.color })
    }

    @Test fun endValuesAreOnlyPrintedWhenTheyStayApart() {
        val apart = drawn(chart(Kind.LINE, names(3), listOf(1.0, 2.0, 10.0), listOf(1.0, 2.0, 90.0)))
        assertEquals(listOf("10", "90"), apart.text("st-value"))
        val close = drawn(chart(Kind.LINE, names(3), listOf(1.0, 2.0, 50.0), listOf(1.0, 2.0, 51.0)))
        assertEquals(emptyList<String>(), close.text("st-value"))
        val early = drawn(chart(Kind.LINE, names(3), listOf(1.0, 2.0, null), listOf(1.0, 2.0, 90.0)))
        assertEquals(emptyList<String>(), early.text("st-value"))
        listOf(apart, close, early).forEach(::assertSound)
    }

    @Test fun aLineFarFromZeroDoesNotDragTheZeroLineIn() {
        val far = drawn(chart(Kind.LINE, names(3), listOf(980.0, 1_000.0, 990.0)))
        assertSound(far)
        assertEquals("the axis starts near the data", "980", far.text("st-tick").first())
        val near = drawn(chart(Kind.LINE, names(3), listOf(10.0, 1_000.0, 990.0)))
        assertEquals("0", near.text("st-tick").first())
        val below = drawn(chart(Kind.LINE, names(3), listOf(-980.0, -1_000.0, -990.0)))
        assertSound(below)
        assertFalse("0" in below.text("st-tick"))
    }

    @Test fun extremeLineValuesStayInsideTheDrawing() {
        listOf(listOf(1e15, -1e15, 0.0, null), listOf(1e-6, null, 3e-6, 2e-6), listOf(5.0, 5.0, 5.0, 5.0), listOf(0.0, 0.0, 0.0, 0.0),
            listOf(-3.0, -3.0, null, -3.0), listOf(null, null, null, 2.5)).forEach { values ->
            StudioChartSvg.Size.entries.forEach { size -> assertSound(drawn(chart(Kind.LINE, names(4), values, unit = "°C"), size)) }
        }
    }

    // ── Bars ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun barsNameEveryRowAndItsValue() {
        val drawn = drawn(chart(Kind.BAR, listOf("Heizung", "Warmwasser", "Licht"), listOf(620.0, 240.5, 80.0), unit = "kWh"))
        assertSound(drawn)
        assertEquals(3, drawn.fills.size)
        assertEquals(listOf("Heizung", "Warmwasser", "Licht"), drawn.labels)
        // The unit is named once by the page, not on every bar.
        assertEquals(listOf("620,0", "240,5", "80,0"), drawn.text("st-value"))
        val lengths = drawn.fills.map { path -> points(path.getAttribute("d")).map { it.first }.let { it.max() - it.min() } }
        assertEquals(lengths[0] * 240.5 / 620.0, lengths[1], 0.02)
        assertEquals(lengths[0] * 80.0 / 620.0, lengths[2], 0.02)
        drawn.fills.forEach { path ->
            val ys = points(path.getAttribute("d")).map { it.second }
            assertEquals("bar thickness", 16.0, ys.max() - ys.min(), 0.011)
            assertEquals(2, path.getAttribute("d").count { it == 'Q' })
        }
        // The drawing is as tall as its rows need, not a fixed block.
        assertEquals(4.0 + 3 * 30.0 + 4.0, drawn.height, 0.011)
        assertEquals(emptyList<StudioChartSvg.LegendEntry>(), drawn.drawing.legend)
    }

    @Test fun barsWithNegativeAndMissingValues() {
        val mixed = drawn(chart(Kind.BAR, names(4), listOf(-30.0, 50.0, null, 0.0)))
        assertSound(mixed)
        assertEquals(2, mixed.fills.size)
        assertEquals(listOf("\u221230", "50", "–", "0"), mixed.text("st-value"))
        val below = drawn(chart(Kind.BAR, names(3), listOf(-30.0, null, -5.0)))
        assertSound(below)
        assertEquals(listOf("\u221230", "–", "\u22125"), below.text("st-value"))
        assertSound(drawn(chart(Kind.BAR, names(2), listOf(0.0, 0.0))))
        assertSound(drawn(chart(Kind.BAR, names(1), listOf(1e15), unit = "Stück")))
    }

    @Test fun longBarNamesAreShortenedWithAnEllipsisAndNeverPushTheBarsOut() {
        val long = "Ein außerordentlich langer Kategoriename, der niemals in eine Zeile passt und"
        assertTrue(long.length <= StudioChartRules.MAX_LABEL)
        StudioChartSvg.Size.entries.forEach { size ->
            val drawn = drawn(chart(Kind.BAR, List(20) { "$long ${it % 10}" }, List(20) { 1.0 + it }), size)
            assertSound(drawn)
            assertEquals(20, drawn.fills.size)
            assertTrue(drawn.labels.all { it.endsWith("…") && StudioChartSvg.textWidth(it, StudioChartSvg.FONT) <= drawn.width * 0.36 + 0.01 })
        }
    }

    // ── Shares ───────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun shareSegmentsAreProportionalAndFillTheWholeWidth() {
        val drawn = drawn(chart(Kind.SHARE, listOf("Miete", "Energie", "Sonstiges"), listOf(600.0, 300.0, 100.0), unit = "€"))
        assertSound(drawn)
        val segments = drawn.of("rect")
        assertEquals(3, segments.size)
        assertEquals(StudioChartSvg.SERIES.take(3), segments.map { it.getAttribute("fill") })
        val widths = segments.map { it.getAttribute("width").toDouble() }
        assertEquals(drawn.width, widths.sum() + 2 * 2.0, 0.05)
        assertEquals(widths[0] / 2, widths[1], 0.02)
        assertEquals(widths[0] / 6, widths[2], 0.02)
        // A two-unit gap of paper between neighbours.
        val starts = segments.map { it.getAttribute("x").toDouble() }
        assertEquals(2.0, starts[1] - (starts[0] + widths[0]), 0.011)
        assertEquals(2.0, starts[2] - (starts[1] + widths[1]), 0.011)
        assertEquals(listOf("60\u00A0%", "30\u00A0%", "10\u00A0%"), drawn.text("st-share"))
        assertEquals(listOf("Miete", "Energie", "Sonstiges"), drawn.drawing.legend.map { it.label })
        assertEquals(listOf("600\u00A0€ · 60\u00A0%", "300\u00A0€ · 30\u00A0%", "100\u00A0€ · 10\u00A0%"), drawn.drawing.legend.map { it.detail })
        assertEquals(StudioChartSvg.SERIES.take(3), drawn.drawing.legend.map { it.color })
    }

    @Test fun aShareTooNarrowForItsLabelIsNamedInTheLegendInstead() {
        val drawn = drawn(chart(Kind.SHARE, listOf("Groß", "Klein", "Winzig", "Nichts"), listOf(970.0, 27.0, 3.0, 0.0)))
        assertSound(drawn)
        assertEquals(3, drawn.of("rect").size)
        assertEquals(listOf("97\u00A0%"), drawn.text("st-share"))
        assertEquals(listOf("Groß", "Klein", "Winzig", "Nichts"), drawn.drawing.legend.map { it.label })
        assertEquals(listOf("970 · 97\u00A0%", "27 · 3\u00A0%", "3 · <\u00A01\u00A0%", "0 · 0\u00A0%"), drawn.drawing.legend.map { it.detail })
    }

    @Test fun aPartAboveZeroIsNeverThinnerThanAVisibleSliver() {
        val drawn = drawn(chart(Kind.SHARE, names(3), listOf(1e15, 1.0, 0.0)))
        assertSound(drawn)
        val widths = drawn.of("rect").map { it.getAttribute("width").toDouble() }
        assertEquals(2, widths.size)
        assertEquals(StudioChartSvg.MIN_PART, widths[1], 0.011)
        assertEquals(drawn.width, widths.sum() + 2.0, 0.05)
        assertEquals(listOf(100.0, 0.0, 0.0), StudioChartSvg.shareWidths(listOf(5.0, 0.0, 0.0), 100.0))
        assertEquals(listOf(50.0, 25.0, 25.0), StudioChartSvg.shareWidths(listOf(2.0, 1.0, 1.0), 100.0))
        val slivers = StudioChartSvg.shareWidths(listOf(1000.0, 1.0, 1.0, 998.0), 500.0)
        assertEquals(500.0, slivers.sum(), 1e-9)
        assertEquals(listOf(3.0, 3.0), slivers.subList(1, 3))
        assertEquals(slivers[0] / 1000.0, slivers[3] / 998.0, 1e-9)
        // The legend still names the true share.
        assertEquals("1 · <\u00A01\u00A0%", drawn.drawing.legend[1].detail)
    }

    @Test fun theLabelInsideTheLightSegmentIsDark() {
        val drawn = drawn(chart(Kind.SHARE, names(6), listOf(1.0, 1.0, 1.0, 1.0, 1.0, 1.0)))
        assertSound(drawn)
        val inks = drawn.texts.filter { it.getAttribute("class") == "st-share" }.map { it.getAttribute("fill") }
        assertEquals(listOf("#ffffff", "#ffffff", "#ffffff", "#0b0b0b", "#ffffff", "#ffffff"), inks)
        assertEquals("#0b0b0b", StudioChartSvg.inkOn(3))
    }

    @Test fun wholePercentagesAlwaysAddUpToOneHundred() {
        assertEquals(listOf(34, 33, 33), StudioChartSvg.percentages(listOf(1.0, 1.0, 1.0)))
        assertEquals(listOf(1, 99), StudioChartSvg.percentages(listOf(0.5, 99.5)))
        assertEquals(listOf(0, 100), StudioChartSvg.percentages(listOf(1e-9, 1.0)))
        assertEquals(listOf(100, 0, 0), StudioChartSvg.percentages(listOf(5.0, 0.0, 0.0)))
        assertEquals(listOf(17, 17, 17, 17, 16, 16), StudioChartSvg.percentages(List(6) { 1.0 }))
        var seed = 99L
        fun next(): Double { seed = seed * 6364136223846793005L + 1442695040888963407L; return ((seed ushr 11).toDouble() / (1L shl 53).toDouble()) }
        repeat(2_000) {
            val values = List(2 + (next() * 5).toInt()) { if (next() < 0.15) 0.0 else next() * Math.pow(10.0, next() * 12) }
            if (values.sum() > 0) {
                val shares = StudioChartSvg.percentages(values)
                assertEquals("$values → $shares", 100, shares.sum())
                assertTrue(shares.all { it in 0..100 })
                values.forEachIndexed { index, value -> if (value == 0.0) assertEquals(0, shares[index]) }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { StudioChartSvg.percentages(listOf(0.0, 0.0)) }
        assertThrows(IllegalArgumentException::class.java) { StudioChartSvg.percentages(listOf(1.0, -1.0)) }
    }

    @Test fun extremeSharesStayInsideTheDrawing() {
        listOf(listOf(1e15, 1.0), listOf(1e-6, 1e-6), listOf(1.0, 0.0), listOf(0.0, 3.0, 0.0, 0.0, 0.0, 1e-3)).forEach { values ->
            StudioChartSvg.Size.entries.forEach { size -> assertSound(drawn(chart(Kind.SHARE, names(values.size), values), size)) }
        }
    }

    // ── Hostile text, determinism, estimates ─────────────────────────────────────────────────────────────────────

    @Test fun hostileNamesStayTextInEveryKindOfChart() {
        StudioTestSupport.HOSTILE.forEach { hostile ->
            val name = hostile.take(StudioChartRules.MAX_LABEL)
            if (StudioMarkup.clean(name).isEmpty()) return@forEach
            Kind.entries.forEach { kind ->
                val rows = if (kind == Kind.COLUMN || kind == Kind.LINE) 2 else 1
                val chart = StudioChart(kind, name, listOf(name, "$name 2"), List(rows) { Series(name, listOf(3.0, 4.0)) }, unit = name.take(StudioChartRules.MAX_UNIT))
                val drawn = drawn(chart)
                assertSound(drawn)
                assertTrue(drawn.root.getAttribute("aria-label").startsWith(StudioMarkup.clean(name)))
                drawn.drawing.legend.forEach { entry -> assertTrue(Regex("#[0-9a-f]{6}").matches(entry.color)) }
            }
        }
    }

    @Test fun everySizeHasItsOwnDrawingArea() {
        val chart = chart(Kind.COLUMN, names(4), listOf(4.0, 3.0, 2.0, 1.0))
        assertEquals(listOf(720.0 to 330.0, 520.0 to 310.0, 900.0 to 280.0), StudioChartSvg.Size.entries.map { size -> drawn(chart, size).let { it.width to it.height } })
        // The type size in the drawing is the one the sheet sets for it.
        val sheet = StudioTestSupport.asset("continuum-documents/studio-base.css")
        assertTrue(sheet.contains(".st-chart-svg text { font-family: var(--st-text-font); font-size: ${StudioChartSvg.FONT.toInt()}px; }"))
        assertTrue(sheet.contains("font-size: ${StudioChartSvg.SHARE_FONT.toInt()}px; font-weight: 700; }"))
    }

    @Test fun theSameChartGivesTheSameDrawing() {
        Kind.entries.forEach { kind ->
            val chart = chart(kind, names(4), listOf(4.0, 3.0, 2.0, 1.0), unit = "t")
            assertEquals(StudioChartSvg.draw(chart).svg, StudioChartSvg.draw(chart).svg)
            assertFalse("no exponent ever reaches the drawing", Regex("\\dE[+-]?\\d").containsMatchIn(StudioChartSvg.draw(chart).svg))
        }
    }

    @Test fun theDescriptionNamesKindAndSize() {
        assertEquals("Verbrauch – Säulendiagramm, 3 Kategorien, 2 Datenreihen",
            drawn(chart(Kind.COLUMN, names(3), listOf(1.0, 2.0, 3.0), listOf(1.0, 2.0, 3.0), title = "Verbrauch")).root.getAttribute("aria-label"))
        assertEquals("Kosten – Anteilsbalken, 2 Teile", drawn(chart(Kind.SHARE, names(2), listOf(1.0, 2.0), title = "Kosten")).root.getAttribute("aria-label"))
        val title = drawn(chart(Kind.BAR, names(2), listOf(1.0, 2.0), title = "Rang")).of("title").single()
        assertEquals("Rang – Balkendiagramm, 2 Kategorien", title.textContent)
    }

    @Test fun shorteningKeepsWholeCharactersAndTheGivenRoom() {
        assertEquals("kurz", StudioChartSvg.fit("kurz", 100.0, 11.0))
        val cut = StudioChartSvg.fit("Ein ziemlich langer Name", 60.0, 11.0)
        assertTrue(cut.endsWith("…") && cut.length > 3 && StudioChartSvg.textWidth(cut, 11.0) <= 60.0)
        assertFalse("no blank before the ellipsis", cut.endsWith(" …"))
        val faces = "😀".repeat(30)
        val shortened = StudioChartSvg.fit(faces, 50.0, 11.0)
        assertTrue(shortened.endsWith("…"))
        assertEquals("no half character", StudioMarkup.clean(shortened), shortened)
        assertEquals("…", StudioChartSvg.fit("breit", 1.0, 11.0))
        assertEquals(0.0, StudioChartSvg.textWidth("", 11.0), 0.0)
        assertTrue(StudioChartSvg.textWidth("WWW", 11.0) > StudioChartSvg.textWidth("iii", 11.0))
    }

    @Test fun thePaletteIsFixedAndHoldsNoDuplicate() {
        assertEquals(listOf("#257de0", "#f47230", "#00b894", "#f2a600", "#ee7fac", "#008a17", "#6a4ce2", "#ec4647"), StudioChartSvg.SERIES)
        assertEquals(8, StudioChartSvg.SERIES.toSet().size)
        // No kind may ask for more rows or parts than there are colours.
        Kind.entries.forEach { kind -> assertTrue(StudioChartRules.maxSeries(kind) <= StudioChartSvg.SERIES.size) }
        assertTrue(StudioChartRules.maxCategories(Kind.SHARE) <= StudioChartSvg.SERIES.size)
    }
}
