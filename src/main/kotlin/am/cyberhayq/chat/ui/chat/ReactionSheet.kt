package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R
import kotlinx.coroutines.launch

/** "More reactions": the composer's emoji picker in a sheet, in place of the classic dialog and AddReactionActivity. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReactionSheet(picker: EmojiPickerSlot, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // one reaction per opening, as the classic screen finishes on its first pick
    var picked by remember { mutableStateOf(false) }
    // the sheet's own drag sees touches before the View-based picker and cancels its scroll (issue #12)
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, sheetGesturesEnabled = false) {
        // the sheet's own context has the dialog theme: white labels on the light sheet
        CompositionLocalProvider(LocalContext provides context) {
            ReactionSheetContent(picker) { emoji ->
                if (!picked) {
                    picked = true
                    onPick(emoji)
                    scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
                }
            }
        }
    }
}

@Composable
internal fun ReactionSheetContent(picker: EmojiPickerSlot, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().height(420.dp)) {
        Text(
            stringResource(R.string.add_reaction_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        EmojiPicker(picker, onPick, Modifier.fillMaxWidth().weight(1f))
    }
}

/** AddReactionActivity (the classic chat's "more reactions"): the same picker on a whole screen. */
@Composable
internal fun AddReactionScreen(onPick: (String) -> Unit, onClose: () -> Unit) {
    val picker = remember { EmojiPickerSlot() }
    TatrakScaffold(
        topBar = {
            TatrakTopBar(
                title = stringResource(R.string.add_reaction_title),
                onBack = onClose,
                navigationIcon = R.drawable.ic_clear_24dp,
            )
        },
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
    ) { top ->
        EmojiPicker(
            picker,
            onPick,
            Modifier.fillMaxSize().padding(top = top).navigationBarsPadding(),
        )
    }
}
