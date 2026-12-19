package at.heinz.deviceai.codingagents

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import at.heinz.deviceai.ContinuumBotDialogStyle
import at.heinz.deviceai.cockpit.CockpitAnimationTriggers
import at.heinz.deviceai.cockpit.StepState
import at.heinz.deviceai.ui.JarvisDesign

/**
 * The coding agents on the owner's screen: the thin Android side of [CodingAgentController]. It shows the agents'
 * messages in the conversation, their steps in the work window and the dialog „Coding-Agenten (Claude, Cloud)“.
 * Everything the Activity has to provide arrives as a function; no logic of the agents lives in the Activity.
 */
class CodingAgentScreen(
    private val activity: Activity,
    private val triggers: CockpitAnimationTriggers,
    private val say: (String) -> Unit,
    private val log: (String) -> Unit,
    private val idle: () -> Boolean,
    private val ownerTurn: (String) -> Unit,
    private val assistantName: () -> String?,
    private val controllerOf: () -> CodingAgentController = { AndroidCodingAgents.controller(activity) },
    /** A run started and ended, as the controller reports it – for a listener that keeps a record. Nobody has to listen. */
    private val runStartedHook: (runId: String, title: String) -> Unit = { _, _ -> },
    private val runEndedHook: (runId: String, delivered: Boolean) -> Unit = { _, _ -> },
    /**
     * Runs the coding workshop's plan job with the app's on-device model and answers exactly once – the Activity owns
     * that model and its lane. Null: this screen cannot plan, and the order goes out without a plan.
     */
    private val planner: ((CodingAgentPlanJob, (CodingAgentPlanEnd) -> Unit) -> Unit)? = null
) : CodingAgentHost {
    private val main = Handler(Looper.getMainLooper())
    private val ui by lazy { ContinuumBotDialogStyle(activity) }
    private var dialog: AlertDialog? = null
    private var head: LinearLayout? = null
    private var form: LinearLayout? = null
    private var list: LinearLayout? = null
    private var notice: String? = null
    val controller: CodingAgentController get() = controllerOf()

    private fun alive() = !activity.isFinishing && !activity.isDestroyed
    private fun timeline(runId: String) = "coding-agent-$runId"

    fun attach() = controller.attach(this)
    fun detach() { controller.detach(this); close() }

    /** One owner turn; true when the coding agents took it (then it is shown as the owner's turn). */
    fun take(spoken: String): Boolean {
        if (!controller.take(spoken, assistantName())) return false
        ownerTurn(spoken)
        return true
    }

    fun controls(spoken: String): Boolean = controller.controls(spoken, assistantName())

    /** The hands-free „Stopp“: ends an order still being prepared (GitHub reads, plan on the device); see the controller. */
    fun stopPreparing(): Boolean = controller.stopPreparing()

    override fun post(action: () -> Unit) { main.post { if (alive()) action() } }

    private val waiting = ArrayDeque<String>()
    private var deliveryScheduled = false

    /** A message of the agents never lands in the middle of an answer that is being written: it waits for the lane. */
    override fun say(text: String) {
        waiting.addLast(text)
        if (!deliveryScheduled) deliver(0)
    }

    private fun deliver(waits: Int) {
        deliveryScheduled = false
        if (!alive() || waiting.isEmpty()) return
        if (!idle.invoke() && waits < MAX_WAITS) {
            deliveryScheduled = true
            main.postDelayed({ deliver(waits + 1) }, WAIT_MILLIS)
            return
        }
        while (waiting.isNotEmpty()) say.invoke(waiting.removeFirst())
    }

    override fun activity(line: String) = log(line)
    override fun runStarted(runId: String, title: String) {
        runCatching { runStartedHook(runId, title) }
        triggers.commandAcknowledged(timeline(runId), title)
    }
    override fun step(runId: String, key: String, label: String, state: StepState) = triggers.workStep(timeline(runId), key, label, state)
    override fun runEnded(runId: String, delivered: Boolean, verified: Boolean) {
        runCatching { runEndedHook(runId, delivered) }
        triggers.turnEnded(timeline(runId), delivered, verified)
    }
    override fun idle(): Boolean = idle.invoke()

    override fun planOnDevice(job: CodingAgentPlanJob, done: (CodingAgentPlanEnd) -> Unit) {
        val run = planner ?: return done(CodingAgentPlanEnd.NotRun(CodingAgentTexts.PLAN_NO_SCREEN))
        run(job, done)
    }

    /** A run moved on: only the status and the run list are redrawn, so nothing the owner is typing is lost. */
    override fun changed() {
        if (dialog?.isShowing != true) return
        renderHead()
        renderRuns()
    }

    override fun openPanel() {
        if (!alive()) return
        if (dialog?.isShowing == true) return render()
        val content = ui.column()
        head = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }.also(content::addView)
        form = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }.also(content::addView)
        list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }.also(content::addView)
        dialog = AlertDialog.Builder(activity)
            .setCustomTitle(ui.label(CodingAgentTexts.TITLE, 21f).apply { setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(8)) })
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton("Schließen", null).create().also { created ->
                created.setOnDismissListener { if (dialog === created) { dialog = null; head = null; form = null; list = null; notice = null } }
                created.show()
                created.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(JarvisDesign.Colors.cyan)
                ui.fitWindow(created)
            }
        render()
    }

    fun close() { dialog?.dismiss(); dialog = null; head = null; form = null; list = null }

    private fun render() { renderHead(); renderForm(); renderRuns() }

    /** The answer to something the owner just did in the dialog; the form is redrawn with what is stored now. */
    private fun tell(text: String?) { notice = text; render() }
    private fun small(text: String) = ui.label(text, 13f, JarvisDesign.Colors.textSecondary)
    private fun heading(text: String) = ui.label(text, 12f, JarvisDesign.Colors.cyan).apply { setPadding(0, ui.dp(16), 0, ui.dp(2)) }
    private fun field(hint: String, tag: String, secret: Boolean = false, multiline: Boolean = false): EditText = ui.editor(multiline).apply {
        this.hint = hint
        this.tag = tag
        contentDescription = hint
        // A token is never shown again and never offered to the keyboard's learning or to autofill.
        if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        if (secret) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }
    private fun button(text: String, tag: String, primary: Boolean = false, click: () -> Unit) =
        ui.action(text, primary, click).apply { this.tag = tag }

    private fun confirmNotice() {
        AlertDialog.Builder(activity).setTitle(CodingAgentTexts.CONSENT_TITLE)
            .setMessage(CodingAgentTexts.CONSENT)
            .setPositiveButton(CodingAgentTexts.CONSENT_CONFIRM) { _, _ -> controller.giveConsent(); tell("Zustimmung gespeichert.") }
            .setNegativeButton(CodingAgentTexts.CONSENT_DECLINE, null).show()
    }

    private fun renderHead() {
        val content = head ?: return
        val agents = controller
        content.removeAllViews()
        content.addView(ui.label(CodingAgentTexts.INTRO))
        notice?.let { content.addView(ui.label(it, 15f, JarvisDesign.Colors.warn).apply { tag = "coding-agent-notice" }) }
        content.addView(small(agents.statusText()).apply { tag = "coding-agent-status" })
        if (agents.preparing()) {
            content.addView(heading("VORBEREITUNG"))
            content.addView(small(CodingAgentTexts.PREPARING).apply { tag = "coding-agent-preparing" })
            content.addView(button("Vorbereitung abbrechen", "coding-agent-prepare-stop") { agents.stop(); tell(null) })
        }
        agents.pendingConfirmation()?.let { question ->
            content.addView(heading("BESTÄTIGUNG"))
            content.addView(ui.label(question).apply { tag = "coding-agent-confirmation" })
            agents.pendingWorkshopView()?.let { state ->
                content.addView(button("Werkstatt ansehen", "coding-agent-workshop") { showWorkshop(state) })
            }
            content.addView(button("Ja, starten", "coding-agent-yes", primary = true) { agents.confirm(); tell(null) })
            content.addView(button("Nicht starten", "coding-agent-no") { agents.decline(); tell(null) })
        }
    }

    /**
     * The Werkstatt page (assets/continuum-coding/index.html) with the state of the order that waits for the „Ja“. A
     * local file in a WebView that loads nothing from the network, opens no window and reaches no file outside the
     * app's assets; the page sets every text as text.
     */
    private fun showWorkshop(state: String) {
        if (!alive()) return
        val web = android.webkit.WebView(activity)
        // As the stage's WebView (ContinuumCommand03OriginalStage): assets only, no network, no window.
        @Suppress("DEPRECATION")
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            blockNetworkLoads = true
        }
        web.setBackgroundColor(WORKSHOP_BACKGROUND)
        // JSON is a JavaScript literal once the two line separators are escaped (valid escapes inside a JSON string).
        val literal = state.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest) = true
            override fun onPageFinished(view: android.webkit.WebView, url: String?) {
                view.evaluateJavascript("window.ContinuumCoding&&ContinuumCoding.show($literal)", null)
            }
        }
        val height = (activity.resources.displayMetrics.heightPixels * WORKSHOP_HEIGHT_SHARE).toInt()
        val frame = android.widget.FrameLayout(activity).apply {
            addView(web, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, height))
        }
        AlertDialog.Builder(activity).setView(frame).setPositiveButton("Schließen", null).create().also { shown ->
            shown.setOnDismissListener {
                frame.removeView(web)
                web.destroy()
            }
            shown.show()
            shown.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(JarvisDesign.Colors.cyan)
            ui.fitWindow(shown)
        }
        web.loadUrl(WORKSHOP_PAGE)
    }

    private fun renderForm() {
        val content = form ?: return
        val agents = controller
        val settings = agents.settings
        // What the owner has typed as an order survives a redraw; a typed token never does.
        val draft = content.findViewWithTag<EditText>("coding-agent-task")?.text?.toString().orEmpty()
        content.removeAllViews()

        content.addView(heading("1 · ZUSTIMMUNG"))
        if (settings.consentGiven) content.addView(button("Zustimmung widerrufen", "coding-agent-revoke") {
            agents.revokeConsent(); tell("Zustimmung widerrufen. Es startet kein Coding-Agent mehr.")
        }) else content.addView(button("Hinweis lesen und zustimmen", "coding-agent-consent", primary = true) { confirmNotice() })

        content.addView(heading("2 · GITHUB-TOKEN"))
        val token = field("github_pat_… einfügen", "coding-agent-token", secret = true)
        content.addView(token)
        content.addView(button("Token speichern", "coding-agent-token-save") {
            val text = agents.saveToken(token.text.toString())
            token.text.clear()
            tell(text)
        })
        content.addView(button("So erzeugst du das Token", "coding-agent-token-help") {
            AlertDialog.Builder(activity).setTitle(CodingAgentTexts.TOKEN_TITLE).setMessage(CodingAgentTexts.TOKEN_HELP)
                .setPositiveButton("Verstanden", null).show()
        })
        if (agents.tokenPresent() || agents.resources.credentialId != null)
            content.addView(button("Token entfernen (Gerät und Tresor bei Anthropic)", "coding-agent-token-remove") {
                agents.removeToken { text -> tell(text + " " + CodingAgentTexts.TOKEN_REVOKE_HINT) }
            })

        content.addView(heading("3 · FREIGEGEBENE REPOSITORIES"))
        settings.repositories.forEach { repository ->
            content.addView(button("$repository · entfernen", "coding-agent-repo-remove:$repository") {
                agents.removeRepository(repository); tell("$repository ist nicht mehr freigegeben.")
            })
        }
        val repository = field("Besitzer/Name, zum Beispiel Ullmann27/device-ai", "coding-agent-repo")
        content.addView(repository)
        content.addView(button("Repository freigeben", "coding-agent-repo-add") {
            tell(agents.addRepository(repository.text.toString()) ?: "Freigegeben. Der Standardzweig wird beim Auftrag von GitHub gelesen.")
        })

        content.addView(heading("4 · GRENZEN"))
        fun limit(hint: String, tag: String, current: String, apply: (String) -> String?) {
            val input = field(hint, tag).apply { setText(current) }
            content.addView(small(hint))
            content.addView(input)
            content.addView(button("Übernehmen", "$tag-set") { tell(apply(input.text.toString()) ?: "Gespeichert.") })
        }
        limit("Budget je Lauf in Dollar (harte Obergrenze bei Anthropic)", "coding-agent-budget",
            CodingAgentMoney.usd(settings.budgetCents).removeSuffix(" $"), agents::setBudget)
        limit("Höchstes Budget, das ein Lauf haben darf", "coding-agent-budget-max",
            CodingAgentMoney.usd(settings.maxBudgetCents).removeSuffix(" $"), agents::setMaxBudget)
        limit("Längste Laufzeit in Minuten", "coding-agent-minutes", settings.maxRunMinutes.toString(), agents::setMaxRunMinutes)
        limit("Modell (Kennung bei Anthropic)", "coding-agent-model", settings.model, agents::setModel)

        content.addView(heading("5 · BEI ANTHROPIC"))
        content.addView(button("Bei Anthropic einrichten (kostet keine Modell-Token)", "coding-agent-provision") {
            tell("Einrichtung läuft …")
            agents.provision { text -> tell(text) }
        })

        content.addView(heading("AUFTRAG"))
        content.addView(small(CodingAgentTexts.SECURITY_NOTE))
        val task = field("Was soll der Agent tun?", "coding-agent-task", multiline = true).apply { setText(draft) }
        content.addView(task)
        fun order(kind: CodingAgentTaskKind, target: String) {
            agents.order(kind, CodingAgentRepoChoice.Named(target), task.text.toString())
            tell(null)
        }
        if (settings.repositories.isEmpty()) content.addView(small("Gib zuerst ein Repository frei."))
        settings.repositories.forEach { target ->
            content.addView(button("Coding-Auftrag für $target prüfen", "coding-agent-order:$target", primary = true) {
                order(CodingAgentTaskKind.CODE, target)
            })
            content.addView(button("Sicherheitsprüfung für $target prüfen", "coding-agent-security:$target") {
                order(CodingAgentTaskKind.SECURITY, target)
            })
        }
    }

    private fun renderRuns() {
        val content = list ?: return
        val agents = controller
        content.removeAllViews()
        content.addView(heading("LÄUFE"))
        val runs = agents.runs()
        if (runs.isEmpty()) content.addView(small("Noch kein Lauf."))
        runs.forEach { run ->
            content.addView(ui.label(CodingAgentReport.listLine(run)).apply { tag = "coding-agent-run:${run.id}" })
            // A running agent shows its last real steps; a finished one its last.
            run.progress.takeLast(if (run.active) LIVE_LINES else 1).forEach { content.addView(small(it)) }
            run.approvals.forEach { approval ->
                content.addView(ui.label("Freigabe nötig: ${approval.summary}", 15f, JarvisDesign.Colors.warn))
                content.addView(button("Erlauben", "coding-agent-allow:${approval.eventId}", primary = true) { agents.decide(run.id, approval.eventId, true) })
                content.addView(button("Ablehnen", "coding-agent-deny:${approval.eventId}") { agents.decide(run.id, approval.eventId, false) })
            }
            if (run.active) content.addView(button("Stopp", "coding-agent-stop:${run.id}", primary = true) { agents.stop(run.id) })
            content.addView(button("Bericht anzeigen", "coding-agent-report:${run.id}") {
                AlertDialog.Builder(activity).setTitle(run.repository).setMessage(agents.reportText(run.id).orEmpty())
                    .setPositiveButton("Schließen", null).show()
            })
            if (run.sessionId != null && !run.historyDeleted) {
                content.addView(button("Aktualisieren", "coding-agent-refresh:${run.id}") { agents.refresh(run.id) })
                if (!run.active) content.addView(button("Verlauf bei Anthropic löschen", "coding-agent-delete:${run.id}") {
                    AlertDialog.Builder(activity).setTitle("Verlauf löschen?")
                        .setMessage("Die Sitzung mit Auftrag, Ereignisverlauf und Sandbox wird bei Anthropic endgültig gelöscht. " +
                            "Zweig und Pull Request auf GitHub bleiben bestehen.")
                        .setPositiveButton("Löschen") { _, _ -> agents.deleteHistory(run.id) { text -> tell(text) } }
                        .setNegativeButton("Abbrechen", null).show()
                })
            } else if (!run.active) content.addView(button("Aus der Liste entfernen", "coding-agent-remove:${run.id}") { agents.removeRun(run.id) })
        }
    }

    private companion object {
        const val WAIT_MILLIS = 1_500L
        /** After ten minutes a message is shown even though the lane is still busy. */
        const val MAX_WAITS = 400
        const val LIVE_LINES = 5
        const val WORKSHOP_PAGE = "file:///android_asset/continuum-coding/index.html"
        const val WORKSHOP_HEIGHT_SHARE = 0.7f
        /** The page's own background (#030812), so the dialog does not flash white while it loads. */
        const val WORKSHOP_BACKGROUND = 0xFF030812.toInt()
    }
}
