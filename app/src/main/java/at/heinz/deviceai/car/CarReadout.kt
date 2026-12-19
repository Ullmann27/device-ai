package at.heinz.deviceai.car

import at.heinz.deviceai.car.CarAdapterSession.Action
import java.io.IOException

/** What one read asks the vehicle for. Every entry of every plan is a read ([CarCommand]); none writes. */
internal enum class CarReadScope {
    /** Setup and the monitor status (lamp): proves plug and car answer. */
    CONNECT,
    /** Everything [CarSurvey] reads, without the vehicle identification number. */
    REPORT,
    /** Monitor status and the three trouble-code lists. */
    FAULTS,
    /** Monitor status and all decoded current values, no trouble codes. */
    LIVE,
    /** Monitor status and the vehicle identification number. */
    VIN;

    fun plan(profile: AdapterProfile): List<CarCommand> {
        val full = CarSurvey.plan(profile, includeVin = this == VIN)
        val monitor = full.filter { it is CarCommand.LiveData && it.pid == MONITOR_STATUS }
        return when (this) {
            CONNECT -> monitor
            REPORT -> full
            FAULTS -> monitor + CarCommand.Faults.ALL
            LIVE -> full.filter { it !is CarCommand.Faults && it != CarCommand.VehicleInfo.VIN }
            VIN -> monitor + CarCommand.VehicleInfo.VIN
        }
    }

    companion object {
        private const val MONITOR_STATUS = 0x01

        /** Null for the one wish that is never read: clearing. */
        fun of(wish: CarWish): CarReadScope? = when (wish) {
            CarWish.Report -> REPORT
            CarWish.Faults -> FAULTS
            is CarWish.Live -> LIVE
            is CarWish.Vin -> VIN
            CarWish.Connect -> CONNECT
            CarWish.ClearFaults -> null
        }
    }
}

internal enum class CarReadFailure {
    /** The plug could not be reached (Bluetooth connection not established). */
    NO_CONNECTION,
    /** Android refused the connection: the nearby-devices permission is missing. */
    PERMISSION,
    /** The Bluetooth connection broke while reading. */
    LINK_LOST,
    /** The whole read took longer than its budget. */
    TOO_LONG,
    /** The plug or the car ended the dialogue ([stop] says why). */
    SESSION,
    /** The owner said STOP ([CarReadStop]): the read ended where it was, the connection is closed. */
    STOPPED,
}

/** Why a read ended early or failed. [message]: one or two German sentences for the owner. */
internal data class CarReadEnd(val failure: CarReadFailure, val stop: CarAdapterSession.Stop?, val message: String)

internal sealed interface CarReadOutcome {
    /**
     * The plug's setup went through (its profile is in [findings]) and the plan was asked as far as it went.
     * [answers]: requests answered. [interruption]: why the read ended before its plan was through; what is in
     * [findings] holds all the same.
     */
    data class Read(val findings: CarFindings, val interruption: CarReadEnd?, val answers: Int) : CarReadOutcome

    /** Plug or car could not be read at all. */
    data class Failed(val end: CarReadEnd) : CarReadOutcome
}

/**
 * Drives one [CarAdapterSession] over one [CarLink]: writes what the session asks for, hands it what arrives, ticks
 * it at its deadlines, and collects the answers of the [CarReadScope]'s plan into [CarFindings]. Blocking; runs on the
 * lane's work thread. [clock] is a monotonic clock in milliseconds (injected, so tests run without waiting).
 *
 * Bounded: every request has the session's own deadline, the whole read has [budgetMs], and no read of the link
 * waits longer than [SLICE_MS] before the session is asked again. A [CarReadStop] ends it between two steps, and
 * closing the link on STOP ends a wait at once.
 */
internal class CarReadout(
    private val clock: () -> Long,
    private val limits: AdapterLimits = AdapterLimits(),
    private val budgetMs: Long = BUDGET_MS,
) {
    /** Opens [candidate], reads [scope] and always closes the connection again. After [stop], nothing more is asked. */
    fun readFrom(port: CarAdapterPort, candidate: CarAdapterCandidate, scope: CarReadScope,
                 stop: CarReadStop = CarReadStop()): CarReadOutcome {
        if (stop.stopped) return CarReadOutcome.Failed(STOPPED)
        val link = try {
            port.open(candidate, stop)
        } catch (error: IOException) {
            // A STOP while connecting closes the connection being made; that is no unreachable plug.
            return CarReadOutcome.Failed(if (stop.stopped) STOPPED
                else CarReadEnd(CarReadFailure.NO_CONNECTION, null, CarAnswers.noConnection(candidate.name)))
        } catch (error: SecurityException) {
            return CarReadOutcome.Failed(CarReadEnd(CarReadFailure.PERMISSION, null, CarAnswers.PERMISSION_DENIED))
        }
        // A STOP right after connecting: hold closes the link at once.
        if (!stop.hold(link)) return CarReadOutcome.Failed(STOPPED)
        try {
            return run(link, scope, stop = stop)
        } catch (error: SecurityException) {
            return CarReadOutcome.Failed(CarReadEnd(CarReadFailure.PERMISSION, null, CarAnswers.PERMISSION_DENIED))
        } finally {
            stop.release(link)
            runCatching { link.close() }
        }
    }

    fun run(link: CarLink, scope: CarReadScope, origin: CarOrigin = CarOrigin.VEHICLE,
            stop: CarReadStop = CarReadStop()): CarReadOutcome {
        val started = clock()
        val session = CarAdapterSession(limits)
        var builder: CarFindingsBuilder? = null
        val plan = ArrayDeque<CarCommand>()
        var answers = 0

        /** Once the setup is through, its profile is a finding of its own; before that, nothing was read. */
        fun end(failure: CarReadFailure, stop: CarAdapterSession.Stop?, message: String): CarReadOutcome {
            val reason = CarReadEnd(failure, stop, message)
            return builder?.let { CarReadOutcome.Read(it.build(), reason, answers) } ?: CarReadOutcome.Failed(reason)
        }

        /** The next request of the plan; null when the plan is through. */
        fun next(): Action? {
            while (plan.isNotEmpty()) {
                val asked = session.ask(plan.removeFirst(), clock())
                // A refusal cannot happen for a planned read; the next one is asked instead of guessing.
                if (asked !is Action.Rejected) return asked
            }
            return null
        }

        fun stopped(): CarReadOutcome = end(CarReadFailure.STOPPED, null, CarAnswers.STOPPED)

        try {
            drain(link, stop)
            var action: Action = session.start(clock())
            while (true) {
                if (stop.stopped) return stopped()
                if (clock() - started > budgetMs) return end(CarReadFailure.TOO_LONG, null, CarAnswers.TOO_LONG)
                action = when (action) {
                    is Action.Write -> {
                        link.write(action.text)
                        await(link, session, started, stop)
                    }
                    is Action.Ready -> {
                        val collected = CarFindingsBuilder(origin, action.profile)
                        builder = collected
                        plan.addAll(scope.plan(action.profile))
                        next() ?: return CarReadOutcome.Read(collected.build(), null, answers)
                    }
                    is Action.Answer -> {
                        val collected = checkNotNull(builder)
                        collected.add(action.reply)
                        answers++
                        next() ?: return CarReadOutcome.Read(collected.build(), null, answers)
                    }
                    // Neither can come from a session that was started once and is asked only from the plan.
                    is Action.Rejected -> return end(CarReadFailure.SESSION, null, CarAnswers.SESSION_LOST)
                    is Action.Stopped -> return end(CarReadFailure.SESSION, action.reason, action.message)
                    // await gives None only when stopped, when the budget is spent or when nothing is outstanding.
                    Action.None -> return when {
                        stop.stopped -> stopped()
                        clock() - started > budgetMs -> end(CarReadFailure.TOO_LONG, null, CarAnswers.TOO_LONG)
                        else -> end(CarReadFailure.SESSION, null, CarAnswers.SESSION_LOST)
                    }
                }
            }
        } catch (error: IOException) {
            // STOP closes the link under a running read or write: that is the STOP, not a broken connection.
            return if (stop.stopped) stopped() else end(CarReadFailure.LINK_LOST, null, CarAnswers.LINK_LOST)
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            return if (stop.stopped) stopped() else end(CarReadFailure.LINK_LOST, null, CarAnswers.LINK_LOST)
        }
    }

    /**
     * Waits for the session's next step: reads what arrives and hands it over, or ticks the session at its deadline.
     * Returns [Action.None] only when stopped, when the budget is spent or when nothing is outstanding.
     */
    private fun await(link: CarLink, session: CarAdapterSession, started: Long, stop: CarReadStop): Action {
        while (true) {
            if (stop.stopped) return Action.None
            val now = clock()
            if (now - started > budgetMs) return Action.None
            val deadline = session.deadlineMs ?: return session.tick(now)
            if (now >= deadline) return session.tick(now)
            val chunk = link.read(minOf(SLICE_MS, deadline - now))
            val after = clock()
            val action = if (chunk.isEmpty()) session.tick(after) else session.received(chunk, after)
            if (action != Action.None) return action
        }
    }

    /**
     * A plug may greet on its own when the connection opens. What arrives in the first [DRAIN_MS] is dropped, so it
     * cannot be taken for the answer to the reset.
     */
    private fun drain(link: CarLink, stop: CarReadStop) {
        val until = clock() + DRAIN_MS
        var dropped = 0
        while (dropped <= ElmReplies.MAX_CHARS && !stop.stopped) {
            val left = until - clock()
            if (left <= 0) return
            dropped += link.read(left).length
        }
    }

    companion object {
        private val STOPPED = CarReadEnd(CarReadFailure.STOPPED, null, CarAnswers.STOPPED)
        const val SLICE_MS = 250L
        const val DRAIN_MS = 300L
        /** The whole read, setup included. A desk value, not measured at a plug. */
        const val BUDGET_MS = 90_000L
    }
}
