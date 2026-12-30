package am.cyberhayq.chat.lock

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import android.view.animation.OvershootInterpolator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R
import java.security.SecureRandom
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Sizes, times and curves: Telegram, PasscodeView.java at 21f7d10

private val EaseOutQuint = CubicBezierEasing(.23f, 1f, .32f, 1f)
/** Telegram, PasscodeView.showPin at 21f7d10: the keys go and come. */
private fun <T> showPin() = tween<T>(320, easing = EaseOutQuint)
private val Appear = fadeIn(showPin())
private val Disappear = fadeOut(showPin())
private val Overshoot = Easing { OvershootInterpolator(1.5f).getInterpolation(it) }
private val KeySize = 60.dp
private val KeyGapX = 28.dp
private val KeyGapY = 16.dp
private val KeysWidth = KeySize * 3 + KeyGapX * 2
private val KeysHeight = KeySize * 4 + KeyGapY * 3
private val LETTERS = listOf("+", "", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")

/**
 * Asks for the code of the app lock: the pause after wrong ones, the damaged file, else the keys. [note] stands where the
 * errors do. With [onFinger] there is a button for the fingerprint; while the phone is [asking] for it the keys are gone.
 */
@Composable
internal fun LockScreen(modifier: Modifier = Modifier, note: String? = null, asking: Boolean = false, onFinger: (() -> Unit)? = null, onRight: () -> Unit = {}) {
    val kind = remember { AppLock.kind } ?: return
    if (kind == LockFile.DAMAGED) return Damaged(modifier)
    val digits = remember { if (AppLock.shuffleDigits) UsualDigits.shuffled(SecureRandom()) else UsualDigits }
    var pauseMs by remember { mutableLongStateOf(AppLock.pinPauseShownMs) }
    var tries by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(tries) {
        pauseMs = withContext(Dispatchers.IO) { AppLock.pinPauseMs() }
        while (pauseMs > 0) {
            delay(100)
            pauseMs = AppLock.pinPauseShownMs
        }
        withContext(Dispatchers.IO) { AppLock.pinPauseMs() } // stores the end, so a restart does not bring the pause back
    }
    val paused = pauseMs > 0
    Box(modifier) {
        CodeEntry(
            kind = kind,
            title = stringResource(if (kind == "own") R.string.tatrak_lock_enter_own else R.string.tatrak_lock_enter_pin),
            message = message?.let { stringResource(it) } ?: note,
            shown = !paused && (kind == "own" || !asking),
            asking = asking,
            digits = digits,
            onFinger = onFinger,
        ) { code ->
            message = null
            val attempt = withContext(Dispatchers.IO) { AppLock.tryCode(code) }
            if (attempt == Attempt.NOT_SAVED) message = R.string.tatrak_lock_not_saved
            if (attempt == Attempt.RIGHT) {
                onRight()
            } else {
                pauseMs = AppLock.pinPauseShownMs
                tries++
            }
            attempt == Attempt.RIGHT
        }
        AnimatedVisibility(paused, enter = Appear, exit = Disappear) { Pause(pauseMs, note, icon = kind == "own", onFinger) }
    }
}

@Composable
private fun Pause(ms: Long, note: String?, icon: Boolean, onFinger: (() -> Unit)?) {
    val seconds = ceil(ms / 1000.0).toLong().coerceAtLeast(1)
    val text = stringResource(R.string.tatrak_lock_pause, DateUtils.formatElapsedTime(seconds))
    val announced = remember { text } // once, not every second
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = announced }) {
        if (icon) LockIcon(maxHeight / 3 + 40.dp - IconOverKeys) // the keypad keeps its own
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
        ) {
            Text(text, style = TextStyle(fontSize = 15.sp, textAlign = TextAlign.Center), color = MaterialTheme.colorScheme.onBackground)
            Message(note)
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) { FingerButton(onFinger) }
    }
}

@Composable
private fun Damaged(modifier: Modifier) {
    val context = LocalContext.current
    Column(
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    ) {
        Icon(painterResource(R.drawable.ic_lock_24dp), null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(58.dp))
        Text(
            stringResource(R.string.tatrak_lock_damaged),
            style = TextStyle(fontSize = 15.sp, textAlign = TextAlign.Center),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Button(onClick = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        }) { Text(stringResource(R.string.tatrak_lock_app_info)) }
    }
}

/**
 * Takes a PIN of 4 or 6 digits, sent with its last digit, or an own code, sent with Done. [onCode] false: the entry is
 * emptied and the title shakes. Without [shown] the keys, or the own code's field, fade away and take nothing.
 */
@Composable
internal fun CodeEntry(
    kind: String,
    title: String,
    message: String?,
    modifier: Modifier = Modifier,
    shown: Boolean = true,
    asking: Boolean = false,
    digits: List<Int> = UsualDigits,
    onFinger: (() -> Unit)? = null,
    onCode: suspend (String) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current
    val shake = remember { Animatable(0f) }
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun send() {
        busy = true
        scope.launch {
            if (onCode(typed)) return@launch // stays busy: the next screen is on its way
            typed = ""
            busy = false
            vibrateWrong(context)
            shake.snapTo(0f)
            shake.animateTo(0f, spring(dampingRatio = .5f, stiffness = 600f), initialVelocity = with(density) { -12.dp.toPx() } * 100)
        }
    }

    val finger: (() -> Unit)? = onFinger?.let { ask -> { if (shown) ask() } }
    val shaken = Modifier.graphicsLayer { translationX = shake.value }
    if (kind == "own") {
        AnimatedVisibility(shown, enter = Appear, exit = Disappear) {
            OwnCode(
                typed, title, message, shaken, modifier, asking, finger,
                { if (!busy && shown) typed = it }, { if (!busy && shown && typed.isNotEmpty()) send() },
            )
        }
        return
    }
    val length = if (kind == "digits4") 4 else 6
    PinCode(typed, length, title, message, shaken, modifier, shown, digits, finger) { key ->
        if (busy || !shown) return@PinCode
        when (key) {
            Key.Delete -> typed = typed.dropLast(1)
            Key.Clear -> typed = ""
            is Key.Digit -> {
                typed += key.digit
                if (typed.length == length) send()
            }
        }
    }
}

/** Row by row, the last one alone in the bottom row. */
private val UsualDigits = (1..9) + 0

private sealed interface Key {
    data class Digit(val digit: Int) : Key
    data object Delete : Key
    data object Clear : Key
}

@Composable
private fun PinCode(
    typed: String,
    length: Int,
    title: String,
    message: String?,
    shaken: Modifier,
    modifier: Modifier,
    shown: Boolean,
    digits: List<Int>,
    onFinger: (() -> Unit)?,
    onKey: (Key) -> Unit,
) {
    val large = LocalConfiguration.current.smallestScreenWidthDp >= 600
    BoxWithConstraints(modifier.fillMaxSize()) {
        val height = maxHeight
        if (maxWidth > height && !large) {
            Row {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    LockIcon(height / 2 - 100.dp)
                    Digits(typed, length, Modifier.offset(y = min(79.dp, height / 2 - 25.dp)))
                }
                Keypad(typed.isEmpty(), title, message, 52.dp, shaken, Modifier.weight(1f).fillMaxHeight(), shown, digits, onFinger, onKey)
            }
        } else {
            val area = (if (large) min(height, 528.dp) else height) / 3 + 40.dp
            val keypad = min(82.dp + KeysHeight, height - area)
            Column(Modifier.align(if (large) Alignment.Center else Alignment.TopCenter).widthIn(max = 498.dp)) {
                Box(Modifier.fillMaxWidth().height(area)) {
                    LockIcon(area - IconOverKeys, room = if (large) (height - area - keypad) / 2 else 0.dp)
                    Digits(typed, length, Modifier.align(Alignment.BottomCenter).padding(bottom = 46.dp))
                }
                Keypad(
                    typed.isEmpty(), title, message, 82.dp, shaken,
                    Modifier.fillMaxWidth().height(keypad), shown, digits, onFinger, onKey,
                )
            }
        }
    }
}

private val IconOverKeys = 250.dp

/** Only where it fits: [room] is what is free above the parent. */
@Composable
private fun BoxScope.LockIcon(top: Dp, room: Dp = 0.dp) {
    if (top + room < 0.dp) return
    Icon(
        painterResource(R.drawable.ic_lock_24dp), null, tint = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.align(Alignment.TopCenter).offset(y = top).size(58.dp),
    )
}

/** The typed digits, each shown for a moment and then as a dot. */
@Composable
private fun Digits(typed: String, length: Int, modifier: Modifier) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.fillMaxWidth().height(50.dp).clearAndSetSemantics {
                contentDescription = "${typed.length}/$length"
                liveRegion = LiveRegionMode.Polite
            },
        ) {
            repeat(length) { Digit(typed, it) }
        }
    }
}

@Composable
private fun Digit(typed: String, at: Int) {
    val filled = at < typed.length
    val last = at == typed.length - 1
    val place = (at - (typed.length - 1) / 2f) * 30
    val x = remember { Animatable(place) }
    val dot = remember { Animatable(0f) }
    val shown by animateFloatAsState(if (filled) 1f else 0f, tween(150))
    var digit by remember { mutableStateOf("") }
    LaunchedEffect(filled, place) {
        if (filled && shown == 0f) x.snapTo(place) else x.animateTo(place, tween(150))
    }
    LaunchedEffect(filled, last) {
        if (!filled) return@LaunchedEffect
        if (shown == 0f) dot.snapTo(0f)
        digit = typed[at].toString()
        if (last) delay(1500)
        dot.animateTo(1f, tween(150))
    }
    val style = TextStyle(fontSize = fixed(36.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
    for (text in listOf(digit, "•")) {
        Text(
            text, style = style,
            modifier = Modifier.graphicsLayer {
                val part = shown * if (text == "•") dot.value else 1 - dot.value
                alpha = part
                scaleX = part
                scaleY = part
                translationX = x.value.dp.toPx()
                translationY = (1 - shown) * 20.dp.toPx()
            },
        )
    }
}

/** A text size that does not follow the font size setting: these must fit into the keys. */
@Composable
private fun fixed(size: Dp) = with(LocalDensity.current) { size.toSp() }

@Composable
private fun Keypad(
    empty: Boolean,
    title: String,
    message: String?,
    header: Dp,
    shaken: Modifier,
    modifier: Modifier,
    shown: Boolean,
    digits: List<Int>,
    onFinger: (() -> Unit)?,
    onKey: (Key) -> Unit,
) {
    val color = MaterialTheme.colorScheme.onBackground
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val fits = minOf(maxHeight / (header + KeysHeight), maxWidth / KeysWidth, 1f)
        val titleShown by animateFloatAsState(if (empty) 1f else 0f, tween(320, easing = EaseOutQuint))
        AnimatedVisibility(shown, enter = Appear + scaleIn(showPin(), .8f), exit = Disappear + scaleOut(showPin(), .8f)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = shaken.heightIn(min = header * fits).padding(horizontal = 16.dp).graphicsLayer {
                        alpha = titleShown
                        scaleX = .8f + .2f * titleShown
                        scaleY = .8f + .2f * titleShown
                    },
                ) {
                    Text(title, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center), color = color)
                    Message(message)
                }
                // a large font takes its room from the keys
                BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                    val scale = minOf(maxHeight / KeysHeight, fits)
                    CompositionLocalProvider(
                        LocalDensity provides Density(LocalDensity.current.density * scale, 1f),
                        LocalLayoutDirection provides LayoutDirection.Ltr,
                    ) { Keys(digits, onFinger, onKey) }
                }
            }
        }
    }
}

@Composable
private fun Message(message: String?) {
    Crossfade(message, Modifier.animateContentSize(showPin()), showPin()) {
        if (it != null) Text(
            it,
            style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun Keys(digits: List<Int>, onFinger: (() -> Unit)?, onKey: (Key) -> Unit) {
    val color = MaterialTheme.colorScheme.onBackground
    val usual = digits == UsualDigits // the letters belong to the usual places
    Column(verticalArrangement = Arrangement.spacedBy(KeyGapY)) {
        for (row in digits.take(9).chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(KeyGapX)) { for (digit in row) DigitKey(digit, usual, onKey) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KeyGapX)) {
            FingerButton(onFinger)
            DigitKey(digits.last(), usual, onKey)
            val delete = stringResource(R.string.tatrak_lock_delete)
            KeyButton({ onKey(Key.Delete) }, { onKey(Key.Clear) }) {
                Icon(painterResource(R.drawable.tatrak_ic_backspace_24dp), delete, tint = color)
            }
        }
    }
}

@Composable
private fun FingerButton(onClick: (() -> Unit)?) {
    val name = FingerprintKey.text(LocalContext.current, R.string.tatrak_lock_use_fingerprint, R.string.tatrak_lock_use_fingerprint_or_face)
    Box(Modifier.size(KeySize)) {
        AnimatedVisibility(onClick != null, enter = Appear, exit = Disappear) {
            KeyButton({ onClick?.invoke() }) {
                Icon(painterResource(R.drawable.tatrak_ic_fingerprint_24dp), stringResource(name), tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun DigitKey(digit: Int, letters: Boolean, onKey: (Key) -> Unit) {
    val color = MaterialTheme.colorScheme.onBackground
    KeyButton({ onKey(Key.Digit(digit)) }) {
        Text("$digit", style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold), color = color, modifier = Modifier.offset(y = (-5.33).dp))
        if (letters) Text(
            LETTERS[digit], style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = color.copy(alpha = .5f),
            modifier = Modifier.offset(y = 14.dp).clearAndSetSemantics {},
        )
    }
}

@Composable
private fun KeyButton(onClick: () -> Unit, onLongClick: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit) {
    val view = LocalView.current
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val focused by touches.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) .85f else 1f, if (pressed) tween(80) else tween(350, easing = Overshoot))
    Box(
        contentAlignment = Alignment.Center,
        content = content,
        modifier = Modifier
            .size(KeySize)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (pressed || focused) 0x26 / 255f else 0f))
            .combinedClickable(touches, indication = null, role = Role.Button, onLongClick = onLongClick) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            },
    )
}

@Composable
private fun OwnCode(
    typed: String,
    title: String,
    message: String?,
    shaken: Modifier,
    modifier: Modifier,
    asking: Boolean,
    onFinger: (() -> Unit)?,
    onType: (String) -> Unit,
    onDone: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.onBackground
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    // the phone hides the keyboard under its prompt: its place is kept until it is back
    var held by remember { mutableIntStateOf(0) }
    LaunchedEffect(asking, ime, density) {
        val height = snapshotFlow { ime.getBottom(density) }
        if (asking) {
            height.collect { held = maxOf(held, it) }
        } else if (held > 0) {
            withTimeoutOrNull(1000) { height.first { it >= held } } // none comes when a keyboard is plugged in
            animate(held.toFloat(), 0f, animationSpec = tween(320, easing = EaseOutQuint)) { value, _ -> held = value.toInt() }
        }
    }
    val keyboard by remember(ime, density) { derivedStateOf { maxOf(held, ime.getBottom(density)) > with(density) { 20.dp.toPx() } } }
    val focus = remember { FocusRequester() }
    BoxWithConstraints(modifier.fillMaxSize()) {
        LaunchedEffect(Unit) { focus.requestFocus() } // in here: outside, it can run before the first layout and is refused
        val area = maxHeight / 3
        // scrolls as a whole: a scrolling column would cut the lock while its place grows
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().windowInsetsPadding(ime.union(WindowInsets(bottom = held))).verticalScroll(rememberScrollState()),
        ) {
            Column(
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.widthIn(max = 498.dp).heightIn(min = area),
            ) {
                AnimatedVisibility(
                    !keyboard,
                    enter = fadeIn(tween(320, easing = EaseOutQuint)) + expandVertically(tween(320, easing = EaseOutQuint), clip = false),
                    exit = fadeOut(tween(320, easing = EaseOutQuint)) + shrinkVertically(tween(320, easing = EaseOutQuint), clip = false),
                ) {
                    Icon(painterResource(R.drawable.ic_lock_24dp), null, tint = color, modifier = Modifier.padding(bottom = 42.dp).size(58.dp))
                }
                Text(
                    title, style = TextStyle(fontSize = 18.33.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center), color = color,
                    modifier = shaken.padding(horizontal = 16.dp),
                )
                Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.BottomCenter) {
                    BasicTextField(
                        typed, onType,
                        singleLine = true,
                        textStyle = TextStyle(fontSize = fixed(36.dp), color = color, textAlign = TextAlign.Center),
                        cursorBrush = SolidColor(color),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onDone() }),
                        modifier = Modifier
                            .fillMaxWidth().padding(horizontal = 70.dp).padding(bottom = 10.dp)
                            .focusRequester(focus).semantics { contentDescription = title },
                    )
                    Box(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 4.dp)) { FingerButton(onFinger) }
                    Box(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 4.dp)) {
                        KeyButton(onDone) {
                            Icon(painterResource(R.drawable.ic_check_24dp), stringResource(R.string.done), tint = color)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(onePixel()).background(color.copy(alpha = 0x30 / 255f)))
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Message(message) }
            }
        }
    }
}

@Composable
private fun onePixel() = with(LocalDensity.current) { 1.toDp() }

/** Telegram, BotWebViewVibrationEffect.NOTIFICATION_ERROR at 21f7d10. */
private fun vibrateWrong(context: Context) {
    val vibrator = context.getSystemService(Vibrator::class.java) ?: return
    vibrator.vibrate(
        if (vibrator.hasAmplitudeControl()) {
            VibrationEffect.createWaveform(longArrayOf(14, 48, 14, 48, 14, 48, 20), intArrayOf(200, 0, 200, 0, 255, 0, 145), -1)
        } else {
            VibrationEffect.createWaveform(longArrayOf(40, 60, 40, 60, 65, 60, 40), -1)
        },
    )
}
