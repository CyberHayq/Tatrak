package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.exifinterface.media.ExifInterface
import eu.siacs.conversations.Config
import eu.siacs.conversations.R
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.ui.util.Attachment
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One line of a drawing: x, y pairs as fractions of the picture's sides, so it fits the screen and the saved copy. */
class PhotoStroke(val color: Int, val points: FloatArray)

/** The open drawing on the preview [key] (its UUID); kept by the chat's view model over a rotation. */
class PhotoDrawing(val key: UUID) {
    /** The upright picture in the size it is saved in; null until it is read. */
    var photo by mutableStateOf<Bitmap?>(null)
    val strokes = mutableStateListOf<PhotoStroke>()
    var color by mutableStateOf(COLORS.first().first)
    var saving by mutableStateOf(false)

    /** For a process death; the picture is read again. */
    fun save() = Bundle().apply {
        putString("key", key.toString())
        putInt("color", color)
        // shortcut: lines past SAVED_POINTS are lost by a process death (a saved state holds about 1 MB); use a file if that is ever met
        var room = SAVED_POINTS
        val kept = strokes.takeWhile { room -= it.points.size / 2; room >= 0 }
        putIntArray("colors", kept.map { it.color }.toIntArray())
        kept.forEachIndexed { index, stroke -> putFloatArray("stroke$index", stroke.points) }
    }

    companion object {
        private const val SAVED_POINTS = 20_000

        fun restore(state: Bundle) = PhotoDrawing(UUID.fromString(state.getString("key"))).apply {
            color = state.getInt("color")
            state.getIntArray("colors")?.forEachIndexed { index, color ->
                state.getFloatArray("stroke$index")?.let { strokes += PhotoStroke(color, it) }
            }
        }

        /** 48 MB as a bitmap; drawing holds two of them. */
        private const val MAX_PIXELS = 12_000_000f

        /** Only a picture that is sent as a photo; not a GIF, and not one picked as a document. */
        fun canDraw(attachment: Attachment): Boolean =
            attachment.type == Attachment.Type.IMAGE && attachment.mime.let { it != null && it.startsWith("image/") && it != "image/gif" }

        /** The picture at [uri], upright and no larger than it is sent; null when it cannot be read or is animated. */
        fun load(context: Context, uri: Uri): Bitmap? =
            try {
                decode { open(context, uri) }
            } catch (e: Exception) {
                Log.w(Config.LOGTAG, "drawing: the photo cannot be read: ${e.javaClass.simpleName}")
                null
            } catch (e: OutOfMemoryError) {
                null
            }

        private fun open(context: Context, uri: Uri): InputStream {
            val file = uri.takeIf { it.scheme == "file" }?.path?.let(::File)
            val store = EncryptedMediaStore.get(context)
            // a camera draft or an earlier drawing is encrypted
            if (file != null && store.isEncrypted(file)) return store.inputStream(file)
            return context.contentResolver.openInputStream(uri) ?: throw IOException("no stream")
        }

        private fun decode(open: () -> InputStream): Bitmap? {
            if (open().use { isAnimatedWebp(it.readHead(21)) }) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, bounds) }
            val long = maxOf(bounds.outWidth, bounds.outHeight)
            if (long <= 0) return null
            // FileBackend.unusualBounds: such a picture (a long screenshot) is sent in its own size, only memory limits it
            val unusual = long.toFloat() / minOf(bounds.outWidth, bounds.outHeight) > 21f / 9f
            fun scale(width: Int, height: Int) =
                if (unusual) sqrt(MAX_PIXELS / (width.toFloat() * height)) else Config.IMAGE_SIZE.toFloat() / maxOf(width, height)
            var sample = 1
            while (scale(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) <= 1f) sample *= 2
            val source = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
            val matrix = upright(open().use { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
            val scale = minOf(1f, scale(source.width, source.height))
            matrix.postScale(scale, scale)
            val box = RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
            matrix.mapRect(box)
            matrix.postTranslate(-box.left, -box.top)
            val result = Bitmap.createBitmap(maxOf(1, box.width().roundToInt()), maxOf(1, box.height().roundToInt()), Bitmap.Config.ARGB_8888)
            Canvas(result).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            source.recycle()
            return result
        }

        private fun InputStream.readHead(count: Int): ByteArray {
            val bytes = ByteArray(count)
            var read = 0
            while (read < count) {
                val n = read(bytes, read, count - read)
                if (n < 0) break
                read += n
            }
            return bytes.copyOf(read)
        }

        /** The animation flag of an extended WebP's header; a drawing would keep only its first frame. */
        internal fun isAnimatedWebp(head: ByteArray): Boolean =
            head.size >= 21 && String(head, 8, 8, Charsets.ISO_8859_1) == "WEBPVP8X" && head[20].toInt() and 2 != 0

        /** All eight EXIF orientations, the mirrored ones too. */
        internal fun upright(orientation: Int) = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(-90f)
            }
        }

        /** Draws [strokes] on a picture shown [width] x [height]: the same for the screen and the saved copy. */
        fun draw(canvas: Canvas, strokes: List<PhotoStroke>, width: Float, height: Float) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = maxOf(width, height) * 0.012f
            }
            for (stroke in strokes) {
                paint.color = stroke.color
                val points = stroke.points
                val path = Path()
                path.moveTo(points[0] * width, points[1] * height)
                if (points.size == 2) path.lineTo(points[0] * width, points[1] * height) // a tap is a dot
                for (i in 2 until points.size step 2) path.lineTo(points[i] * width, points[i + 1] * height)
                canvas.drawPath(path, paint)
            }
        }

        /** The picture with its [strokes] as a new encrypted file of the store: a new preview, made of pixels only (no EXIF). */
        @Throws(IOException::class)
        fun saveCopy(context: Context, photo: Bitmap, strokes: List<PhotoStroke>): Attachment {
            val marked =
                try {
                    photo.copy(Bitmap.Config.ARGB_8888, true)
                } catch (e: OutOfMemoryError) {
                    throw IOException(e)
                } ?: throw IOException("no copy")
            draw(Canvas(marked), strokes, marked.width.toFloat(), marked.height.toFloat())
            val transparent = FileBackend.hasAlpha(marked)
            val store = EncryptedMediaStore.get(context)
            val writer = store.createAttachment(store.attachmentFile(if (transparent) "drawing.png" else "drawing.jpg"))
            try {
                val format = if (transparent) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!marked.compress(format, 90, writer.outputStream)) throw IOException("not compressed")
                return Attachment.of(UUID.randomUUID(), writer.commit(), if (transparent) "image/png" else "image/jpeg")
            } finally {
                writer.abort() // nothing after a commit
                marked.recycle()
            }
        }

        /** The colours and their names; the first is the one a new drawing starts with. */
        val COLORS = listOf(
            0xFFE53935.toInt() to R.string.tatrak_accent_red,
            0xFFFFD600.toInt() to R.string.tatrak_drawing_yellow,
            0xFF43A047.toInt() to R.string.tatrak_accent_green,
            0xFF1E50E5.toInt() to R.string.tatrak_accent_blue,
            0xFFFFFFFF.toInt() to R.string.tatrak_drawing_white,
        )
    }
}
