package am.cyberhayq.chat.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R

/** Drawing with a finger on a photo that waits in the composer; over the whole chat. */
@Composable
fun PhotoDrawingScreen(drawing: PhotoDrawing, onLoad: () -> Unit, onDone: () -> Unit, onClose: () -> Unit) {
    var asking by rememberSaveable(drawing.key.toString()) { mutableStateOf(false) }
    val close = {
        if (drawing.strokes.isEmpty()) onClose() else asking = true
    }
    BackHandler { if (!drawing.saving) close() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    LaunchedEffect(drawing) {
        focus.clearFocus()
        keyboard?.hide()
        onLoad()
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                IconButton(onClick = close, enabled = !drawing.saving) {
                    Icon(painterResource(R.drawable.ic_close_24dp), stringResource(R.string.cancel))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { drawing.strokes.removeLastOrNull() }, enabled = drawing.strokes.isNotEmpty() && !drawing.saving) {
                    Icon(painterResource(R.drawable.tatrak_chat_ic_undo_24dp), stringResource(R.string.tatrak_undo))
                }
                IconButton(onClick = onDone, enabled = drawing.photo != null && !drawing.saving) {
                    Icon(painterResource(R.drawable.ic_check_24dp), stringResource(R.string.done))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { DrawingArea(drawing) }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp).selectableGroup(),
                horizontalArrangement = Arrangement.Center,
            ) {
                for ((color, name) in PhotoDrawing.COLORS) Swatch(color, stringResource(name), drawing.color == color) { drawing.color = color }
            }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.tatrak_drawing_discard_title)) },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.tatrak_voice_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun DrawingArea(drawing: PhotoDrawing) {
    val photo = drawing.photo ?: return
    val image = remember(photo) { photo.asImageBitmap() }
    val current = remember(drawing) { mutableStateListOf<Float>() } // the line under the finger
    val description = stringResource(R.string.tatrak_drawing_area)
    Box(
        Modifier.aspectRatio(photo.width.toFloat() / photo.height)
            .clipToBounds()
            .systemGestureExclusion() // a line from the edge is not the system's Back
            .semantics { contentDescription = description }
            .pointerInput(drawing) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (drawing.saving) return@awaitEachGesture
                    current.clear()
                    fun add(at: Offset) {
                        val x = at.x / size.width
                        val y = at.y / size.height
                        val last = current.size - 2
                        if (last < 0 || (Offset(current[last] * size.width, current[last + 1] * size.height) - at).getDistance() >= 1.dp.toPx()) {
                            current += listOf(x, y)
                        }
                    }
                    add(down.position)
                    down.consume()
                    while (true) {
                        // null: the finger is gone; consumed: the gesture was taken away, its line is not wanted
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) break
                        if (!change.pressed) {
                            drawing.strokes += PhotoStroke(drawing.color, current.toFloatArray())
                            break
                        }
                        change.historical.forEach { add(it.position) }
                        add(change.position)
                        change.consume()
                    }
                    current.clear()
                }
            }
    ) {
        Image(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        // a layer of their own: the finished lines are not drawn again while the finger moves
        Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind {
            drawIntoCanvas { PhotoDrawing.draw(it.nativeCanvas, drawing.strokes, size.width, size.height) }
        })
        Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind {
            if (current.isNotEmpty()) {
                val line = listOf(PhotoStroke(drawing.color, current.toFloatArray()))
                drawIntoCanvas { PhotoDrawing.draw(it.nativeCanvas, line, size.width, size.height) }
            }
        })
    }
}

@Composable
private fun Swatch(color: Int, name: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp)
            .clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Spacer(Modifier.size(40.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
        Spacer(Modifier.size(30.dp).background(Color(color), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
    }
}
