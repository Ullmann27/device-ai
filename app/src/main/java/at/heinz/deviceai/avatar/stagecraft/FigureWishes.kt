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
 *
 * It takes an order or a wish, never a remark about the figure (cross-check 18.12.2026): "Du zeigst immer nur deinen
 * Kopf", "Ich kann nur deinen Kopf sehen", "Wir sehen nur deinen Kopf", "Ich entscheide selbst, wie du dich zeigst",
 * "Kannst du dich ganz zeigen oder nur als Kopf?" are null. An order is an imperative ("Zeig …", "Bleib …", "Geh …",
 * "Schalte …", wherever it stands, so "Jarvis zeig dich ganz" is one), or an infinitive at the end of the clause
 * behind a wish or a request ("Ich will dich ganz sehen", "Kannst du dich ganz zeigen?", "Kann ich dich ganz sehen?",
 * "Lass mich dich ganz sehen"), or the wish said as "Nur dein Kopf reicht". A clause that begins with "dass", "wenn",
 * "ob" …, that says what the owner does or can do ("ich kann", "ich gehe", "ich entscheide"), what someone can see
 * ("man kann", "er kann"), or that weighs head against body ("… oder …") gives no wish.
 */
object FigureWishes {
    /** A longer text is not a command about the figure; it is not looked at. */
    const val MAX_CHARS = 160

    private val SELF = setOf("dich", "dein", "deinen", "deine", "deinem", "deiner")
    private val NEGATION = setOf("nicht", "nie", "niemals", "kein", "keine", "keinen", "keinem", "keiner", "ohne", "statt")
    private val QUESTION = setOf("warum", "wieso", "weshalb", "wann", "wer", "was", "wie", "wo", "woher", "wozu",
        "welche", "welcher", "welchen", "welches")
    /** Body: only with a word of showing – "dich ganz" alone is said about many things. Imperatives count anywhere. */
    private val BODY_ORDERS = setOf("zeig", "zeige", "erscheine")
    /** Head: only with a word of showing, staying or changing – never for a gesture of the head. */
    private val HEAD_ORDERS = setOf("zeig", "zeige", "bleib", "bleibe", "geh", "gehe", "wechsle", "wechsel", "schalte", "schalt")
    /**
     * Infinitives count only as the last word of the clause ("… dich ganz sehen", "… nur deinen Kopf zeigen"): in the
     * middle they are the verb of a remark ("Wir sehen nur deinen Kopf", "Die Bilder zeigen nur deinen Kopf").
     * "zeigst" is no verb of a wish at all: "Du zeigst immer nur deinen Kopf" and "Zeigst du dich ganz?" are remarks
     * and questions; it stays a topic word of "Entscheide selbst, wie du dich zeigst".
     */
    private val BODY_INFINITIVES = setOf("zeigen", "sehen", "erscheinen")
    private val HEAD_INFINITIVES = setOf("zeigen", "sehen")
    /** "Nur dein Kopf reicht" – the wish for the head said as a statement. */
    private val HEAD_ENOUGH = setOf("reicht", "genuegt")
    /** Words in front of the first word of a clause that do not change what it is ("Bitte kannst du …", "Und kann ich …"). */
    private val LEAD = setOf("bitte", "und", "also", "ok", "okay", "hey", "hallo", "na")
    /** A clause that begins with one of these is a condition, a reason or an indirect question, never an order. */
    private val SUBORDINATE = setOf("dass", "wenn", "ob", "weil", "obwohl", "falls", "sobald", "solange", "sofern",
        "nachdem", "bevor", "seit", "seitdem", "waehrend", "damit")
    /** "ich" belongs to a wish only when it wishes ("Ich will …", "Ich möchte …"); "Ich kann/gehe/entscheide …" is a remark. */
    private val WISH = setOf("will", "moechte", "mag", "wuerde", "wuerd", "haette", "wuensche", "wollte", "bitte")
    /** "Kann ich dich ganz sehen?", "Darf ich nur deinen Kopf sehen?" – a request when the clause begins with it. */
    private val MAY_I = setOf("kann", "darf", "koennte", "duerfte")
    /** Ability: a request only as "Kannst du …?" or "Kann ich …?" at the start; anywhere else it is a remark. */
    private val ABILITY = setOf("kann", "kannst", "koennen", "koennt", "konnte", "konntest", "konnten", "konntet")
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
    /** "Entscheide selbst …" – the order; "Ich entscheide selbst, wie du dich zeigst" says the opposite and is no wish. */
    private val AUTO = Regex("""(?<!\bich )\b(entscheide|bestimme|waehle) (bitte )?(wieder )?(selbst|selber|allein|alleine|automatisch)\b""")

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
            if (tokens.none { it in SELF } || !saidAsWish(tokens)) continue
            val last = tokens.dropLastWhile { it == "bitte" }.lastOrNull()
            if ((tokens.any { it in BODY_ORDERS } || last in BODY_INFINITIVES) && BODY.any { it.containsMatchIn(clause) })
                found.add(OwnerWish.BODY)
            if ((tokens.any { it in HEAD_ORDERS || it in HEAD_ENOUGH } || last in HEAD_INFINITIVES) && ownHead(tokens) &&
                HEAD.any { it.containsMatchIn(clause) }) found.add(OwnerWish.HEAD)
        }
        return found.singleOrNull()
    }

    /** False for a clause that is a remark, a condition or a choice rather than an order or a wish (see the class). */
    private fun saidAsWish(tokens: List<String>): Boolean {
        val start = tokens.indexOfFirst { it !in LEAD }
        if (start < 0 || tokens[start] in SUBORDINATE || "oder" in tokens) return false
        for ((i, token) in tokens.withIndex()) {
            val next = tokens.getOrNull(i + 1)
            when {
                token == "ich" -> if (next !in WISH && !(i - 1 == start && tokens[start] in MAY_I)) return false
                token in ABILITY -> if (i != start || !(token == "kann" && next == "ich" || token == "kannst" && next == "du")) return false
            }
        }
        return true
    }

    /** The head is the assistant's own only when "dich"/"dein…" comes before it: not "nur den Kopf deiner Statue". */
    private fun ownHead(tokens: List<String>): Boolean {
        val head = tokens.indexOf("kopf")
        val self = tokens.indexOfFirst { it in SELF }
        return head >= 0 && self in 0 until head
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
