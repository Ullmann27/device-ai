package at.heinz.deviceai.legal.casefile

/**
 * The comparison of the file: every assertion against what the other side says to it, what the same party says
 * elsewhere and what the sources show – with a rating per assertion.
 *
 * The rating describes the state of the papers, not the truth and not the outcome:
 *  - [Rating.CONTRADICTION]: another assertion or a passage of a source stands against it, or the other side both
 *    admits and denies it;
 *  - [Rating.DISPUTED]: the other side denies it and nothing stands against it beyond that;
 *  - [Rating.ADMITTED]: the other side admits it and nobody denies it;
 *  - [Rating.SUPPORTED]: a passage of a source speaks for it and nobody responded;
 *  - [Rating.UNSUPPORTED]: no response and no passage was found in the papers that were evaluated.
 * Whether an assertion that nobody denied counts as admitted, and what a piece of evidence proves, is for the court
 * to judge; the matrix never draws that conclusion.
 *
 * Every relation comes from a link a model proposed and [CaseFile] accepted in form. The matrix adds the one thing
 * that can be read off mechanically: when two passages linked as contradicting each carry dates or euro amounts and
 * share none, the conflict is founded on the figures ([Basis.FIGURES_DIFFER]); otherwise it is a reading that a
 * person has to check ([Basis.READING]).
 */
internal object ContradictionMatrix {
    enum class Rating(val label: String) {
        CONTRADICTION("Widerspruch"), DISPUTED("bestritten"), ADMITTED("zugestanden"), SUPPORTED("belegt"), UNSUPPORTED("unbelegt")
    }

    enum class Basis { FIGURES_DIFFER, READING }

    /**
     * What every report built from a matrix has to say about itself: what was checked by machine, what a model read,
     * what was not checked at all, and that a rating is no judgment.
     */
    const val NOTICE = "Wortlaut und Fundstelle jeder Stelle sind maschinell gegen das Schriftstück geprüft; Datum und Betrag stammen nur aus solchen Stellen. " +
        "Welche Art eine Aussage hat und welche Stelle sich auf welche bezieht, hat ein Sprachmodell gelesen und ist am Wortlaut nachzuprüfen. " +
        "Ob die Auswertung vollständig ist, wurde nicht geprüft. " +
        "Die Einstufung beschreibt den Stand der ausgewerteten Schriftstücke, nicht die Wahrheit einer Behauptung und nicht den Ausgang des Verfahrens."

    /** [other] stands against the row's assertion. [figures]: what differs on the face of the two passages. */
    data class Conflict(val other: CaseStatement, val sameParty: Boolean, val basis: Basis, val figures: List<String>)

    data class Row(
        val assertion: CaseStatement,
        val rating: Rating,
        val conflicts: List<Conflict>,
        val denials: List<CaseStatement>,
        val admissions: List<CaseStatement>,
        val supporting: List<CaseStatement>,
        val opposing: List<CaseStatement>
    ) {
        /** The other side says yes in one place and no in another. */
        val responseInconsistent: Boolean get() = denials.isNotEmpty() && admissions.isNotEmpty()
    }

    class Matrix internal constructor(val file: CaseFile, val rows: List<Row>) {
        fun count(rating: Rating): Int = rows.count { it.rating == rating }
        fun rows(rating: Rating): List<Row> = rows.filter { it.rating == rating }

        /**
         * The row in the sentences of a legal memorandum: who submits what, where, and what stands for and against
         * it – each passage verbatim with its place. Facts of the papers only; no assessment of evidence, no norm.
         */
        fun finding(row: Row): List<String> = buildList {
            val who = file.partyOf(row.assertion)
            add("${subject(who)} bringt vor: ${cited(row.assertion)}")
            row.conflicts.forEach { conflict ->
                val opener = if (conflict.sameParty) "Dieselbe Partei bringt an anderer Stelle vor" else "Dem hält ${subject(file.partyOf(conflict.other), false)} entgegen"
                add("$opener: ${cited(conflict.other)} " + when (conflict.basis) {
                    Basis.FIGURES_DIFFER -> "Die beiden Stellen nennen unterschiedliche Angaben (${conflict.figures.joinToString("; ")})."
                    Basis.READING -> "Dass sich die beiden Stellen ausschließen, ist eine Lesart der Auswertung und im Wortlaut nachzuprüfen."
                })
            }
            row.denials.forEach { add("${subject(file.partyOf(it))} bestreitet dieses Vorbringen: ${cited(it)}") }
            row.admissions.forEach { add("${subject(file.partyOf(it))} gesteht dieses Vorbringen zu: ${cited(it)}") }
            if (row.responseInconsistent) add("Die Gegenseite gesteht das Vorbringen damit an einer Stelle zu und bestreitet es an anderer.")
            row.supporting.forEach { add("Für das Vorbringen spricht: ${cited(it)}") }
            row.opposing.forEach { add("Gegen das Vorbringen spricht: ${cited(it)}") }
            if (row.rating == Rating.UNSUPPORTED) add("In den ausgewerteten Schriftstücken fand sich dazu weder eine Erklärung der Gegenseite noch eine Belegstelle.")
            if (row.rating == Rating.SUPPORTED) add("Eine Erklärung der Gegenseite dazu fand sich in den ausgewerteten Schriftstücken nicht.")
        }

        /** »passage« (paper, page, paragraph) – with the note that a word was joined over a line end where that is so. */
        fun cited(statement: CaseStatement): String = "»${statement.quote}« (${file.place(statement)}" +
            (if (statement.acrossLineBreak) "; im Schriftstück am Zeilenende getrennt" else "") + ")."
    }

    fun of(file: CaseFile): Matrix {
        val linksTo = file.links.groupBy { it.toId }
        val linksFrom = file.links.groupBy { it.fromId }
        fun statements(links: List<CaseLink>?, stance: Stance, id: (CaseLink) -> String): List<CaseStatement> =
            links.orEmpty().filter { it.stance == stance }.mapNotNull { file.statement(id(it)) }
        val rows = file.statements.filter { it.kind == StatementKind.ASSERTION }.map { assertion ->
            val incoming = linksTo[assertion.id]
            // A contradiction is one relation between two assertions; it shows in both rows.
            val against = (statements(incoming, Stance.CONTRADICTS) { it.fromId } +
                statements(linksFrom[assertion.id], Stance.CONTRADICTS) { it.toId }).distinctBy { it.id }
            val conflicts = against.map { other ->
                val figures = differingFigures(assertion.quote, other.quote)
                Conflict(other, file.partyOf(other).id == file.partyOf(assertion).id,
                    if (figures.isEmpty()) Basis.READING else Basis.FIGURES_DIFFER, figures)
            }
            val denials = statements(incoming, Stance.DENIES) { it.fromId }
            val admissions = statements(incoming, Stance.ADMITS) { it.fromId }
            val supporting = statements(incoming, Stance.SUPPORTS) { it.fromId }
            val opposing = statements(incoming, Stance.SPEAKS_AGAINST) { it.fromId }
            val rating = when {
                conflicts.isNotEmpty() || opposing.isNotEmpty() || (denials.isNotEmpty() && admissions.isNotEmpty()) -> Rating.CONTRADICTION
                denials.isNotEmpty() -> Rating.DISPUTED
                admissions.isNotEmpty() -> Rating.ADMITTED
                supporting.isNotEmpty() -> Rating.SUPPORTED
                else -> Rating.UNSUPPORTED
            }
            Row(assertion, rating, conflicts, denials, admissions, supporting, opposing)
        }
        return Matrix(file, rows)
    }

    /**
     * What differs on the face of two passages: both name dates and share none, or both name euro amounts and share
     * none. An observation about the two texts – whether they speak of the same event is not decided here.
     */
    fun differingFigures(first: String, second: String): List<String> = buildList {
        val firstDates = CaseFigures.dates(first).map { it.date }.distinct()
        val secondDates = CaseFigures.dates(second).map { it.date }.distinct()
        if (firstDates.isNotEmpty() && secondDates.isNotEmpty() && firstDates.none { it in secondDates })
            add("Datum: " + firstDates.joinToString(", ") { CaseFigures.written(it) } + " gegenüber " + secondDates.joinToString(", ") { CaseFigures.written(it) })
        val firstAmounts = CaseFigures.amounts(first).map { it.cents }.distinct()
        val secondAmounts = CaseFigures.amounts(second).map { it.cents }.distinct()
        if (firstAmounts.isNotEmpty() && secondAmounts.isNotEmpty() && firstAmounts.none { it in secondAmounts })
            add("Betrag: " + firstAmounts.joinToString(", ") { CaseFigures.written(it) } + " gegenüber " + secondAmounts.joinToString(", ") { CaseFigures.written(it) })
    }

    /** „Die klagende Partei“ / „die klagende Partei“ – the party in the nominative, as a sentence needs it. */
    internal fun subject(party: CaseParty, capital: Boolean = true): String {
        val article = when (party.role) {
            PartyRole.CLAIMANT, PartyRole.DEFENDANT -> "die"
            PartyRole.COURT -> "das"
            PartyRole.INTERVENER, PartyRole.WITNESS, PartyRole.EXPERT, PartyRole.THIRD_PARTY -> "der"
        }
        val noun = when (party.role) {
            PartyRole.EXPERT -> "Sachverständige"
            PartyRole.THIRD_PARTY -> "Dritte"
            else -> party.role.label
        }
        return (if (capital) article.replaceFirstChar { it.uppercase() } else article) + " " + noun
    }
}
