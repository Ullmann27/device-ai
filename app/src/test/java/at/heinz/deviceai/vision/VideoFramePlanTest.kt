package at.heinz.deviceai.vision

import at.heinz.deviceai.localmodel.ClaudeImageRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Evenly spaced frames, bound to the model's picture count and to the video's length. */
class VideoFramePlanTest {
    @Test fun shortVideosStayOnTheDeviceWithFramesFromTheMiddleOfEqualSegments() {
        val plan = VideoFramePlanner.plan(10_000, maxLocalImages = 4)
        assertEquals(VideoFramePlan.Mode.LOCAL, plan.mode)
        assertEquals(listOf(1_250L, 3_750L, 6_250L, 8_750L), plan.localFramesMillis)
        assertTrue(plan.cloudFramesMillis.isEmpty())
        assertEquals(listOf(1_250L, 3_750L), VideoFramePlanner.plan(5_000, maxLocalImages = 8).localFramesMillis)
    }

    @Test fun theFrameCountNeverExceedsWhatTheModelAccepts() {
        val minute = VideoFramePlanner.plan(VideoFramePlanner.LOCAL_MAX_DURATION_MILLIS, maxLocalImages = 4)
        assertEquals(VideoFramePlan.Mode.LOCAL, minute.mode)
        assertEquals(4, minute.localFramesMillis.size)
        assertTrue(VideoFramePlanner.plan(10_000, maxLocalImages = 0).localFramesMillis.isEmpty())
    }

    @Test fun longVideosAreOfferedToTheCloudWithACoarseOnDeviceAlternative() {
        val plan = VideoFramePlanner.plan(VideoFramePlanner.LOCAL_MAX_DURATION_MILLIS + 1, maxLocalImages = 4)
        assertEquals(VideoFramePlan.Mode.LONG, plan.mode)
        assertEquals(7, plan.cloudFramesMillis.size)
        assertEquals(4, plan.localFramesMillis.size)
        val hour = VideoFramePlanner.plan(3_600_000, maxLocalImages = 4)
        assertEquals(ClaudeImageRequest.CLOUD_MAX_IMAGES, hour.cloudFramesMillis.size)
        val withoutLocal = VideoFramePlanner.plan(70_000, maxLocalImages = 0)
        assertTrue(withoutLocal.localFramesMillis.isEmpty())
        assertEquals(7, withoutLocal.cloudFramesMillis.size)
    }

    @Test fun anUnknownLengthTakesOnlyTheFirstFrame() {
        assertEquals(listOf(0L), VideoFramePlanner.plan(null, maxLocalImages = 4).localFramesMillis)
        assertTrue(VideoFramePlanner.plan(-1, maxLocalImages = 0).localFramesMillis.isEmpty())
    }

    @Test fun positionsAreIncreasingAndInsideTheVideoEvenForHugeFiles() {
        val positions = VideoFramePlanner.evenly(7_000, 8)
        assertTrue(positions.zipWithNext().all { (a, b) -> a < b })
        assertTrue(positions.all { it in 1 until 7_000 })
        val huge = VideoFramePlanner.plan(100L * 3_600_000, maxLocalImages = 2)
        assertTrue(huge.cloudFramesMillis.all { it < VideoFramePlanner.MAX_PLANNED_DURATION_MILLIS })
        assertTrue(VideoFramePlanner.evenly(1_000, 0).isEmpty())
    }
}
