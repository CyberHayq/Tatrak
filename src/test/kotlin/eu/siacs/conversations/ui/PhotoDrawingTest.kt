package eu.siacs.conversations.ui

import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.JvmDurable
import am.cyberhayq.chat.storage.media.MediaKeyTable
import am.cyberhayq.chat.storage.media.TemporaryMedia
import am.cyberhayq.chat.ui.accounts.AccountFilter
import am.cyberhayq.chat.ui.chat.ChatViewModel
import am.cyberhayq.chat.ui.chat.PhotoDrawing
import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.SettableFuture
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.ui.util.Attachment
import eu.siacs.conversations.xmpp.Jid
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Drawing on an attached photo before it is sent, through the chat screen; every photo is generated. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp-xhdpi",
    shadows = [ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class, ReviewFlowsTest.SearchTaskShadow::class],
)
class PhotoDrawingTest {
    @get:Rule val compose = createEmptyComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })

    private val generation = "3f2b8a52-6f0e-4d43-9d0c-0d6a6c2b1e11"
    private var ready: String? = generation
    /** Holds the writing of a new file, which runs off the main thread, until it is opened. */
    @Volatile private var writing: CountDownLatch? = null
    private lateinit var store: EncryptedMediaStore
    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val app get() = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
    private val preferences get() = PreferenceManager.getDefaultSharedPreferences(app)
    private val service get() = checkNotNull(ReviewFlowsTest.Host.service)
    private val chat get() = controller.get().supportFragmentManager.let {
        it.findFragmentById(R.id.main_fragment) as? ChatFragment ?: it.findFragmentById(R.id.secondary_fragment) as ChatFragment
    }
    private val model get() = ViewModelProvider(chat)[ChatViewModel::class.java]
    private val stored get() = File(app.filesDir, "attachments").listFiles().orEmpty().filter { store.isEncrypted(it) }

    @Before
    fun start() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        preferences.edit().putBoolean(AppSettings.SEND_CHAT_STATES, false).commit()
        AccountFilter.select(app, null)
        JvmDurable.install()
        store = EncryptedMediaStore(app.filesDir, app.cacheDir, object : EncryptedMediaStore.KeySource {
            override fun generation(): String? {
                if (Looper.myLooper() != Looper.getMainLooper()) writing?.await()
                return ready
            }
            override fun read() = MediaKeyTable.Keys(generation, mapOf(generation to ByteArray(32)))
        })
        EncryptedMediaStore.install(store)
        ReviewFlowsTest.Host.service = ReviewFlowsTest.TestService(app)
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        controller.get().switchToConversation(service.chat(service.a, Jid.of("friend@example.com")))
        controller.get().supportFragmentManager.executePendingTransactions()
        settle()
    }

    @After
    fun stop() {
        try {
            writing?.countDown()
            settle()
            controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            preferences.edit().clear().commit()
            ReviewFlowsTest.Host.service = null
            EncryptedMediaStore.install(null)
            JvmDurable.uninstall()
            // the factory is kept for the process and would give the next test's view model this test's application
            ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        }
    }

    // --- photos and steps ---------------------------------------------------------------------

    private fun settle() {
        val until = System.nanoTime() + 20_000_000_000
        var calm = 0 // rounds in a row with nothing read or saved
        while (calm < 20 && System.nanoTime() < until) {
            val open = runCatching { model.drawing }.getOrNull()
            calm = if (open != null && (open.photo == null || open.saving)) 0 else calm + 1
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(5) // decoding and saving run off the main thread
        }
    }

    /** White with a blue top left quarter, so a turned or mirrored picture is told apart. */
    private fun picture(width: Int, height: Int, background: Int = Color.WHITE) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(background)
            Canvas(this).drawRect(0f, 0f, width / 4f, height / 4f, Paint().apply { color = Color.BLUE })
        }

    private fun file(name: String, bitmap: Bitmap, format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG, exif: ExifInterface.() -> Unit = {}): File {
        val file = File(app.cacheDir, name)
        file.outputStream().use { bitmap.compress(format, 95, it) }
        if (format == Bitmap.CompressFormat.JPEG) ExifInterface(file).apply(exif).saveAttributes()
        return file
    }

    private fun attach(file: File, mime: String = "image/jpeg"): Attachment =
        Attachment.of(UUID.randomUUID(), file, mime).also { attach(it) }

    private fun attach(vararg attachments: Attachment) {
        compose.runOnIdle { model.previews = attachments.toList() }
        settle()
        assertTrue("the photo is not above the input field", count(app.getString(R.string.tatrak_chat_remove_attachment)) > 0)
    }

    /** A photo from the camera: encrypted into the store, and only there. */
    private fun capture(name: String): Attachment {
        val photo = File(app.cacheDir, "Camera/$name").apply { parentFile!!.mkdirs() }
        file(name, picture(800, 600)).copyTo(photo, overwrite = true)
        val draft = checkNotNull(TemporaryMedia.encryptCapture(app, photo))
        return Attachment.of(UUID.randomUUID(), draft, "image/jpeg").also { model.cameraDrafts += it.uuid }
    }

    private fun attachCapture(): Attachment = capture("capture.jpg").also { attach(it) }

    private fun count(description: String) = compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    private fun openDrawing(index: Int = 0) {
        compose.onAllNodesWithContentDescription(DRAW)[index].performClick()
        settle()
        assertEquals("the photo did not open", 1, count(AREA))
    }

    /** A horizontal stroke through the middle of the picture, from 40% to 60% of its width. */
    private fun stroke(y: Float = 0.5f) {
        compose.onNodeWithContentDescription(AREA).performTouchInput {
            down(Offset(width * 0.4f, height * y))
            moveTo(Offset(width * 0.5f, height * y))
            moveTo(Offset(width * 0.6f, height * y))
            up()
        }
        settle()
    }

    private fun tap(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        settle()
    }

    private fun back() {
        compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun bytes(attachment: Attachment) = store.inputStream(File(checkNotNull(attachment.uri.path))).use { it.readBytes() }

    private fun shown(attachment: Attachment): Bitmap = bytes(attachment).let { checkNotNull(BitmapFactory.decodeByteArray(it, 0, it.size)) }

    private fun Bitmap.at(x: Float, y: Float) = getPixel((width * x).toInt().coerceAtMost(width - 1), (height * y).toInt().coerceAtMost(height - 1))

    private fun reddish(c: Int) = Color.red(c) > 180 && Color.green(c) < 110 && Color.blue(c) < 110
    private fun blueish(c: Int) = Color.blue(c) > 180 && Color.red(c) < 110
    private fun white(c: Int) = Color.red(c) > 230 && Color.green(c) > 230 && Color.blue(c) > 230

    // --- drawing --------------------------------------------------------------------------------

    @Test
    fun aDrawingGoesOnACopyAndThePhotoStaysAsItIs() {
        val photo = file("photo.jpg", picture(800, 600))
        val before = photo.readBytes()
        val original = attach(photo)
        openDrawing()
        stroke()
        tap(DONE)
        assertEquals("the editor stays open", 0, count(AREA))
        val marked = model.previews.single()
        assertNotEquals("the strip would show the old picture", original.uuid, marked.uuid)
        assertEquals(Attachment.Type.IMAGE, marked.type)
        assertTrue("the copy is not encrypted", store.isEncrypted(File(checkNotNull(marked.uri.path))))
        val result = shown(marked)
        assertEquals(800 to 600, result.width to result.height)
        assertTrue("no stroke", reddish(result.at(0.5f, 0.5f)))
        assertTrue("the rest changed", white(result.at(0.5f, 0.8f)) && blueish(result.at(0.1f, 0.1f)))
        assertArrayEquals("the original changed", before, photo.readBytes())
    }

    @Test
    fun theChosenColourIsUsedAndUndoTakesOneStroke() {
        attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        assertEquals("colours", listOf(1, 1, 1, 1, 1), COLOURS.map(::count))
        stroke(0.5f)
        tap("Blue")
        stroke(0.7f)
        tap("Red")
        stroke(0.9f)
        tap(UNDO)
        tap(DONE)
        val result = shown(model.previews.single())
        assertTrue(reddish(result.at(0.5f, 0.5f)))
        assertTrue(blueish(result.at(0.5f, 0.7f)))
        assertTrue("the undone stroke is there", white(result.at(0.5f, 0.9f)))
    }

    @Test
    fun doneWithoutStrokesChangesNothing() {
        val original = attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        tap(UNDO)
        tap(DONE)
        assertEquals(0, count(AREA))
        assertEquals(listOf(original), model.previews)
        assertEquals(emptyList<File>(), stored)
    }

    @Test
    fun onlyTheOpenedPhotoOfSeveralIsReplacedInItsPlaceAndTheTextStays() {
        val photos = (1..3).map { Attachment.of(UUID.randomUUID(), file("photo$it.jpg", picture(400, 300)), "image/jpeg") }
        attach(*photos.toTypedArray())
        compose.runOnIdle { model.input = androidx.compose.ui.text.input.TextFieldValue("look here") }
        openDrawing(1)
        stroke()
        tap(DONE)
        assertEquals(3, model.previews.size)
        assertEquals(photos[0], model.previews[0])
        assertNotEquals(photos[1], model.previews[1])
        assertEquals(photos[2], model.previews[2])
        assertEquals("look here", model.input.text)
    }

    // --- the strip above the input field ------------------------------------------------------------

    private fun photo(name: String) = Attachment.of(UUID.randomUUID(), file(name, picture(400, 300)), "image/jpeg")

    private fun other(name: String, mime: String) =
        Attachment.of(UUID.randomUUID(), File(app.cacheDir, name).apply { writeBytes(ByteArray(64)) }, mime)

    private fun tagged(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun thePencilIsOnlyOnPhotosThatCanBeDrawnOn() {
        for (attachment in listOf(other("moving.gif", "image/gif"), other("clip.mp4", "video/mp4"), other("notes.pdf", "application/pdf"))) {
            attach(attachment)
            assertEquals("a pencil on ${attachment.mime}", 0, tagged(PENCIL))
        }
        attach(photo("photo.jpg"))
        assertEquals("no pencil on the photo", 1, tagged(PENCIL))
    }

    @Test
    fun aTapOnThePencilOpensTheDrawing() {
        attach(photo("photo.jpg"))
        compose.onNodeWithTag(PENCIL, useUnmergedTree = true).performTouchInput { click() }
        settle()
        assertEquals(1, count(AREA))
        assertEquals(1, model.previews.size)
    }

    @Test
    fun thePlayMarkIsOnlyOnVideos() {
        for (attachment in listOf(photo("photo.jpg"), other("moving.gif", "image/gif"), other("notes.pdf", "application/pdf"))) {
            attach(attachment)
            assertEquals("a play mark on ${attachment.mime}", 0, tagged(PLAY))
        }
        attach(other("clip.mp4", "video/mp4"))
        assertEquals("no play mark on the video", 1, tagged(PLAY))
    }

    /** The preview is 80 dp and its top right 36 dp remove it; the middle still opens the drawing. */
    @Test
    fun aTapNearTheCrossRemovesOnlyThatPhotoAndTheMiddleDraws() {
        val photos = listOf(photo("photo1.jpg"), photo("photo2.jpg"))
        attach(*photos.toTypedArray())
        val preview = compose.onAllNodesWithContentDescription(DRAW)[0]
        preview.assertWidthIsEqualTo(80.dp).assertHeightIsEqualTo(80.dp)
        preview.performTouchInput { click(Offset(width - 33.dp.toPx(), 33.dp.toPx())) }
        settle()
        assertEquals("the tap opened the drawing", 0, count(AREA))
        assertEquals(listOf(photos[1]), model.previews)
        openDrawing()
    }

    @Test
    fun theStripScrollsToANewPhotoButNotOnRemoval() {
        val photos = (1..9).map { photo("photo$it.jpg") }
        attach(*photos.take(8).toTypedArray())
        attach(*photos.toTypedArray())
        val removes = compose.onAllNodesWithContentDescription(app.getString(R.string.tatrak_chat_remove_attachment))
        removes.onLast().assertIsDisplayed()
        compose.runOnIdle { assertEquals(9, model.previews.size) }
        removes.onLast().performClick()
        settle()
        assertEquals("the last photo was not in view", photos.take(8), model.previews)
        removes.onFirst().performClick()
        settle()
        assertNotEquals("removing a photo scrolled to the start", photos[1], model.previews.first())
    }

    // --- leaving ----------------------------------------------------------------------------------

    @Test
    fun backWithoutStrokesClosesAtOnce() {
        val original = attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        back()
        assertEquals(0, count(AREA))
        assertEquals(listOf(original), model.previews)
    }

    @Test
    fun backWithStrokesAsksFirst() {
        val original = attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        back()
        assertEquals("closed without asking", 1, count(AREA))
        compose.onNodeWithText("Cancel", ignoreCase = true).performClick()
        settle()
        assertEquals("Cancel closed the drawing", 1, count(AREA))
        back()
        compose.onNodeWithText("Discard", ignoreCase = true).performClick()
        settle()
        assertEquals(0, count(AREA))
        assertEquals(listOf(original), model.previews)
        assertEquals(emptyList<File>(), stored)
    }

    @Test
    fun aRotationKeepsTheDrawing() {
        attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        controller.recreate()
        controller.get().supportFragmentManager.executePendingTransactions()
        settle()
        assertEquals("the rotation closed the drawing", 1, count(AREA))
        tap(DONE)
        assertTrue(reddish(shown(model.previews.single()).at(0.5f, 0.5f)))
    }

    /** Android ended the process: a new activity gets only the saved state, no view model. [before]: while still in the background. */
    private fun processDeath(before: () -> Unit = {}) {
        val saved = Bundle()
        val old = controller
        old.pause().stop().saveInstanceState(saved)
        before()
        val parcel = Parcel.obtain()
        val restored = try {
            parcel.writeBundle(saved)
            parcel.setDataPosition(0)
            checkNotNull(parcel.readBundle(javaClass.classLoader))
        } finally { parcel.recycle() }
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup(restored)
        // the service answers the new activity's connection (the fake backend is put in directly)
        ReflectionHelpers.callInstanceMethod<Unit>(controller.get(), "onBackendConnected")
        controller.get().supportFragmentManager.executePendingTransactions()
        settle()
    }

    @Test
    fun processDeathWhileDrawingKeepsThePhotoAndTheStrokes() {
        attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        processDeath()
        assertEquals("the drawing is closed", 1, count(AREA))
        tap(DONE)
        assertTrue(reddish(shown(model.previews.single()).at(0.5f, 0.5f)))
    }

    @Test
    fun processDeathAfterDoneKeepsTheCopyAndStillDeletesItWhenRemoved() {
        attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        tap(DONE)
        val marked = model.previews.single()
        processDeath()
        assertEquals(listOf(marked.uri), model.previews.map { it.uri })
        assertTrue(reddish(shown(model.previews.single()).at(0.5f, 0.5f)))
        compose.onNodeWithContentDescription(app.getString(R.string.tatrak_chat_remove_attachment)).performClick()
        settle()
        assertEquals(emptyList<File>(), stored)
    }

    /** Done, and the app goes to the background before the copy is written. */
    private fun doneWhileWriting() {
        writing = CountDownLatch(1)
        compose.onNodeWithContentDescription(DONE).performClick()
        assertTrue("already saved", checkNotNull(model.drawing).saving)
    }

    /** The writing ends now, also when nothing on the screen may change yet. */
    private fun written() {
        checkNotNull(writing).countDown()
        writing = null
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test
    fun processDeathWhileTheCopyIsWrittenKeepsThePhotoAndTheStrokes() {
        attachCapture()
        openDrawing()
        stroke()
        doneWhileWriting()
        processDeath(before = ::written)
        assertEquals("the photo is lost", 1, model.previews.size)
        if (count(AREA) > 0) tap(DONE)
        assertTrue("the drawing is lost", reddish(shown(model.previews.single()).at(0.5f, 0.5f)))
    }

    @Test
    fun aCopyWrittenInTheBackgroundIsThereOnReturn() {
        val capture = attachCapture()
        openDrawing()
        stroke()
        doneWhileWriting()
        controller.pause().stop()
        written()
        controller.start().resume()
        settle()
        assertEquals("the drawing is still open", 0, count(AREA))
        val marked = model.previews.single()
        assertNotEquals(capture.uuid, marked.uuid)
        assertTrue(reddish(shown(marked).at(0.5f, 0.5f)))
        assertEquals("the old photo is left", listOf(File(checkNotNull(marked.uri.path))), stored)
    }

    // --- the photo itself -------------------------------------------------------------------------

    /** The stored picture is wide; every orientation is drawn on upright, as the phone's gallery shows it. */
    @Test
    fun turnedAndMirroredPhotosStayUpright() {
        // orientation -> the size, and the corner the blue quarter lands in
        val expected = mapOf(
            ExifInterface.ORIENTATION_ROTATE_90 to Triple(300 to 400, 0.9f, 0.1f),
            ExifInterface.ORIENTATION_ROTATE_180 to Triple(400 to 300, 0.9f, 0.9f),
            ExifInterface.ORIENTATION_ROTATE_270 to Triple(300 to 400, 0.1f, 0.9f),
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL to Triple(400 to 300, 0.9f, 0.1f),
        )
        for ((orientation, result) in expected) {
            val (size, x, y) = result
            attach(file("turned$orientation.jpg", picture(400, 300)) { setAttribute(ExifInterface.TAG_ORIENTATION, "$orientation") })
            openDrawing()
            stroke()
            tap(DONE)
            val marked = shown(model.previews.single())
            assertEquals("orientation $orientation", size, marked.width to marked.height)
            assertTrue("orientation $orientation: the corner", blueish(marked.at(x, y)))
            assertTrue("orientation $orientation: the stroke", reddish(marked.at(0.5f, 0.5f)))
        }
    }

    @Test
    fun aLargePhotoIsBroughtDownToTheSizePhotosAreSentIn() {
        attach(file("large.jpg", picture(4000, 3000)))
        openDrawing()
        stroke()
        tap(DONE)
        val marked = shown(model.previews.single())
        assertEquals(1920 to 1440, marked.width to marked.height)
        assertTrue(reddish(marked.at(0.5f, 0.5f)))
    }

    private fun drawnSize(width: Int, height: Int): Pair<Int, Int> {
        attach(file("long.jpg", picture(width, height)))
        openDrawing()
        stroke()
        tap(DONE)
        val marked = shown(model.previews.single())
        assertTrue("no stroke", reddish(marked.at(0.5f, 0.5f)))
        assertTrue("the rest changed", white(marked.at(0.5f, 0.8f)) && blueish(marked.at(0.1f, 0.1f)))
        return marked.width to marked.height
    }

    /** Beyond 21:9 a picture is sent in its own size: brought down to 1920, the text of a long screenshot could not be read. */
    @Test
    fun aLongScreenshotKeepsItsSize() = assertEquals(1080 to 6000, drawnSize(1080, 6000))

    @Test
    fun aVeryWidePictureKeepsItsSize() = assertEquals(6000 to 1080, drawnSize(6000, 1080))

    /** Only the memory limits it: at most 12 million pixels, in its own shape. */
    @Test
    fun aHugeLongPictureIsBroughtDownOnlyAsFarAsMemoryNeeds() {
        val (width, height) = drawnSize(2000, 12000)
        assertTrue("$width x $height", width * height in 11_000_000..12_000_000)
        assertEquals(6f, height.toFloat() / width, 0.01f)
    }

    @Test
    fun theCopyCarriesNoLocation() {
        attach(file("place.jpg", picture(800, 600)) { setLatLong(40.18, 44.51); setAttribute(ExifInterface.TAG_MODEL, "TestPhone") })
        openDrawing()
        stroke()
        tap(DONE)
        val exif = bytes(model.previews.single()).inputStream().use { ExifInterface(it) }
        assertNull(exif.latLong)
        assertNull(exif.getAttribute(ExifInterface.TAG_MODEL))
    }

    @Test
    fun aTransparentPictureStaysTransparent() {
        attach(file("sticker.png", picture(400, 400, Color.TRANSPARENT), Bitmap.CompressFormat.PNG), "image/png")
        openDrawing()
        stroke()
        tap(DONE)
        val marked = model.previews.single()
        assertEquals("image/png", marked.mime)
        assertEquals(0, Color.alpha(shown(marked).at(0.5f, 0.9f)))
        assertTrue(reddish(shown(marked).at(0.5f, 0.5f)))
    }

    /** Only a picture sent as a photo can be drawn on; the guard of the others. */
    @Test
    fun animationsVideosAndFilesOfferNoDrawing() {
        val photo = file("photo.jpg", picture(400, 300))
        attach(
            Attachment.of(UUID.randomUUID(), photo, "image/jpeg"),
            Attachment.of(UUID.randomUUID(), File(app.cacheDir, "a.gif"), "image/gif"),
            Attachment.of(UUID.randomUUID(), File(app.cacheDir, "a.mp4"), "video/mp4"),
            Attachment.of(UUID.randomUUID(), File(app.cacheDir, "a.pdf"), "application/pdf"),
            Attachment.of(Uri.fromFile(photo), "image/jpeg").single(), // picked as a document: sent as it is
        )
        assertEquals(1, count(DRAW))
    }

    /** A WebP file's header tells an animation: drawing on it would freeze it. */
    @Test
    fun anAnimatedWebpIsNotOpened() {
        fun webp(chunk: String, flags: Int) =
            "RIFF".toByteArray() + ByteArray(4) + "WEBP$chunk".toByteArray() + ByteArray(4) + byteArrayOf(flags.toByte()) + ByteArray(9)
        assertTrue(PhotoDrawing.isAnimatedWebp(webp("VP8X", 0x12)))
        assertFalse(PhotoDrawing.isAnimatedWebp(webp("VP8X", 0x10)))
        assertFalse(PhotoDrawing.isAnimatedWebp(webp("VP8 ", 0x12)))
        assertFalse(PhotoDrawing.isAnimatedWebp(ByteArray(3)))
    }

    private fun editorShot(name: String) {
        attach(file("photo.jpg", picture(1200, 900, Color.rgb(120, 160, 140))))
        openDrawing()
        stroke(0.4f)
        tap("Yellow")
        stroke(0.6f)
        compose.onAllNodes(isRoot()).onLast().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun editorLight() = editorShot("photo_drawing_light")

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xhdpi")
    fun editorDark() = editorShot("photo_drawing_dark")

    @Test
    fun aPhotoThatCannotBeReadStaysAttached() {
        val original = attach(File(app.cacheDir, "broken.jpg").apply { writeBytes(ByteArray(500)) })
        compose.onNodeWithContentDescription(DRAW).performClick()
        settle()
        assertEquals(0, count(AREA))
        assertEquals(listOf(original), model.previews)
    }

    @Test
    fun aFailedSaveKeepsTheDrawingOpen() {
        val original = attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        ready = null // local storage not ready
        tap(DONE)
        assertEquals("the drawing is lost", 1, count(AREA))
        assertEquals(listOf(original), model.previews)
        ready = generation
        tap(DONE)
        assertTrue(reddish(shown(model.previews.single()).at(0.5f, 0.5f)))
    }

    // --- the copy's life ----------------------------------------------------------------------------

    @Test
    fun removingOrRedrawingDeletesTheOldCopy() {
        attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke(0.5f)
        tap(DONE)
        val first = model.previews.single()
        openDrawing()
        stroke(0.8f)
        tap(DONE)
        val second = shown(model.previews.single())
        assertTrue("the first drawing is lost", reddish(second.at(0.5f, 0.5f)) && reddish(second.at(0.5f, 0.8f)))
        assertFalse("the first copy is left", File(checkNotNull(first.uri.path)).exists())
        assertEquals(1, stored.size)
        compose.onNodeWithContentDescription(app.getString(R.string.tatrak_chat_remove_attachment)).performClick()
        settle()
        assertEquals(emptyList<File>(), stored)
    }

    @Test
    fun leavingTheChatDeletesTheUnsentCopy() {
        attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        tap(DONE)
        assertEquals(1, stored.size)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(emptyList<File>(), stored)
    }

    @Test
    fun sendSendsTheDrawnCopyAndKeepsItsFile() {
        service.a.setOption(Account.OPTION_HTTP_UPLOAD_AVAILABLE, true)
        attach(file("photo.jpg", picture(800, 600)))
        openDrawing()
        stroke()
        tap(DONE)
        val marked = model.previews.single()
        compose.runOnIdle { chat.send() }
        settle()
        assertEquals(listOf(marked.uri), service.attached)
        assertEquals(emptyList<Attachment>(), model.previews)
        assertTrue("the sent message's file is gone", File(checkNotNull(marked.uri.path)).exists())
    }

    // --- a photo that could not be written for sending ------------------------------------------------

    private val Attachment.file get() = File(checkNotNull(uri.path))
    private val noSpace get() = java.io.IOException("no space")

    private fun send() {
        compose.runOnIdle { chat.send() }
        settle()
    }

    @Test
    fun aPhotoThatCouldNotBeWrittenIsBackAndCanBeSentAgainOrRemoved() {
        service.a.setOption(Account.OPTION_HTTP_UPLOAD_AVAILABLE, true)
        val photo = attachCapture()
        service.preparing = Futures.immediateFailedFuture<Any>(noSpace)
        send()
        assertEquals("the photo is lost", listOf(photo), model.previews)
        service.preparing = null
        send()
        assertEquals(1, service.sent.size)
        assertEquals(emptyList<Attachment>(), model.previews)

        val second = attachCapture()
        service.preparing = Futures.immediateFailedFuture<Any>(noSpace)
        send()
        tap(app.getString(R.string.tatrak_chat_remove_attachment))
        assertFalse("the removed photo is left", second.file.exists())
    }

    @Test
    fun onlyTheFailedPhotoOfSeveralIsBack() {
        service.a.setOption(Account.OPTION_HTTP_UPLOAD_AVAILABLE, true)
        val photos = (1..3).map { capture("capture$it.jpg") }
        attach(*photos.toTypedArray())
        compose.runOnIdle { model.input = androidx.compose.ui.text.input.TextFieldValue("look here") }
        service.copies[photos[1].file.name] = Futures.immediateFailedFuture<Any>(noSpace)
        send()
        assertEquals("the photo is lost", listOf(photos[1]), model.previews)
        assertEquals(setOf(photos[0].file.name, photos[2].file.name, "look here"), service.sent.map { it.body }.toSet())
    }

    /** Send fails after the copy: the message has its file, the photo above the input field would be a second one. */
    @Test
    fun aPhotoThatWasWrittenDoesNotComeBack() {
        service.a.setOption(Account.OPTION_HTTP_UPLOAD_AVAILABLE, true)
        attachCapture()
        service.sending = Futures.immediateFailedFuture(java.io.IOException("not encrypted"))
        send()
        assertEquals(emptyList<Attachment>(), model.previews)
    }

    private fun failsAfter(leave: () -> Unit) {
        service.a.setOption(Account.OPTION_HTTP_UPLOAD_AVAILABLE, true)
        val photo = attachCapture()
        val copy = SettableFuture.create<Any>()
        service.preparing = copy
        send()
        assertTrue(photo.file.exists())
        leave()
        copy.setException(noSpace)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("the photo is left on the phone", photo.file.exists())
    }

    @Test
    fun aPhotoThatFailsAfterAnotherChatWasOpenedIsNotPutThere() {
        failsAfter {
            controller.get().switchToConversation(service.chat(service.a, Jid.of("other@example.com")))
            controller.get().supportFragmentManager.executePendingTransactions()
            settle()
        }
        assertEquals(emptyList<Attachment>(), model.previews)
    }

    @Test
    fun aPhotoThatFailsAfterTheChatWasLeftIsDeleted() = failsAfter { controller.pause().stop().destroy() }

    private companion object {
        const val DRAW = "Draw on the photo"
        /** Test tags: the marks only repeat what the photo and its description say, so screen readers skip them. */
        const val PENCIL = "preview_pencil"
        const val PLAY = "preview_play"
        const val AREA = "Drawing area"
        const val UNDO = "Undo"
        const val DONE = "Done"
        val COLOURS = listOf("Red", "Yellow", "Green", "Blue", "White")
    }
}
