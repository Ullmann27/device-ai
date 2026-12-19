package at.heinz.deviceai.car

import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.understanding.OwnerIntentLane
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The car lane at the area switch: „Lies die Fehler vom Auto aus“, „Wie ist der Zustand vom Auto?“, „Zeig die
 * Livewerte“, „Welche Fahrgestellnummer?“, „Verbinde dich mit dem Auto“.
 *
 * Only reads (services 01, 03, 07, 09, 0A through [CarAdapterSession], whose command set has nothing else), so it
 * asks no „Soll ich …?“ first. It talks to an ELM327-type plug the owner has already paired, over Bluetooth Classic
 * ([AndroidObdTransport]); one connection per request, closed again at its end, on the work lane, never on the UI
 * thread. What cannot be done is said in one sentence and nothing is done: no Bluetooth, Bluetooth off (never
 * switched on here), the permission refused, no paired plug (never searched or paired here), clearing the codes
 * (not built – owner decision open).
 */
internal class OwnerCarLane(
    private val host: OwnerAreaHost,
    portFactory: () -> CarAdapterPort = { AndroidObdTransport(host.context) },
    private val readout: () -> CarReadout = { CarReadout(clock = { System.nanoTime() / 1_000_000L }) },
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.CAR

    /** Made on first use: building the lane touches no Android (the registry is also built in JVM tests). */
    private val port: CarAdapterPort by lazy(portFactory)
    private var reading = false
    /** The read under way and its STOP; set and cleared on the UI thread, [CarReadStop.stop] works from there. */
    private var running: Running? = null
    private var question: Question? = null
    /** The plug the owner chose among several; kept for this run of the app only, never stored. */
    private var chosen: String? = null

    private class Question(val wish: CarWish, val candidates: List<CarAdapterCandidate>, val sessionId: String, val askedAt: Long)

    /** [switched]: the read was ended because another conversation was opened, not by the owner's STOP. */
    private class Running(val stop: CarReadStop, val sessionId: String) {
        var switched = false
    }

    override fun accepts(request: String): Boolean = wish(request) != null

    override fun handle(request: String): Boolean {
        val wish = wish(request) ?: return false
        question = null
        host.acceptOwnerTurn(request)
        when {
            wish == CarWish.ClearFaults -> host.reply(request, CarAnswers.CLEAR_NOT_BUILT)
            reading -> host.reply(request, CarAnswers.ALREADY_READING)
            else -> prepare(request, wish)
        }
        return true
    }

    override fun awaitingAnswer(): Boolean {
        val open = question ?: return false
        if (open.sessionId == host.sessionId && host.nowMillis() - open.askedAt <= QUESTION_MS) return true
        question = null
        return false
    }

    /** The answer to „Welchen soll ich nehmen?“: an ordinal or a name picks the plug, a plain no drops the question. */
    override fun answer(request: String): Boolean {
        if (!awaitingAnswer()) return false
        val open = question ?: return false
        val text = OwnerAppLookupIntent.stripAddress(request.trim(), host.assistantName)
        val picked = CarAdapterNames.pick(text, open.candidates.map { it.name })
        if (picked != null) {
            question = null
            host.acceptOwnerTurn(request)
            val candidate = open.candidates[picked]
            chosen = candidate.address
            read(request, open.wish, candidate)
            return true
        }
        if (ContinuumNextSteps.isNo(text, host.assistantName)) {
            question = null
            host.acceptOwnerTurn(request)
            host.reply(request, CarAnswers.DECLINED)
            return true
        }
        return false
    }

    /**
     * The owner's STOP or another conversation: the open question is dropped, and a read under way ends at its next
     * step – the connection is closed now, nothing more is asked of the car, and its result is not reported.
     * AgentActivity opens the other conversation before it resets the lanes, so a reset from a conversation other
     * than the read's own is the change of conversation; the log then says so instead of „mit STOPP“. Whatever ended
     * the read first is what the log keeps.
     */
    override fun reset() {
        question = null
        val read = running ?: return
        if (!read.stop.stopped) read.switched = host.sessionId != read.sessionId
        read.stop.stop()
    }

    private fun wish(request: String): CarWish? =
        CarWishes.parse(OwnerAppLookupIntent.stripAddress(request.trim(), host.assistantName))

    /** Android 12 and later: the nearby-devices permission first, asked at runtime with Android's own dialog. */
    private fun prepare(request: String, wish: CarWish) {
        val missing = try {
            port.permissions().filterNot(host::hasPermission)
        } catch (error: RuntimeException) {
            host.reply(request, CarAnswers.RADIO_TROUBLE)
            return
        }
        if (missing.isEmpty()) {
            choose(request, wish)
            return
        }
        val turn = host.ownerTurn
        val session = host.sessionId
        host.askPermissions(missing.toTypedArray()) { answer ->
            // A later sentence of the owner (or another conversation) replaces this request.
            if (host.ownerTurn != turn || host.sessionId != session) return@askPermissions
            when (answer) {
                PermissionAnswer.GRANTED -> choose(request, wish)
                // Android shows another question of the app right now: this one was not asked, nothing was refused.
                PermissionAnswer.BUSY -> host.reply(request, CarAnswers.PERMISSION_BUSY)
                PermissionAnswer.REFUSED -> host.reply(request, CarAnswers.PERMISSION_DENIED)
            }
        }
    }

    private fun choose(request: String, wish: CarWish) {
        val plugs = try {
            when (port.radio()) {
                CarRadio.NONE -> { host.reply(request, CarAnswers.NO_BLUETOOTH); return }
                CarRadio.OFF -> { host.reply(request, CarAnswers.BLUETOOTH_OFF); return }
                CarRadio.ON -> port.paired().filter { CarAdapterNames.matches(it.name) }
            }
        } catch (error: SecurityException) {
            host.reply(request, CarAnswers.PERMISSION_DENIED)
            return
        } catch (error: RuntimeException) {
            host.reply(request, CarAnswers.RADIO_TROUBLE)
            return
        }
        val classic = plugs.filter { it.classic }
        val remembered = classic.firstOrNull { it.address == chosen }
        when {
            plugs.isEmpty() -> host.reply(request, CarAnswers.NO_ADAPTER)
            classic.isEmpty() -> host.reply(request, CarAnswers.lowEnergyOnly(plugs.first().name))
            remembered != null -> read(request, wish, remembered)
            classic.size == 1 -> read(request, wish, classic.single())
            else -> {
                val offered = classic.take(CarAdapterNames.MAX_CHOICES)
                question = Question(wish, offered, host.sessionId, host.nowMillis())
                host.reply(request, CarAnswers.whichAdapter(offered.map { it.name }))
            }
        }
    }

    /** One read on the work lane; the answer comes back on the UI thread. */
    private fun read(request: String, wish: CarWish, candidate: CarAdapterCandidate) {
        val scope = CarReadScope.of(wish) ?: return host.reply(request, CarAnswers.CLEAR_NOT_BUILT)
        val turn = host.ownerTurn
        val started = AtomicBoolean(false)
        val stop = CarReadStop()
        val run = Running(stop, host.sessionId)
        reading = true
        running = run
        host.activity("AUTO · liest über „${CarAnswers.quote(candidate.name)}“ · nur lesen")
        host.runJob(request, JOB_LABEL, work = {
            started.set(true)
            readout().readFrom(port, candidate, scope, stop)
        }) { result ->
            reading = false
            if (running === run) running = null
            // After the owner's STOP or a change of conversation nothing more is said or shown; the log keeps that the
            // read ended and why.
            if (stop.stopped)
                return@runJob host.activity(if (run.switched) CarAnswers.SWITCHED_LOG else CarAnswers.STOPPED_LOG)
            result.onSuccess { outcome -> deliver(request, wish, candidate, outcome, turn) }
                .onFailure { error ->
                    when {
                        // The conversation changed: the result belongs to no one any more.
                        error is CancellationException -> Unit
                        // The work lane was taken; nothing was sent to the plug.
                        !started.get() -> host.reply(request, CarAnswers.BUSY)
                        else -> host.reply(request, CarAnswers.FAILED)
                    }
                }
        }
    }

    private fun deliver(request: String, wish: CarWish, candidate: CarAdapterCandidate, outcome: CarReadOutcome, turn: Long) {
        host.stage(CarStageRecord.KEY, CarStageRecord.of(wish, candidate.name, outcome))
        host.activity(CarAnswers.logLine(outcome))
        // The whole vehicle number identifies the car and its keeper: only the direct answer gives it, privately
        // (device voice, not kept in the chat, not in the model's context); a later report keeps to the short one.
        // Private only when the number was really read: a failed read or a car that did not report it is an ordinary
        // answer, kept in the chat like any other.
        val whole = wish is CarWish.Vin && wish.full && outcome is CarReadOutcome.Read && outcome.findings.vin != null
        if (host.ownerTurn == turn) {
            val text = CarAnswers.reply(wish, candidate.name, outcome)
            if (whole) host.replyPrivateWithDisplays(request, text) else host.replyWithDisplays(request, text)
        } else {
            val text = CarAnswers.reply(if (whole) CarWish.Vin(full = false) else wish, candidate.name, outcome)
            host.say(CarAnswers.LATER + CarAnswers.withoutDisplays(text))
        }
    }

    companion object {
        const val JOB_LABEL = "Auto auslesen"
        /** How long „Welchen soll ich nehmen?“ waits for its answer. */
        const val QUESTION_MS = 120_000L
    }
}
