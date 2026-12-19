package at.heinz.deviceai.legal.casefile

import java.time.LocalDate

/*
 * The case file as plain data: who takes part, which papers were read, which statements stand where and how they
 * relate. Free of Android. Nothing in this package reads a file, operates a browser, asks a model or goes online;
 * it only checks and orders what others hand over.
 *
 * Three rules shape the model:
 *  - A statement exists only with its place (paper, page, paragraph) and with a quote that stands word for word on
 *    that page. [CaseFile] checks this again for every statement it is given, so no caller can slip one past it.
 *  - Who said something is never taken from a model: it is the author of the paper the statement stands in.
 *  - Bounded everywhere: papers, pages, characters, statements and links have limits, and a value outside them is
 *    refused rather than cut silently.
 */

/** Role of a person or body in the proceedings, in the words Austrian civil procedure uses. */
internal enum class PartyRole(val label: String, val litigant: Boolean) {
    CLAIMANT("klagende Partei", true),
    DEFENDANT("beklagte Partei", true),
    INTERVENER("Nebenintervenient", true),
    COURT("Gericht", false),
    WITNESS("Zeuge", false),
    EXPERT("Sachverständiger", false),
    THIRD_PARTY("Dritter", false)
}

/**
 * [id]: short key such as `K`, `B`, `Z1`. [name]: how the report calls the party. At runtime it is the name on the
 * papers; it never comes from a model and is never stored by this package.
 */
internal data class CaseParty(val id: String, val role: PartyRole, val name: String) {
    init {
        require(CaseText.ID.matches(id)) { "Parteikürzel ungültig" }
        require(CaseText.isLine(name, 1, 120)) { "Parteiname ungültig" }
    }
}

/** [pleading]: a party's own submission, in which it asserts, denies, admits and applies. Everything else is a source. */
internal enum class DocumentKind(val label: String, val pleading: Boolean) {
    COMPLAINT("Klage", true),
    DEFENCE("Klagebeantwortung", true),
    BRIEF("vorbereitender Schriftsatz", true),
    RECORD("Protokoll", false),
    ORDER("Beschluss", false),
    JUDGMENT("Urteil", false),
    EXHIBIT("Beilage", false),
    EXPERT_OPINION("Gutachten", false),
    OTHER("Schriftstück", false)
}

/**
 * One paper of the file with the text of its pages as it was read (index = page - 1; "" = no text found on that page).
 * [authorId]: the party or body the paper comes from. [mark]: the exhibit mark as written on it („./A“, „./1“).
 * The page texts are kept untouched – quotes are compared with them, so nothing may be repaired or beautified here.
 */
internal class CaseDocument(
    val id: String,
    val kind: DocumentKind,
    val authorId: String,
    val date: LocalDate?,
    pages: List<String>,
    val mark: String? = null
) {
    val pages: List<String> = pages.toList()

    init {
        require(CaseText.ID.matches(id)) { "Kürzel des Schriftstücks ungültig" }
        require(CaseText.ID.matches(authorId)) { "Kürzel des Verfassers ungültig" }
        require(this.pages.size in 1..MAX_PAGES) { "Seitenzahl außerhalb der Grenze" }
        require(this.pages.all { it.length <= MAX_PAGE_CHARS }) { "Seite zu lang" }
        require(this.pages.sumOf { it.length } <= MAX_DOCUMENT_CHARS) { "Schriftstück zu lang" }
        require(mark == null || MARK.matches(mark)) { "Beilagenzeichen ungültig" }
        require(date == null || date.year in 1900..2100) { "Datum außerhalb der Grenze" }
    }

    /** „Klage vom 03.02.2025“, „Beilage ./A“, „Protokoll (ohne Datum)“ – how a place reference names this paper. */
    val label: String = buildString {
        append(kind.label)
        mark?.let { append(' ').append(it) }
        if (date != null) append(" vom ").append(CaseFigures.written(date))
        else if (mark == null) append(" (ohne Datum)")
    }

    /** Page texts prepared for comparison, made once ([QuoteVerifier]). */
    internal val comparable: List<QuoteVerifier.PageText> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        this.pages.map(QuoteVerifier::pageText)
    }

    companion object {
        const val MAX_PAGES = 300
        /** The same bound the app's PDF reader puts on one page (PdfDocumentIntake.MAX_PAGE_CHARS). */
        const val MAX_PAGE_CHARS = 20_000
        const val MAX_DOCUMENT_CHARS = 1_500_000
        private val MARK = Regex("""\./[A-Za-z0-9]{1,4}""")
    }
}

/**
 * Where something stands. [paragraph] counts running text as a reader would (headings are not counted); null when
 * the place runs over several paragraphs or lies in a heading. [paragraphExact] = false: the page had no blank lines
 * and the paragraph ends were derived from the line structure – a place reference then says so.
 */
internal data class Locator(val documentId: String, val page: Int, val paragraph: Int?, val paragraphExact: Boolean = true) {
    init {
        require(CaseText.ID.matches(documentId))
        require(page in 1..CaseDocument.MAX_PAGES)
        require(paragraph == null || paragraph in 1..10_000)
    }

    /** „S. 2, Abs. 3“, „S. 2, Abs. 3 (Absatzzählung geschätzt)“, „S. 2“. */
    val short: String get() = "S. $page" + when {
        paragraph == null -> ""
        paragraphExact -> ", Abs. $paragraph"
        else -> ", Abs. $paragraph (Absatzzählung geschätzt)"
    }
}

/** What a passage is. [pleading] kinds stand in a party's submission; a [EVIDENCE_PASSAGE] stands in a source. */
internal enum class StatementKind(val word: String, val pleading: Boolean) {
    ASSERTION("Behauptung", true),
    DENIAL("Bestreitung", true),
    ADMISSION("Zugeständnis", true),
    EVIDENCE_OFFER("Beweisanbot", true),
    REQUEST("Antrag", true),
    LEGAL_ARGUMENT("Rechtsausführung", true),
    EVIDENCE_PASSAGE("Belegstelle", false);

    companion object {
        fun ofWord(word: String): StatementKind? = entries.firstOrNull { it.word.equals(word.trim(), ignoreCase = true) }
    }
}

/**
 * One statement of the file.
 * [quote]: the passage itself. It stands word for word on [locator]'s page – as it is, or with a word that the page
 * breaks at a line end written in one piece ([acrossLineBreak]). [spellingFromSource]: the model had copied the
 * passage with other quotation marks or dashes; the wording kept here is the page's own.
 * [gist] is a paraphrase and is always shown as one; [topic] is a short key word. Both come from a model and are
 * bounded single lines. [alsoAt]: further places where the same passage stands in the paper.
 */
internal data class CaseStatement(
    val id: String,
    val documentId: String,
    val kind: StatementKind,
    val topic: String,
    val gist: String,
    val quote: String,
    val locator: Locator,
    val acrossLineBreak: Boolean = false,
    val spellingFromSource: Boolean = false,
    val alsoAt: List<Locator> = emptyList()
) {
    init {
        require(STATEMENT_ID.matches(id)) { "Kennung der Aussage ungültig" }
        require(CaseText.ID.matches(documentId) && locator.documentId == documentId) { "Fundstelle gehört nicht zum Schriftstück" }
        require(CaseText.isLine(topic, MIN_TOPIC, MAX_TOPIC)) { "Thema ungültig" }
        require(CaseText.isLine(gist, MIN_GIST, MAX_GIST)) { "Kernsatz ungültig" }
        require(quote.length in QuoteVerifier.MIN_QUOTE..QuoteVerifier.MAX_QUOTE) { "Zitatlänge außerhalb der Grenze" }
        require(alsoAt.size <= QuoteVerifier.MAX_PLACES && alsoAt.all { it.documentId == documentId })
    }

    companion object {
        const val MIN_TOPIC = 3
        const val MAX_TOPIC = 80
        const val MIN_GIST = 10
        const val MAX_GIST = 300
        val STATEMENT_ID = Regex("""[A-Z][A-Z0-9]{0,7}-[1-9][0-9]{0,3}""")
    }
}

/** How one statement stands to another. The [word] is what the linking format uses. */
internal enum class Stance(val word: String) {
    /** A denial of one party is directed against an assertion of another. */
    DENIES("bestreitet"),
    /** An admission of one party concerns an assertion of another. */
    ADMITS("gesteht zu"),
    /** Two assertions cannot both be true – of two parties, or of one party in two places. */
    CONTRADICTS("widerspricht"),
    /** A passage of a source speaks for an assertion. */
    SUPPORTS("stützt"),
    /** A passage of a source speaks against an assertion. */
    SPEAKS_AGAINST("spricht dagegen");

    companion object {
        fun ofWord(word: String): Stance? = entries.firstOrNull { it.word.equals(word.trim(), ignoreCase = true) }
    }
}

/** [from] takes the [stance] towards [to]. A link is a reading of two passages, never a finding of fact. */
internal data class CaseLink(val fromId: String, val toId: String, val stance: Stance) {
    init { require(CaseStatement.STATEMENT_ID.matches(fromId) && CaseStatement.STATEMENT_ID.matches(toId) && fromId != toId) }
}

/**
 * The whole file. Construction checks every reference and every quote; a file that exists is consistent:
 * every paper has a known author (a submission: a party to the dispute), every statement stands in a known paper,
 * has a kind that paper can carry and a
 * quote that [QuoteVerifier] finds on the stated page in the stated paragraph (and at every further place it names),
 * and every link obeys [linkProblem].
 */
internal class CaseFile(
    parties: List<CaseParty>,
    documents: List<CaseDocument>,
    statements: List<CaseStatement> = emptyList(),
    links: List<CaseLink> = emptyList()
) {
    val parties: List<CaseParty> = parties.toList()
    val documents: List<CaseDocument> = documents.toList()
    val statements: List<CaseStatement> = statements.toList()
    val links: List<CaseLink>

    private val partyById: Map<String, CaseParty>
    private val documentById: Map<String, CaseDocument>
    private val statementById: Map<String, CaseStatement>
    private val labels: Map<String, String>

    init {
        require(this.parties.size in 1..MAX_PARTIES) { "Zahl der Parteien außerhalb der Grenze" }
        require(this.documents.size in 1..MAX_DOCUMENTS) { "Zahl der Schriftstücke außerhalb der Grenze" }
        require(this.statements.size <= MAX_STATEMENTS) { "Zu viele Aussagen" }
        require(links.size <= MAX_LINKS) { "Zu viele Verbindungen" }
        partyById = this.parties.associateBy { it.id }
        require(partyById.size == this.parties.size) { "Parteikürzel doppelt" }
        documentById = this.documents.associateBy { it.id }
        require(documentById.size == this.documents.size) { "Kürzel eines Schriftstücks doppelt" }
        this.documents.forEach { document ->
            val author = requireNotNull(partyById[document.authorId]) { "Verfasser von ${document.id} unbekannt" }
            // Only who takes part in the dispute files a submission; a witness, an expert or the court does not.
            require(!document.kind.pleading || author.role.litigant) { "${document.id}: ${document.kind.label} stammt von keiner Partei des Verfahrens" }
        }
        statementById = this.statements.associateBy { it.id }
        require(statementById.size == this.statements.size) { "Kennung einer Aussage doppelt" }
        this.statements.forEach { statement ->
            val document = requireNotNull(documentById[statement.documentId]) { "Schriftstück zu ${statement.id} unbekannt" }
            require(statement.kind.pleading == document.kind.pleading) { "${statement.id}: ${statement.kind.word} passt nicht zu ${document.kind.label}" }
            require((statement.alsoAt + statement.locator).all { it.page <= document.pages.size }) { "${statement.id}: Seite gibt es nicht" }
            (listOf(statement.locator) + statement.alsoAt).forEach { stated ->
                val places = QuoteVerifier.placesOn(statement.quote, document, stated.page, statement.acrossLineBreak)
                require(places.isNotEmpty()) { "${statement.id}: Zitat steht nicht wortgleich auf Seite ${stated.page}" }
                require(places.any { it.paragraph == stated.paragraph && it.paragraphExact == stated.paragraphExact }) {
                    "${statement.id}: Absatzangabe zu Seite ${stated.page} stimmt nicht"
                }
            }
        }
        // A contradiction is one relation from whichever side it was reported, and a link reported twice is one
        // link: such a pair is kept once. Two different stances of one passage towards one assertion are refused.
        val seen = HashMap<Pair<String, String>, Stance>()
        this.links = links.filter { link ->
            val problem = linkProblem(statementById[link.fromId], statementById[link.toId], link.stance)
            require(problem == null) { "${link.fromId} → ${link.toId}: $problem" }
            val key = if (link.stance == Stance.CONTRADICTS && link.fromId > link.toId) link.toId to link.fromId else link.fromId to link.toId
            val known = seen.putIfAbsent(key, link.stance)
            require(known == null || known == link.stance) { "${link.fromId} → ${link.toId}: zwei verschiedene Haltungen zur selben Behauptung" }
            known == null
        }
        // Two papers of one kind and day (two complaints of the same date) are told apart by their key.
        val plain = this.documents.groupingBy { it.label }.eachCount()
        labels = this.documents.associate { it.id to if (plain.getValue(it.label) > 1) "${it.label} [${it.id}]" else it.label }
    }

    fun party(id: String): CaseParty? = partyById[id]
    fun document(id: String): CaseDocument? = documentById[id]
    fun statement(id: String): CaseStatement? = statementById[id]

    /** Who says it: the author of the paper the statement stands in. */
    fun partyOf(statement: CaseStatement): CaseParty = partyById.getValue(documentById.getValue(statement.documentId).authorId)

    /** „Klage vom 03.02.2025, S. 2, Abs. 3“ – the place reference every statement of a report carries. */
    fun place(locator: Locator): String = labels.getValue(locator.documentId) + ", " + locator.short
    fun place(statement: CaseStatement): String = place(statement.locator)
    fun documentLabel(documentId: String): String = labels.getValue(documentId)

    /** This file with further statements and links; everything is checked again. */
    fun with(statements: List<CaseStatement> = emptyList(), links: List<CaseLink> = emptyList()): CaseFile =
        CaseFile(parties, documents, this.statements + statements, this.links + links)

    companion object {
        const val MAX_PARTIES = 24
        const val MAX_DOCUMENTS = 120
        const val MAX_STATEMENTS = 2_000
        const val MAX_LINKS = 4_000

        /**
         * Why [from] cannot take [stance] towards [to], or null when the link is well formed. The rules are about
         * form only – which kinds of passages can stand in which relation – and say nothing about the merits:
         *  - a denial denies, and an admission admits, an assertion of ANOTHER party;
         *  - a contradiction lies between two assertions (of two parties, or of one party in two places);
         *  - only a passage of a source supports or speaks against an assertion.
         * The authors are compared by the papers' authors, so [authorOf] is given by the caller.
         */
        fun linkProblem(from: CaseStatement?, to: CaseStatement?, stance: Stance, authorOf: (CaseStatement) -> String): String? {
            if (from == null || to == null) return "Aussage unbekannt"
            if (from.id == to.id) return "Aussage bezieht sich auf sich selbst"
            if (to.kind != StatementKind.ASSERTION) return "Ziel ist keine Behauptung"
            val sameAuthor = authorOf(from) == authorOf(to)
            return when (stance) {
                Stance.DENIES -> when {
                    from.kind != StatementKind.DENIAL -> "nur eine Bestreitung bestreitet"
                    sameAuthor -> "eine Partei bestreitet nicht ihr eigenes Vorbringen"
                    else -> null
                }
                Stance.ADMITS -> when {
                    from.kind != StatementKind.ADMISSION -> "nur ein Zugeständnis gesteht zu"
                    sameAuthor -> "eine Partei gesteht nicht ihr eigenes Vorbringen zu"
                    else -> null
                }
                Stance.CONTRADICTS -> if (from.kind != StatementKind.ASSERTION) "ein Widerspruch besteht zwischen zwei Behauptungen" else null
                Stance.SUPPORTS, Stance.SPEAKS_AGAINST ->
                    if (from.kind != StatementKind.EVIDENCE_PASSAGE) "nur eine Belegstelle stützt oder spricht dagegen" else null
            }
        }
    }

    private fun linkProblem(from: CaseStatement?, to: CaseStatement?, stance: Stance): String? =
        linkProblem(from, to, stance) { documentById.getValue(it.documentId).authorId }
}

/** Text hygiene shared by the package: what may be a key, and what may be a single line that a model wrote. */
internal object CaseText {
    val ID = Regex("""[A-Z][A-Z0-9]{0,7}""")

    /**
     * A single line of [min]..[max] characters without control characters and without the brackets of the stage's
     * display language, so that nothing a model or a paper wrote can pose as a directive when it is shown.
     */
    fun isLine(value: String, min: Int, max: Int): Boolean =
        value.length in min..max && value == value.trim() && value.none { it.isISOControl() || it == '\u2028' || it == '\u2029' } &&
            !value.contains("[[") && !value.contains("]]")
}
