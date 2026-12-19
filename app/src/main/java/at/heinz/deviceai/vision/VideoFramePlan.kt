package at.heinz.deviceai.vision

import at.heinz.deviceai.localmodel.ClaudeImageRequest

/**
 * Which single frames of a video are looked at. A video is never sent or decoded as a whole: the app takes evenly
 * spaced frames (the middle of equal segments, so neither the black first frame nor the last one). A short video is
 * evaluated on the device with as many frames as the loaded model accepts; a long video can go to the cloud model
 * with more frames – only after the owner's approval – or, coarser, on the device.
 */
data class VideoFramePlan(
    val mode: Mode,
    /** Positions in milliseconds for the on-device evaluation (for a long video: the coarse alternative). */
    val localFramesMillis: List<Long>,
    /** Positions in milliseconds offered for the cloud model (long videos only; empty otherwise). */
    val cloudFramesMillis: List<Long>,
    /** Length of the video in milliseconds; null when the file does not say. */
    val durationMillis: Long?
) {
    enum class Mode { LOCAL, LONG }
}

/** Pure; JVM-testable. */
object VideoFramePlanner {
    /** Up to this length a video is evaluated on the device. */
    const val LOCAL_MAX_DURATION_MILLIS = 60_000L
    /** On the device: one frame per three seconds, at most what the model accepts. */
    const val LOCAL_FRAME_SPACING_MILLIS = 3_000L
    /** Cloud: one frame per ten seconds, at least four, at most the cloud ceiling. */
    const val CLOUD_FRAME_SPACING_MILLIS = 10_000L
    const val CLOUD_MIN_FRAMES = 4
    /** Longer files are planned as if they had this length (bounded work; the frames still span the start). */
    const val MAX_PLANNED_DURATION_MILLIS = 6L * 60 * 60 * 1_000

    fun plan(durationMillis: Long?, maxLocalImages: Int): VideoFramePlan {
        val local = maxLocalImages.coerceAtLeast(0)
        val duration = durationMillis?.takeIf { it > 0 }
        if (duration == null) {
            // Unknown length: one frame at the start is all that is certain to exist.
            return VideoFramePlan(VideoFramePlan.Mode.LOCAL, if (local > 0) listOf(0L) else emptyList(), emptyList(), null)
        }
        val planned = minOf(duration, MAX_PLANNED_DURATION_MILLIS)
        if (duration <= LOCAL_MAX_DURATION_MILLIS) {
            val count = minOf(local, ceilDiv(planned, LOCAL_FRAME_SPACING_MILLIS).coerceAtLeast(1))
            return VideoFramePlan(VideoFramePlan.Mode.LOCAL, evenly(planned, count), emptyList(), duration)
        }
        val cloud = ceilDiv(planned, CLOUD_FRAME_SPACING_MILLIS)
            .coerceIn(CLOUD_MIN_FRAMES, ClaudeImageRequest.CLOUD_MAX_IMAGES)
        return VideoFramePlan(VideoFramePlan.Mode.LONG, evenly(planned, local), evenly(planned, cloud), duration)
    }

    /** [count] positions in the middle of equal segments of [durationMillis]; strictly increasing, inside the video. */
    fun evenly(durationMillis: Long, count: Int): List<Long> {
        if (count <= 0 || durationMillis <= 0) return emptyList()
        return (0 until count).map { index -> (2L * index + 1) * durationMillis / (2L * count) }.distinct()
    }

    private fun ceilDiv(value: Long, divisor: Long): Int = ((value + divisor - 1) / divisor).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
