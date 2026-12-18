package at.heinz.deviceai.computer.desk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.SystemClock
import at.heinz.deviceai.ui.Command03ComputerPacket
import at.heinz.deviceai.ui.ComputerPanelState
import java.io.ByteArrayOutputStream
import org.json.JSONObject

/**
 * The Activity's single owner of the stage's computer window: it hands the existing computer path's real events to
 * [DeskWatch] and publishes the result (Command03HoloDeck.panel). Main thread only; the preview is reduced and
 * encoded on [work], at most once per [DeskWatch.thumbIntervalMillis] and only when the picture changed.
 * It never starts, authorizes or stops any input: that stays with OwnerComputerSessionController.
 */
internal class DeskStageFeed(
    private val ui: Handler,
    private val work: (() -> Unit) -> Unit,
    publish: (JSONObject?) -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    private val watch = DeskWatch(publish)
    private var encoding = false
    private var closed = false
    private val expiry = Runnable { after { watch.expire(clock()) } }

    /** true while a phone-path task works on the live picture (for the warmth area's "computer picture working"). */
    val working: Boolean get() = watch.working
    val active: Boolean get() = watch.active

    /** The approval dialog for a computer task asks the owner now. */
    fun approval(app: String) = after { watch.approval(app, clock()) }

    /** The owner answered that dialog with yes. */
    fun released() = after { watch.released() }

    /** The cockpit state the controller publishes (setPanels), or null when it drops its panel. */
    fun work(panel: ComputerPanelState?) = after {
        watch.work(panel?.let {
            DeskWatch.Work(it.taskId, it.appLabel, it.snapshot.stage, it.snapshot.action, it.snapshot.target)
        }, clock())
    }

    /** Every packet the stage projection emits for the live monitor. */
    fun packet(packet: Command03ComputerPacket) {
        if (closed) return
        val taskId = packet.binding?.taskId
        val view = packet.viewport?.let { DeskWatch.viewport(it.left, it.top, it.right, it.bottom) }
        after { watch.source(packet.status, view, taskId, clock()) }
        val frame = packet.frame ?: return
        if (taskId == null || encoding || !watch.wantsThumb(taskId, DeskPanel.digest(frame.jpeg), clock())) return
        encoding = true
        val jpeg = frame.jpeg.copyOf()
        try {
            work {
                val reduced = runCatching { reduce(jpeg) }.getOrNull()
                ui.post {
                    encoding = false
                    if (reduced != null) after { watch.thumb(taskId, reduced.first, reduced.second, clock()) }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            encoding = false
        }
    }

    /** The owner's stop: HALT at once, the window leaves by itself shortly after. */
    fun halt() = after { watch.halt(clock()) }

    /** The computer path delivered its answer; a release that never became a task leaves the stage. */
    fun replied() = after { watch.replied() }

    /** The Activity ends: no further callbacks, nothing published (a preview still being reduced is dropped). */
    fun close() {
        closed = true
        ui.removeCallbacks(expiry)
    }

    fun clear() = after { watch.clear() }

    private fun after(change: () -> Unit) {
        if (closed) return
        change()
        schedule()
    }

    private fun schedule() {
        ui.removeCallbacks(expiry)
        val end = watch.deadline ?: return
        ui.postDelayed(expiry, (end - clock()).coerceAtLeast(0L))
    }

    companion object {
        /** Longest edge of the preview; the live picture itself stays with the stage's monitor. */
        const val THUMB_EDGE = 360
        const val THUMB_QUALITY = 60

        /** The already encoded monitor frame, reduced to [THUMB_EDGE] and re-encoded as JPEG: (data URI, width / height). */
        fun reduce(jpeg: ByteArray): Pair<String, Float>? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null
            var sample = 1
            while (maxOf(width, height) / (sample * 2) >= THUMB_EDGE) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size,
                BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            var scaled: Bitmap? = null
            try {
                val scale = minOf(1f, THUMB_EDGE.toFloat() / maxOf(decoded.width, decoded.height))
                val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                scaled = if (w == decoded.width && h == decoded.height) decoded
                    else Bitmap.createScaledBitmap(decoded, w, h, true)
                val output = ByteArrayOutputStream()
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, THUMB_QUALITY, output)) return null
                val uri = DeskPanel.jpegDataUri(output.toByteArray()) ?: return null
                return uri to w.toFloat() / h
            } finally {
                if (scaled !== decoded) scaled?.recycle()
                decoded.recycle()
            }
        }
    }
}
