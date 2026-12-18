package at.heinz.deviceai.computer.desk

import at.heinz.deviceai.cognitive.CockpitWorkEvent.Action
import at.heinz.deviceai.cognitive.CockpitWorkEvent.Stage
import at.heinz.deviceai.cognitive.CockpitWorkEvent.Target
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskWatchTest {
    private val shown = mutableListOf<JSONObject?>()
    private val watch = DeskWatch({ shown += it })
    private val thumb = checkNotNull(DeskPanel.jpegDataUri(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 7, 0xff.toByte(), 0xd9.toByte())))
    private fun work(stage: Stage?, action: Action? = null, target: Target? = null, task: String = "computer-1") =
        DeskWatch.Work(task, "beispiel", stage, action, target)
    private val last get() = shown.last()
    private fun status() = last!!.getJSONObject("screen").getString("status")

    @Test fun nothingStandsWithoutATask() {
        watch.work(null, 0)
        watch.source("LIVE", null, "computer-1", 0)
        assertFalse(watch.wantsThumb("computer-1", 1, 0))
        watch.halt(0)
        watch.expire(10_000)
        assertTrue(shown.isEmpty())
        assertFalse(watch.active)
        assertFalse(watch.working)
    }

    @Test fun approvalThenLiveWorkThenResultThenPanelNull() {
        watch.approval("Beispiel-App", 0)
        assertEquals("FREIGABE", status())
        assertEquals("Beispiel-App", last!!.getJSONObject("screen").getString("app"))
        assertEquals("Wartet auf deine Freigabe", last!!.getString("note"))
        // The controller's begin() clears its panel first; the release still stands.
        watch.work(null, 10)
        assertEquals("FREIGABE", status())
        watch.work(work(Stage.ACCEPTED), 20)
        // No live picture yet: still waiting for the release of the picture.
        assertEquals("FREIGABE", status())
        assertEquals("Beispiel-App", last!!.getJSONObject("screen").getString("app"))
        assertTrue(watch.working)
        watch.source("LIVE", null, "computer-1", 30)
        assertEquals("LIVE", status())
        watch.work(work(Stage.FOCUS, Action.CLICK, Target(.45f, .15f)), 40)
        val focus = last!!.getJSONObject("marker")
        assertEquals(.45, focus.getDouble("x"), 1e-4)
        assertEquals(.15, focus.getDouble("y"), 1e-4)
        assertEquals("als Nächstes", focus.getString("label"))
        assertEquals("machen", focus.getString("mode"))
        watch.work(work(Stage.DISPATCHED, Action.CLICK, Target(.45f, .15f)), 50)
        assertEquals("Tippen", last!!.getJSONObject("marker").getString("label"))
        watch.work(work(Stage.VERIFIED, Action.CLICK, Target(.45f, .15f)), 60)
        assertFalse(last!!.has("marker"))
        watch.work(work(Stage.COMPLETED), 70)
        assertEquals("LIVE", status())
        assertEquals("Auftrag abgeschlossen", last!!.getString("note"))
        assertFalse(watch.working)
        // The controller ends the retained result: the window leaves at once.
        watch.work(null, 8_070)
        assertNull(last)
        assertFalse(watch.active)
        assertNull(watch.deadline)
    }

    @Test fun pausedAndCoveredPicturesAreNamedAndLoseTheMarker() {
        watch.work(work(Stage.ACCEPTED), 0)
        watch.source("LIVE", null, null, 0)
        watch.work(work(Stage.FOCUS, Action.SET_TEXT, Target(.5f, .5f)), 1)
        assertTrue(last!!.has("marker"))
        watch.source("COVERED", null, "computer-1", 2)
        assertEquals("PAUSIERT", status())
        assertFalse(last!!.has("marker"))
        watch.source("LIVE", null, "computer-1", 3)
        assertEquals("LIVE", status())
        // A packet of another task changes nothing.
        val before = shown.size
        watch.source("PAUSED", null, "computer-9", 4)
        assertEquals(before, shown.size)
    }

    @Test fun markerFollowsTheShownPartOfTheWindow() {
        watch.work(work(Stage.ACCEPTED), 0)
        watch.source("LIVE", DeskViewport(0f, .5f, 1f, 1f), "computer-1", 0)
        watch.work(work(Stage.DISPATCHED, Action.SCROLL, Target(.2f, .75f)), 1)
        val marker = last!!.getJSONObject("marker")
        assertEquals(.2, marker.getDouble("x"), 1e-4)
        assertEquals(.5, marker.getDouble("y"), 1e-4)
        assertEquals("Rollen", marker.getString("label"))
        // A target outside the shown part gets no marker rather than a wrong one.
        watch.work(work(Stage.FOCUS, Action.CLICK, Target(.2f, .25f)), 2)
        assertFalse(last!!.has("marker"))
    }

    @Test fun previewAtMostOncePerSecondOnlyWhenChangedOnlyWhileLive() {
        watch.work(work(Stage.ACCEPTED), 0)
        assertFalse(watch.wantsThumb("computer-1", 1, 0))          // no live picture yet
        watch.source("LIVE", null, "computer-1", 0)
        assertTrue(watch.wantsThumb("computer-1", 1, 0))
        assertFalse(watch.wantsThumb("computer-1", 2, 999))        // too soon
        assertFalse(watch.wantsThumb("computer-1", 1, 1_500))      // unchanged picture
        assertTrue(watch.wantsThumb("computer-1", 2, 1_500))
        assertFalse(watch.wantsThumb("computer-2", 3, 5_000))      // another task
        watch.thumb("computer-1", thumb, .5625f, 1_600)
        val screen = last!!.getJSONObject("screen")
        assertEquals(thumb, screen.getString("thumbDataUri"))
        assertEquals(.5625, screen.getDouble("aspect"), 1e-4)
        watch.thumb("computer-1", "data:image/png;base64,AAAA", 1f, 1_700)
        assertEquals(thumb, last!!.getJSONObject("screen").getString("thumbDataUri"))
        watch.source("PAUSED", null, "computer-1", 3_000)
        assertFalse(watch.wantsThumb("computer-1", 4, 3_000))
        assertTrue(runCatching { DeskWatch({}, thumbIntervalMillis = 100) }.isFailure)
    }

    @Test fun haltIsImmediateKeepsTheLastPictureAndLeaves() {
        watch.work(work(Stage.ACCEPTED), 0)
        watch.source("LIVE", null, "computer-1", 0)
        assertTrue(watch.wantsThumb("computer-1", 1, 0))
        watch.thumb("computer-1", thumb, 1f, 0)
        watch.halt(100)
        assertEquals("HALT", status())
        assertTrue(last!!.getJSONObject("screen").getBoolean("halt"))
        assertEquals(thumb, last!!.getJSONObject("screen").getString("thumbDataUri"))
        assertFalse(watch.working)
        // What follows from the stop itself does not undo the HALT; no new preview is taken.
        watch.work(null, 110)
        watch.work(work(Stage.STOPPED), 120)
        assertEquals("HALT", status())
        assertFalse(watch.wantsThumb("computer-1", 2, 2_000))
        assertEquals(2_600L, watch.deadline)
        watch.expire(2_599)
        assertEquals("HALT", status())
        watch.expire(2_600)
        assertNull(last)
    }

    @Test fun aStopAfterTheEndLetsTheWindowLeaveInsteadOfClaimingAHalt() {
        watch.work(work(Stage.ACCEPTED), 0)
        watch.source("LIVE", null, "computer-1", 0)
        watch.work(work(Stage.COMPLETED), 10)
        watch.halt(20)
        assertNull(last)
        assertFalse(watch.active)
        assertNull(watch.deadline)
        watch.work(work(Stage.ASK_OWNER, task = "computer-2"), 30)
        assertEquals("Rückfrage an dich", last!!.getString("note"))
        watch.halt(40)
        assertNull(last)
        watch.work(work(Stage.OBSERVED, task = "computer-3"), 50)
        watch.work(null, 60)
        assertEquals("Auftrag beendet", last!!.getString("note"))
        watch.halt(70)
        assertNull(last)
    }

    @Test fun aGivenReleaseIsNoLongerAwaited() {
        watch.approval("Beispiel-App", 0)
        watch.released()
        assertEquals("FREIGABE", status())
        assertEquals("Freigegeben, startet", last!!.getString("note"))
        watch.work(work(Stage.ACCEPTED), 10)
        assertEquals("Beispiel-App", last!!.getJSONObject("screen").getString("app"))
        assertEquals("Auftrag angenommen", last!!.getString("note"))
        // A stop between the release and the first state still says HALT: the launch itself is stopped.
        watch.clear()
        watch.approval("Beispiel-App", 20)
        watch.released()
        watch.halt(30)
        assertEquals("HALT", status())
        assertEquals("Gestoppt", last!!.getString("note"))
        // Without a pending release there is nothing to mark as given.
        watch.clear()
        val before = shown.size
        watch.released()
        assertEquals(before, shown.size)
    }

    @Test fun resultsStayBrieflyThenLeave() {
        watch.work(work(Stage.ACCEPTED), 0)
        watch.source("LIVE", null, "computer-1", 0)
        // Paused or failed: the controller stops capture, publishes null, then the result page.
        watch.work(null, 100)
        assertEquals("HALT", status())
        watch.work(work(Stage.PAUSED), 100)
        assertEquals("PAUSIERT", status())
        assertEquals(6_100L, watch.deadline)
        watch.work(work(Stage.PAUSED), 3_000)
        assertEquals(6_100L, watch.deadline)
        watch.expire(6_100)
        assertNull(last)
        watch.work(work(Stage.ASK_OWNER, task = "computer-2"), 7_000)
        assertEquals("FREIGABE", status())
        assertEquals("Rückfrage an dich", last!!.getString("note"))
        watch.work(work(Stage.ERROR, task = "computer-3"), 8_000)
        assertEquals("HALT", status())
        assertFalse(last!!.getJSONObject("screen").getBoolean("halt"))
    }

    @Test fun aDroppedTaskSaysSoAndLeaves() {
        watch.work(work(Stage.ACCEPTED), 0)
        watch.source("LIVE", null, "computer-1", 0)
        watch.work(work(Stage.OBSERVED), 10)
        watch.work(null, 20)
        assertEquals("HALT", status())
        assertEquals("Auftrag beendet", last!!.getString("note"))
        assertFalse(watch.working)
        watch.expire(2_520)
        assertNull(last)
    }

    @Test fun aReleaseThatNeverBecameATaskLeavesWithTheAnswer() {
        watch.approval("Beispiel-App", 0)
        watch.replied()
        assertNull(last)
        watch.approval("Beispiel-App", 10)
        watch.work(work(Stage.ACCEPTED), 20)
        val before = shown.size
        watch.replied()
        assertEquals(before, shown.size)
        // An unanswered release leaves after its own deadline.
        watch.clear()
        watch.approval("Beispiel-App", 0)
        watch.expire(180_000)
        assertNull(last)
    }

    @Test fun publishesOnlyChanges() {
        watch.work(work(Stage.ACCEPTED), 0)
        watch.source("LIVE", null, "computer-1", 0)
        val before = shown.size
        watch.source("LIVE", null, "computer-1", 100)
        watch.source("LIVE", null, "computer-1", 200)
        watch.work(work(Stage.ACCEPTED), 300)
        assertEquals(before, shown.size)
    }
}
