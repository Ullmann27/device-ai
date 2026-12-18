package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.AvatarState
import at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirector.Inertia
import at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirector.Reason
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish
import at.heinz.deviceai.avatar.stagecraft.StageMoment.Place
import at.heinz.deviceai.avatar.stagecraft.StageMoment.Quality
import at.heinz.deviceai.avatar.stagecraft.StageMoment.Room
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.FULL_SHELF
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.explaining
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.shelf
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.silent
import at.heinz.deviceai.cockpit.AvatarPresentation
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Head or whole figure: the decision from the stage's state, its inertia against flicker and the clip it names.
 * Default inertia: 700 ms before the body appears, 6 s at least, 3.5 s after the need ended, 2.5 s of head between
 * two entrances, 1.2 s per pointing gesture.
 */
class AvatarPresentationDirectorTest {
    private val full = FULL_SHELF

    /** Brings a new director's body on stage: the need begins at 0 and the body appears at 700. */
    private fun entered(shelf: FigureShelf = full, moment: StageMoment = explaining()): AvatarPresentationDirector {
        val director = AvatarPresentationDirector()
        assertFalse(director.decide(moment, shelf, 0).body)
        assertTrue(director.decide(moment, shelf, 700).body)
        return director
    }

    @Test fun theHeadIsTheDefaultAndNeedsNoFigure() {
        val director = AvatarPresentationDirector()
        val first = director.decide(StageMoment.QUIET, FigureShelf.EMPTY, 0)
        assertEquals(AvatarPresentation.HEAD, first.presentation)
        assertFalse(first.changed)
        assertNull(first.clip); assertNull(first.occasion); assertNull(first.transition); assertNull(first.recheckInMillis)
    }

    @Test fun withoutAnInstalledFigureTheBodyNeverAppears() {
        val director = AvatarPresentationDirector()
        for (now in 0L..60_000L step 250) {
            val decision = director.decide(explaining(Place.D1, wish = OwnerWish.BODY), FigureShelf.EMPTY, now)
            assertEquals(AvatarPresentation.HEAD, decision.presentation)
            assertEquals(Reason.NO_FIGURE, decision.reason)
            assertNull(decision.recheckInMillis)
        }
    }

    @Test fun aFigureWithoutAStandingClipIsNotShown() {
        val director = AvatarPresentationDirector()
        val onlyGestures = shelf(Occasion.EXPLAIN, Occasion.POINT_UP)
        assertFalse(onlyGestures.presentable)
        assertEquals(Reason.NO_FIGURE, director.decide(explaining(), onlyGestures, 0).reason)
        assertEquals(Reason.NO_FIGURE, director.decide(explaining(), onlyGestures, 10_000).reason)
    }

    @Test fun talkingWithoutAnythingInTheRoomKeepsTheHead() {
        val director = AvatarPresentationDirector()
        val chat = explaining(displays = 0)
        for (now in 0L..30_000L step 500) {
            val decision = director.decide(chat, full, now)
            assertFalse(decision.body)
            assertEquals(Reason.JUST_TALKING, decision.reason)
        }
    }

    @Test fun displaysThatOnlyStandThereDoNotCallTheBody() {
        val director = AvatarPresentationDirector()
        for (presence in AvatarState.entries.filter { it != AvatarState.SPEAKING }) {
            val decision = director.decide(silent(presence), full, 5_000)
            assertFalse(presence.name, decision.body)
            assertEquals(Reason.JUST_TALKING, decision.reason)
        }
    }

    @Test fun explainingBringsTheBodyAfterTheHold() {
        val director = AvatarPresentationDirector()
        val start = director.decide(explaining(), full, 10_000)
        assertFalse(start.body)
        assertEquals(Reason.SETTLING, start.reason)
        assertEquals(700L, start.recheckInMillis)
        val almost = director.decide(explaining(), full, 10_699)
        assertFalse(almost.body)
        assertEquals(1L, almost.recheckInMillis)
        val entrance = director.decide(explaining(), full, 10_700)
        assertTrue(entrance.body)
        assertTrue(entrance.changed)
        assertEquals(Reason.EXPLAINING, entrance.reason)
        assertEquals(10_700L, entrance.sinceMillis)
        assertEquals(Occasion.ENTER, entrance.transition?.occasion)
        assertEquals(Occasion.EXPLAIN, entrance.occasion)
        val after = director.decide(explaining(), full, 10_800)
        assertTrue(after.body)
        assertFalse(after.changed)
        assertNull(after.transition)
        assertEquals(10_700L, after.sinceMillis)
        assertNull(after.recheckInMillis)
    }

    @Test fun everyKindOfExhibitCountsAsSomethingToExplain() {
        val exhibits = listOf(
            explaining(displays = 1),
            explaining(displays = 0, room = Room.BIG),
            explaining(displays = 0, room = Room.SCENE),
            explaining(displays = 0).copy(board = true))
        for (moment in exhibits) {
            val director = AvatarPresentationDirector()
            director.decide(moment, full, 0)
            assertTrue(moment.toString(), director.decide(moment, full, 700).body)
        }
    }

    @Test fun aNeedThatBreaksOffStartsItsHoldAgain() {
        val director = AvatarPresentationDirector()
        director.decide(explaining(), full, 0)
        assertEquals(Reason.JUST_TALKING, director.decide(silent(), full, 300).reason)
        assertEquals(700L, director.decide(explaining(), full, 400).recheckInMillis)
        assertFalse(director.decide(explaining(), full, 1_099).body)
        assertTrue(director.decide(explaining(), full, 1_100).body)
    }

    @Test fun theBodyStaysItsMinimumTimeAndThenLeavesWithItsExit() {
        val director = entered()
        val holding = director.decide(silent(), full, 1_000)
        assertTrue(holding.body)
        assertEquals(Reason.HOLDING, holding.reason)
        assertEquals(Occasion.STAND, holding.occasion)
        // 6 s from the entrance at 700 outlast the 3.5 s after the need ended at 1000.
        assertEquals(5_700L, holding.recheckInMillis)
        assertTrue(director.decide(silent(), full, 6_699).body)
        val exit = director.decide(silent(), full, 6_700)
        assertFalse(exit.body)
        assertTrue(exit.changed)
        assertEquals(Reason.JUST_TALKING, exit.reason)
        assertEquals(Occasion.LEAVE, exit.transition?.occasion)
        assertEquals(6_700L, exit.sinceMillis)
        assertNull(exit.clip)
        assertNull(director.decide(silent(), full, 6_800).transition)
    }

    @Test fun afterALongExplanationTheBodyLingersBeforeItLeaves() {
        val director = entered()
        assertTrue(director.decide(explaining(), full, 20_000).body)
        assertEquals(3_500L, director.decide(silent(), full, 20_000).recheckInMillis)
        assertTrue(director.decide(silent(), full, 23_499).body)
        assertFalse(director.decide(silent(), full, 23_500).body)
    }

    @Test fun pausesBetweenTheSpokenPiecesOfAnAnswerDoNotSendTheBodyAway() {
        val director = entered()
        var now = 10_000L
        repeat(8) {
            // three seconds of silence between two pieces, then two seconds of speech
            assertTrue(director.decide(silent(), full, now).body)
            now += 3_000
            val speaking = director.decide(explaining(), full, now)
            assertTrue(speaking.body)
            assertFalse(speaking.changed)
            assertEquals(Reason.EXPLAINING, speaking.reason)
            now += 2_000
        }
    }

    @Test fun betweenTwoEntrancesTheHeadIsShownForItsMinimumTime() {
        val director = entered()
        assertTrue(director.decide(silent(), full, 1_000).body)
        assertFalse(director.decide(silent(), full, 6_700).body)
        val again = director.decide(explaining(), full, 6_700)
        assertEquals(Reason.SETTLING, again.reason)
        assertEquals(2_500L, again.recheckInMillis)
        assertFalse(director.decide(explaining(), full, 9_199).body)
        assertTrue(director.decide(explaining(), full, 9_200).body)
    }

    @Test fun everyVetoBringsTheHeadBackAtOnceAndWithoutAnExitClip() {
        val vetoes = listOf(
            explaining().copy(readable = false) to Reason.UNREADABLE,
            explaining(wish = OwnerWish.HEAD) to Reason.OWNER_HEAD,
            explaining().copy(deckOpen = false) to Reason.DECK_CLOSED,
            explaining(room = Room.CINEMA) to Reason.CINEMA,
            explaining().copy(workScene = true) to Reason.WORK_SCENE,
            explaining(narrow = true) to Reason.NARROW_STAGE,
            explaining().copy(resting = true) to Reason.RESTING,
            explaining(quality = Quality.REDUCED) to Reason.HEAT,
            explaining(quality = Quality.BALANCED) to Reason.WARM)
        for ((moment, reason) in vetoes) {
            val director = entered()
            val decision = director.decide(moment, full, 701)
            assertFalse(reason.name, decision.body)
            assertTrue(reason.name, decision.changed)
            assertEquals(reason, decision.reason)
            assertNull(reason.name, decision.transition)
            assertNull(reason.name, decision.clip)
            assertNull(reason.name, decision.recheckInMillis)
            // …and as long as it lasts nothing brings the body back, not even the owner's wish for it.
            val wished = director.decide(moment.copy(wish = if (reason == Reason.OWNER_HEAD) OwnerWish.HEAD else OwnerWish.BODY), full, 60_000)
            assertFalse(reason.name, wished.body)
        }
    }

    @Test fun anEmptyShelfTakesAShownBodyAwayAtOnce() {
        val director = entered()
        val decision = director.decide(explaining(), FigureShelf.EMPTY, 800)
        assertFalse(decision.body)
        assertEquals(Reason.NO_FIGURE, decision.reason)
    }

    @Test fun theVetoesHaveAFixedOrder() {
        val director = AvatarPresentationDirector()
        val everything = explaining(room = Room.CINEMA, quality = Quality.REDUCED, wish = OwnerWish.HEAD, narrow = true)
            .copy(readable = false, deckOpen = false, workScene = true, resting = true)
        assertEquals(Reason.UNREADABLE, director.decide(everything, FigureShelf.EMPTY, 0).reason)
        assertEquals(Reason.OWNER_HEAD, director.decide(everything.copy(readable = true), FigureShelf.EMPTY, 0).reason)
        val auto = everything.copy(readable = true, wish = OwnerWish.AUTO)
        assertEquals(Reason.NO_FIGURE, director.decide(auto, FigureShelf.EMPTY, 0).reason)
        assertEquals(Reason.DECK_CLOSED, director.decide(auto, full, 0).reason)
        assertEquals(Reason.CINEMA, director.decide(auto.copy(deckOpen = true), full, 0).reason)
        val talk = auto.copy(deckOpen = true, room = Room.TALK)
        assertEquals(Reason.WORK_SCENE, director.decide(talk, full, 0).reason)
        assertEquals(Reason.NARROW_STAGE, director.decide(talk.copy(workScene = false), full, 0).reason)
        assertEquals(Reason.RESTING, director.decide(talk.copy(workScene = false, narrow = false), full, 0).reason)
        val awake = talk.copy(workScene = false, narrow = false, resting = false)
        assertEquals(Reason.HEAT, director.decide(awake, full, 0).reason)
        assertEquals(Reason.WARM, director.decide(awake.copy(quality = Quality.BALANCED), full, 0).reason)
        assertEquals(Reason.SETTLING, director.decide(awake.copy(quality = Quality.FULL), full, 0).reason)
    }

    @Test fun aVetoThatComesAndGoesNeverLetsTheBodyIn() {
        val director = AvatarPresentationDirector()
        var switches = 0
        for (step in 0 until 2_400) {
            val moment = if (step % 2 == 0) explaining() else explaining(quality = Quality.REDUCED)
            if (director.decide(moment, full, step * 50L).changed) switches++
        }
        assertEquals(0, switches)
    }

    @Test fun aSlightlyWarmDeviceShowsNoBodyBecauseItsClipsAreLoops() {
        // The stage allows continuous motion on the full tier only, and a figure never stands frozen.
        val director = AvatarPresentationDirector()
        for (now in 0L..20_000L step 100) {
            val decision = director.decide(explaining(quality = Quality.BALANCED), full, now)
            assertFalse(decision.body)
            assertEquals(Reason.WARM, decision.reason)
            assertNull(decision.recheckInMillis)
        }
        val shown = entered()
        val warm = shown.decide(explaining(quality = Quality.BALANCED), full, 5_000)
        assertFalse(warm.body)
        assertTrue(warm.changed)
        assertEquals(Reason.WARM, warm.reason)
        assertNull(warm.transition)
        // Cool again: the head keeps its minimum time, then the body is back.
        val cool = shown.decide(explaining(), full, 5_000)
        assertEquals(Reason.SETTLING, cool.reason)
        assertEquals(2_500L, cool.recheckInMillis)
        assertTrue(shown.decide(explaining(), full, 7_500).body)
    }

    @Test fun warmthThatEndsStartsTheHoldFromThere() {
        val director = AvatarPresentationDirector()
        director.decide(explaining(quality = Quality.BALANCED), full, 0)
        director.decide(explaining(quality = Quality.BALANCED), full, 5_000)
        assertEquals(700L, director.decide(explaining(), full, 5_000).recheckInMillis)
        assertTrue(director.decide(explaining(), full, 5_700).body)
    }

    @Test fun theOwnersWishForTheBodyIsObeyedAtOnceButNotAgainstHeat() {
        val director = AvatarPresentationDirector()
        val wished = director.decide(silent(wish = OwnerWish.BODY).copy(displays = 0), full, 100)
        assertTrue(wished.body)
        assertTrue(wished.changed)
        assertEquals(Reason.OWNER_BODY, wished.reason)
        assertEquals(Occasion.STAND, wished.occasion)
        assertEquals(100L, wished.sinceMillis)
        // It gives way to a device that is even slightly warm …
        val warm = director.decide(silent(quality = Quality.BALANCED, wish = OwnerWish.BODY), full, 200)
        assertFalse(warm.body)
        assertEquals(Reason.WARM, warm.reason)
        // … and to a warm one.
        val hot = director.decide(silent(quality = Quality.REDUCED, wish = OwnerWish.BODY), full, 300)
        assertFalse(hot.body)
        assertFalse(hot.changed)
        assertEquals(Reason.HEAT, hot.reason)
        // Cool again: the wish still stands, but the head keeps its minimum time since it came back.
        val cool = director.decide(silent(wish = OwnerWish.BODY), full, 400)
        assertEquals(Reason.SETTLING, cool.reason)
        assertEquals(2_300L, cool.recheckInMillis)
        assertFalse(director.decide(silent(wish = OwnerWish.BODY), full, 2_699).body)
        assertTrue(director.decide(silent(wish = OwnerWish.BODY), full, 2_700).body)
    }

    @Test fun aSlightlyWarmDeviceRefusesEvenTheOwnersWish() {
        val director = AvatarPresentationDirector()
        for (now in 0L..10_000L step 500) {
            val decision = director.decide(silent(quality = Quality.BALANCED, wish = OwnerWish.BODY), full, now)
            assertFalse(decision.body)
            assertEquals(Reason.WARM, decision.reason)
        }
    }

    @Test fun takingTheWishBackLetsTheBodyLeaveLikeAnyOther() {
        val director = AvatarPresentationDirector()
        assertTrue(director.decide(silent(wish = OwnerWish.BODY), full, 0).body)
        assertTrue(director.decide(silent(wish = OwnerWish.BODY), full, 60_000).body)
        val released = director.decide(silent(), full, 60_000)
        assertEquals(Reason.HOLDING, released.reason)
        assertEquals(3_500L, released.recheckInMillis)
        assertFalse(director.decide(silent(), full, 63_500).body)
    }

    @Test fun theOwnersWishForTheHeadWinsOverEverything() {
        val director = entered()
        val decision = director.decide(explaining(Place.SCENE, room = Room.SCENE, wish = OwnerWish.HEAD), full, 800)
        assertFalse(decision.body)
        assertEquals(Reason.OWNER_HEAD, decision.reason)
    }

    @Test fun aNarrowStageShowsTheBodyOnlyWhenThatIsSwitchedOn() {
        val refused = AvatarPresentationDirector()
        refused.decide(explaining(narrow = true), full, 0)
        assertEquals(Reason.NARROW_STAGE, refused.decide(explaining(narrow = true), full, 5_000).reason)
        val allowed = AvatarPresentationDirector(bodyOnNarrowStage = true)
        allowed.decide(explaining(Place.D1, narrow = true), full, 0)
        val decision = allowed.decide(explaining(Place.D1, narrow = true), full, 700)
        assertTrue(decision.body)
        assertEquals(Occasion.POINT_DOWN_LEFT, decision.occasion)
    }

    @Test fun theFigurePointsWhereTheVoiceIs() {
        val expected = mapOf(Place.D1 to Occasion.POINT_UP_LEFT, Place.D2 to Occasion.POINT_UP_RIGHT,
            Place.D3 to Occasion.POINT_DOWN_LEFT, Place.D4 to Occasion.POINT_DOWN_RIGHT,
            Place.BIG to Occasion.POINT_UP, Place.SCENE to Occasion.POINT_UP)
        for ((place, occasion) in expected) {
            val director = AvatarPresentationDirector()
            director.decide(explaining(place), full, 0)
            val decision = director.decide(explaining(place), full, 700)
            assertEquals(occasion, decision.occasion)
            assertEquals(occasion, decision.clip?.occasion)
            assertFalse(decision.clip!!.loop)
        }
    }

    @Test fun aMissingPointingClipFallsBackToExplainingAndThenToStanding() {
        val explainOnly = shelf(Occasion.STAND, Occasion.EXPLAIN)
        val first = entered(explainOnly, explaining(Place.D2))
        val pointing = first.decide(explaining(Place.D2), explainOnly, 800)
        assertEquals(Occasion.POINT_UP_RIGHT, pointing.occasion)
        assertEquals(Occasion.EXPLAIN, pointing.clip?.occasion)
        // The explaining clip loops: the gesture does not run out and nothing asks to be checked again.
        assertEquals(Occasion.POINT_UP_RIGHT, first.decide(explaining(Place.D2), explainOnly, 60_000).occasion)
        assertNull(first.decide(explaining(Place.D2), explainOnly, 60_000).recheckInMillis)

        // Only a standing clip: the body appears without an entrance clip and stands while it "points".
        val standOnly = shelf(Occasion.STAND)
        val second = AvatarPresentationDirector()
        second.decide(explaining(Place.D2), standOnly, 0)
        val entrance = second.decide(explaining(Place.D2), standOnly, 700)
        assertTrue(entrance.body)
        assertTrue(entrance.changed)
        assertNull(entrance.transition)
        assertEquals(Occasion.STAND, entrance.clip?.occasion)
        // …and it leaves without an exit clip.
        second.decide(silent(), standOnly, 800)
        val exit = second.decide(silent(), standOnly, 6_700)
        assertFalse(exit.body)
        assertNull(exit.transition)
    }

    @Test fun aPointingGestureIsPlayedOncePerPlaceAndThenTheFigureExplains() {
        val shelf = shelf(*Occasion.entries.toTypedArray(), seconds = 2.5)
        val director = AvatarPresentationDirector()
        director.decide(explaining(Place.D1), shelf, 0)
        val start = director.decide(explaining(Place.D1), shelf, 700)
        assertEquals(Occasion.POINT_UP_LEFT, start.occasion)
        assertEquals(2_500L, start.recheckInMillis)
        assertEquals(1L, director.decide(explaining(Place.D1), shelf, 3_199).recheckInMillis)
        val done = director.decide(explaining(Place.D1), shelf, 3_200)
        assertEquals(Occasion.EXPLAIN, done.occasion)
        assertTrue(done.clip!!.loop)
        assertNull(done.recheckInMillis)
        // The voice stays at D1: no second pointing.
        assertEquals(Occasion.EXPLAIN, director.decide(explaining(Place.D1), shelf, 30_000).occasion)
        // It moves on to D4 and later comes back to D1: each is pointed at again.
        assertEquals(Occasion.POINT_DOWN_RIGHT, director.decide(explaining(Place.D4), shelf, 30_100).occasion)
        assertEquals(Occasion.POINT_UP_LEFT, director.decide(explaining(Place.D1), shelf, 40_000).occasion)
    }

    @Test fun aGestureThatJustBeganIsNotCutShortByTheNextPlace() {
        val director = AvatarPresentationDirector()
        director.decide(explaining(Place.D1), full, 0)
        assertEquals(Occasion.POINT_UP_LEFT, director.decide(explaining(Place.D1), full, 700).occasion)
        val held = director.decide(explaining(Place.D2), full, 1_000)
        assertEquals(Occasion.POINT_UP_LEFT, held.occasion)
        assertEquals(900L, held.recheckInMillis)
        assertEquals(Occasion.POINT_UP_LEFT, director.decide(explaining(Place.D2), full, 1_899).occasion)
        assertEquals(Occasion.POINT_UP_RIGHT, director.decide(explaining(Place.D2), full, 1_900).occasion)
    }

    @Test fun focusThatJumpsWildlyChangesTheGestureAtMostOncePerHold() {
        val director = AvatarPresentationDirector()
        director.decide(explaining(Place.D1), full, 0)
        var last: Occasion? = null
        var changes = 0
        val places = Place.entries
        for (step in 14..1_214) {            // 60 seconds, a new place every 50 ms
            val decision = director.decide(explaining(places[step % places.size]), full, step * 50L)
            if (decision.occasion != last) { changes++; last = decision.occasion }
        }
        assertTrue("changes=$changes", changes <= 60_000 / 1_200 + 1)
    }

    @Test fun listeningAndWaitingHaveTheirOwnOccasions() {
        val director = entered()
        assertEquals(Occasion.LISTEN, director.decide(silent(AvatarState.LISTENING), full, 800).occasion)
        assertEquals(Occasion.STAND, director.decide(silent(AvatarState.THINKING), full, 900).occasion)
        val noListen = shelf(Occasion.STAND, Occasion.EXPLAIN)
        val other = entered(noListen)
        val decision = other.decide(silent(AvatarState.LISTENING), noListen, 800)
        assertEquals(Occasion.LISTEN, decision.occasion)
        assertEquals(Occasion.STAND, decision.clip?.occasion)
    }

    @Test fun aNeedThatFlickersNeverBringsTheBody() {
        val director = AvatarPresentationDirector()
        for (step in 0 until 1_200) {
            val moment = if (step % 2 == 0) explaining() else silent()
            assertFalse(director.decide(moment, full, step * 50L).body)
        }
    }

    @Test fun hostileSequencesKeepEveryPromise() {
        val random = Random(20261218L)
        val wishes = OwnerWish.entries
        val qualities = Quality.entries
        val rooms = Room.entries
        val states = AvatarState.entries
        val places = Place.entries
        val shelves = listOf(full, FigureShelf.EMPTY, shelf(Occasion.STAND), shelf(Occasion.EXPLAIN), full, full)
        repeat(40) { run ->
            val director = AvatarPresentationDirector()
            var now = random.nextInt(1_000_000).toLong()
            var lastEntrance: Long? = null
            var lastSince = 0L
            var wasBody = false
            repeat(3_000) {
                now += when (random.nextInt(12)) { 0 -> 0L; 1 -> random.nextInt(20_000).toLong(); else -> random.nextInt(400).toLong() }
                val moment = StageMoment(
                    readable = random.nextInt(25) != 0, deckOpen = random.nextInt(12) != 0,
                    room = rooms[random.nextInt(rooms.size)], focus = if (random.nextBoolean()) places[random.nextInt(places.size)] else null,
                    displays = random.nextInt(5), board = random.nextBoolean(), presence = states[random.nextInt(states.size)],
                    quality = qualities[random.nextInt(qualities.size)], resting = random.nextInt(15) == 0,
                    workScene = random.nextInt(15) == 0, narrow = random.nextInt(15) == 0, wish = wishes[random.nextInt(wishes.size)])
                val shelf = shelves[random.nextInt(shelves.size)]
                val decision = director.decide(moment, shelf, now)
                val where = "run $run at $now: $moment -> $decision"
                // The body is never on stage against a veto, and never without a figure that can stand.
                if (decision.body) {
                    assertTrue(where, moment.readable && moment.deckOpen && !moment.resting && !moment.workScene && !moment.narrow)
                    assertTrue(where, moment.wish != OwnerWish.HEAD && moment.room != Room.CINEMA && moment.quality == Quality.FULL)
                    assertTrue(where, shelf.presentable)
                    assertNotNull(where, decision.clip)
                    assertNotNull(where, decision.occasion)
                    assertNotNull(where, decision.figure)
                } else {
                    assertNull(where, decision.clip)
                    assertNull(where, decision.occasion)
                }
                // A switch is reported exactly when the presentation differs from the one before.
                assertEquals(where, decision.body != wasBody, decision.changed)
                if (decision.changed) {
                    assertEquals(where, now, decision.sinceMillis)
                    if (decision.body) {
                        // Between two entrances the head was shown for its minimum time.
                        lastEntrance?.let { assertTrue(where, now - it >= 2_500L) }
                        lastEntrance = now
                    }
                } else {
                    assertEquals(where, lastSince, decision.sinceMillis)
                    assertNull(where, decision.transition)
                }
                decision.recheckInMillis?.let { assertTrue(where, it in 1..AvatarPresentationDirector.MAX_STEP_MILLIS) }
                lastSince = decision.sinceMillis
                wasBody = decision.body
            }
        }
    }

    @Test fun aClockThatJumpsBackReleasesNothingEarly() {
        val director = AvatarPresentationDirector()
        assertEquals(700L, director.decide(explaining(), full, 1_000).recheckInMillis)
        assertEquals(700L, director.decide(explaining(), full, 500).recheckInMillis)
        assertEquals(700L, director.decide(explaining(), full, -9_000).recheckInMillis)
        assertFalse(director.decide(explaining(), full, -8_301).body)
        assertTrue(director.decide(explaining(), full, -8_300).body)
    }

    @Test fun theFarthestClockReadingsNeitherOverflowNorBlock() {
        val director = AvatarPresentationDirector()
        assertFalse(director.decide(explaining(), full, Long.MIN_VALUE).body)
        val far = director.decide(explaining(), full, Long.MAX_VALUE)
        assertTrue(far.body)
        assertEquals(Long.MAX_VALUE, far.sinceMillis)
        assertTrue(director.decide(explaining(), full, Long.MAX_VALUE).body)
        // Back to the other end: no time passes, the body holds; then time goes on and it can leave.
        val back = director.decide(silent(), full, Long.MIN_VALUE)
        assertTrue(back.body)
        assertEquals(6_000L, back.recheckInMillis)
        assertTrue(director.decide(silent(), full, Long.MIN_VALUE + 5_999).body)
        assertFalse(director.decide(silent(), full, Long.MIN_VALUE + 6_000).body)
    }

    @Test fun aLongSleepCountsAsEnoughTimeForEveryHold() {
        val month = 86_400_000L * 30
        // The need had ended before the sleep: on waking the body is gone at once.
        val ended = entered()
        assertTrue(ended.decide(silent(), full, 1_000).body)
        val woke = ended.decide(silent(), full, 1_000 + month)
        assertFalse(woke.body)
        assertTrue(woke.changed)
        // The head's minimum time counts from the waking, not from before the sleep.
        assertEquals(2_500L, ended.decide(explaining(), full, 1_000 + month).recheckInMillis)
        // The need ends with the waking: the body lingers its usual time and no longer.
        val explainingBefore = entered()
        val lingering = explainingBefore.decide(silent(), full, 700 + month)
        assertTrue(lingering.body)
        assertEquals(3_500L, lingering.recheckInMillis)
        assertFalse(explainingBefore.decide(silent(), full, 700 + month + 3_500).body)
    }

    @Test fun inertiaOutsideItsBoundsIsBroughtIntoThem() {
        val bounded = Inertia(-5, Long.MAX_VALUE, Long.MIN_VALUE, 700_000, -1).bounded()
        assertEquals(Inertia(0, 600_000, 0, 600_000, 0), bounded)
        // No enter hold at all: the body appears with the first need.
        val eager = AvatarPresentationDirector(Inertia(enterHoldMillis = -100, minBodyMillis = Long.MAX_VALUE, lingerMillis = 0, minHeadMillis = 0))
        assertTrue(eager.decide(explaining(), full, 0).body)
        val holding = eager.decide(silent(), full, 1)
        assertEquals(599_999L, holding.recheckInMillis)
        assertFalse(eager.decide(silent(), full, 600_000).body)
    }

    @Test fun resetStartsFromTheHeadAgain() {
        val director = entered()
        director.reset()
        val decision = director.decide(explaining(), full, 800)
        assertFalse(decision.body)
        assertFalse(decision.changed)
        assertEquals(700L, decision.recheckInMillis)
        assertEquals(0L, decision.sinceMillis)
    }

    @Test fun theWireOfTheHeadNamesNoFigureAndNoClip() {
        val wire = AvatarPresentationDirector().decide(explaining(), full, 0).wire()
        assertEquals("head", wire.getString("mode"))
        assertEquals("SETTLING", wire.getString("reason"))
        assertEquals(0L, wire.getLong("since"))
        for (key in listOf("figure", "occasion", "clip", "transition")) assertTrue(key, wire.isNull(key))
        assertEquals(setOf("mode", "reason", "since", "figure", "occasion", "clip", "transition"), wire.keys().asSequence().toSet())
    }

    @Test fun theWireOfTheBodyNamesFigureClipAndEntrance() {
        val director = AvatarPresentationDirector()
        director.decide(explaining(Place.D3), full, 0)
        val wire = director.decide(explaining(Place.D3), full, 700).wire()
        assertEquals("body", wire.getString("mode"))
        assertEquals("EXPLAINING", wire.getString("reason"))
        assertEquals(700L, wire.getLong("since"))
        assertEquals("POINT_DOWN_LEFT", wire.getString("occasion"))
        val figure = wire.getJSONObject("figure")
        assertEquals(StagecraftFixtures.FIGURE_FILE, figure.getString("file"))
        assertEquals(StagecraftFixtures.FIGURE_BYTES, figure.getLong("bytes"))
        assertEquals(StagecraftFixtures.HASH_A, figure.getString("sha256"))
        val clip = wire.getJSONObject("clip")
        assertEquals("clip-POINT_DOWN_LEFT", clip.getString("name"))
        assertFalse(clip.getBoolean("loop"))
        assertEquals(3.0, clip.getDouble("seconds"), 0.0)
        assertEquals(setOf("file", "name", "loop", "seconds", "bytes", "sha256"), clip.keys().asSequence().toSet())
        assertEquals("clip-ENTER", wire.getJSONObject("transition").getString("name"))
        // The wire is valid JSON text as the page receives it.
        assertEquals("body", JSONObject(wire.toString()).getString("mode"))
    }

    @Test fun everyReasonHasAGermanLabel() {
        for (reason in Reason.entries) assertTrue(reason.name, reason.label.length in 8..60)
        assertEquals(Reason.entries.size, Reason.entries.map { it.label }.toSet().size)
    }
}
