package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.AvatarState
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.cockpit.AvatarPresentation
import org.json.JSONObject

/**
 * Decides whether the stage shows the head or the whole figure, and which Meshy clip the figure plays.
 *
 * The head is what the stage shows by default and needs no reason. The body appears by itself when it is needed:
 * while an answer is spoken and something stands in the room that it explains (displays, the board, the large
 * screen, a hologram). It leaves again when that is over. The decision uses the existing contract
 * [AvatarPresentation] (HEAD, FULL_BODY_ORB) and reads only what the stage already reports ([StageMoment]); it
 * moves nothing itself and makes no pose – it names an installed Meshy clip ([FigureShelf]) or none.
 *
 * Reasons that keep or bring back the head at once, in this order: the moment cannot be read, the owner asked for
 * the head, no figure with a standing clip is installed, the Holo-Deck is closed, a video plays, a work scene owns
 * the stage, the stage is narrow, the device computes itself (the stage rests), the device is warm (REDUCED) or
 * slightly warm (BALANCED). The last one follows from the stage's rule that continuous motion runs on the full tier
 * only: the clips the figure stands and explains with are loops, and a figure is never shown frozen.
 *
 * Inertia against flicker ([Inertia]):
 *  · the need must last [Inertia.enterHoldMillis] before the body appears, and the head is shown for at least
 *    [Inertia.minHeadMillis] in between;
 *  · the body stays at least [Inertia.minBodyMillis], and [Inertia.lingerMillis] after the need ended – the pauses
 *    between the spoken pieces of one answer do not send it away;
 *  · a pointing gesture is not replaced by another one before [Inertia.gestureHoldMillis]; it is played once per
 *    place the voice comes to, then the figure goes on explaining.
 * Time is whatever monotonic clock the caller uses (elapsedRealtime). A clock that jumps back counts as no time
 * passed; nothing here can overflow or wait for a negative time.
 */
class AvatarPresentationDirector(inertia: Inertia = Inertia(), private val bodyOnNarrowStage: Boolean = false) {
    data class Inertia(val enterHoldMillis: Long = 700, val minBodyMillis: Long = 6_000, val lingerMillis: Long = 3_500,
                       val minHeadMillis: Long = 2_500, val gestureHoldMillis: Long = 1_200) {
        /** The same values, each kept between 0 and [MAX_HOLD_MILLIS]. */
        fun bounded() = Inertia(enterHoldMillis.coerceIn(0, MAX_HOLD_MILLIS), minBodyMillis.coerceIn(0, MAX_HOLD_MILLIS),
            lingerMillis.coerceIn(0, MAX_HOLD_MILLIS), minHeadMillis.coerceIn(0, MAX_HOLD_MILLIS),
            gestureHoldMillis.coerceIn(0, MAX_HOLD_MILLIS))
    }

    /** Why the stage shows what it shows. [label] is the German word for the owner. */
    enum class Reason(val label: String) {
        JUST_TALKING("Gespräch ohne Schaubild"),
        SETTLING("Bedarf erkannt, noch in der Wartezeit"),
        EXPLAINING("Erklärt, was im Raum steht"),
        OWNER_BODY("Vom Besitzer gewünscht"),
        HOLDING("Bleibt noch kurz stehen"),
        UNREADABLE("Zustand der Bühne nicht lesbar"),
        OWNER_HEAD("Vom Besitzer auf Kopf gestellt"),
        NO_FIGURE("Keine Figur mit Steh-Clip eingebaut"),
        DECK_CLOSED("Holo-Deck ist aus"),
        CINEMA("Ein Video läuft"),
        WORK_SCENE("Eine Arbeitsszene belegt die Bühne"),
        NARROW_STAGE("Schmale Bühne: kein Platz für die Figur"),
        RESTING("Das Gerät rechnet selbst, die Bühne ruht"),
        HEAT("Gerät warm"),
        WARM("Gerät leicht warm: Dauerbewegung nur bei voller Stufe")
    }

    /**
     * [changed]: the presentation switched with this decision. [transition]: the clip of the entrance or exit to
     * play once at this switch, when one is installed. [recheckInMillis]: with nothing else changing, the decision
     * will be another one after this time – the caller asks again then; null when nothing is pending.
     */
    data class Decision(val presentation: AvatarPresentation, val reason: Reason, val occasion: Occasion?,
                        val clip: FigureShelf.Clip?, val transition: FigureShelf.Clip?, val figure: FigureShelf.Figure?,
                        val sinceMillis: Long, val changed: Boolean, val recheckInMillis: Long?) {
        val body: Boolean get() = presentation == AvatarPresentation.FULL_BODY_ORB

        /**
         * The value for the stage snapshot:
         * `{mode: "head"|"body", reason, since, figure, occasion, clip: {file, name, loop, seconds}, transition}`.
         */
        fun wire(): JSONObject {
            fun clipJson(value: FigureShelf.Clip?): Any = value?.let {
                JSONObject().put("file", it.file).put("name", it.clip).put("loop", it.loop).put("seconds", it.seconds)
                    .put("bytes", it.bytes).put("sha256", it.sha256)
            } ?: JSONObject.NULL
            return JSONObject().put("mode", if (body) "body" else "head").put("reason", reason.name).put("since", sinceMillis)
                .put("figure", figure?.takeIf { body }?.let {
                    JSONObject().put("file", it.file).put("bytes", it.bytes).put("sha256", it.sha256)
                } ?: JSONObject.NULL)
                .put("occasion", occasion?.name ?: JSONObject.NULL)
                .put("clip", clipJson(clip))
                .put("transition", clipJson(transition))
        }
    }

    private val inertia = inertia.bounded()
    private var shown = AvatarPresentation.HEAD
    /** The inner clock's reading when [shown] began; null before the first switch (the first head owes no hold). */
    private var shownAt: Long? = null
    private var shownSince = 0L
    private var needAt: Long? = null
    private var idleAt: Long? = null
    private var occasion: Occasion? = null
    private var occasionAt = 0L
    /** The place the running or finished pointing gesture belongs to, and whether that gesture has been played. */
    private var pointedAt: StageMoment.Place? = null
    private var pointingDone = false
    private var lastNow: Long? = null
    private var clock = 0L

    /** The decision for [moment] with what [shelf] has installed, at [nowMillis] of the caller's monotonic clock. */
    @Synchronized fun decide(moment: StageMoment, shelf: FigureShelf, nowMillis: Long): Decision {
        val now = tick(nowMillis)
        val veto = veto(moment, shelf)
        val need = if (veto == null) need(moment) else null
        val reason: Reason
        var changed = false
        var leftByItself = false
        var recheck: Long? = null
        if (shown == AvatarPresentation.HEAD) {
            when {
                veto != null -> { needAt = null; reason = veto }
                need == null -> { needAt = null; reason = Reason.JUST_TALKING }
                else -> {
                    val began = needAt ?: now.also { needAt = it }
                    // The owner's word is not made to wait for the hold; the pause between two entrances stays.
                    val hold = if (need == Reason.OWNER_BODY) 0L else inertia.enterHoldMillis
                    val wait = maxOf(hold - (now - began), shownAt?.let { inertia.minHeadMillis - (now - it) } ?: 0L)
                    if (wait <= 0L) { switch(AvatarPresentation.FULL_BODY_ORB, now, nowMillis); changed = true; reason = need }
                    else { reason = Reason.SETTLING; recheck = wait }
                }
            }
        } else {
            when {
                veto != null -> { switch(AvatarPresentation.HEAD, now, nowMillis); changed = true; reason = veto }
                need != null -> { idleAt = null; reason = need }
                else -> {
                    val ended = idleAt ?: now.also { idleAt = it }
                    val wait = maxOf(inertia.minBodyMillis - (now - (shownAt ?: now)), inertia.lingerMillis - (now - ended))
                    if (wait <= 0L) {
                        switch(AvatarPresentation.HEAD, now, nowMillis); changed = true; leftByItself = true
                        reason = Reason.JUST_TALKING
                    } else { reason = Reason.HOLDING; recheck = wait }
                }
            }
        }

        if (shown == AvatarPresentation.HEAD) {
            occasion = null; pointedAt = null; pointingDone = false
            // Heat, a video or the owner's word take the figure away at once; only a calm return plays an exit.
            return Decision(shown, reason, null, null, if (leftByItself) shelf.clip(Occasion.LEAVE) else null, shelf.figure,
                shownSince, changed, recheck)
        }
        val speaking = moment.presence == AvatarState.SPEAKING
        val focus = if (speaking) moment.focus else null
        if (changed || focus != pointedAt) { pointedAt = focus; pointingDone = false }
        fun occasionNow(): Occasion = when {
            focus != null && !pointingDone -> MeshyClipCatalog.pointing(focus, moment.narrow)
            speaking -> if (moment.hasExhibit) Occasion.EXPLAIN else Occasion.STAND
            moment.presence == AvatarState.LISTENING -> Occasion.LISTEN
            else -> Occasion.STAND
        }
        val current = occasion
        var next = occasionNow()
        // A pointing gesture that has just begun is finished before the next one starts.
        if (!changed && current != null && next != current && current.pointing &&
            now - occasionAt < inertia.gestureHoldMillis) {
            recheck = sooner(recheck, inertia.gestureHoldMillis - (now - occasionAt))
            next = current
        }
        if (next != current) { occasion = next; occasionAt = now }
        // A pointing clip is played once. After its length the figure goes on explaining at the same place.
        if (next.pointing && focus != null && next == MeshyClipCatalog.pointing(focus, moment.narrow)) {
            val pointing = shelf.resolve(next)
            if (pointing != null && !pointing.loop) {
                val left = Math.ceil(pointing.seconds * 1000.0).toLong() - (now - occasionAt)
                if (left <= 0L) {
                    pointingDone = true
                    next = occasionNow()
                    occasion = next; occasionAt = now
                } else recheck = sooner(recheck, left)
            }
        }
        return Decision(shown, reason, next, shelf.resolve(next), if (changed) shelf.clip(Occasion.ENTER) else null,
            shelf.figure, shownSince, changed, recheck)
    }

    /** Forgets everything: the next decision starts from the head, as after a start of the app. */
    @Synchronized fun reset() {
        shown = AvatarPresentation.HEAD; shownAt = null; shownSince = 0L; needAt = null; idleAt = null
        occasion = null; occasionAt = 0L; pointedAt = null; pointingDone = false; lastNow = null; clock = 0L
    }

    private fun switch(next: AvatarPresentation, now: Long, callerNow: Long) {
        shown = next; shownAt = now; shownSince = callerNow; needAt = null; idleAt = null
    }

    /** The first reason that forbids the body, or null. */
    private fun veto(moment: StageMoment, shelf: FigureShelf): Reason? = when {
        !moment.readable -> Reason.UNREADABLE
        moment.wish == StageMoment.OwnerWish.HEAD -> Reason.OWNER_HEAD
        !shelf.presentable -> Reason.NO_FIGURE
        !moment.deckOpen -> Reason.DECK_CLOSED
        moment.room == StageMoment.Room.CINEMA -> Reason.CINEMA
        moment.workScene -> Reason.WORK_SCENE
        moment.narrow && !bodyOnNarrowStage -> Reason.NARROW_STAGE
        moment.resting -> Reason.RESTING
        moment.quality == StageMoment.Quality.REDUCED -> Reason.HEAT
        moment.quality != StageMoment.Quality.FULL -> Reason.WARM
        else -> null
    }

    /** Why the body is wanted right now, or null. */
    private fun need(moment: StageMoment): Reason? = when {
        moment.wish == StageMoment.OwnerWish.BODY -> Reason.OWNER_BODY
        moment.presence == AvatarState.SPEAKING && moment.hasExhibit -> Reason.EXPLAINING
        else -> null
    }

    private fun sooner(first: Long?, second: Long): Long = first?.let { minOf(it, second) } ?: second

    /** Advances the inner clock by the time that passed since the last call; never backwards, never past the end. */
    private fun tick(nowMillis: Long): Long {
        val last = lastNow
        if (last != null && nowMillis > last) {
            val step = nowMillis - last
            // No hold is longer than [MAX_STEP_MILLIS], so a longer gap counts as that much. The difference of two
            // far-apart readings does not fit a Long (it turns negative): it is such a gap.
            val passed = if (step < 0L || step > MAX_STEP_MILLIS) MAX_STEP_MILLIS else step
            clock = if (Long.MAX_VALUE - clock < passed) Long.MAX_VALUE else clock + passed
        }
        lastNow = nowMillis
        return clock
    }

    companion object {
        /** No hold is longer than ten minutes, whatever is configured. */
        const val MAX_HOLD_MILLIS = 600_000L
        /** The most one call advances the inner clock: longer than every hold and than every clip. */
        const val MAX_STEP_MILLIS = 3_600_000L
    }
}
