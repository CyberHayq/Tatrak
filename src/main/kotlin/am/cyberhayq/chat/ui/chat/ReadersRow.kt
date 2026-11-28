package am.cyberhayq.chat.ui.chat

import am.cyberhayq.chat.ui.theme.LocalAvatarShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R
import eu.siacs.conversations.utils.UIHelper

/**
 * Up to [MaxReaderAvatars] overlapping avatars, each later one over the one before with a transparent ring cut
 * around it, so the stack reads on any background (wallpaper, menu surface).
 */
@Composable
internal fun StackedAvatars(readers: List<Reader>, size: Dp, modifier: Modifier = Modifier) {
    val ring = 1.5.dp
    val step = size * 2 / 3
    val shown = readers.take(MaxReaderAvatars)
    val shape = LocalAvatarShape.current
    // offscreen: the Clear below cuts only this stack, not what is drawn under it
    Box(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).width(step * (shown.size - 1) + size + ring * 2)) {
        shown.forEachIndexed { i, reader ->
            Box(
                Modifier.offset(x = step * i).size(size + ring * 2).drawBehind {
                    if (i > 0) drawOutline(shape.createOutline(this.size, layoutDirection, this), Color.Black, blendMode = BlendMode.Clear)
                }.padding(ring),
            ) {
                LetterAvatar(reader.avatar, reader.name.firstOrNull()?.uppercase() ?: "", remember(reader.name) { UIHelper.getColorForName(reader.name) }, size, (size.value * 0.5f).sp)
            }
        }
    }
}

/**
 * [ReadMarks.AVATARS]: the read row under an own or a received message, right-aligned like Telegram's and
 * Element's; one TalkBack element that reads the text row's sentence (the "+N" is never read on its own).
 */
@Composable
internal fun ReadersRow(item: ReadersItem, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = ChatScreenTheme.colors
    val label = stringResource(R.string.tatrak_read_marks_show)
    Box(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .then(if (onClick == null) Modifier else Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick))
                // the clickable above keeps its click and role; the avatars and "+N" lose theirs
                .clearAndSetSemantics { contentDescription = item.description }
                .background(colors.serviceBackground)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StackedAvatars(item.readers, 18.dp)
            val more = item.readers.size - MaxReaderAvatars
            if (more > 0) Text("+$more", color = colors.serviceText, fontSize = 12.sp, modifier = Modifier.padding(start = 3.dp, end = 4.dp))
        }
    }
}

/** Who has read up to a read row: opened from the row; the avatars are the ones the row shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadersSheet(readers: List<Reader>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ReadersSheetContent(readers, Modifier.navigationBarsPadding())
    }
}

@Composable
internal fun ReadersSheetContent(readers: List<Reader>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            stringResource(R.string.tatrak_chat_info_read_by),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
        )
        LazyColumn(Modifier.fillMaxWidth()) {
            // two members may share a nick-derived display name: the index keeps the keys apart
            itemsIndexed(readers, key = { i, reader -> "$i|${reader.name}" }) { _, reader ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start,
                ) {
                    LetterAvatar(reader.avatar, reader.name.firstOrNull()?.uppercase() ?: "", remember(reader.name) { UIHelper.getColorForName(reader.name) }, 40.dp, 16.sp)
                    Spacer(Modifier.width(12.dp))
                    Text(reader.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
