package at.heinz.deviceai.computer.desk

import at.heinz.deviceai.cognitive.SendActionGuard

/*
 * The computer of the assistant, step model (pure Kotlin, host-tested).
 *
 * One step is one thing the assistant does on a screen: look, tap, type, scroll, press a key, wait, keep a section.
 * [DeskSafety] says which steps are harmless (no effect outside the screen, nothing that cannot be undone by looking
 * again) and which always need the owner's "Soll ich …?" first. [DeskFastLane] bundles consecutive harmless steps so
 * that one approval covers them, and puts every other step in its own batch with a question before it.
 *
 * The existing phone path (OwnerComputerWorkflow) already works this way: the owner approves the whole task once
 * (AgentActivity.showComputerApproval) and every step runs under OwnerComputerTaskGrant without a new question, while
 * send-like targets are refused outright (VerifiedNodeClick, SendApproval). This file is the same rule written down
 * for any screen, including a remote Linux desktop; it is not a second planner and dispatches nothing.
 */

internal enum class DeskStepKind { ANSEHEN, KLICKEN, TIPPEN, ROLLEN, TASTE, WARTEN, AUSSCHNITT }

internal enum class DeskKey { ZURUECK, TAB, ESCAPE, ENTER, LOESCHEN }

/**
 * One step. [target] is the visible label of the element (tap, type, scroll), [text] what is typed, [key] the key,
 * [waitMillis] how long to wait, [secret] true when the target is a password or PIN field.
 */
internal data class DeskStep(
    val kind: DeskStepKind,
    val target: String? = null,
    val text: String? = null,
    val key: DeskKey? = null,
    val waitMillis: Long = 0,
    val secret: Boolean = false
) {
    init {
        require(target == null || target.length <= MAX_LABEL) { "TARGET_TOO_LONG" }
        require(text == null || text.length <= MAX_TEXT) { "TEXT_TOO_LONG" }
        require((kind == DeskStepKind.TIPPEN) == (text != null)) { "TEXT_ONLY_FOR_TYPING" }
        require((kind == DeskStepKind.TASTE) == (key != null)) { "KEY_ONLY_FOR_KEYS" }
        require(waitMillis >= 0 && (kind == DeskStepKind.WARTEN || waitMillis == 0L)) { "WAIT_ONLY_FOR_WAITING" }
    }

    companion object {
        const val MAX_LABEL = 200
        const val MAX_TEXT = 500
    }
}

internal enum class DeskVerdict { UNGEFAEHRLICH, FRAGEN }

internal data class DeskJudgement(val verdict: DeskVerdict, val reason: String) {
    val harmless: Boolean get() = verdict == DeskVerdict.UNGEFAEHRLICH
}

/**
 * The clear list of harmless steps. Everything not on it needs a question:
 *
 * - ANSEHEN, AUSSCHNITT (stays on the device), ROLLEN: harmless.
 * - WARTEN up to [MAX_WAIT_MILLIS]: harmless.
 * - KLICKEN on an element with a visible label that is neither send-like (the app's existing [SendActionGuard]) nor
 *   carries a word of the list [RISKY_WORDS] (delete, pay, order, complete, sign in, confirm, send, upload, cancel a
 *   contract, …): harmless. An element without a label cannot be judged and needs a question. The bare answers of a
 *   dialog ("OK", "Ja", "Fortfahren") need one too: what they confirm stands in the dialog, not on the button.
 * - TIPPEN into a field that is not secret and not send-like, with text without a line break: harmless (a draft is
 *   not sent). A line break can send the text in many apps, like ENTER.
 * - TASTE ZURUECK, TAB, ESCAPE: harmless. ENTER (submits a form) and LOESCHEN: question.
 */
internal object DeskSafety {
    const val MAX_WAIT_MILLIS = 10_000L

    /** Words of a target that has an effect outside the screen or cannot be undone. Lower case, DE and EN. */
    val RISKY_WORDS: Set<String> = setOf(
        "löschen", "loeschen", "entfernen", "delete", "remove", "leeren", "papierkorb",
        "kaufen", "jetzt kaufen", "bezahlen", "zahlen", "zahlungspflichtig", "buy", "pay", "checkout", "kasse",
        "bestellen", "order", "abonnieren", "subscribe", "abo", "überweisen", "ueberweisen", "überweisung",
        "installieren", "deinstallieren", "install", "uninstall", "aktualisieren", "update",
        "anmelden", "einloggen", "login", "log in", "sign in", "registrieren", "sign up", "abmelden", "logout",
        "zurücksetzen", "zuruecksetzen", "reset", "formatieren",
        "bestätigen", "bestaetigen", "confirm", "zustimmen", "akzeptieren", "accept", "agree", "erlauben", "allow",
        "freigeben", "einreichen", "submit", "unterschreiben", "signieren", "einbringen", "absenden",
        // Sending and publishing as one word of a longer label ("Jetzt senden", "E-Mail senden"): SendActionGuard
        // only knows the whole label or its first word.
        "senden", "send", "verschicken", "abschicken", "übermitteln", "uebermitteln", "posten", "veröffentlichen",
        "veroeffentlichen", "publish", "teilen", "share", "hochladen", "upload", "anrufen",
        // Completing an order, a booking or a contract, and ending one.
        "bestellung", "kauf", "abschließen", "abschliessen", "buchen", "reservieren", "spenden", "donate",
        "beantragen", "kündigen", "kuendigen", "stornieren", "abonnement", "subscription",
        // The bare answers of a dialog: what they confirm is not on the button.
        "ok", "okay", "ja", "yes", "fortfahren", "continue", "proceed"
    )

    fun judge(step: DeskStep): DeskJudgement = when (step.kind) {
        DeskStepKind.ANSEHEN -> ok("Nur ansehen")
        DeskStepKind.AUSSCHNITT -> ok("Ausschnitt bleibt am Gerät")
        DeskStepKind.ROLLEN -> if (risky(step.target)) ask("Rollziel trägt ein Wort mit Wirkung") else ok("Nur rollen")
        DeskStepKind.WARTEN -> if (step.waitMillis <= MAX_WAIT_MILLIS) ok("Kurz warten") else ask("Lange Wartezeit")
        DeskStepKind.KLICKEN -> {
            val label = step.target?.trim().orEmpty()
            when {
                label.isEmpty() -> ask("Ziel ohne Beschriftung ist nicht beurteilbar")
                step.secret -> ask("Geheimes Feld")
                SendActionGuard.isSendLike(label) -> ask("Senden, Teilen oder Anrufen")
                risky(label) -> ask("Wirkung nach außen oder nicht umkehrbar")
                else -> ok("Antippen ohne Wirkung nach außen")
            }
        }
        DeskStepKind.TIPPEN -> when {
            step.secret -> ask("Geheimes Feld: Zugangsdaten gibt nur der Besitzer selbst ein")
            SendActionGuard.isSendLike(step.target) -> ask("Feld sendet")
            step.text.orEmpty().any { it == '\n' || it == '\r' } -> ask("Zeilenumbruch kann absenden")
            else -> ok("Entwurf eintragen, nichts wird gesendet")
        }
        DeskStepKind.TASTE -> when (step.key) {
            DeskKey.ZURUECK, DeskKey.TAB, DeskKey.ESCAPE -> ok("Taste ohne Wirkung nach außen")
            else -> ask("Taste kann absenden oder löschen")
        }
    }

    private fun risky(label: String?): Boolean {
        val text = label?.trim()?.lowercase()?.trimEnd('.', '!', '…') ?: return false
        if (text.isEmpty()) return false
        if (text in RISKY_WORDS) return true
        val words = text.split(Regex("[^\\p{L}\\p{N}]+")).filter(String::isNotEmpty)
        return words.any { it in RISKY_WORDS } || RISKY_WORDS.any { ' ' in it && text.contains(it) }
    }

    private fun ok(reason: String) = DeskJudgement(DeskVerdict.UNGEFAEHRLICH, reason)
    private fun ask(reason: String) = DeskJudgement(DeskVerdict.FRAGEN, reason)
}

/** One run of steps: [ask] true means "Soll ich …?" before it, false means it runs on the approval it already has. */
internal data class DeskBatch(val steps: List<DeskStep>, val ask: Boolean, val reason: String)

/**
 * The fast lane. Consecutive harmless steps form one batch (at most [maxBatch] steps); a step that needs a question
 * is its own batch. The first batch runs on the owner's approval of the task; no harmless step asks again.
 */
internal object DeskFastLane {
    const val MAX_STEPS = 64

    fun bundle(steps: List<DeskStep>, maxBatch: Int = 8): List<DeskBatch> {
        require(maxBatch in 1..MAX_STEPS) { "INVALID_BATCH" }
        require(steps.size <= MAX_STEPS) { "TOO_MANY_STEPS" }
        val batches = ArrayList<DeskBatch>()
        val run = ArrayList<DeskStep>()
        fun flush() {
            if (run.isNotEmpty()) batches += DeskBatch(run.toList(), ask = false, reason = "Ungefährlich gebündelt")
            run.clear()
        }
        for (step in steps) {
            val judgement = DeskSafety.judge(step)
            if (judgement.harmless) {
                run += step
                if (run.size == maxBatch) flush()
            } else {
                flush()
                batches += DeskBatch(listOf(step), ask = true, reason = judgement.reason)
            }
        }
        flush()
        return batches
    }

    /** How many questions the owner gets with the fast lane, and how many a question before every step would be. */
    fun questions(steps: List<DeskStep>): Pair<Int, Int> =
        bundle(steps).count { it.ask } to steps.size
}
