package at.heinz.deviceai.documents.studio

import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.util.Base64

/**
 * Everything that turns untrusted text into markup, in one place. The print page is well-formed XML as well as HTML
 * (so a test can parse it), it carries no script, and no text of a document can leave the place it was put: element
 * text and attributes are escaped, strings inside the page's style sheet are CSS-escaped, links are kept only for
 * http, https and mailto, pictures only as data: of a checked raster format.
 */
internal object StudioMarkup {
    /**
     * [value] without what never belongs into a document: control characters, invisible format characters (zero
     * width blanks, direction overrides and isolates, soft hyphens, byte order marks), lone surrogates and
     * non-characters. The two joiners U+200C and U+200D stay: without them composed emoji and several scripts fall
     * apart, and they cannot reorder what a reader sees. Tabs and runs of blanks become one blank; line breaks stay
     * only with [keepLineBreaks], at most two in a row. [trim] = false keeps a blank at either end, which a piece of
     * running text needs to stay apart from its neighbours.
     */
    fun clean(value: String, keepLineBreaks: Boolean = false, trim: Boolean = true): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val cp = value.codePointAt(index)
            index += Character.charCount(cp)
            when {
                cp == '\r'.code -> if (index >= value.length || value[index] != '\n') out.append('\n')
                cp == '\n'.code || cp == 0x2028 || cp == 0x2029 || cp == 0x85 -> out.append('\n')
                cp == '\t'.code -> out.append(' ')
                cp < 0x20 || cp in 0x7F..0x9F -> Unit
                cp in 0xD800..0xDFFF -> Unit
                cp in 0xFDD0..0xFDEF || (cp and 0xFFFE) == 0xFFFE -> Unit
                cp == 0x200C || cp == 0x200D -> out.appendCodePoint(cp)
                Character.getType(cp) == Character.FORMAT.toInt() -> Unit
                else -> out.appendCodePoint(cp)
            }
        }
        var text = out.toString()
        if (!keepLineBreaks) text = text.replace('\n', ' ')
        text = text.replace(BLANKS, " ")
        if (keepLineBreaks) text = text.replace(AROUND_BREAK, "\n").replace(MANY_BREAKS, "\n\n")
        return if (trim) text.trim(' ', '\n') else text
    }

    /** XML 1.0 escaping for element text and attribute values; a character XML does not allow is dropped. */
    fun escape(value: String): String = buildString(value.length + 16) {
        var index = 0
        while (index < value.length) {
            val cp = value.codePointAt(index)
            index += Character.charCount(cp)
            when {
                cp == '&'.code -> append("&amp;")
                cp == '<'.code -> append("&lt;")
                cp == '>'.code -> append("&gt;")
                cp == '"'.code -> append("&quot;")
                cp == '\''.code -> append("&#39;")
                cp == 0x9 || cp == 0xA || cp in 0x20..0xD7FF || cp in 0xE000..0xFFFD || cp in 0x10000..0x10FFFF -> appendCodePoint(cp)
            }
        }
    }

    /** One line of cleaned, escaped text. */
    fun line(value: String): String = escape(clean(value))

    /** Cleaned, escaped text whose own line breaks become `<br/>`. */
    fun lines(value: String, trim: Boolean = true): String =
        escape(clean(value, keepLineBreaks = true, trim = trim)).replace("\n", "<br/>")

    /**
     * [value] as the content of a double-quoted CSS string. Everything but letters, digits and blanks is written as
     * a hexadecimal escape, so that neither the string nor the style element can be left from inside: no quote,
     * backslash, line break, bracket, `<`, `>` or `&` survives as itself. A CSS parser reads the escapes back as
     * the characters they stand for.
     */
    fun cssString(value: String): String = buildString {
        val text = clean(value)
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            index += Character.charCount(cp)
            if (cp == ' '.code || Character.isLetterOrDigit(cp)) appendCodePoint(cp)
            else append('\\').append(Integer.toHexString(cp).uppercase()).append(' ')
        }
    }

    /**
     * The link when it is a plain http or https address with a host and without user information, or a mailto
     * address; otherwise null and the text is printed without a link. Scripts, files, intents, content and data
     * addresses never become a link.
     */
    fun link(value: String?): String? {
        val text = value?.trim() ?: return null
        if (text.isEmpty() || text.length > StudioRules.MAX_LINK) return null
        if (text.any { it.isWhitespace() || it.isISOControl() || it in LINK_FORBIDDEN || it.code > 0x7E }) return null
        if (MAILTO.matches(text)) return text
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null || uri.host.isNullOrEmpty() || uri.isOpaque) return null
        return text
    }

    /** A checked picture as a data: address – the only kind of picture source the page ever contains. */
    fun dataUri(image: StudioImage): String =
        "data:" + image.format.mime + ";base64," + Base64.getEncoder().encodeToString(image.bytes)

    private val BLANKS = Regex(" {2,}")
    private val AROUND_BREAK = Regex(" ?\n ?")
    private val MANY_BREAKS = Regex("\n{3,}")
    private const val LINK_FORBIDDEN = "\"'<>\\^`{|}"
    private val MAILTO = Regex("(?i)mailto:[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]{1,190}\\.[A-Za-z]{2,24}")
}

/**
 * Numbers as a German-language document prints them, the same on every device: decimal comma, groups of three with
 * a point, a real minus sign. No locale data is involved, so the JVM test and the phone agree digit for digit.
 */
internal object StudioNumbers {
    const val MINUS = "\u2212"
    const val MAX_DECIMALS = 6

    fun format(value: Double, decimals: Int): String {
        require(value.isFinite()) { "not a finite number" }
        val scaled = BigDecimal.valueOf(value).setScale(decimals.coerceIn(0, MAX_DECIMALS), RoundingMode.HALF_UP)
        val plain = scaled.abs().toPlainString()
        val whole = plain.substringBefore('.')
        val fraction = plain.substringAfter('.', "")
        val grouped = StringBuilder()
        whole.forEachIndexed { index, digit ->
            if (index > 0 && (whole.length - index) % 3 == 0) grouped.append('.')
            grouped.append(digit)
        }
        val negative = scaled.signum() < 0
        return (if (negative) MINUS else "") + grouped + (if (fraction.isEmpty()) "" else ",$fraction")
    }

    /** The fewest decimals (0..2) that print every value of [values] without loss; 2 when none does. */
    fun decimalsFor(values: Iterable<Double>): Int {
        for (decimals in 0..2) {
            val fits = values.all { value ->
                val shifted = BigDecimal.valueOf(value).movePointRight(decimals)
                shifted.compareTo(shifted.setScale(0, RoundingMode.HALF_UP)) == 0
            }
            if (fits) return decimals
        }
        return 2
    }

    /** A coordinate for SVG: at most two decimals, a point as separator, no exponent, never „-0“. */
    fun coordinate(value: Double): String {
        require(value.isFinite()) { "not a finite coordinate" }
        val rounded = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
        return if (rounded.signum() == 0) "0" else rounded.stripTrailingZeros().toPlainString()
    }
}
