package at.heinz.deviceai.phone

/**
 * Text rules of the phone abilities. What the owner confirms must be what is sent or typed, character for
 * character, so a text is never repaired or shortened here: it passes as it is or it is refused.
 */
internal object PhoneText {
    /** Longest SMS this app hands on. Its own bound, not a limit of the network. */
    const val MAX_SMS = 1_000
    /** Longest answer through a notification's reply action. Its own bound. */
    const val MAX_REPLY = 2_000
    const val MAX_LINES = 30
    const val MAX_NAME = 60

    /**
     * true = every character is one the owner can see where it stands. Refused: control characters ([newline] decides
     * about the line feed), characters that reorder the line (bidirectional embeddings, overrides, isolates, marks),
     * other invisible format characters except the two joiners that scripts and emoji sequences need, line and
     * paragraph separators, private-use and unassigned code points, and half surrogate pairs.
     */
    fun visible(text: String, newline: Boolean): Boolean {
        var index = 0
        while (index < text.length) {
            val unit = text[index]
            if (unit.isSurrogate()) {
                val pair = unit.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()
                if (!pair) return false
            }
            val code = text.codePointAt(index)
            if (code == '\n'.code) { if (!newline) return false }
            else when (Character.getType(code).toByte()) {
                Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.PRIVATE_USE,
                Character.UNASSIGNED, Character.SURROGATE -> return false
                Character.FORMAT -> if (code != ZERO_WIDTH_JOINER && code != ZERO_WIDTH_NON_JOINER) return false
                else -> Unit
            }
            index += Character.charCount(code)
        }
        return true
    }

    fun visibleLine(text: String): Boolean = visible(text, newline = false)

    /**
     * A message the owner dictated or confirmed: outer whitespace removed, otherwise untouched. Null when it is
     * empty, longer than [max] characters, has more than [MAX_LINES] lines or holds a character [visible] refuses.
     */
    fun message(raw: String, max: Int): String? {
        // Bound first: nothing of an oversized input is scanned.
        if (raw.length > max + MAX_OUTER_WHITESPACE) return null
        val text = raw.trim()
        if (text.isEmpty() || text.length > max || !visible(text, newline = true)) return null
        if (text.count { it == '\n' } >= MAX_LINES) return null
        return text
    }

    /**
     * A name for a sentence the owner reads (a contact, an app, a title). Third-party data: characters [visible]
     * refuses are dropped, the brackets of the stage language become round ones, whitespace is folded, and a name
     * longer than [max] ends in a visible ellipsis. Never used for anything that is sent or typed.
     */
    fun label(raw: String, max: Int = MAX_NAME): String {
        val kept = StringBuilder()
        var index = 0
        val bounded = if (raw.length > max * 8) raw.substring(0, max * 8) else raw
        while (index < bounded.length) {
            val unit = bounded[index]
            val pair = unit.isHighSurrogate() && index + 1 < bounded.length && bounded[index + 1].isLowSurrogate()
            if (unit.isSurrogate() && !pair) { index++; continue }
            val code = bounded.codePointAt(index)
            val piece = String(Character.toChars(code))
            when {
                Character.isWhitespace(code) || code == 0xa0 -> kept.append(' ')
                code == '['.code -> kept.append('(')
                code == ']'.code -> kept.append(')')
                visibleLine(piece) -> kept.append(piece)
            }
            index += Character.charCount(code)
        }
        val folded = kept.toString().replace(Regex(" {2,}"), " ").trim()
        return if (folded.length <= max) folded else folded.substring(0, cut(folded, max - 1)).trimEnd() + "…"
    }

    /** Never cuts between the halves of a surrogate pair. */
    private fun cut(text: String, at: Int): Int = if (at > 0 && text[at - 1].isHighSurrogate()) at - 1 else at

    private const val ZERO_WIDTH_NON_JOINER = 0x200c
    private const val ZERO_WIDTH_JOINER = 0x200d
    private const val MAX_OUTER_WHITESPACE = 64
}
