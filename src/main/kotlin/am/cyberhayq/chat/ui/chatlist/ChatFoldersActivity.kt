package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.ui.theme.TatrakTheme
import am.cyberhayq.chat.ui.chat.SwipeBackScope
import am.cyberhayq.chat.ui.chat.swipeBackWindow
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.siacs.conversations.ui.XmppActivity

/** Settings → Chat folders and the folder editor (issue #14); not exported, opened by the app only. */
class ChatFoldersActivity : XmppActivity(), ChatFoldersActions {

    private val viewModel by lazy { ViewModelProvider(this)[ChatListViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val folder = intent.getStringExtra(EXTRA_FOLDER)
        val chats = intent.getStringArrayExtra(EXTRA_CHATS)?.toList()
        setContent {
            TatrakTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                val all = remember(state.chats, state.archived) { state.chats + state.archived }
                SwipeBackScope { ChatFoldersScreen(ChatFolders.remember(), all, this, startFolder = folder, startChats = chats) }
            }
        }
        swipeBackWindow()
    }

    override fun onBackendConnected() {
        viewModel.invalidate(xmppConnectionService ?: return)
    }

    override fun refreshUiReal() {
        viewModel.invalidate(xmppConnectionService ?: return)
    }

    override fun save(change: (FolderSetup) -> FolderSetup) = ChatFolders.write(this, change, xmppConnectionService)

    override fun open(folder: String) = launch(this, folder)

    override fun close() = finish()

    companion object {
        private const val EXTRA_FOLDER = "folder"
        private const val EXTRA_CHATS = "chats"

        /** [folder] opens its editor, [chats] a new folder with them picked, neither the folder list. */
        fun launch(context: Context, folder: String? = null, chats: List<String> = emptyList()) {
            context.startActivity(
                Intent(context, ChatFoldersActivity::class.java)
                    .putExtra(EXTRA_FOLDER, folder)
                    .apply { if (chats.isNotEmpty()) putExtra(EXTRA_CHATS, chats.toTypedArray()) }
            )
        }
    }
}
