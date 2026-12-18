package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.cognitive.OwnerDocumentDialogue
import at.heinz.deviceai.lanes.OwnerAreaDeviceModel
import at.heinz.deviceai.lanes.OwnerAreaDocument
import at.heinz.deviceai.ui.Command03HoloScript

/**
 * What the case file lane says and shows – pure, so that every sentence can be tested.
 *
 * The rules of the texts: a statement of a party is said as that party's statement („Die klagende Partei bringt vor“),
 * never as a fact; every passage carries its place (paper, page, paragraph); a passage is quoted whole or not at all;
 * what a model read is called a reading; what was not read or not evaluated is said. Text from the papers may carry
 * anything, so it is never able to pose as a display directive ([safe]).
 */
internal object CaseFileReports {
    enum class Work { BUILD, QUOTE, DATES }

    const val NO_DOCUMENTS = "In diesem Gespräch habe ich noch kein Dokument gelesen. Öffne zuerst die Schriftstücke – zum " +
        "Beispiel mit „Öffne das PDF …“ –, dann lege ich daraus die Akte an."
    const val NO_DOCUMENTS_FOR_QUOTE = "In diesem Gespräch habe ich noch kein Dokument gelesen, in dem ich das Zitat suchen " +
        "könnte. Öffne zuerst das Schriftstück, dann prüfe ich es Wort für Wort."
    const val BUSY = "Ich arbeite noch an der Akte; „Stopp“ bricht das ab."
    const val STARTED = "Gut, ich lege die Akte an. Das Modell auf dem Gerät liest die Dokumente Abschnitt für Abschnitt, " +
        "und jede Stelle, die es nennt, prüfe ich wörtlich nach. Den Fortschritt siehst du im Cockpit; „Stopp“ bricht ab."
    const val NOT_BUILT = "Gut, ich lege keine Akte an."
    const val NOTHING_LEFT = "Dann bleibt kein Dokument für die Akte übrig; ich lege keine an."
    const val WHICH_QUOTE = "Welches Zitat soll ich prüfen? Sag oder schreib es mir wörtlich, am besten in Anführungszeichen."
    const val CONTRADICTIONS_NEED_FILE = "Für die Widersprüche lege ich zuerst eine Akte an."
    const val LATER = "Zur Akte: "
    const val OUTDATED = "Seit dem Anlegen sind Dokumente dazugekommen oder weggefallen; sag „Leg die Akte neu an“, damit die " +
        "Akte sie berücksichtigt."
    const val WITHOUT_MODEL = "Zitate prüfen und die Daten zeigen, die wörtlich in den Dokumenten stehen, kann ich auch ohne Modell."
    val QUOTE_UNUSABLE = "Für eine Prüfung brauche ich eine Stelle mit mindestens ${QuoteVerifier.MIN_WORDS} Wörtern und " +
        "${QuoteVerifier.MIN_QUOTE} Zeichen, höchstens ${QuoteVerifier.MAX_QUOTE} Zeichen."
    private const val READS = "Welches Ereignis zu welchem Datum gehört, steht in der jeweiligen Stelle; die Zeitleiste ordnet " +
        "nur Daten, die wörtlich dort stehen."

    // ── Before the file ──────────────────────────────────────────────────────────────────────────────────────────

    fun modelUnavailable(state: OwnerAreaDeviceModel, preface: String? = null): String = listOfNotNull(preface,
        if (state == OwnerAreaDeviceModel.CLOUD_CHOSEN) CaseFileBuilder.CLOUD_CHOSEN else CaseFileBuilder.NOT_LOADED,
        WITHOUT_MODEL).joinToString(" ")

    /** Why a paper of this conversation cannot go into the file. */
    fun leftOut(document: OwnerAreaDocument): String = "„${name(document.name)}“ – " + when (document.textState) {
        OwnerDocumentDialogue.TextState.NO_TEXT_LAYER -> "es hat keine Textebene (ein Scan), und eine Texterkennung hat die App nicht"
        OwnerDocumentDialogue.TextState.NEEDS_ANDROID_15 -> "seinen Text kann die App erst ab Android 15 lesen"
        OwnerDocumentDialogue.TextState.EXTRACTED -> "es hat keine Seite"
    }

    fun noTextAtAll(left: List<String>): String =
        "Keines der Dokumente dieser Sitzung hat lesbaren Text, ohne Text kann ich keine Akte anlegen: ${left.joinToString("; ")}."

    /** The question before the file is built: what each paper is, who wrote it, of which day. */
    fun registration(entries: List<PaperEntry>, left: List<String>, preface: String?, replacing: Boolean,
                     notes: List<String> = emptyList(), changed: Boolean = false): String {
        val text = buildString {
            preface?.let { append(it).append(' ') }
            if (changed) append("Geändert. ")
            notes.forEach { append(it).append(' ') }
            if (changed) append("Jetzt ordne ich sie so ein: ")
            else append("Ich lege die Akte aus ").append(dative(entries.size, "Dokument", "Dokumenten")).append(" dieser Sitzung an")
                .append(if (replacing) "; die bisherige Akte ersetze ich" else "").append(". So ordne ich sie ein: ")
            entries.forEachIndexed { index, entry ->
                append(ordinal(index)).append(" „").append(name(entry.name)).append("“: ").append(describe(entry)).append(' ')
            }
            if (left.isNotEmpty()) append("Nicht dabei: ").append(left.joinToString("; ")).append(". ")
            append("Stimmt das? Sag „Ja“ – oder verbessere es, zum Beispiel ")
            append(if (entries.size == 1) "„Das ist ein Gutachten“ oder „Es ist vom 5. März 2025“. "
                else "„Das zweite ist ein Gutachten“ oder „Das erste ist vom 5. März 2025“. ")
            append("Lesen wird das Modell auf dem Gerät; jede Stelle, die es nennt, prüfe ich danach wörtlich gegen das ")
            append("Schriftstück. Das kann eine Weile dauern, „Stopp“ bricht ab, und nichts verlässt das Gerät.")
        }
        return compose(listOfNotNull(
            CaseDeck.stat("D1", "Akte", "${entries.size}", if (entries.size == 1) "Dokument zur Akte" else "Dokumente zur Akte"),
            CaseDeck.board("Dokumente der Akte", entries.mapIndexed { index, entry ->
                "${index + 1} · ${kindLabel(entry.kind, entry.mark)} · ${entry.author.label}" +
                    (entry.date?.let { " · " + CaseFigures.written(it) } ?: "")
            }, head = "Stimmt das?")), text)
    }

    fun noFileYet(documents: List<OwnerAreaDocument>): String = "Eine Akte gibt es in diesem Gespräch noch nicht. Gelesen " +
        "habe ich ${count(documents.size, "Dokument", "Dokumente")}: ${documents.joinToString("; ") { "„${name(it.name)}“" }}. " +
        "Sag „Leg eine Akte aus den Dokumenten an“, dann ordne ich sie ein und lege sie an."

    // ── The file ─────────────────────────────────────────────────────────────────────────────────────────────────

    /** The file as built: what it holds, how its assertions stand, and what was not read or not evaluated. */
    fun summary(outcome: CaseFileBuilder.Outcome, outdated: Boolean): String {
        val file = outcome.file
        val matrix = ContradictionMatrix.of(file)
        val text = buildString {
            append(builtLine(outcome))
            if (file.statements.isNotEmpty()) append(' ').append(kindsLine(file))
            if (matrix.rows.isNotEmpty()) append(' ').append(ratingsLine(matrix))
            coverage(outcome).takeIf { it.isNotEmpty() }?.let { append(' ').append(it) }
            if (outdated) append(' ').append(OUTDATED)
            if (file.statements.isNotEmpty()) append(" Sag „Zeig mir die Widersprüche“, „Mach eine Zeitleiste“ oder „Prüf dieses Zitat: …“.")
            if (file.statements.isNotEmpty()) append(' ').append(ContradictionMatrix.NOTICE)
        }
        return compose(listOfNotNull(
            CaseDeck.stat("D1", "Akte", "${file.statements.size}",
                "Aussagen mit geprüfter Fundstelle aus ${dative(file.documents.size, "Dokument", "Dokumenten")}"),
            if (matrix.rows.isNotEmpty()) ratings("D2", matrix) else null,
            CaseDeck.board("Akte", file.documents.map { document ->
                "${shortLabel(file, document.id)}: ${count(file.statements.count { it.documentId == document.id }, "Aussage", "Aussagen")}"
            })), text)
    }

    /**
     * The contradictions of the file, each in the sentences of [ContradictionMatrix.Matrix.finding]: who submits what,
     * where, and what stands against it – the first ones spoken in full, the rest on the board with their places.
     */
    fun contradictions(outcome: CaseFileBuilder.Outcome, outdated: Boolean, justBuilt: Boolean = false): String {
        val file = outcome.file
        val matrix = ContradictionMatrix.of(file)
        val rows = distinctContradictions(matrix)
        val text = StringBuilder()
        if (justBuilt) text.append(builtLine(outcome)).append(' ')
        when {
            matrix.rows.isEmpty() -> text.append("In der Akte steht keine Behauptung einer Partei, die ich gegenüberstellen könnte.")
            rows.isEmpty() -> text.append("In der Akte steht kein Widerspruch. ").append(ratingsLine(matrix))
            else -> {
                // A contradiction between two assertions is one finding, but both assertions are rated as contradiction.
                val involved = matrix.count(ContradictionMatrix.Rating.CONTRADICTION)
                text.append(if (rows.size == 1) "In der Akte steht ein Widerspruch; " else "In der Akte stehen ${rows.size} Widersprüche; ")
                    .append(involvedLine(involved, matrix.rows.size)).append('.')
                var spoken = 0
                var said = 0
                for ((index, row) in rows.withIndex()) {
                    val finding = matrix.finding(row).joinToString(" ")
                    // Each finding whole or not at all: a passage is never cut.
                    if (index > 0 && (index >= SPOKEN_FINDINGS || spoken + finding.length > MAX_SPOKEN)) break
                    text.append(' ')
                    if (rows.size > 1) text.append(ordinal(index)).append(": ")
                    text.append(finding)
                    spoken += finding.length
                    said++
                }
                val rest = rows.drop(said)
                if (rest.isNotEmpty()) {
                    text.append(if (rest.size == 1) " Ein weiterer: " else " Weitere: ")
                    text.append(rest.take(MORE_FINDINGS).joinToString("; ") { brief(file, it) })
                    if (rest.size > MORE_FINDINGS) text.append(" und ${rest.size - MORE_FINDINGS} weitere")
                    text.append('.')
                }
                val others = listOf(ContradictionMatrix.Rating.DISPUTED, ContradictionMatrix.Rating.ADMITTED,
                    ContradictionMatrix.Rating.SUPPORTED, ContradictionMatrix.Rating.UNSUPPORTED)
                    .filter { matrix.count(it) > 0 }.map { "${matrix.count(it)} ${it.label}" }
                if (others.isNotEmpty()) text.append(" Die übrigen Behauptungen: ").append(andList(others)).append('.')
            }
        }
        coverage(outcome).takeIf { it.isNotEmpty() }?.let { text.append(' ').append(it) }
        if (outdated) text.append(' ').append(OUTDATED)
        if (file.statements.isNotEmpty()) text.append(' ').append(ContradictionMatrix.NOTICE)
        return compose(listOfNotNull(
            if (matrix.rows.isNotEmpty()) CaseDeck.stat("D1", "Widersprüche", "${rows.size}",
                "Widersprüche · betroffen: ${matrix.count(ContradictionMatrix.Rating.CONTRADICTION)} von ${matrix.rows.size} Behauptungen") else null,
            if (matrix.rows.isNotEmpty()) ratings("D2", matrix) else null,
            if (rows.isEmpty()) null else CaseDeck.board("Widersprüche", rows.map { brief(file, it) })), text.toString())
    }

    /**
     * The rows rated as contradiction, a contradiction between two assertions once: the matrix shows it in the rows of
     * both, the report names it at the first.
     */
    fun distinctContradictions(matrix: ContradictionMatrix.Matrix): List<ContradictionMatrix.Row> {
        val covered = HashSet<Pair<String, String>>()
        return matrix.rows(ContradictionMatrix.Rating.CONTRADICTION).filter { row ->
            val pairs = row.conflicts.map { conflict ->
                val (a, b) = row.assertion.id to conflict.other.id
                if (a < b) a to b else b to a
            }
            val fresh = pairs.any { it !in covered }
            covered.addAll(pairs)
            fresh || row.opposing.isNotEmpty() || row.responseInconsistent
        }
    }

    /** „Übergabe“ – Klage S. 2, Abs. 3 gegen Klagebeantwortung S. 1, Abs. 2: a contradiction by its topic and places. */
    private fun brief(file: CaseFile, row: ContradictionMatrix.Row): String {
        val against = row.conflicts.map { it.other } + row.opposing +
            (if (row.responseInconsistent) row.denials + row.admissions else emptyList())
        return "„${row.assertion.topic}“ – ${shortPlace(file, row.assertion)} gegen " +
            (against.firstOrNull()?.let { shortPlace(file, it) } ?: "die Gegenseite") + (if (against.size > 1) " u. a." else "")
    }

    /** The time line of the file ([CaseTimeline]): the papers' own dates and the dates that stand in passages. */
    fun timeline(outcome: CaseFileBuilder.Outcome, outdated: Boolean): String {
        val file = outcome.file
        val entries = CaseTimeline.of(file)
        val text = StringBuilder()
        if (entries.isEmpty()) {
            text.append("In der Akte steht kein Datum: Keines der Dokumente hat ein erkanntes Datum, und in keiner geprüften ")
                .append("Stelle steht ein Datum mit Tag, Monat und Jahr.")
        } else {
            if (entries.size == 1) text.append("In der Zeitleiste der Akte steht ein Eintrag.")
            else text.append("In der Zeitleiste der Akte stehen ${entries.size} Einträge, vom ").append(entries.first().written)
                .append(" bis ").append(entries.last().written).append('.')
            entries.take(SPOKEN_ENTRIES).forEach { entry -> text.append(' ').append(entryLine(file, entry)) }
            if (entries.size > SPOKEN_ENTRIES) text.append(' ').append(onBoard(entries.size))
            val shared = CaseTimeline.sharedDays(entries)
            if (shared.isNotEmpty()) text.append(" An ").append(dative(shared.size, "Tag", "Tagen"))
                .append(" nennen Stellen verschiedener Schriftstücke dasselbe Datum: ")
                .append(andList(shared.keys.sorted().take(5).map { CaseFigures.written(it) })).append('.')
            text.append(' ').append(READS)
        }
        if (outcome.notEvaluated.isNotEmpty() || outcome.left.isNotEmpty())
            text.append(" Nicht alle Teile der Dokumente sind ausgewertet; sag „Zeig mir die Akte“ für die Einzelheiten.")
        if (outdated) text.append(' ').append(OUTDATED)
        return compose(listOfNotNull(
            if (entries.isEmpty()) null else CaseDeck.timeline("D3", "Zeitleiste der Akte", entries.take(5).map { entry ->
                entry.written to (entry.statement?.topic ?: kindLabel(file.document(entry.documentId)!!.kind, null))
            }),
            if (entries.isEmpty()) null else CaseDeck.board("Zeitleiste", entries.take(BOARD_LINES).map { entry ->
                "${entry.written} · " + (entry.statement?.let { "${it.topic} · ${shortPlace(file, it)}" }
                    ?: "${shortLabel(file, entry.documentId)} (Datum des Schriftstücks)")
            })), text.toString())
    }

    /** The dates that stand literally in the papers, without a file ([PaperDates]). */
    fun paperDates(read: SessionReading.Read, entries: List<PaperDates.Entry>): String {
        val text = StringBuilder()
        when {
            read.papers.isEmpty() -> text.append("In keinem Dokument dieser Sitzung habe ich lesbaren Text gefunden.")
            entries.isEmpty() -> text.append("In ").append(if (read.papers.size == 1) "dem Dokument" else "den ${read.papers.size} Dokumenten")
                .append(" dieser Sitzung steht kein Datum mit Tag, Monat und Jahr.")
            else -> {
                text.append("Eine Akte gibt es noch nicht – hier sind die Daten, die wörtlich in ")
                    .append(if (read.papers.size == 1) "dem Dokument" else "den ${read.papers.size} Dokumenten").append(" stehen: ")
                    .append(if (entries.size >= PaperDates.MAX_ENTRIES) "mindestens " else "").append(count(entries.size, "Stelle", "Stellen"))
                if (entries.size > 1) text.append(" vom ").append(entries.first().written).append(" bis ").append(entries.last().written)
                text.append('.')
                entries.take(SPOKEN_DATES).forEach { entry ->
                    text.append(' ').append(entry.written).append(": »").append(entry.excerpt).append("« (")
                        .append(paperPlace(entry.name, entry.page, entry.paragraph, entry.paragraphExact)).append(").")
                }
                if (entries.size > SPOKEN_DATES) text.append(' ').append(onBoard(entries.size))
                text.append(" Welches Ereignis zu welchem Datum gehört, steht im jeweiligen Satz. Für eine Zeitleiste mit den ")
                    .append("Aussagen der Parteien sag „Leg eine Akte aus den Dokumenten an“.")
            }
        }
        coverage(read).takeIf { it.isNotEmpty() }?.let { text.append(' ').append(it) }
        return compose(listOfNotNull(
            if (entries.isEmpty()) null else CaseDeck.timeline("D3", "Daten in den Dokumenten", entries.take(5).map { entry ->
                entry.written to "„${entry.name}“ S. ${entry.page}"
            }),
            if (entries.isEmpty()) null else CaseDeck.board("Daten in den Dokumenten", entries.take(BOARD_LINES).map { entry ->
                "${entry.written} · „${entry.name}“ S. ${entry.page}" + (entry.paragraph?.let { ", Abs. $it" } ?: "")
            })), text.toString())
    }

    /** The answer of a quote check: the verdict, every place, and – where it differs – the paper's own wording. */
    fun quote(result: QuoteCheck.Result, read: SessionReading.Read): String {
        val searched = if (read.papers.size == 1) "dem Dokument dieser Sitzung" else "den ${read.papers.size} Dokumenten dieser Sitzung"
        val text = StringBuilder()
        when (result.verdict) {
            QuoteCheck.Verdict.UNUSABLE -> text.append(QUOTE_UNUSABLE)
            QuoteCheck.Verdict.VERBATIM -> {
                text.append("Das steht wörtlich so da: ").append(hits(result.hits)).append('.')
                if (result.hits.any { it.acrossLineBreak }) text.append(" Ein Wort ist dort am Zeilenende getrennt.")
            }
            QuoteCheck.Verdict.SPELLING_DIFFERS -> text.append("Bis auf Anführungszeichen, Apostrophe oder Striche steht das so da: ")
                .append(hits(result.hits)).append(". Im Schriftstück heißt es: »").append(source(result)).append("«.")
            QuoteCheck.Verdict.LOOSELY -> text.append("Wortgleich steht das so nicht da. Dieselben Wörter in derselben Reihenfolge, ")
                .append("aber mit anderer Groß- und Kleinschreibung oder anderen Satzzeichen, stehen hier: ").append(hits(result.hits))
                .append(". Im Schriftstück heißt es: »").append(source(result)).append("«.")
            QuoteCheck.Verdict.NOT_FOUND -> text.append(if (read.papers.isEmpty()) "In keinem Dokument dieser Sitzung habe ich lesbaren Text gefunden."
                else "Das steht so in keinem von $searched – auch nicht mit anderer Groß- und Kleinschreibung oder anderen Satzzeichen.")
            QuoteCheck.Verdict.NOT_CHECKED -> text.append("Die Prüfung hat ihre Rechengrenze erreicht, bevor sie fertig war; ob die ")
                .append("Stelle wörtlich dasteht, kann ich deshalb nicht sagen.")
        }
        if (result.verdict != QuoteCheck.Verdict.UNUSABLE) coverage(read).takeIf { it.isNotEmpty() }?.let { text.append(' ').append(it) }
        val verdict = when (result.verdict) {
            QuoteCheck.Verdict.VERBATIM -> "wörtlich"
            QuoteCheck.Verdict.SPELLING_DIFFERS -> "fast wörtlich"
            QuoteCheck.Verdict.LOOSELY -> "nicht wörtlich"
            QuoteCheck.Verdict.NOT_FOUND -> "nicht gefunden"
            QuoteCheck.Verdict.NOT_CHECKED -> "ungeprüft"
            QuoteCheck.Verdict.UNUSABLE -> null
        }
        return compose(listOfNotNull(
            verdict?.let { CaseDeck.stat("D1", "Zitat", it, "in ${dative(read.papers.size, "Dokument", "Dokumenten")} gesucht") },
            verdict?.let {
                CaseDeck.board("Zitatprüfung", listOf("»${result.quote}«") + result.hits.flatMap { hit ->
                    hit.places.map { place -> paperPlace(hit.paper.name, place.page, place.paragraph, place.paragraphExact) }
                }, head = when (result.verdict) {
                    QuoteCheck.Verdict.VERBATIM -> "Wörtlich gefunden"
                    QuoteCheck.Verdict.SPELLING_DIFFERS -> "Nur Zeichen abweichend"
                    QuoteCheck.Verdict.LOOSELY -> "Gleiche Wörter, andere Schreibung"
                    QuoteCheck.Verdict.NOT_CHECKED -> "Nicht entschieden"
                    else -> "Nicht gefunden"
                })
            }), text.toString())
    }

    fun failed(failure: Throwable, work: Work): String = when {
        failure is CaseFileBuilder.Refused -> failure.message.orEmpty()
        failure is java.util.concurrent.CancellationException -> when (work) {
            Work.BUILD -> "Gestoppt – die Akte ist nicht angelegt."
            Work.QUOTE -> "Gestoppt – das Zitat ist nicht geprüft."
            Work.DATES -> "Gestoppt – die Daten sind nicht gesucht."
        }
        failure is IllegalStateException && failure.message == BUSY_HOST -> "Gerade läuft ein anderer Auftrag; " + when (work) {
            Work.BUILD -> "die Akte habe ich nicht angelegt."
            Work.QUOTE -> "das Zitat habe ich nicht geprüft."
            Work.DATES -> "die Daten habe ich nicht gesucht."
        } + " Versuch es gleich noch einmal."
        else -> when (work) {
            Work.BUILD -> "Beim Anlegen der Akte ist ein Fehler aufgetreten (${failure.javaClass.simpleName}); es ist keine Akte entstanden."
            Work.QUOTE -> "Beim Prüfen des Zitats ist ein Fehler aufgetreten (${failure.javaClass.simpleName}); es ist nicht geprüft."
            Work.DATES -> "Beim Suchen der Daten ist ein Fehler aufgetreten (${failure.javaClass.simpleName})."
        }
    }

    /** The refusal of the Activity when another job holds the work lane (AgentActivity, OwnerAreaAdapter.runDeviceJob). */
    const val BUSY_HOST = "Ein anderer Auftrag läuft bereits"

    /** The text of a report without its displays, for a report that arrives after the owner moved on. */
    fun withoutDisplays(text: String): String = Command03HoloScript.parse(text).text

    // ── Pieces ───────────────────────────────────────────────────────────────────────────────────────────────────

    private const val SPOKEN_FINDINGS = 2
    private const val MORE_FINDINGS = 6
    private const val MAX_SPOKEN = 3_000
    private const val SPOKEN_ENTRIES = 5
    private const val SPOKEN_DATES = 4
    private const val BOARD_LINES = 8

    private fun builtLine(outcome: CaseFileBuilder.Outcome): String {
        val file = outcome.file
        val documents = count(file.documents.size, "Dokument", "Dokumente")
        if (file.statements.isEmpty()) return "Die Akte ist angelegt ($documents), aber das Modell hat darin keine Aussage gefunden, " +
            "deren Wortlaut ich bestätigen konnte."
        return "Die Akte ist angelegt: $documents, ${count(file.statements.size, "Aussage", "Aussagen")} mit wörtlich geprüfter " +
            "Fundstelle" + (if (file.links.isEmpty()) "." else " und ${count(file.links.size, "Bezug", "Bezüge")} zwischen ihnen.")
    }

    private fun kindsLine(file: CaseFile): String = "Darunter " + andList(StatementKind.entries.mapNotNull { kind ->
        file.statements.count { it.kind == kind }.takeIf { it > 0 }?.let { count(it, kind.word, plural(kind)) }
    }) + "."

    private fun plural(kind: StatementKind): String = when (kind) {
        StatementKind.ASSERTION -> "Behauptungen"
        StatementKind.DENIAL -> "Bestreitungen"
        StatementKind.ADMISSION -> "Zugeständnisse"
        StatementKind.EVIDENCE_OFFER -> "Beweisanbote"
        StatementKind.REQUEST -> "Anträge"
        StatementKind.LEGAL_ARGUMENT -> "Rechtsausführungen"
        StatementKind.EVIDENCE_PASSAGE -> "Belegstellen"
    }

    private fun ratingsLine(matrix: ContradictionMatrix.Matrix): String {
        if (matrix.rows.size == 1) return "Die eine Behauptung der Akte ist ${ratingWord(matrix.rows.single().rating)}."
        val parts = ContradictionMatrix.Rating.entries.filter { matrix.count(it) > 0 }.map { "${matrix.count(it)} ${ratingWord(it)}" }
        return "Einstufung der ${matrix.rows.size} Behauptungen: ${andList(parts)}."
    }

    /** „betroffen sind 4 von 5 Behauptungen“, „betroffen ist eine von 5 Behauptungen“, „betroffen sind alle 4 Behauptungen“. */
    private fun involvedLine(involved: Int, total: Int): String = when {
        involved == total && total > 1 -> "betroffen sind alle $total Behauptungen"
        involved == 1 && total == 1 -> "betroffen ist die eine Behauptung der Akte"
        involved == 1 -> "betroffen ist eine von $total Behauptungen"
        else -> "betroffen sind $involved von $total Behauptungen"
    }

    private fun ratingWord(rating: ContradictionMatrix.Rating): String =
        if (rating == ContradictionMatrix.Rating.CONTRADICTION) "im Widerspruch" else rating.label

    private fun ratings(slot: String, matrix: ContradictionMatrix.Matrix): String? = CaseDeck.table(slot, "Einstufung",
        listOf("Einstufung", "Behauptungen"), ContradictionMatrix.Rating.entries.map { listOf(it.label, "${matrix.count(it)}") })

    /** What the owner must know about the reading: papers left out, pieces not evaluated, pages without text. */
    private fun coverage(outcome: CaseFileBuilder.Outcome): String {
        val file = outcome.file
        val parts = ArrayList<String>()
        if (outcome.left.isNotEmpty()) parts.add("Nicht dabei: " + outcome.left.joinToString("; ") + ".")
        if (outcome.notEvaluated.isNotEmpty()) parts.add("Nicht ausgewertet: " + outcome.notEvaluated.take(6).joinToString("; ") +
            (if (outcome.notEvaluated.size > 6) " und ${outcome.notEvaluated.size - 6} weitere Abschnitte" else "") + ".")
        val pages = outcome.papers.flatMap { paper ->
            val label = file.documentLabel(paper.document.id)
            listOfNotNull(
                paper.withoutText.takeIf { it.isNotEmpty() }?.let { "$label ${pageList(it)} ohne Text" },
                paper.unreadable.takeIf { it.isNotEmpty() }?.let { "$label ${pageList(it)} nicht lesbar" },
                paper.kept.takeIf { it.isNotEmpty() }?.let { "$label ${pageList(it)} nur aus dem beim Öffnen gespeicherten, möglicherweise gekürzten Text" },
                paper.cutAfter?.let { "$label nur bis S. $it gelesen" })
        }
        if (pages.isNotEmpty()) parts.add("Beim Lesen: " + pages.joinToString("; ") + ".")
        if (outcome.linkTasksPossible > outcome.linkTasks && outcome.linkTasks > 0)
            parts.add("Bezüge habe ich in ${outcome.linkTasks} von ${outcome.linkTasksPossible} Gruppen von Aussagen gesucht.")
        return parts.joinToString(" ")
    }

    private fun coverage(read: SessionReading.Read): String {
        val parts = read.papers.flatMap { paper ->
            val name = "„${name(paper.name)}“"
            listOfNotNull(
                paper.withoutText.takeIf { it.isNotEmpty() }?.let { "$name ${pageList(it)} ohne Text" },
                paper.unreadable.takeIf { it.isNotEmpty() }?.let { "$name ${pageList(it)} nicht lesbar" },
                paper.kept.takeIf { it.isNotEmpty() }?.let { "$name ${pageList(it)} nur aus dem beim Öffnen gespeicherten, möglicherweise gekürzten Text" },
                paper.cutAfter?.let { "$name nur bis S. $it" })
        } + read.left.map { "„${name(it)}“ ohne lesbare Seite" }
        return if (parts.isEmpty()) "" else "Nicht oder nur teilweise durchsucht: " + parts.joinToString("; ") + "."
    }

    private fun entryLine(file: CaseFile, entry: CaseTimeline.Entry): String {
        val statement = entry.statement ?: return "${entry.written}: ${file.documentLabel(entry.documentId)} (Datum des Schriftstücks)."
        return "${entry.written}: ${statement.kind.word} ${genitive(file.partyOf(statement).role)} zum Thema „${statement.topic}“ (${entry.place})."
    }

    private fun onBoard(total: Int): String =
        if (total <= BOARD_LINES) "Alle $total stehen auf der Tafel." else "Auf der Tafel stehen die ersten $BOARD_LINES von $total."

    private fun hits(hits: List<QuoteCheck.Hit>): String = hits.joinToString("; ") { hit ->
        "„${name(hit.paper.name)}“, " + hit.places.joinToString(" und ") { place(it.page, it.paragraph, it.paragraphExact) }
    }

    private fun source(result: QuoteCheck.Result): String = result.hits.first().places.first().sourceText

    private fun describe(entry: PaperEntry): String = buildString {
        append(kindLabel(entry.kind, entry.mark)).append(' ').append(genitive(entry.author))
        append(entry.date?.let { " vom " + CaseFigures.written(it) } ?: ", ohne erkanntes Datum")
        if (entry.authorAssumed) append(" (Verfasser angenommen)")
        append('.')
    }

    private fun kindLabel(kind: DocumentKind, mark: String?): String = kind.label + (mark?.let { " $it" } ?: "")

    private fun genitive(role: PartyRole): String = when (role) {
        PartyRole.CLAIMANT -> "der klagenden Partei"
        PartyRole.DEFENDANT -> "der beklagten Partei"
        PartyRole.INTERVENER -> "des Nebenintervenienten"
        PartyRole.COURT -> "des Gerichts"
        PartyRole.WITNESS -> "eines Zeugen"
        PartyRole.EXPERT -> "des Sachverständigen"
        PartyRole.THIRD_PARTY -> "eines Dritten"
    }

    /** The paper's name in the file, without its date where its kind alone tells it apart („Klage“). */
    private fun shortLabel(file: CaseFile, documentId: String): String {
        val document = file.document(documentId) ?: return documentId
        val sameKind = file.documents.count { it.kind == document.kind }
        return if (sameKind == 1) kindLabel(document.kind, document.mark) else file.documentLabel(documentId)
    }

    private fun shortPlace(file: CaseFile, statement: CaseStatement): String =
        shortLabel(file, statement.documentId) + " " + statement.locator.short

    private fun place(page: Int, paragraph: Int?, exact: Boolean): String = "S. $page" + when {
        paragraph == null -> ""
        exact -> ", Abs. $paragraph"
        else -> ", Abs. $paragraph (Absatzzählung geschätzt)"
    }

    private fun paperPlace(name: String, page: Int, paragraph: Int?, exact: Boolean): String =
        "„${name(name)}“, " + place(page, paragraph, exact)

    /** „S. 3–5, 9“. */
    fun pageList(pages: List<Int>): String {
        val sorted = pages.distinct().sorted()
        val runs = ArrayList<String>()
        var index = 0
        while (index < sorted.size) {
            var end = index
            while (end + 1 < sorted.size && sorted[end + 1] == sorted[end] + 1) end++
            runs.add(if (end == index) "${sorted[index]}" else "${sorted[index]}–${sorted[end]}")
            index = end + 1
        }
        return "S. " + runs.joinToString(", ")
    }

    private fun ordinal(index: Int): String = ORDINALS.getOrNull(index) ?: "Nummer ${index + 1}"
    private val ORDINALS = listOf("Erstens", "Zweitens", "Drittens", "Viertens", "Fünftens", "Sechstens", "Siebtens", "Achtens")

    private fun count(value: Int, one: String, many: String): String = if (value == 1) "ein${article(one)} $one" else "$value $many"

    /** „einem Dokument“, „einer Behauptung“, „3 Dokumenten“ – after „aus“, „in“, „bei“, „an“. */
    private fun dative(value: Int, one: String, many: String, feminine: Boolean = false): String =
        if (value == 1) (if (feminine) "einer $one" else "einem $one") else "$value $many"

    /** The indefinite article's ending for the few nouns counted here. */
    private fun article(noun: String): String = when (noun) {
        "Aussage", "Behauptung", "Bestreitung", "Stelle", "Belegstelle", "Rechtsausführung" -> "e"
        else -> ""
    }

    private fun andList(parts: List<String>): String = when (parts.size) {
        0 -> ""
        1 -> parts[0]
        else -> parts.dropLast(1).joinToString(", ") + " und " + parts.last()
    }

    /** A file name as it is said: bounded, on one line. */
    private fun name(name: String): String = CaseDeck.field(name, 80)

    /** Answer text and displays: the displays first, each on a line of its own, then the text, made harmless. */
    private fun compose(directives: List<String>, text: String): String = (directives + safe(text.trim())).joinToString("\n")

    /** Two brackets in a row from a paper or a name can never open or close a display directive. */
    fun safe(text: String): String = text.replace(DOUBLE_OPEN, "[\u200B").replace(DOUBLE_CLOSE, "]\u200B")
    private val DOUBLE_OPEN = Regex("""\[(?=\[)""")
    private val DOUBLE_CLOSE = Regex("""](?=])""")
}

/**
 * The displays of the case file on the holo deck (ui/Command03HoloScript): every directive is built from bounded,
 * cleaned fields and read back once with the deck's own parser – a directive the deck would not take is dropped, so
 * nothing of it is ever shown or spoken as text.
 */
internal object CaseDeck {
    private const val MAX_BODY = 600

    fun stat(slot: String, title: String, value: String, label: String): String? =
        checked("[[$slot zahl | ${field(title, 48)} | ${field(value, 16)} | ${field(label, 90)}]]")

    fun table(slot: String, title: String, header: List<String>, rows: List<List<String>>): String? {
        val data = (listOf(header.take(4).map { cell(it, 18) }) + rows.take(5).map { row -> row.take(4).map { cell(it, 26) } })
            .joinToString("; ") { it.joinToString(", ") }
        return checked("[[$slot tabelle | ${field(title, 48)} | $data]]")
    }

    fun timeline(slot: String, title: String, items: List<Pair<String, String>>): String? {
        val data = items.take(5).joinToString("; ") { (at, label) -> field(at, 16).replace('=', '-') + "=" + field(label, 80) }
        return checked("[[$slot zeitachse | ${field(title, 48)} | $data]]")
    }

    /** The board: [head] as its heading line, then [lines] as long as the directive's bound allows. */
    fun board(title: String, lines: List<String>, head: String? = null): String? {
        val start = "[[TAFEL | ${field(title, 80)} | "
        val kept = ArrayList<String>()
        head?.let { kept.add("#" + field(it, 120).trimStart('#', '=', ' ')) }
        for (line in lines) {
            if (kept.size >= 8) break
            val clean = field(line, 160).trimStart('#', '=', ' ')
            if (clean.isEmpty()) continue
            val body = (kept + clean).joinToString("; ")
            if (start.length - 2 + body.length > MAX_BODY) break
            kept.add(clean)
        }
        if (kept.none { !it.startsWith("#") }) return null
        return checked(start + kept.joinToString("; ") + "]]")
    }

    /** One field of a directive: no brackets, no field or list separators, one line, at most [max] characters. */
    fun field(text: String, max: Int): String {
        val out = StringBuilder(text.length)
        for (char in text) out.append(when {
            char == '[' -> '('
            char == ']' -> ')'
            char == '|' -> '/'
            char == ';' -> ','
            char == '`' -> '\''
            char.isISOControl() || char == '\u2028' || char == '\u2029' -> ' '
            else -> char
        })
        val flat = out.toString().replace("**", "*").replace("__", "_").replace(BLANKS, " ").trim()
        return if (flat.length <= max) flat else flat.take(max - 1).trimEnd() + "…"
    }

    private fun cell(text: String, max: Int): String = field(text, max).replace(CELL_BREAK, ",")

    private val BLANKS = Regex("""\s+""")
    private val CELL_BREAK = Regex(""",\s+""")

    private fun checked(directive: String): String? {
        val parsed = Command03HoloScript.parse(directive)
        return directive.takeIf { parsed.cues.size == 1 && parsed.text.isBlank() }
    }
}
