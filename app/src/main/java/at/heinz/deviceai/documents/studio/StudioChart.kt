package at.heinz.deviceai.documents.studio

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * A chart as data: what is compared ([categories]), the measured rows ([series]) and the unit. null is a missing
 * measurement – it is left out, never drawn as zero. The form follows the job of the data:
 * [Kind.COLUMN] compares amounts side by side, [Kind.BAR] ranks one row with long names, [Kind.LINE] shows a course
 * over an ordered axis, [Kind.SHARE] splits one whole into at most six parts (a segmented bar instead of a pie,
 * because lengths on one line are read more exactly than angles).
 */
internal data class StudioChart(
    val kind: Kind,
    val title: String,
    val categories: List<String>,
    val series: List<Series>,
    val unit: String? = null,
    /** Printed under the chart, e.g. where the numbers are from. */
    val note: String? = null
) {
    enum class Kind(val label: String) {
        COLUMN("Säulendiagramm"), BAR("Balkendiagramm"), LINE("Liniendiagramm"), SHARE("Anteilsbalken")
    }

    data class Series(val name: String, val values: List<Double?>)
}

/** What a chart may hold so that it stays readable on a page; a chart outside these bounds is refused with the reason. */
internal object StudioChartRules {
    const val MAX_TITLE = 160
    const val MAX_LABEL = 80
    const val MAX_UNIT = 12
    const val MAX_NOTE = 300
    const val MAX_VALUE = 1e15
    /** Below this the axis could only print zeros; the caller has to choose a smaller unit. */
    const val MIN_VISIBLE = 1e-6
    const val MAX_COLUMNS_DRAWN = 48

    fun maxCategories(kind: StudioChart.Kind): Int = when (kind) {
        StudioChart.Kind.COLUMN -> 24
        StudioChart.Kind.BAR -> 20
        StudioChart.Kind.LINE -> 120
        StudioChart.Kind.SHARE -> 6
    }

    fun maxSeries(kind: StudioChart.Kind): Int = when (kind) {
        StudioChart.Kind.COLUMN -> 4
        StudioChart.Kind.LINE -> 6
        StudioChart.Kind.BAR, StudioChart.Kind.SHARE -> 1
    }

    fun problems(chart: StudioChart): List<String> {
        val found = ArrayList<String>()
        fun blank(value: String) = StudioMarkup.clean(value).isEmpty()
        if (blank(chart.title)) found += "Der Titel des Diagramms fehlt."
        if (chart.title.length > MAX_TITLE) found += "Der Titel des Diagramms ist länger als $MAX_TITLE Zeichen."
        chart.unit?.let { if (it.length > MAX_UNIT) found += "Die Einheit ist länger als $MAX_UNIT Zeichen." }
        chart.note?.let { if (it.length > MAX_NOTE) found += "Die Anmerkung zum Diagramm ist länger als $MAX_NOTE Zeichen." }
        val categories = chart.categories.size
        val least = if (chart.kind == StudioChart.Kind.SHARE) 2 else 1
        if (categories < least) found += "Ein ${chart.kind.label} braucht mindestens $least ${if (least == 1) "Kategorie" else "Teile"}."
        if (categories > maxCategories(chart.kind)) {
            found += "Ein ${chart.kind.label} fasst höchstens ${maxCategories(chart.kind)} Kategorien, angegeben sind $categories."
            return found
        }
        if (chart.categories.any { blank(it) }) found += "Eine Kategorie hat keinen Namen."
        if (chart.categories.any { it.length > MAX_LABEL }) found += "Ein Kategoriename ist länger als $MAX_LABEL Zeichen."
        if (chart.series.isEmpty()) { found += "Das Diagramm hat keine Datenreihe."; return found }
        if (chart.series.size > maxSeries(chart.kind)) {
            found += "Ein ${chart.kind.label} fasst höchstens ${maxSeries(chart.kind)} ${if (maxSeries(chart.kind) == 1) "Datenreihe" else "Datenreihen"}, angegeben sind ${chart.series.size}."
            return found
        }
        if (chart.series.size > 1 && chart.series.any { blank(it.name) }) found += "Bei mehreren Datenreihen braucht jede einen Namen."
        if (chart.series.any { it.name.length > MAX_LABEL }) found += "Der Name einer Datenreihe ist länger als $MAX_LABEL Zeichen."
        if (chart.kind == StudioChart.Kind.COLUMN && categories * chart.series.size > MAX_COLUMNS_DRAWN)
            found += "Das wären ${categories * chart.series.size} Säulen; lesbar bleiben höchstens $MAX_COLUMNS_DRAWN."
        var visible = 0.0
        chart.series.forEachIndexed { index, series ->
            val which = if (chart.series.size == 1) "Die Datenreihe" else "Datenreihe ${index + 1}"
            if (series.values.size != categories) {
                found += "$which hat ${series.values.size} Werte, es gibt aber $categories Kategorien."
                return@forEachIndexed
            }
            val present = series.values.filterNotNull()
            if (present.isEmpty()) found += "$which enthält keinen Wert."
            if (present.any { !it.isFinite() }) { found += "$which enthält einen Wert, der keine Zahl ist."; return@forEachIndexed }
            if (present.any { abs(it) > MAX_VALUE }) found += "$which enthält einen Wert jenseits von einer Billiarde."
            present.forEach { visible = max(visible, abs(it)) }
            if (chart.kind == StudioChart.Kind.SHARE) {
                if (series.values.any { it == null }) found += "Bei Anteilen braucht jeder Teil einen Wert."
                if (present.any { it < 0 }) found += "Anteile können nicht negativ sein."
                if (present.none { it > 0 }) found += "Die Teile ergeben zusammen null; es gibt nichts aufzuteilen."
            }
        }
        if (visible > 0.0 && visible < MIN_VISIBLE) found += "Die Werte sind zu klein für eine lesbare Achse; bitte in einer kleineren Einheit angeben."
        return found
    }
}

/**
 * A value axis with round steps (1, 2 or 5 times a power of ten) that encloses the data. The ticks are computed with
 * decimal arithmetic, so 0.1 + 0.2 never shows up as 0.30000000000000004 on a page. From ten thousand upwards the
 * whole axis is written short („20 Tsd.“, „1,5 Mio.“), one style per axis – but only as long as the short form
 * still tells neighbouring ticks apart with two decimals. No step is finer than a millionth, the finest a label can
 * print, so two ticks never carry the same label.
 */
internal class StudioAxis private constructor(val ticks: List<Double>, val labels: List<String>,
                                              private val divisor: BigDecimal, private val suffix: String,
                                              private val shortDecimals: Int) {
    val min: Double get() = ticks.first()
    val max: Double get() = ticks.last()

    /**
     * [value] as printed beside a mark: written out with [decimals] where the axis is written out, short like the
     * axis where the axis is short – then one decimal finer than the axis, without trailing zeros. The unit is not
     * repeated on every mark; the page names it once beside the title of the chart.
     */
    fun valueLabel(value: Double, decimals: Int): String {
        if (suffix.isEmpty()) return StudioNumbers.format(value, decimals)
        val scaled = BigDecimal.valueOf(value).divide(divisor, min(shortDecimals + 1, 3), RoundingMode.HALF_UP).stripTrailingZeros()
        return if (scaled.signum() == 0) "0" else StudioNumbers.format(scaled.toDouble(), max(0, scaled.scale())) + suffix
    }

    companion object {
        fun of(dataMin: Double, dataMax: Double, includeZero: Boolean, target: Int = 5): StudioAxis {
            require(dataMin.isFinite() && dataMax.isFinite() && dataMin <= dataMax && target >= 3)
            var low = dataMin
            var high = dataMax
            if (includeZero) { low = min(low, 0.0); high = max(high, 0.0) }
            // A flat row still needs a span to be drawn in.
            if (high - low <= 1e-9 * max(1.0, max(abs(high), abs(low)))) {
                if (low == 0.0 && high == 0.0) high = 1.0 else {
                    val pad = max(abs(low), abs(high)) * 0.1
                    low -= pad
                    high += pad
                }
            }
            val rough = (high - low) / (target - 1)
            val unit = BigDecimal.ONE.scaleByPowerOfTen(floor(log10(rough)).toInt())
            val fraction = BigDecimal.valueOf(rough).divide(unit, 6, RoundingMode.HALF_UP).toDouble()
            // The round number nearest to the rough step, not the next one above it: more, finer ticks.
            val factor = when {
                fraction < 1.5 -> 1
                fraction < 3.0 -> 2
                fraction < 7.0 -> 5
                else -> 10
            }
            val step = unit.multiply(BigDecimal(factor)).max(FINEST_STEP)
            val first = BigDecimal.valueOf(low).divide(step, 0, RoundingMode.FLOOR).toBigInteger()
            val last = BigDecimal.valueOf(high).divide(step, 0, RoundingMode.CEILING).toBigInteger()
            val count = last.subtract(first).toInt()
            check(count in 1..MAX_STEPS) { "axis with $count steps" }
            val exact = (0..count).map { step.multiply(BigDecimal(first.add(BigInteger.valueOf(it.toLong())))) }
            val reach = exact.maxOf { it.abs() }
            val short = SHORT_FORMS.firstOrNull { reach >= it.from && step >= it.divisor.movePointLeft(2) }
            val divisor = short?.divisor ?: BigDecimal.ONE
            val suffix = short?.suffix.orEmpty()
            val shown = exact.map { it.divide(divisor) }
            val decimals = shown.maxOf { max(0, it.stripTrailingZeros().scale()) }.coerceAtMost(StudioNumbers.MAX_DECIMALS)
            val labels = shown.map { if (it.signum() == 0) "0" else StudioNumbers.format(it.toDouble(), decimals) + suffix }
            return StudioAxis(exact.map { it.toDouble() }, labels, divisor, suffix, decimals)
        }

        private class ShortForm(val from: BigDecimal, val divisor: BigDecimal, val suffix: String)

        private val SHORT_FORMS = listOf(
            ShortForm(BigDecimal("1e12"), BigDecimal("1e12"), "\u00A0Bio."),
            ShortForm(BigDecimal("1e9"), BigDecimal("1e9"), "\u00A0Mrd."),
            ShortForm(BigDecimal("1e6"), BigDecimal("1e6"), "\u00A0Mio."),
            ShortForm(BigDecimal("1e4"), BigDecimal("1e3"), "\u00A0Tsd."))
        private val FINEST_STEP = BigDecimal("0.000001")
        private const val MAX_STEPS = 12
    }
}

/**
 * Draws a [StudioChart] as SVG: vector marks, text as text, nothing rasterised and no script. The look is fixed by a
 * few rules that keep a chart quiet – thin marks (a bar never thicker than 24 units), a data end rounded by 4 and a
 * square foot on the baseline, 2-unit lines, hairline grid, a 2-unit gap between neighbours, values only where they
 * fit and only for a single row, text in ink colours and never in the colour of a row. The eight row colours are a
 * fixed order whose neighbours stay apart for colour-blind readers; a row keeps its colour whatever else is shown.
 * Text widths are estimated (there are no font metrics on the JVM), on the generous side.
 */
internal object StudioChartSvg {
    /** The drawing area in SVG units; the page scales it to the column it stands in. */
    enum class Size(val width: Int, val height: Int) {
        /** The full text width of an A4 page. */
        WIDE(720, 330),
        /** Beside text, e.g. in the right half of a slide. */
        COMPACT(520, 310),
        /** The full width of a 16:9 slide: flat, so that title, legend and note fit on the slide with it. */
        SLIDE(900, 280)
    }

    /** [detail] is what belongs to the name but is no name: the amount and share of a part. */
    data class LegendEntry(val color: String, val label: String, val detail: String? = null)

    /** [legend] is printed by the page beside the drawing, where long names can wrap. */
    class Drawing(val svg: String, val legend: List<LegendEntry>)

    val SERIES: List<String> = listOf("#257de0", "#f47230", "#00b894", "#f2a600", "#ee7fac", "#008a17", "#6a4ce2", "#ec4647")
    const val INK = "#191919"
    const val MUTED = "#666666"
    const val GRID = "#e7e7e7"
    const val AXIS = "#c2c2c2"
    const val SURFACE = "#ffffff"
    /** The colour of a label that stands inside a fill: white, near-black on the one light fill (yellow). */
    fun inkOn(slot: Int): String = if (slot == 3) "#0b0b0b" else SURFACE

    /** The type size in drawing units; the sheet sets the same number for the text of a drawing. */
    const val FONT = 12.0
    const val SHARE_FONT = 13.0
    private const val LINE_HEIGHT = 15.0
    private const val MAX_BAR = 24.0
    private const val GAP = 2.0
    private const val RADIUS = 4.0
    /** The thinnest part of a share bar that is still seen on paper. */
    const val MIN_PART = 3.0

    fun draw(chart: StudioChart, size: Size = Size.WIDE): Drawing {
        val problems = StudioChartRules.problems(chart)
        require(problems.isEmpty()) { "chart breaks its rules: " + problems.first() }
        return when (chart.kind) {
            StudioChart.Kind.COLUMN -> column(chart, size)
            StudioChart.Kind.BAR -> bar(chart, size)
            StudioChart.Kind.LINE -> line(chart, size)
            StudioChart.Kind.SHARE -> share(chart, size)
        }
    }

    // ── Column ───────────────────────────────────────────────────────────────────────────────────────────────────

    private fun column(chart: StudioChart, size: Size): Drawing {
        val width = size.width.toDouble()
        val height = size.height.toDouble()
        val values = chart.series.flatMap { it.values.filterNotNull() }
        val axis = StudioAxis.of(values.min(), values.max(), includeZero = true)
        val count = chart.categories.size
        val rows = chart.series.size
        val left = max(28.0, axis.labels.maxOf { textWidth(it, FONT) } + 14.0)
        val right = 8.0
        val band = (width - left - right) / count
        val names = categoryLabels(chart.categories.map { StudioMarkup.clean(it) }, band)
        val decimals = StudioNumbers.decimalsFor(values)
        val caps = if (rows == 1 && count <= 12) chart.series[0].values.map { it?.let { value -> axis.valueLabel(value, decimals) } } else null
        val showCaps = caps != null && caps.all { it == null || textWidth(it, FONT) <= band - 4.0 }
        val below = if (showCaps && values.any { it < 0 }) 16.0 else 0.0
        val top = 22.0
        val bottom = 10.0 + below + names.maxOf { it?.size ?: 0 } * LINE_HEIGHT
        val ground = height - bottom
        fun y(value: Double) = ground - (value - axis.min) / (axis.max - axis.min) * (ground - top)

        val svg = Svg(width, height, describe(chart))
        grid(svg, axis, left, width - right, ::y)
        val group = min(band * 0.72, rows * MAX_BAR + (rows - 1) * GAP)
        val thickness = (group - (rows - 1) * GAP) / rows
        for (index in 0 until count) {
            val start = left + band * index + (band - group) / 2
            for (row in 0 until rows) {
                val value = chart.series[row].values[index] ?: continue
                val x = start + row * (thickness + GAP)
                if (value != 0.0) svg.path(columnPath(x, thickness, y(0.0), y(value)), SERIES[row])
                if (showCaps) svg.text(x + thickness / 2, if (value >= 0) y(value) - 6.0 else y(value) + 15.0,
                    caps[index]!!, "middle", INK, "st-value")
            }
            names[index]?.forEachIndexed { line, text ->
                svg.centered(left + band * index + band / 2, ground + below + 17.0 + line * LINE_HEIGHT, text, MUTED)
            }
        }
        return Drawing(svg.finish(), legend(chart))
    }

    // ── Line ─────────────────────────────────────────────────────────────────────────────────────────────────────

    private fun line(chart: StudioChart, size: Size): Drawing {
        val width = size.width.toDouble()
        val height = size.height.toDouble()
        val values = chart.series.flatMap { it.values.filterNotNull() }
        val low = values.min()
        val high = values.max()
        // The zero line belongs to the picture unless all values sit far away from it on one side.
        val farAbove = low > 0 && low > high * 0.5
        val farBelow = high < 0 && high < low * 0.5
        val axis = StudioAxis.of(low, high, includeZero = !farAbove && !farBelow)
        val count = chart.categories.size
        val rows = chart.series.size
        val top = 14.0
        val ground = height - (10.0 + LINE_HEIGHT)
        fun y(value: Double) = ground - (value - axis.min) / (axis.max - axis.min) * (ground - top)

        val decimals = StudioNumbers.decimalsFor(values)
        val ends = chart.series.map { series -> series.values.indexOfLast { it != null } }
        val endTexts = chart.series.mapIndexed { row, series -> axis.valueLabel(series.values[ends[row]]!!, decimals) }
        // Values at the line ends only when every line reaches the right edge and the labels stay apart.
        val endHeights = chart.series.mapIndexed { row, series -> y(series.values[ends[row]]!!) }.sorted()
        val showEnds = rows <= 4 && ends.all { it == count - 1 } &&
            endHeights.zipWithNext().all { (upper, lower) -> lower - upper >= 14.0 }
        val left = max(28.0, axis.labels.maxOf { textWidth(it, FONT) } + 14.0)
        val right = if (showEnds) endTexts.maxOf { textWidth(it, FONT) } + 16.0 else 12.0
        val inset = 6.0
        val span = width - left - right - 2 * inset
        val xs = List(count) { index -> if (count == 1) left + inset + span / 2 else left + inset + span * index / (count - 1) }

        val svg = Svg(width, height, describe(chart))
        grid(svg, axis, left, width - right, ::y)
        val pitch = if (count > 1) xs[1] - xs[0] else span
        val names = chart.categories.map { StudioMarkup.clean(it) }
        val widest = min(names.maxOf { textWidth(it, FONT) }, 110.0)
        var stride = 1
        while (stride < count && pitch * stride < widest + 12.0) stride++
        names.forEachIndexed { index, name ->
            if (index % stride == 0) svg.centered(xs[index], ground + 17.0, fit(name, max(pitch * stride - 12.0, 30.0), FONT), MUTED)
        }
        chart.series.forEachIndexed { row, series ->
            val path = StringBuilder()
            var open = false
            val lonely = ArrayList<Int>()
            series.values.forEachIndexed { index, value ->
                if (value == null) { open = false; return@forEachIndexed }
                val alone = series.values.getOrNull(index - 1) == null && series.values.getOrNull(index + 1) == null
                if (alone) { lonely += index; open = false; return@forEachIndexed }
                path.append(if (open) " L" else if (path.isEmpty()) "M" else " M")
                    .append(StudioNumbers.coordinate(xs[index])).append(',').append(StudioNumbers.coordinate(y(value)))
                open = true
            }
            if (path.isNotEmpty()) svg.stroke(path.toString(), SERIES[row])
            val marked = if (count <= 16) series.values.indices.filter { series.values[it] != null } else (lonely + ends[row]).distinct()
            marked.forEach { index -> svg.marker(xs[index], y(series.values[index]!!), SERIES[row]) }
            if (showEnds) svg.text(xs[ends[row]] + 9.0, y(series.values[ends[row]]!!) + 4.0, endTexts[row], "start", INK, "st-value")
        }
        return Drawing(svg.finish(), legend(chart))
    }

    // ── Bar (one ranked row, names on the left) ──────────────────────────────────────────────────────────────────

    private fun bar(chart: StudioChart, size: Size): Drawing {
        val width = size.width.toDouble()
        val values = chart.series[0].values
        val present = values.filterNotNull()
        val low = min(0.0, present.min())
        val high = max(0.0, present.max())
        val span = if (high == low) 1.0 else high - low
        val axis = StudioAxis.of(low, high, includeZero = true)
        val decimals = StudioNumbers.decimalsFor(present)
        val texts = values.map { it?.let { value -> axis.valueLabel(value, decimals) } ?: "–" }
        val names = chart.categories.map { StudioMarkup.clean(it) }
        val nameRoom = min(names.maxOf { textWidth(it, FONT) }, width * 0.36)
        val valueRoom = texts.maxOf { textWidth(it, FONT) } + 10.0
        val x0 = nameRoom + 12.0 + (if (low < 0) valueRoom else 0.0)
        val x1 = width - (if (high > 0 || low == 0.0) valueRoom else 4.0)
        fun x(value: Double) = x0 + (value - low) / span * (x1 - x0)
        val rowHeight = 30.0
        val top = 4.0
        val height = top + values.size * rowHeight + 4.0
        val thickness = 16.0

        val svg = Svg(width, height, describe(chart))
        svg.rule(x(0.0), top, x(0.0), height - 4.0, AXIS)
        values.forEachIndexed { index, value ->
            val middle = top + index * rowHeight + rowHeight / 2
            svg.text(0.0, middle + 4.0, fit(names[index], nameRoom, FONT), "start", INK, null)
            if (value == null) {
                if (high > 0 || low == 0.0) svg.text(x(0.0) + 6.0, middle + 4.0, texts[index], "start", MUTED, "st-value")
                else svg.text(x(0.0) - 6.0, middle + 4.0, texts[index], "end", MUTED, "st-value")
                return@forEachIndexed
            }
            if (value != 0.0) svg.path(barPath(middle - thickness / 2, thickness, x(0.0), x(value)), SERIES[0])
            if (value >= 0) svg.text(x(value) + 6.0, middle + 4.0, texts[index], "start", INK, "st-value")
            else svg.text(x(value) - 6.0, middle + 4.0, texts[index], "end", INK, "st-value")
        }
        return Drawing(svg.finish(), emptyList())
    }

    // ── Share (one whole in parts) ───────────────────────────────────────────────────────────────────────────────

    private fun share(chart: StudioChart, size: Size): Drawing {
        val width = size.width.toDouble()
        val height = 40.0
        val values = chart.series[0].values.map { it!! }
        val shares = percentages(values)
        val drawn = values.indices.filter { values[it] > 0 }
        val parts = shareWidths(values, width - (drawn.size - 1) * GAP)
        val decimals = StudioNumbers.decimalsFor(values)
        val unit = chart.unit?.let { StudioMarkup.clean(it) }.orEmpty()
        val svg = Svg(width, height, describe(chart))
        val legend = ArrayList<LegendEntry>()
        var x = 0.0
        values.forEachIndexed { index, value ->
            val shareText = when {
                value <= 0 -> "0\u00A0%"
                shares[index] == 0 -> "<\u00A01\u00A0%"
                else -> "${shares[index]}\u00A0%"
            }
            if (value > 0) {
                val part = parts[index]
                svg.block(x, 6.0, part, 28.0, min(RADIUS, part / 2), SERIES[index])
                if (textWidth(shareText, SHARE_FONT) + 16.0 <= part) svg.text(x + 8.0, 24.7, shareText, "start", inkOn(index), "st-share")
                x += part + GAP
            }
            // Every part is named with amount and share, whether or not its share also fits into the bar.
            val amount = StudioNumbers.format(value, decimals) + (if (unit.isEmpty()) "" else "\u00A0$unit")
            legend += LegendEntry(SERIES[index], StudioMarkup.clean(chart.categories[index]), "$amount · $shareText")
        }
        return Drawing(svg.finish(), legend)
    }

    /**
     * How [room] is split among the parts. Lengths are proportional to the values; only a part that is above zero
     * and would be thinner than a visible sliver gets [MIN_PART], taken evenly from the others – what exists is
     * seen, and the legend names its true share.
     */
    internal fun shareWidths(values: List<Double>, room: Double): List<Double> {
        val total = values.sum()
        require(total > 0 && values.all { it >= 0 } && room > 0)
        val natural = values.map { room * it / total }
        val slivers = values.indices.filter { values[it] > 0 && natural[it] < MIN_PART }
        if (slivers.isEmpty()) return natural
        val others = values.indices.filter { values[it] > 0 && it !in slivers }
        val left = room - slivers.size * MIN_PART
        val weight = others.sumOf { values[it] }
        return values.indices.map { index ->
            when (index) {
                in slivers -> MIN_PART
                in others -> left * values[index] / weight
                else -> 0.0
            }
        }
    }

    /** Whole percentages that add up to exactly 100 (largest remainder); a part above zero may still round to 0. */
    internal fun percentages(values: List<Double>): List<Int> {
        val total = values.sum()
        require(total > 0 && values.all { it >= 0 })
        val exact = values.map { it / total * 100.0 }
        val whole = exact.map { floor(it).toInt() }.toMutableList()
        val order = exact.indices.sortedWith(compareByDescending<Int> { exact[it] - floor(exact[it]) }.thenBy { it })
        var missing = 100 - whole.sum()
        var next = 0
        while (missing > 0 && next < order.size) { whole[order[next]]++; missing--; next++ }
        return whole
    }

    // ── Shared pieces ────────────────────────────────────────────────────────────────────────────────────────────

    private fun legend(chart: StudioChart): List<LegendEntry> =
        if (chart.series.size < 2) emptyList()
        else chart.series.mapIndexed { row, series -> LegendEntry(SERIES[row], StudioMarkup.clean(series.name)) }

    private fun describe(chart: StudioChart): String {
        val rows = if (chart.series.size == 1) "" else ", ${chart.series.size} Datenreihen"
        val parts = if (chart.kind == StudioChart.Kind.SHARE) "Teile" else "Kategorien"
        return StudioMarkup.clean(chart.title) + " – " + chart.kind.label + ", ${chart.categories.size} $parts" + rows
    }

    private fun grid(svg: Svg, axis: StudioAxis, x0: Double, x1: Double, y: (Double) -> Double) {
        axis.ticks.forEachIndexed { index, tick ->
            svg.rule(x0, y(tick), x1, y(tick), if (tick == 0.0) AXIS else GRID)
            svg.text(x0 - 8.0, y(tick) + 4.0, axis.labels[index], "end", MUTED, "st-tick")
        }
    }

    /** For every category the lines printed under it, or null where it is skipped so that its neighbours stay readable. */
    private fun categoryLabels(names: List<String>, band: Double): List<List<String>?> {
        val room = band - 6.0
        val wrapped = names.map { wrap(it, room) }
        if (room >= 44.0 || wrapped.none { it.second }) return wrapped.map { it.first }
        val widest = min(names.maxOf { textWidth(it, FONT) }, 90.0)
        var stride = 2
        while (stride < names.size && band * stride - 6.0 < widest) stride++
        return names.mapIndexed { index, name -> if (index % stride == 0) listOf(fit(name, band * stride - 6.0, FONT)) else null }
    }

    /** [text] on at most two lines of [room]; the flag says whether something had to be cut. */
    private fun wrap(text: String, room: Double): Pair<List<String>, Boolean> {
        if (textWidth(text, FONT) <= room) return listOf(text) to false
        val lines = ArrayList<String>()
        var current = ""
        text.split(' ').filter { it.isNotEmpty() }.forEach { word ->
            val joined = if (current.isEmpty()) word else "$current $word"
            if (current.isEmpty() || textWidth(joined, FONT) <= room) current = joined else { lines += current; current = word }
        }
        if (current.isNotEmpty()) lines += current
        var cut = false
        val kept = if (lines.size <= 2) lines else { cut = true; listOf(lines[0], lines.drop(1).joinToString(" ")) }
        return kept.map { line -> if (textWidth(line, FONT) <= room) line else { cut = true; fit(line, room, FONT) } } to cut
    }

    /** [text] shortened with an ellipsis until its estimated width is within [room]. */
    internal fun fit(text: String, room: Double, size: Double): String {
        if (textWidth(text, size) <= room) return text
        var end = text.length
        while (end > 0) {
            end = text.offsetByCodePoints(end, -1)
            val candidate = text.substring(0, end).trimEnd() + "…"
            if (textWidth(candidate, size) <= room) return candidate
        }
        return "…"
    }

    /** A generous estimate of the printed width of [text] at font size [size]. */
    internal fun textWidth(text: String, size: Double): Double {
        var units = 0.0
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            index += Character.charCount(cp)
            units += when {
                cp == ' '.code || cp == 0xA0 -> 0.30
                cp < 0x80 && cp.toChar() in NARROW -> 0.32
                cp < 0x80 && cp.toChar() in WIDE_LETTERS -> 0.92
                Character.isDigit(cp) -> 0.62
                Character.isUpperCase(cp) -> 0.72
                cp >= 0x2E80 -> 1.05
                else -> 0.58
            }
        }
        return units * size
    }

    /** A column from the baseline [base] to its data end [end]; only the data end is rounded. */
    private fun columnPath(x: Double, width: Double, base: Double, end: Double): String {
        val radius = min(RADIUS, min(width / 2, abs(base - end)))
        val inward = if (end < base) radius else -radius
        val c = StudioNumbers::coordinate
        return "M${c(x)},${c(base)} V${c(end + inward)} Q${c(x)},${c(end)} ${c(x + radius)},${c(end)} " +
            "H${c(x + width - radius)} Q${c(x + width)},${c(end)} ${c(x + width)},${c(end + inward)} V${c(base)} Z"
    }

    /** A horizontal bar from the baseline [base] to its data end [end]; only the data end is rounded. */
    private fun barPath(y: Double, thickness: Double, base: Double, end: Double): String {
        val radius = min(RADIUS, min(thickness / 2, abs(base - end)))
        val inward = if (end > base) -radius else radius
        val c = StudioNumbers::coordinate
        return "M${c(base)},${c(y)} H${c(end + inward)} Q${c(end)},${c(y)} ${c(end)},${c(y + radius)} " +
            "V${c(y + thickness - radius)} Q${c(end)},${c(y + thickness)} ${c(end + inward)},${c(y + thickness)} H${c(base)} Z"
    }

    private const val NARROW = ".,:;!|'il()[]/-–"
    private const val WIDE_LETTERS = "mwMW%@"

    /** Collects the marks of one drawing; every number passes [StudioNumbers.coordinate], every text is escaped. */
    private class Svg(private val width: Double, private val height: Double, label: String) {
        private val out = StringBuilder()
        private val c = StudioNumbers::coordinate

        init {
            out.append("<svg xmlns=\"http://www.w3.org/2000/svg\" class=\"st-chart-svg\" viewBox=\"0 0 ").append(c(width)).append(' ')
                .append(c(height)).append("\" role=\"img\" aria-label=\"").append(StudioMarkup.escape(label)).append("\">")
            out.append("<title>").append(StudioMarkup.escape(label)).append("</title>")
        }

        fun rule(x1: Double, y1: Double, x2: Double, y2: Double, color: String) {
            out.append("<line x1=\"").append(c(x1)).append("\" y1=\"").append(c(y1)).append("\" x2=\"").append(c(x2))
                .append("\" y2=\"").append(c(y2)).append("\" stroke=\"").append(color).append("\" stroke-width=\"1\"/>")
        }

        fun path(data: String, fill: String) {
            out.append("<path d=\"").append(data).append("\" fill=\"").append(fill).append("\"/>")
        }

        fun stroke(data: String, color: String) {
            out.append("<path d=\"").append(data).append("\" fill=\"none\" stroke=\"").append(color)
                .append("\" stroke-width=\"2\" stroke-linejoin=\"round\" stroke-linecap=\"round\"/>")
        }

        fun marker(x: Double, y: Double, color: String) {
            out.append("<circle cx=\"").append(c(x)).append("\" cy=\"").append(c(y)).append("\" r=\"4\" fill=\"").append(color)
                .append("\" stroke=\"").append(SURFACE).append("\" stroke-width=\"2\"/>")
        }

        fun block(x: Double, y: Double, width: Double, height: Double, radius: Double, fill: String) {
            out.append("<rect x=\"").append(c(x)).append("\" y=\"").append(c(y)).append("\" width=\"").append(c(width))
                .append("\" height=\"").append(c(height)).append("\" rx=\"").append(c(radius)).append("\" fill=\"").append(fill).append("\"/>")
        }

        fun text(x: Double, y: Double, value: String, anchor: String, fill: String, kind: String?) {
            out.append("<text x=\"").append(c(x)).append("\" y=\"").append(c(y)).append("\" text-anchor=\"").append(anchor)
                .append("\" fill=\"").append(fill).append('"')
            if (kind != null) out.append(" class=\"").append(kind).append('"')
            out.append('>').append(StudioMarkup.escape(value)).append("</text>")
        }

        /** Centred text that is moved inwards when it would leave the drawing on either side. */
        fun centered(x: Double, y: Double, value: String, fill: String) {
            val half = textWidth(value, FONT) / 2
            val low = half + 2.0
            val high = width - half - 2.0
            text(if (low > high) width / 2 else x.coerceIn(low, high), y, value, "middle", fill, null)
        }

        fun finish(): String = out.append("</svg>").toString()
    }
}
