package at.heinz.deviceai.vision

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import at.heinz.deviceai.localmodel.LocalImage
import at.heinz.deviceai.localmodel.LocalImageInput
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Android's own media pickers: the system photo picker where it exists (no permission), else the document picker. */
object ImagePickerIntents {
    /** MediaStore.ACTION_PICK_IMAGES (API 33, or API 30+ with the SDK extension 2); spelled out for older SDK stubs. */
    const val ACTION_PICK_IMAGES = "android.provider.action.PICK_IMAGES"

    fun systemPickerAvailable(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2
    }

    fun create(video: Boolean): Intent =
        if (systemPickerAvailable()) Intent(ACTION_PICK_IMAGES).setType(if (video) "video/*" else "image/*")
        else fallback(video)

    /** ACTION_GET_CONTENT: read access to the one chosen file for this answer only. */
    fun fallback(video: Boolean): Intent = Intent(Intent.ACTION_GET_CONTENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType(if (video) "video/*" else "image/*")
}

/**
 * Reads the owner's chosen photo or video frames from the picker's URI into bounded, re-encoded pictures held in
 * memory only: nothing is written to disk and nothing leaves the device here. Android graphics: NOT_RUN in JVM
 * tests and NOT_RUN on a device in this change.
 */
class ImageInputReader(private val resolver: ContentResolver) {
    class ReadFailure(val code: String) : Exception(code)

    enum class Encoding(val mimeType: String) {
        /** On-device model: lossless PNG, as LiteRT-LM's reference apps hand pictures to the vision encoder. */
        PNG(LocalImage.PNG),
        /** Cloud model: JPEG keeps the upload small. */
        JPEG(LocalImage.JPEG)
    }

    /** One photo: bounded read, subsampled decode, EXIF orientation, scaled into [maxEdge], encoded again. */
    fun photo(uri: Uri, maxEdge: Int, encoding: Encoding): LocalImage {
        val source = readBounded(uri, LocalImageInput.MAX_SOURCE_IMAGE_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ReadFailure(LocalImageInput.BAD_FORMAT)
        val options = BitmapFactory.Options().apply {
            inSampleSize = LocalImageInput.sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        val decoded = BitmapFactory.decodeByteArray(source, 0, source.size, options)
            ?: throw ReadFailure(LocalImageInput.BAD_FORMAT)
        val oriented = rotate(decoded, orientation(source))
        return encode(oriented, maxEdge, encoding)
    }

    /** Length of the video in milliseconds and its displayed size; null fields when the file does not say. */
    data class VideoInfo(val durationMillis: Long?, val width: Int?, val height: Int?)

    fun videoInfo(uri: Uri): VideoInfo = withRetriever(uri) { retriever ->
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val turned = rotation == 90 || rotation == 270
        VideoInfo(duration?.takeIf { it > 0 }, if (turned) height else width, if (turned) width else height)
    }

    /**
     * The frames at [positionsMillis], each scaled into [maxEdge] and encoded; frames the decoder cannot deliver
     * are skipped (the answer then names only the positions really seen). Stops early when [cancelled] says so.
     */
    fun videoFrames(
        uri: Uri,
        positionsMillis: List<Long>,
        maxEdge: Int,
        encoding: Encoding,
        cancelled: () -> Boolean
    ): List<Pair<Long, LocalImage>> = withRetriever(uri) { retriever ->
        val frames = ArrayList<Pair<Long, LocalImage>>(positionsMillis.size)
        for (position in positionsMillis) {
            if (cancelled()) break
            val frame = runCatching { frameAt(retriever, position * 1_000L, maxEdge) }.getOrNull() ?: continue
            frames += position to encode(frame, maxEdge, encoding)
        }
        frames
    }

    private fun frameAt(retriever: MediaMetadataRetriever, timeMicros: Long, maxEdge: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1)
            retriever.getScaledFrameAtTime(timeMicros, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxEdge, maxEdge)
        else retriever.getFrameAtTime(timeMicros, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)

    private fun <T> withRetriever(uri: Uri, block: (MediaMetadataRetriever) -> T): T {
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw ReadFailure(LocalImageInput.BAD_FORMAT)
        return descriptor.use { pfd ->
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(pfd.fileDescriptor)
                block(retriever)
            } catch (failure: ReadFailure) {
                throw failure
            } catch (failure: RuntimeException) {
                throw ReadFailure(LocalImageInput.BAD_FORMAT)
            } finally {
                // release(), not close(): close() exists only from API 29.
                runCatching { retriever.release() }
            }
        }
    }

    private fun readBounded(uri: Uri, maxBytes: Long): ByteArray {
        val input = resolver.openInputStream(uri) ?: throw ReadFailure(LocalImageInput.BAD_FORMAT)
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) throw ReadFailure(LocalImageInput.TOO_LARGE)
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun orientation(source: ByteArray): Int = runCatching {
        ExifInterface(ByteArrayInputStream(source)).getAttributeInt(ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun rotate(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    private fun encode(bitmap: Bitmap, maxEdge: Int, encoding: Encoding): LocalImage {
        val (width, height) = LocalImageInput.scaledSize(bitmap.width, bitmap.height, maxEdge)
        val scaled = if (width == bitmap.width && height == bitmap.height) bitmap
            else Bitmap.createScaledBitmap(bitmap, width, height, true)
        try {
            val out = ByteArrayOutputStream()
            val ok = if (encoding == Encoding.PNG) scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                else scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            if (!ok) throw ReadFailure(LocalImageInput.BAD_FORMAT)
            return LocalImage(out.toByteArray(), width, height, encoding.mimeType)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
        }
    }

    companion object {
        /** Android's own reachability signal (no host is contacted). */
        fun online(context: Context): Boolean {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }
}
