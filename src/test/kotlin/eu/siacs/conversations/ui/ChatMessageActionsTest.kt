package eu.siacs.conversations.ui

import am.cyberhayq.chat.ui.chat.ChatViewModel
import am.cyberhayq.chat.ui.commands.linkOf
import am.cyberhayq.chat.commands.FormField
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Conversation
import eu.siacs.conversations.entities.Message
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.xmpp.Jid
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers

/** Delete, edit, share and save of a message in the open chat, through [ChatFragment]. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = ReviewFlowsTest.TestApp::class,
    sdk = [35],
    qualifiers = "w411dp-h891dp",
    shadows = [
        ReviewFlowsTest.NoAxolotlStore::class, ReviewFlowsTest.NoPushRenewal::class,
        ChatMessageActionsTest.NoRows::class, ChatMessageActionsTest.SavedFiles::class,
    ],
)
class ChatMessageActionsTest {

    /** SQLCipher does not run on the JVM. */
    @Implements(value = DatabaseBackend::class, isInAndroidSdk = false)
    class NoRows {
        @Implementation fun getMessagesWithFile(file: File): List<String> = emptyList()

        @Implementation fun deleteMessage(uuid: String) = true

        @Implementation fun eraseMessage(message: Message) = Unit

        @Implementation fun updateMessage(message: Message, uuid: String) = true

        companion object {
            @JvmStatic @Implementation
            fun getInstance(context: Context): DatabaseBackend = DatabaseBackend.isolated(context, "unused", ByteArray(0))
        }
    }

    @Implements(value = FileBackend::class, isInAndroidSdk = false)
    class SavedFiles {
        @Implementation
        fun saveInternalToExternal(location: Message.StorageLocation): ListenableFuture<File> {
            saved += location.file().name
            return Futures.immediateFuture(location.file())
        }

        companion object {
            val saved = ArrayList<String>()
        }
    }

    private lateinit var controller: ActivityController<ReviewFlowsTest.Host>
    private val activity get() = controller.get()
    private val fm get() = activity.supportFragmentManager
    private val service get() = checkNotNull(ReviewFlowsTest.Host.service)
    private val fragment get() = fm.findFragmentById(R.id.main_fragment) as ChatFragment
    private val input get() = ViewModelProvider(fragment)[ChatViewModel::class.java].input.text
    private val a by lazy { service.chat(service.a, Jid.of("friend@example.com")) }

    @Before
    fun start() {
        val app = ApplicationProvider.getApplicationContext<ReviewFlowsTest.TestApp>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        ReviewFlowsTest.Host.service = ReviewFlowsTest.TestService(app)
        controller = Robolectric.buildActivity(ReviewFlowsTest.Host::class.java).setup()
        fm.executePendingTransactions()
        open(a)
    }

    @After
    fun stop() {
        SavedFiles.saved.clear()
        try {
            idle()
            controller.close()
            idle()
        } finally {
            ReviewFlowsTest.Host.service = null
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun open(chat: Conversation) {
        activity.switchToConversation(chat)
        fm.executePendingTransactions()
        idle()
    }

    private fun message(status: Int, body: String = "typo") = Message(a, body, Message.ENCRYPTION_NONE, status).also(a::add)

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    /** "Delete for me": the first of two choices, or the button when it is the only one. */
    private fun deleteForMe() {
        val dialog = dialog()
        if (dialog.listView != null) dialog.listView.performItemClick(null, 0, 0) else dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
    }

    private fun messages() = ArrayList<Message>().also(a::populateWithMessages)

    @Test
    fun deletingTheEditedMessageEndsTheEdit() {
        for (status in listOf(Message.STATUS_SEND, Message.STATUS_WAITING)) {
            val own = message(status)
            fragment.edit(own.uuid)
            assertEquals("typo", input)
            fragment.delete(own.uuid)
            idle()
            deleteForMe()
            assertNull("status $status", a.correctingMessage)
            assertEquals("status $status", "", input)
            ReflectionHelpers.callInstanceMethod<Unit>(fragment, "sendMessage")
            assertEquals("status $status", emptyList<Message>(), service.sent)
        }
    }

    /** Deleted elsewhere (another device of ours) while it is edited here. */
    @Test
    fun anEditOfAMessageDeletedMeanwhileIsNotSent() {
        val own = message(Message.STATUS_SEND)
        fragment.edit(own.uuid)
        own.type = Message.TYPE_RETRACTED
        ReflectionHelpers.callInstanceMethod<Unit>(fragment, "sendMessage")
        assertEquals(emptyList<Message>(), service.sent)
        assertNull(a.correctingMessage)
    }

    /** The question is still open when a notification opens another chat in the same fragment. */
    @Test
    fun deleteStaysInTheChatOfTheMessage() {
        val waiting = message(Message.STATUS_WAITING)
        fragment.delete(waiting.uuid)
        idle()
        val question = dialog()
        open(service.chat(service.a, Jid.of("other@example.com")))
        if (question.isShowing) question.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(emptyList<Message>(), messages())
    }

    private fun album(): Message {
        fun file(status: Int, n: Int) = Message(a, "https://up.example.com/$n.jpg", Message.ENCRYPTION_NONE, status).apply {
            type = Message.TYPE_IMAGE
            relativeFilePath = Message.StorageLocation(File(activity.cacheDir, "Camera/$n.jpg").apply { parentFile!!.mkdirs(); writeText("generated") }, false)
        }
        return file(Message.STATUS_RECEIVED, 1).also { it.children = listOf(file(Message.STATUS_RECEIVED, 2), file(Message.STATUS_RECEIVED, 3)); a.add(it) }
    }

    @Suppress("DEPRECATION")
    private fun files(intent: Intent) = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.map { it.lastPathSegment }

    @Test
    fun shareForwardAndSaveTakeEveryFileOfAnAlbum() {
        val all = listOf("1.jpg", "2.jpg", "3.jpg")
        val album = album()
        val text = message(Message.STATUS_RECEIVED, "text")
        while (shadowOf(activity).nextStartedActivity != null) Unit
        fragment.share(album.uuid)
        @Suppress("DEPRECATION")
        assertEquals("share", all, files(shadowOf(activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT)!!))
        fragment.forward(album.uuid)
        assertEquals("forward", all, files(shadowOf(activity).nextStartedActivity))
        fragment.forwardMessages(listOf(album.uuid, text.uuid))
        assertEquals("forward of a selection", all, files(shadowOf(activity).nextStartedActivity))
        ReflectionHelpers.callInstanceMethod<Unit>(fragment, "saveFileNow", ReflectionHelpers.ClassParameter.from(String::class.java, album.uuid))
        assertEquals("save", all, SavedFiles.saved)
    }

    /** Android refuses to open a file:// link, and nothing in the app catches it. */
    @Test
    fun aCommandResultLinksOnlyToKnownSchemes() {
        val field = FormField("f", "f", "text-single", null, null, null, false, emptyList(), emptyList(), "xs:anyURI", false, false)
        fun link(value: String) = linkOf(field, value)
        for (value in listOf("https://example.org/a", "HTTP://example.org", "xmpp:a@example.org", "mailto:a@example.org", "tel:+37410"))
            assertEquals(value, link(value))
        for (value in listOf("file:///sdcard/x", "content://x/y", "intent:#Intent;end", "javascript:1", "no link", "geo:40,44")) assertNull(value, link(value))
    }
}
