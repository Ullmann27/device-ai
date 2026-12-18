package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.lanes.OwnerAreaDocument
import java.time.LocalDate

/**
 * One paper of this conversation as the owner confirms it for the case file: what it is, who it comes from, its date.
 * [authorAssumed]: the author does not follow from the kind (a brief, an exhibit) and was assumed – the question says so.
 */
internal data class PaperEntry(
    val document: OwnerAreaDocument,
    val kind: DocumentKind,
    val author: PartyRole,
    val date: LocalDate?,
    val mark: String?,
    val authorAssumed: Boolean = false
) {
    val name: String get() = document.name
}

/**
 * The registration of the papers before a case file is built – the one thing the model is never asked: which paper is
 * a complaint, which a defence, who wrote it and of which day it is. A first reading comes from the paper's name and
 * its title lines (no model), the owner confirms or corrects it in one answer.
 */
internal object CaseFileRegistration {
    /** What the paper's name and first lines say it is. [keptText]: the first page(s) as the reader kept them. */
    fun guess(document: OwnerAreaDocument): PaperEntry {
        val first = listOfNotNull(document.keptPage(1), document.keptPage(2)).joinToString("\n")
        val title = first.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(TITLE_LINES).joinToString("\n")
        val kind = kindIn(document.name) ?: kindIn(title) ?: DocumentKind.OTHER
        val (author, assumed) = defaultAuthor(kind)
        val kept = (1..minOf(document.pageCount, KEPT_PAGES)).mapNotNull { document.keptPage(it) }
        return PaperEntry(document, kind, author, dateIn(kind, title, kept), markIn(kind, document.name, title), assumed)
    }

    /** Who a paper of [kind] comes from when nothing else is said; second: whether that is only assumed. */
    fun defaultAuthor(kind: DocumentKind): Pair<PartyRole, Boolean> = when (kind) {
        DocumentKind.COMPLAINT -> PartyRole.CLAIMANT to false
        DocumentKind.DEFENCE -> PartyRole.DEFENDANT to false
        DocumentKind.BRIEF -> PartyRole.CLAIMANT to true
        DocumentKind.RECORD, DocumentKind.ORDER, DocumentKind.JUDGMENT -> PartyRole.COURT to false
        DocumentKind.EXPERT_OPINION -> PartyRole.EXPERT to false
        DocumentKind.EXHIBIT, DocumentKind.OTHER -> PartyRole.THIRD_PARTY to true
    }

    private const val TITLE_LINES = 30
    private const val KEPT_PAGES = 64

    /** In the order that keeps a longer word from being read as a shorter one („Klagebeantwortung“ is no „Klage“). */
    private val KINDS = listOf(
        Regex("""klagebeantwortung""") to DocumentKind.DEFENCE,
        Regex("""\b(?:vorbereitender\s+)?schriftsatz\b""") to DocumentKind.BRIEF,
        Regex("""\b(?:verhandlungs)?protokoll\b|\bniederschrift\b|\btagsatzungsprotokoll\b""") to DocumentKind.RECORD,
        Regex("""\burteil\b|im namen der republik""") to DocumentKind.JUDGMENT,
        Regex("""\bbeschluss\b""") to DocumentKind.ORDER,
        Regex("""\bgutachten\b""") to DocumentKind.EXPERT_OPINION,
        Regex("""\bbeilage\b""") to DocumentKind.EXHIBIT,
        Regex("""\b(?:mahn)?klage\b|\bklagsschrift\b""") to DocumentKind.COMPLAINT)

    fun kindIn(text: String): DocumentKind? {
        val lower = text.lowercase().replace('_', ' ').replace('-', ' ')
        return KINDS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(lower) }?.second
    }

    /** „Wien, am 3. Februar 2025“ on a line of its own – where a paper carries its own date. */
    private val PLACE_DATE = Regex("""^\p{Lu}[\p{L}.\- ]{1,40},\s*(?:am\s+|den\s+)?(.{8,24})$""")
    /** „Verhandlungsprotokoll vom 12.05.2025“ in the title of a court paper. */
    private val TITLE_DATE = Regex("""(?i)^(?:verhandlungs|tagsatzungs)?(?:protokoll|beschluss|urteil|niederschrift)\b.{0,60}?\b(?:vom|am)\s+(.{8,24})$""")

    private fun dateIn(kind: DocumentKind, title: String, pages: List<String>): LocalDate? {
        if (!kind.pleading) title.lineSequence().forEach { line ->
            TITLE_DATE.find(line.trim())?.let { match -> CaseFigures.dates(match.groupValues[1]).firstOrNull()?.let { return it.date } }
        }
        var found: LocalDate? = null
        for (page in pages) for (line in page.lineSequence()) {
            val match = PLACE_DATE.matchEntire(line.trim()) ?: continue
            CaseFigures.dates(match.groupValues[1]).firstOrNull()?.let { found = it.date }
        }
        return found
    }

    private val MARK = Regex("""\./[A-Za-z0-9]{1,4}\b""")

    private fun markIn(kind: DocumentKind, name: String, title: String): String? =
        if (kind != DocumentKind.EXHIBIT) null else (MARK.find(name) ?: MARK.find(title))?.value

    // ── The owner's answer ───────────────────────────────────────────────────────────────────────────────────────

    sealed interface Answer {
        data object Yes : Answer
        data object No : Answer
        data class Changes(val changes: List<Change>) : Answer
    }

    /** One correction of the paper at [index] (0-based). */
    data class Change(val index: Int, val kind: DocumentKind? = null, val author: PartyRole? = null, val date: LocalDate? = null,
                      val withoutDate: Boolean = false, val drop: Boolean = false) {
        val any: Boolean get() = kind != null || author != null || date != null || withoutDate || drop
    }

    private val YES_FIRST = setOf("ja", "jo", "jawohl", "genau", "passt", "stimmt", "richtig", "korrekt", "ok", "okay", "gut",
        "klar", "los", "leg", "mach", "alles", "einverstanden", "bitte")
    private val YES_WORDS = YES_FIRST + setOf("an", "sie", "die", "akte", "in", "ordnung", "danke", "so", "das", "weiter",
        "ist", "alles", "bitte", "mach", "leg", "los", "genau", "passt", "stimmt", "richtig", "schon", "gut", "es")
    private val NO_FIRST = setOf("nein", "nö", "noe", "ne", "abbrechen", "lass", "stopp", "stop", "vergiss", "nicht")
    private val NO_WORDS = NO_FIRST + setOf("es", "das", "danke", "lieber", "doch", "nicht", "sein", "bleiben", "jetzt", "bitte")

    /** The owner's answer to the registration question about [count] papers, or null when it is no answer to it. */
    fun answer(text: String, count: Int): Answer? {
        val lower = text.lowercase().trim()
        if (lower.isEmpty() || lower.length > 600) return null
        val words = lower.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        if (words.first() in YES_FIRST && words.all { it in YES_WORDS }) return Answer.Yes
        if (words.first() in NO_FIRST && words.all { it in NO_WORDS }) return Answer.No
        // A question is no correction („Wie ist das Urteil ausgegangen?“).
        if (lower.endsWith("?") || QUESTION.containsMatchIn(lower)) return null
        val changes = lower.split(Regex("""\s*(?:[,;]|\bund\b|\bsowie\b)\s*""")).mapNotNull { part ->
            if (part.isBlank()) null else change(part, count)
        }
        if (changes.isEmpty()) return null
        return Answer.Changes(changes)
    }

    private val QUESTION = Regex("""^(?:wie|was|wo|wann|warum|wieso|weshalb|wer|wem|wen|welche|welcher|welches)\b""")

    private val ORDINALS = listOf(
        Regex("""\b(?:erste|ersten|erstes)\b""") to 0, Regex("""\b(?:zweite|zweiten|zweites)\b""") to 1,
        Regex("""\b(?:dritte|dritten|drittes)\b""") to 2, Regex("""\b(?:vierte|vierten|viertes)\b""") to 3,
        Regex("""\b(?:fünfte|fünften|fünftes|fuenfte|fuenften|fuenftes)\b""") to 4, Regex("""\b(?:sechste|sechsten|sechstes)\b""") to 5)
    private val NUMBERED = Regex("""\b(?:nummer|nr|dokument)\.?\s*([1-6])\b""")
    private val LAST = Regex("""\b(?:letzte|letzten|letztes)\b""")
    private val THIRD_PARTY = Regex("""\bvon\s+(?:einem|einer|der|dem)?\s*dritt(?:en|er|e)\b|\bein(?:em|es)?\s+dritten\b""")

    private fun change(part: String, count: Int): Change? {
        // „das dritte“ is the paper's place; „von einem Dritten“ is its author.
        val withoutThirdParty = part.replace(THIRD_PARTY, " ")
        val index = NUMBERED.find(part)?.groupValues?.get(1)?.toInt()?.minus(1)
            ?: ORDINALS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(withoutThirdParty) }?.second
            ?: if (LAST.containsMatchIn(part)) count - 1 else if (count == 1) 0 else return null
        if (index !in 0 until count) return null
        val subject = part.replace(NUMBERED, " ")
        val drop = Regex("""weglassen|weg\s+lassen|lass\s+(?:\S+\s+){1,3}weg\b|nicht\s+dazu|gehört\s+nicht|nicht\s+in\s+die\s+akte|nicht\s+verwenden|\braus\b""")
            .containsMatchIn(subject)
        val withoutDate = Regex("""ohne\s+datum|kein\s+datum|datum\s+(?:ist\s+)?unbekannt""").containsMatchIn(subject)
        val date = if (withoutDate) null else CaseFigures.dates(part.take(CaseFigures.MAX_TEXT)).firstOrNull()?.date
        val author = roleIn(subject)
        val kind = kindIn(subject.replace(ROLES_TEXT, " ")) ?: if (Regex("""\b(?:sonstiges|anderes|schriftstück|brief)\b""").containsMatchIn(subject)) DocumentKind.OTHER else null
        return Change(index, kind, author, date, withoutDate, drop).takeIf { it.any }
    }

    /** The words of a role, so that „von der klagenden Partei“ is not read as a kind of paper. */
    private val ROLES_TEXT = Regex("""klagenden\s+partei|klagende\s+partei|beklagten\s+partei|beklagte\s+partei|kläger\w*|klaeger\w*""")

    fun roleIn(text: String): PartyRole? = when {
        Regex("""\bnebenintervenient\w*""").containsMatchIn(text) -> PartyRole.INTERVENER
        Regex("""\bbeklagt\w*""").containsMatchIn(text) -> PartyRole.DEFENDANT
        Regex("""\bklagend\w*|\bkläger\w*|\bklaeger\w*""").containsMatchIn(text) -> PartyRole.CLAIMANT
        Regex("""\bgericht\w*|\brichter\w*""").containsMatchIn(text) -> PartyRole.COURT
        Regex("""\bsachverständig\w*|\bsachverstaendig\w*|\bgutachter\w*""").containsMatchIn(text) -> PartyRole.EXPERT
        Regex("""\bzeug(?:e|en|in)\b""").containsMatchIn(text) -> PartyRole.WITNESS
        THIRD_PARTY.containsMatchIn(text) -> PartyRole.THIRD_PARTY
        else -> null
    }

    /**
     * [entries] with [changes] applied, and what could not be applied (said to the owner). A paper that changes its
     * kind gets the usual author of the new kind unless the same correction names one. A party's submission stays a
     * party's: an author who is no party to the dispute is not set on it.
     */
    fun apply(entries: List<PaperEntry>, changes: List<Change>): Pair<List<PaperEntry>, List<String>> {
        val out = ArrayList<PaperEntry?>(entries)
        val notes = ArrayList<String>()
        for (change in changes) {
            var entry = out.getOrNull(change.index) ?: continue
            if (change.drop) { out[change.index] = null; continue }
            if (change.kind != null && change.kind != entry.kind) {
                val (author, assumed) = defaultAuthor(change.kind)
                entry = entry.copy(kind = change.kind, author = author, authorAssumed = assumed,
                    mark = if (change.kind == DocumentKind.EXHIBIT) entry.mark else null)
            }
            if (change.author != null) {
                entry = if (entry.kind.pleading && !change.author.litigant) {
                    notes.add("Ein Schriftsatz wie „${entry.kind.label}“ stammt immer von einer Partei des Verfahrens; den Verfasser habe ich nicht geändert.")
                    entry
                } else entry.copy(author = change.author, authorAssumed = false)
            }
            if (change.withoutDate) entry = entry.copy(date = null)
            change.date?.let { entry = entry.copy(date = it) }
            out[change.index] = entry
        }
        return out.filterNotNull() to notes
    }
}
