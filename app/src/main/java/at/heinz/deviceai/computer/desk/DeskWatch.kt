package at.heinz.deviceai.computer.desk

import at.heinz.deviceai.cognitive.CockpitWorkEvent
import org.json.JSONObject

/**
 * Feeds the stage's computer window from the existing phone computer path (OwnerComputerSessionController,
 * OwnerComputerWorkflow, AndroidLiveComputer) while it works: app, state, a reduced preview picture and the spot of
 * the next input. Pure state; the Activity hands in what really happened and publishes what comes out
 * (Command03HoloDeck.panel). Nothing is invented: without a task there is no window, without a captured picture
 * there is no preview, without a measured target there is no marker.
 *
 * Inputs (all on one thread):
 * - [approval]: the owner is asked to release a task (the approval dialog). Released: [released]; declined: [clear].
 * - [work]: the cockpit state of the running task, as the controller publishes it (null when it drops it).
 * - [source]: the monitor state of each packet the stage projection produced (LIVE, PAUSED, COVERED, WAITING, ENDED)
 *   and the part of the window its frame shows.
 * - [wantsThumb] / [thumb]: at most one preview per [thumbIntervalMillis], only when the picture changed.
 * - [halt]: the owner's stop ("Stopp", "Halt", the stop control). The window says HALT at once and leaves shortly after.
 * - [expire]: called at [deadline]; a result, a halt or an unanswered approval then leaves the stage (panel null).
 */
internal class DeskWatch(
    private val publish: (JSONObject?) -> Unit,
    val thumbIntervalMillis: Long = 1_000,
    private val resultHoldMillis: Long = 6_000,
    private val haltHoldMillis: Long = 2_500,
    private val approvalHoldMillis: Long = 180_000,
    /** Longer than the controller's own 8 s retention of a verified result: only a safety net. */
    private val completedHoldMillis: Long = 12_000
) {
    /** What the cockpit knows of the running task: no owner text, no element label. */
    data class Work(val taskId: String, val app: String, val stage: CockpitWorkEvent.Stage?,
                    val action: CockpitWorkEvent.Action? = null, val target: CockpitWorkEvent.Target? = null)

    init { require(thumbIntervalMillis in 500..10_000) { "PREVIEW_RATE_OUTSIDE_ONE_TO_TWO_PER_SECOND" } }

    private var app: String? = null
    private var approving = false
    /** The owner answered the approval dialog with yes; the task has not reported its first state yet. */
    private var released = false
    private var work: Work? = null
    /** The controller dropped a running task without a result (visibility loss, capture ended). */
    private var dropped = false
    private var halted = false
    private var source: String? = null
    private var sawLive = false
    private var viewport = DeskViewport.WHOLE
    private var thumb: String? = null
    private var aspect: Float? = null
    private var lastThumbAt: Long? = null
    private var lastDigest: Long? = null
    private var shown: String? = null
    private var endsAt: Long? = null

    /** When [expire] must be called next, or null. */
    val deadline: Long? get() = endsAt
    /** true while the window stands on the stage. */
    val active: Boolean get() = shown != null
    /**
     * true while a task of the phone path really works on the live picture: running, not halted, not dropped and not
     * at a result. Answers the warmth area's question for one boolean "computer picture working".
     */
    val working: Boolean get() = work?.stage?.let { it !in RESULT && it != COMPLETED } == true && !halted && !dropped

    fun approval(appName: String, now: Long) {
        reset()
        app = appName
        approving = true
        endsAt = now + approvalHoldMillis
        render()
    }

    fun work(next: Work?, now: Long) {
        val previous = work
        if (next == null) {
            when {
                halted -> Unit
                previous == null -> if (!approving) reset()
                previous.stage == COMPLETED -> reset()
                previous.stage in RESULT -> if (endsAt == null) endsAt = now + resultHoldMillis
                else -> { dropped = true; endsAt = now + haltHoldMillis }
            }
            render()
            return
        }
        if (previous == null || next.taskId != previous.taskId) {
            // The approval dialog named the app the owner released; the first task after it is that task.
            val approved = app.takeIf { approving && !halted }
            reset()
            app = approved ?: next.app
        } else if (halted) return
        val resumed = dropped
        approving = false
        dropped = false
        work = next
        endsAt = when {
            next.stage == COMPLETED ->
                if (previous?.stage == COMPLETED && !resumed && endsAt != null) endsAt else now + completedHoldMillis
            next.stage !in RESULT -> null
            previous?.stage == next.stage && !resumed && endsAt != null -> endsAt
            else -> now + resultHoldMillis
        }
        render()
    }

    fun source(status: String, frameViewport: DeskViewport?, taskId: String?, now: Long) {
        val current = work ?: return
        if (taskId != null && taskId != current.taskId) return
        source = status
        if (status == LIVE) sawLive = true
        if (frameViewport != null) viewport = frameViewport
        render()
    }

    /**
     * Whether the caller should reduce and encode this picture now: the window stands for [taskId], the picture is
     * live, the last preview is at least [thumbIntervalMillis] old and the picture differs from it ([digest] of the
     * encoded frame). A true answer reserves the slot, so a second frame in the meantime is not encoded as well.
     */
    fun wantsThumb(taskId: String, digest: Long, now: Long): Boolean {
        val current = work ?: return false
        if (halted || dropped || current.taskId != taskId || source != LIVE || digest == lastDigest) return false
        lastThumbAt?.let { if (now - it < thumbIntervalMillis) return false }
        lastThumbAt = now
        lastDigest = digest
        return true
    }

    fun thumb(taskId: String, dataUri: String, pictureAspect: Float, now: Long) {
        val current = work ?: return
        if (halted || dropped || current.taskId != taskId || !DeskPanel.validThumb(dataUri)) return
        thumb = dataUri
        aspect = pictureAspect.takeIf { it.isFinite() && it in DeskPanel.MIN_ASPECT..DeskPanel.MAX_ASPECT }
        render()
    }

    /** The owner released the task in the approval dialog: the window no longer says it waits for that release. */
    fun released() {
        if (!approving || work != null || halted || released) return
        released = true
        render()
    }

    /**
     * The computer path answered the owner (any result). A release that never became a task (expired approval,
     * capture not started, consent declined) leaves the stage now instead of waiting for its own deadline.
     */
    fun replied() {
        if (work != null || !approving || halted) return
        reset()
        render()
    }

    /**
     * The owner said stop: the window says HALT at once and leaves shortly after. A task that already ended (result,
     * question, drop) has nothing left to stop; its window leaves at once instead of claiming a halt.
     */
    fun halt(now: Long) {
        if (app == null || halted) return
        if (dropped || work?.stage?.let { it == COMPLETED || it in RESULT } == true) {
            clear()
            return
        }
        halted = true
        approving = false
        endsAt = now + haltHoldMillis
        render()
    }

    fun expire(now: Long) {
        val end = endsAt ?: return
        if (now < end) return
        reset()
        render()
    }

    fun clear() {
        reset()
        render()
    }

    private fun reset() {
        app = null; approving = false; released = false; work = null; dropped = false; halted = false
        source = null; sawLive = false; viewport = DeskViewport.WHOLE
        thumb = null; aspect = null; lastThumbAt = null; lastDigest = null; endsAt = null
    }

    private fun render() {
        val next = display()
        val text = next?.toString()
        if (text == shown) return
        shown = text
        publish(next)
    }

    /** The window as it stands now, or null. */
    internal fun display(): JSONObject? {
        val name = app ?: return null
        val current = work
        if (halted) return DeskPanel.display(name, DeskStatus.HALT, "Gestoppt", thumb, aspect, halt = true)
        if (dropped) return DeskPanel.display(name, DeskStatus.HALT, "Auftrag beendet", thumb, aspect)
        if (current == null) {
            if (!approving) return null
            return DeskPanel.display(name, DeskStatus.FREIGABE,
                if (released) "Freigegeben, startet" else "Wartet auf deine Freigabe")
        }
        val (status, note) = when (current.stage) {
            CockpitWorkEvent.Stage.ASK_OWNER -> DeskStatus.FREIGABE to "Rückfrage an dich"
            CockpitWorkEvent.Stage.PAUSED -> DeskStatus.PAUSIERT to "Arbeit pausiert"
            CockpitWorkEvent.Stage.STOPPED ->
                return DeskPanel.display(name, DeskStatus.HALT, "Auftrag abgebrochen", thumb, aspect, halt = true)
            CockpitWorkEvent.Stage.ERROR -> DeskStatus.HALT to "Auftrag angehalten"
            else -> pictureStatus() to (STAGES[current.stage] ?: "Auftrag angenommen")
        }
        val marker = if (status == DeskStatus.LIVE) marker(current) else null
        return DeskPanel.display(name, status, note, thumb, aspect, marker = marker)
    }

    /** LIVE only while the stage projection really delivers live pictures of this task; before the first: release. */
    private fun pictureStatus(): DeskStatus = when {
        !sawLive -> DeskStatus.FREIGABE
        source == LIVE -> DeskStatus.LIVE
        else -> DeskStatus.PAUSIERT
    }

    private fun marker(current: Work): DeskMarker? {
        val label = when (current.stage) {
            CockpitWorkEvent.Stage.FOCUS -> "als Nächstes"
            CockpitWorkEvent.Stage.DISPATCHED -> ACTIONS[current.action] ?: return null
            else -> return null
        }
        val target = current.target ?: return null
        val (x, y) = viewport.map(target.x, target.y) ?: return null
        return DeskMarker(x, y, label, DeskMarkerMode.MACHEN)
    }

    companion object {
        const val LIVE = "LIVE"
        private val COMPLETED = CockpitWorkEvent.Stage.COMPLETED
        /** Stages after which the task takes no further input; the window keeps its result for a moment. */
        private val RESULT = setOf(CockpitWorkEvent.Stage.ASK_OWNER, CockpitWorkEvent.Stage.PAUSED,
            CockpitWorkEvent.Stage.ERROR, CockpitWorkEvent.Stage.STOPPED)
        private val STAGES = mapOf(
            CockpitWorkEvent.Stage.ACCEPTED to "Auftrag angenommen",
            CockpitWorkEvent.Stage.FOCUS to "Ziel gewählt",
            CockpitWorkEvent.Stage.DISPATCHED to "Eingabe ausgelöst",
            CockpitWorkEvent.Stage.OBSERVED to "Wirkung wird geprüft",
            CockpitWorkEvent.Stage.VERIFIED to "Schritt geprüft",
            CockpitWorkEvent.Stage.COMPLETED to "Auftrag abgeschlossen")
        private val ACTIONS = mapOf(
            CockpitWorkEvent.Action.CLICK to "Tippen",
            CockpitWorkEvent.Action.SET_TEXT to "Text eintragen",
            CockpitWorkEvent.Action.SCROLL to "Rollen",
            CockpitWorkEvent.Action.OPEN_APP to "App öffnen")

        /** The part of the window a frame shows, from the projection's measured bounds; null when unusable. */
        fun viewport(left: Float, top: Float, right: Float, bottom: Float): DeskViewport? =
            runCatching { DeskViewport(left, top, right, bottom) }.getOrNull()
    }
}
