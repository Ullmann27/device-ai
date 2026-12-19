package at.heinz.deviceai.smarthome

import org.json.JSONObject

/**
 * Reads a JSON object that came from a device in the home network (a television's reply). Such text is untrusted:
 * besides its length its nesting is bounded BEFORE it is parsed. Android's JSON reader (`JSONTokener`) descends
 * recursively without a depth limit, so a reply of a few kilobytes of nested brackets throws
 * [StackOverflowError] – an Error that `catch (Exception)` does not catch and that ends the reading thread.
 *
 * The pre-scan is strict on purpose: Android's reader is lenient (single-quoted strings, comments, `=` and `;` as
 * separators, a quote inside an unquoted literal), and in those forms a scanner could disagree with the reader about
 * where a string ends. Every such form is refused here, so brackets inside strings are never miscounted. The
 * [StackOverflowError] is still caught as a second line of defence.
 */
internal object HomeJson {
    const val MAX_DEPTH = 32

    /** true when [text] is strict-looking JSON whose objects and arrays nest at most [maxDepth] deep. */
    fun depthWithin(text: String, maxDepth: Int = MAX_DEPTH): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        var previous = START
        for (character in text) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    character == '\\' -> escaped = true
                    character == '"' -> { inString = false; previous = '"' }
                    character.code < 0x20 -> return false
                }
                continue
            }
            if (character == ' ' || character == '\n' || character == '\r' || character == '\t') continue
            when (character) {
                // A string may only begin where strict JSON allows a value or a key.
                '"' -> if (previous == START || previous in "{[,:") inString = true else return false
                '{', '[' -> if (++depth > maxDepth) return false
                '}', ']' -> if (--depth < 0) return false
                // Forms only the lenient reader knows: single quotes, comments, `=`/`=>` and `;` as separators.
                '\'', '/', '#', '=', ';' -> return false
            }
            previous = character
        }
        return !inString && depth == 0
    }

    /** The object in [text], or null when it is too long, too deep, not strict-looking or not an object. */
    fun objectOrNull(text: String?, maxLength: Int, maxDepth: Int = MAX_DEPTH): JSONObject? {
        if (text == null || text.length > maxLength || !depthWithin(text, maxDepth)) return null
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            null
        } catch (_: StackOverflowError) {
            null
        }
    }

    private const val START = '\u0000'
}
