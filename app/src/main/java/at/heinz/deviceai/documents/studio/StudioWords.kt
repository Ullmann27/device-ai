package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.cognitive.OwnerDeliverable
import at.heinz.deviceai.localmodel.ClaudeBrainFailure
import at.heinz.deviceai.localmodel.LocalModelThermalGuard

/** What the document studio's lane says. Every sentence says what really happened – nothing more. */
internal object StudioWords {
    const val ORIGIN_OWNER = "Zahlen: deine Angaben"
    const val ORIGIN_ANSWER = "Zahlen: aus der letzten Antwort im Gespräch"

    const val NO_STUDIO = "Das Dokumentstudio ist in dieser Fassung der App nicht angeschlossen – ein gestaltetes Dokument kann ich " +
        "gerade nicht erstellen."
    const val BUSY = "Gerade läuft noch ein anderer Auftrag. Sag es mir bitte noch einmal, wenn er fertig ist."
    const val LEFT = "Gut, dann lasse ich das."
    const val KEPT_PREVIEW = "Gut, dann bleibt es bei der Vorschau auf der Bühne – gespeichert ist nichts."
    const val OPENING = "Ich öffne den Druckdialog."
    const val STOPPED = "Gestoppt – es wurde kein Dokument erstellt."
    const val TOO_LITTLE = "Das Sprachmodell hat zu wenig brauchbaren Text geliefert, um daraus ein Dokument zu setzen. Es wurde " +
        "kein Dokument erstellt."
    const val UNREADABLE_AGAIN = "Auch so kann ich die Zahlen nicht eindeutig lesen. Jede Zahl braucht ihren Namen, zum Beispiel " +
        "„Wien 12, Graz 7, Linz 5“ – oder du nennst nur Zahlen: „3, 5, 4“."
    const val NO_NUMBERS = "In der letzten Antwort finde ich keine Liste von Zahlen, die ich zeichnen könnte – und erfinden werde ich " +
        "keine. Nenn mir die Zahlen, zum Beispiel „Jänner 3, Februar 5, März 4“."
    const val NOTHING = "In diesem Gespräch gibt es noch nichts, woraus ich ein Dokument machen könnte. Sag zum Beispiel „Mach mir " +
        "einen Bericht über die Geschichte der Eisenbahn“ oder „Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4“."
    private const val PRINT_HINT = "Jetzt öffnet sich der Druckdialog: Wähle dort „Als PDF speichern“ und den Ordner – oder einen Drucker."
    private const val OFFER = "Soll ich es dir auch als PDF setzen?"

    private fun what(wish: StudioWish.Figures): String = when {
        wish.chart != null && wish.table -> "das Diagramm mit Tabelle"
        wish.chart != null -> "das " + wish.chart.word
        else -> "die Tabelle"
    }

    fun askData(wish: StudioWish.Figures): String = "Gern. Welche Zahlen sollen in ${what(wish)}? Sag sie mir zum Beispiel so: " +
        "„Jänner 3, Februar 5, März 4“ – ich nehme nur, was du mir nennst."

    fun unreadable(): String = "Die Zahlen konnte ich nicht sicher lesen. Sag sie mir bitte als Liste aus Name und Zahl, zum Beispiel " +
        "„Jänner 3, Februar 5, März 4“. Ungefähre Angaben wie „über 3“ oder „mehr als 5“ zeichne ich nicht."

    fun askTopic(template: StudioTemplate): String = "Gern – worüber soll ${article(template)} sein? Nenn mir das Thema, zum Beispiel " +
        "„über die Geschichte der Eisenbahn“."

    private fun article(template: StudioTemplate): String = when (template) {
        StudioTemplate.PRESENTATION -> "die Präsentation"
        StudioTemplate.PROJECT_FOLDER -> "die Projektmappe"
        StudioTemplate.LEGAL_BRIEF -> "der Schriftsatz"
        StudioTemplate.REPORT -> "der Bericht"
    }

    private fun accusative(template: StudioTemplate): String = when (template) {
        StudioTemplate.PRESENTATION -> "eine Präsentation"
        StudioTemplate.PROJECT_FOLDER -> "eine Projektmappe"
        StudioTemplate.LEGAL_BRIEF -> "einen Schriftsatz"
        StudioTemplate.REPORT -> "einen Bericht"
    }

    /**
     * [cloud] here and below: the owner's cloud brain writes instead of the model on the device (setting „Modelle →
     * Gehirn“, the same model path). Then it is named, as the work tools' page summaries name it – never called the
     * model on the device.
     */
    fun noModel(wish: StudioWish.Written, cloud: Boolean = false): String = if (cloud)
        "Für ${accusative(wish.template)} über „${wish.topic}“ brauche ich das Cloud-Gehirn, und es ist gerade nicht bereit. " +
            "Diagramme und Tabellen aus deinen Zahlen gehen auch ohne Modell."
        else "Für ${accusative(wish.template)} über „${wish.topic}“ brauche ich das " +
        "Sprachmodell, und im Moment ist keines geladen. Lade das Modell in der Modellverwaltung und gib mir den Auftrag dann noch " +
        "einmal. Diagramme und Tabellen aus deinen Zahlen gehen auch ohne Modell."

    fun writing(wish: StudioWish.Written, cloud: Boolean = false): String = "Ich schreibe ${accusative(wish.template)} über " +
        "„${wish.topic}“ mit ${if (cloud) "dem Cloud-Gehirn" else "dem Sprachmodell auf dem Gerät"} – das dauert bis zu zwei " +
        "Minuten. Mit „Stopp“ brichst du ab."

    /** Who wrote a draft: „vom Cloud-Gehirn“ or „vom Sprachmodell auf dem Gerät“. */
    fun author(cloud: Boolean): String = if (cloud) "vom Cloud-Gehirn" else "vom Sprachmodell auf dem Gerät"

    fun topicTooLong(cloud: Boolean): String =
        "Das Thema ist für " + (if (cloud) "das Cloud-Gehirn" else "das Sprachmodell auf dem Gerät") + " zu lang."

    /** The work lane's refusal while another job holds it – the model was never asked. */
    private const val BUSY_REASON = "Ein anderer Auftrag läuft bereits"

    fun modelFailed(problem: String): String = when {
        problem.trim() == BUSY_REASON -> BUSY
        LocalModelThermalGuard.isThermal(problem) -> LocalModelThermalGuard.ownerMessage(problem) + " Es wurde kein Dokument erstellt."
        // The cloud brain reports a code (no key, offline, the owner's „ohne Internet“, …): its sentence, not the code.
        ClaudeBrainFailure.isClaude(problem.trim()) -> ClaudeBrainFailure.ownerMessage(problem.trim()) + " Es wurde kein Dokument erstellt."
        else -> "Das Sprachmodell hat keinen brauchbaren Text geliefert (" + problem.replace(Regex("\\s+"), " ").trim().take(160) +
            "). Es wurde kein Dokument erstellt."
    }

    fun impossible(reason: String): String = "Das kann ich so nicht setzen: $reason"

    fun refused(problems: List<StudioProblem>): String =
        "Das Dokument kann ich so nicht setzen: " + (problems.firstOrNull()?.text ?: "Es verletzt eine Grenze des Studios.")

    fun failed(error: Throwable): String {
        val reason = error.message?.replace(Regex("\\s+"), " ")?.trim()?.take(160)
        return if (reason == BUSY_REASON) BUSY
        else "Das Dokument ließ sich nicht gestalten" + (reason?.let { " ($it)" } ?: "") + ". Es wurde nichts gespeichert."
    }

    /** What the result was, for „Ich habe … gesetzt“. */
    fun source(result: OwnerDeliverable?, mine: Boolean): String = when {
        mine -> "das Dokument"
        result == null -> "das Ergebnis"
        else -> when (result.kind) {
            OwnerDeliverable.Kind.ASSISTANT_REPLY -> "die letzte Antwort"
            OwnerDeliverable.Kind.NEWS_BRIEFING -> "die Nachrichtenübersicht"
            OwnerDeliverable.Kind.PAGE_SUMMARY, OwnerDeliverable.Kind.DOCUMENT_DRAFT -> "die Zusammenfassung"
            OwnerDeliverable.Kind.MAIL_SUMMARY -> "die Zusammenfassung deiner Mails"
            OwnerDeliverable.Kind.RESEARCH -> "das Rechercheergebnis"
        }
    }

    /** The answer to a chart or table of numbers that is on the stage now. */
    fun figuresMade(wish: StudioWish.Figures, made: StudioComposition, show: Boolean): String {
        val count = made.data?.entries?.size ?: 0
        val values = if (count == 1) "1 Wert" else "$count Werten"
        val title = wish.title?.let { " „$it“" }.orEmpty()
        val drawn = made.chart?.label
        val head = when {
            drawn != null && wish.table -> "Dein $drawn mit Tabelle$title ($values)"
            drawn != null -> (if (made.chart == StudioChart.Kind.SHARE) "Deine Anteilsbalken" else "Dein $drawn") + "$title mit $values"
            else -> "Deine Tabelle$title mit ${if (count == 1) "1 Zeile" else "$count Zeilen"}"
        }
        val stands = if (drawn != null && made.chart == StudioChart.Kind.SHARE) " stehen auf der Bühne." else " steht auf der Bühne."
        return listOfNotNull(head + stands, made.notice, if (show) OFFER else PRINT_HINT).joinToString(" ")
    }

    /** What the preview on the stage shows of [made], as it is; null when it shows nothing. */
    fun onStage(made: StudioComposition): String? {
        val chart = made.stage.any { it.startsWith("[[GROSS") }
        val table = made.stage.any { it.startsWith("[[D4") }
        val board = made.stage.any { it.startsWith("[[TAFEL") }
        return when {
            chart && table -> "Diagramm und Tabelle stehen auf der Bühne."
            chart -> "Das Diagramm steht auf der Bühne."
            table -> "Die Tabelle steht auf der Bühne."
            board && made.data == null -> "Die Gliederung steht auf der Tafel."
            board -> "Die Zahlen stehen auf der Tafel."
            else -> null
        }
    }

    /** The answer to the last result set as a document. */
    fun resultMade(source: String, made: StudioComposition, slides: Int?, show: Boolean): String {
        val document = made.document
        val form = when (document.template) {
            StudioTemplate.PRESENTATION -> "als Präsentation" + (slides?.let { " mit $it Folien" } ?: "")
            StudioTemplate.PROJECT_FOLDER -> "als Projektmappe"
            StudioTemplate.LEGAL_BRIEF -> "als Schriftsatz"
            StudioTemplate.REPORT -> "als Bericht"
        }
        val head = "Ich habe $source $form gesetzt: „${document.title}“."
        return listOfNotNull(head, onStage(made), made.notice, if (show) OFFER else PRINT_HINT).joinToString(" ")
    }

    /** The answer to a document the model wrote. */
    fun writtenMade(wish: StudioWish.Written, made: StudioComposition, slides: Int?, complete: Boolean, cloud: Boolean = false): String {
        val title = made.document.title
        val kind = when (wish.template) {
            StudioTemplate.PRESENTATION -> "Die Präsentation „$title“" + (slides?.let { " mit $it Folien" } ?: "")
            StudioTemplate.PROJECT_FOLDER -> "Die Projektmappe „$title“"
            StudioTemplate.LEGAL_BRIEF -> "Der Schriftsatz „$title“"
            StudioTemplate.REPORT -> "Der Bericht „$title“"
        }
        val cut = if (complete) "" else " Der Text endet vorzeitig, weil die Länge begrenzt ist; das steht auch im Dokument."
        val stage = onStage(made)?.let { " $it" }.orEmpty()
        return "$kind ist fertig – ein Entwurf ${author(cloud)}, bitte vor der Verwendung prüfen.$cut$stage $PRINT_HINT"
    }

    fun printing(title: String): String = "Ich öffne den Druckdialog für „$title“."

    /** What Android reported about the print job [name]. */
    fun printed(outcome: StudioPrintOutcome, name: String): String = when (outcome) {
        StudioPrintOutcome.Completed -> "Erledigt: Android meldet „$name“ als abgeschlossen – gespeichert oder gedruckt, so wie du es " +
            "im Dialog gewählt hast."
        StudioPrintOutcome.Cancelled -> "Der Druckdialog wurde geschlossen, ohne dass etwas gespeichert oder gedruckt wurde. Soll ich ihn " +
            "noch einmal öffnen?"
        StudioPrintOutcome.Pending -> "Android hat „$name“ übernommen, ist damit aber noch nicht fertig. Den Stand zeigt dir die " +
            "Druck-Benachrichtigung von Android."
        is StudioPrintOutcome.Failed -> "Das Speichern oder Drucken von „$name“ ist fehlgeschlagen: ${outcome.reason}"
        is StudioPrintOutcome.Unavailable -> "Den Druckdialog konnte ich nicht öffnen: ${outcome.reason} Gespeichert ist nichts."
    }
}
