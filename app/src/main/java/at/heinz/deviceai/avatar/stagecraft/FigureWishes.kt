package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish
import java.util.Locale

/**
 * Recognises the owner's word about how the assistant shows itself: the whole figure, only the head, or "decide
 * yourself again". A pure function without any effect: it returns the wish or null, and it hooks itself in nowhere.
 *
 * It refuses rather than guesses. A sentence is taken only when it speaks to the assistant about itself ("dich",
 * "deinen …") and names head or body in one of the fixed forms below. Everything else is null and stays with the
 * other recognisers and the model: questions, anything with a negation, a body or a head that is not the
 * assistant's own (a hologram of the human body, the head of a statue), and gestures (nodding, turning the head).
 */
object FigureWishes {
    /** A longer text is not a command about the figure; it is not looked at. */
    const val MAX_CHARS = 160

    private val SELF = setOf("dich", "dein", "deinen", "deine", "deinem", "deiner")
    private val NEGATION = setOf("nicht", "nie", "niemals", "kein", "keine", "keinen", "keinem", "keiner", "ohne", "statt")
    private val QUESTION = setOf("warum", "wieso", "weshalb", "wann", "wer", "was", "wie", "wo", "woher", "wozu",
        "welche", "welcher", "welchen", "welches")
    /** Body: only with a word of showing or seeing – "dich ganz" alone is said about many things. */
    private val BODY_VERBS = setOf("zeig", "zeige", "zeigen", "zeigst", "sehen", "erscheine", "erscheinen")
    /** Head: only with a word of showing, staying or changing – never for a gesture of the head. */
    private val HEAD_VERBS = setOf("zeig", "zeige", "zeigen", "zeigst", "sehen", "bleib", "bleibe", "reicht", "genuegt",
        "geh", "gehe", "wechsle", "wechsel", "schalte", "schalt")
    private val AUTO_TOPIC = setOf("zeigst", "erscheinst", "kopf", "koerper", "ganzkoerper", "figur")

    private const val POLITE = "(mir )?(bitte )?(mal )?(wieder )?"
    private val BODY = listOf(
        Regex("""\bdich ${POLITE}(ganz|komplett|vollstaendig|in voller groesse|als ganze figur|(als |im )?ganzkoerper|mit (deinem )?(ganzen )?koerper)( bitte)?( zeigen| sehen)?$"""),
        Regex("""\b(zeig|zeige) ${POLITE}deinen (ganzen )?koerper( bitte)?$"""),
        Regex("""\bdeinen (ganzen )?koerper( bitte)? (zeigen|sehen)$""")
    )
    private val HEAD = listOf(
        Regex("""\bnur (noch |wieder )?(den |deinen |dein |als |mit |mit dem |mit deinem )?kopf\b"""),
        Regex("""\b(zurueck|wieder) (zum|zu deinem|auf den|auf deinen|als) kopf\b""")
    )
    private val AUTO = Regex("""\b(entscheide|bestimme|waehle) (bitte )?(wieder )?(selbst|selber|allein|alleine|automatisch)\b""")

    /** The wish in [text], or null when it is not exactly one clear wish about the assistant's own figure. */
    fun parse(text: String?): OwnerWish? {
        if (text == null || text.length > MAX_CHARS) return null
        val clauses = text.lowercase(Locale.ROOT).split(',', '.', ';', ':', '!', '?', '\n').map(::plain).filter { it.isNotEmpty() }
        if (clauses.isEmpty()) return null
        val words = clauses.flatMap { it.split(' ') }
        if (words.first() in QUESTION || words.any { it in NEGATION }) return null
        // "Decide yourself" may name head and body in the same breath; it is asked about the whole sentence.
        val whole = clauses.joinToString(" ")
        if (AUTO.containsMatchIn(whole)) return if (words.any { it in AUTO_TOPIC }) OwnerWish.AUTO else null
        val found = HashSet<OwnerWish>()
        for (clause in clauses) {
            val tokens = clause.split(' ')
            if (tokens.none { it in SELF }) continue
            if (tokens.any { it in BODY_VERBS } && BODY.any { it.containsMatchIn(clause) }) found.add(OwnerWish.BODY)
            if (tokens.any { it in HEAD_VERBS } && HEAD.any { it.containsMatchIn(clause) }) found.add(OwnerWish.HEAD)
        }
        return found.singleOrNull()
    }

    /** Lower-case letters and digits only, umlauts written out, everything else one space. */
    private fun plain(clause: String): String {
        val out = StringBuilder(clause.length + 8)
        for (char in clause) {
            when (char) {
                'ä' -> out.append("ae")
                'ö' -> out.append("oe")
                'ü' -> out.append("ue")
                'ß' -> out.append("ss")
                in 'a'..'z', in '0'..'9' -> out.append(char)
                else -> if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
            }
        }
        return out.toString().trim()
    }
}
