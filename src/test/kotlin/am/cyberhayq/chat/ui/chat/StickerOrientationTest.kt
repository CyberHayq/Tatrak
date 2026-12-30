package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaKeyTable
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** A photo turned by its EXIF orientation becomes an upright sticker, imported or from a pack. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35])
class StickerOrientationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val generation = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"

    // orientation -> the size, and the corner the blue quarter lands in
    private val expected = mapOf(
        ExifInterface.ORIENTATION_NORMAL to "512x384 top left",
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL to "512x384 top right",
        ExifInterface.ORIENTATION_ROTATE_180 to "512x384 bottom right",
        ExifInterface.ORIENTATION_FLIP_VERTICAL to "512x384 bottom left",
        ExifInterface.ORIENTATION_TRANSPOSE to "384x512 top left",
        ExifInterface.ORIENTATION_ROTATE_90 to "384x512 top right",
        ExifInterface.ORIENTATION_TRANSVERSE to "384x512 bottom right",
        ExifInterface.ORIENTATION_ROTATE_270 to "384x512 bottom left",
    )

    @Before
    fun setUp() {
        JvmDurable.install()
        EncryptedMediaStore.install(EncryptedMediaStore(context.filesDir, context.cacheDir, object : EncryptedMediaStore.KeySource {
            override fun generation() = generation
            override fun read() = MediaKeyTable.Keys(generation, mapOf(generation to ByteArray(32)))
        }))
    }

    @After
    fun tearDown() {
        EncryptedMediaStore.install(null)
        JvmDurable.uninstall()
    }

    /** A wide photo with a blue top left quarter, stored with [orientation]. */
    private fun photo(orientation: Int): File {
        val file = File(context.cacheDir, "photo$orientation.jpg")
        val picture = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
        Canvas(picture).drawRect(0f, 0f, 800f, 600f, Paint().apply { color = Color.BLUE })
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "$orientation") }.saveAttributes()
        return file
    }

    private fun describe(sticker: File): String {
        val picture = checkNotNull(EncryptedMediaStore.get().decodeBitmap(sticker, null))
        val corners = listOf("top left" to (1 to 1), "top right" to (3 to 1), "bottom left" to (1 to 3), "bottom right" to (3 to 3))
        val blue = corners.filter { (_, at) ->
            picture.getPixel(picture.width * at.first / 4, picture.height * at.second / 4).let { Color.blue(it) > 180 && Color.red(it) < 80 }
        }
        return "${picture.width}x${picture.height} ${blue.joinToString { it.first }}"
    }

    @Test
    fun importedPhotosAreUpright() = runBlocking {
        val shown = expected.mapValues { (orientation, _) ->
            assertEquals(1, StickerStore.import(context, listOf(Uri.fromFile(photo(orientation)))))
            val sticker = StickerStore.stickers.value.first().files.single()
            describe(sticker).also { StickerStore.delete(context, sticker) }
        }
        assertEquals(expected, shown)
    }

    @Test
    fun photosOfAPackAreUpright() = runBlocking {
        val shown = expected.mapValues { (orientation, _) ->
            assertEquals(1, StickerStore.addPack(context, "Photos", sequenceOf(photo(orientation).readBytes())))
            val pack = StickerStore.stickers.value[1]
            describe(pack.files.single()).also { StickerStore.deletePack(context, pack) }
        }
        assertEquals(expected, shown)
    }
}
