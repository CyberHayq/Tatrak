package am.cyberhayq.chat.ui.viewer

import androidx.compose.ui.platform.LocalDensity
import am.cyberhayq.chat.ui.theme.rememberPreference
import androidx.compose.runtime.SideEffect
import androidx.preference.PreferenceManager
import android.graphics.Bitmap
import android.graphics.drawable.Animatable as MovingDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.view.Surface
import android.view.TextureView
import android.graphics.SurfaceTexture
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import am.cyberhayq.chat.storage.media.EncryptedMediaStore
import am.cyberhayq.chat.storage.media.MediaFile
import am.cyberhayq.chat.ui.common.ChangeFade
import am.cyberhayq.chat.ui.common.MediaPlaces
import am.cyberhayq.chat.ui.common.inertWhile
import androidx.activity.compose.BackHandler
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleStartEffect
import eu.siacs.conversations.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Immutable data class ViewerItem(
    /** Message (attachment) uuid. */
    val key: String,
    val video: Boolean = false,
)

/** Who sent the item and when, for the top bar. */
@Immutable data class ViewerInfo(val title: String, val subtitle: String)

@Immutable
data class ViewerState(
    /** Photos and videos of the chat, oldest first. */
    val items: List<ViewerItem> = emptyList(),
    /** The page to open on. */
    val start: Int = 0,
)

/** A decoded picture: a still bitmap, or an animated GIF / WebP drawable (API 28+). */
sealed interface ViewerImage {
    class Still(val bitmap: Bitmap) : ViewerImage

    class Animated(val drawable: Drawable) : ViewerImage
}

interface ViewerActions {
    fun close()

    fun share(key: String)

    fun save(key: String)

    fun openWith(key: String)

    /** The file lives in the app's private storage, so "save" can copy it out. */
    fun canSave(key: String): Boolean

    suspend fun info(key: String): ViewerInfo?

    /** The picture fitted into about [maxPx]; for a video its first frame. Called off the main thread. */
    suspend fun image(key: String, maxPx: Int): ViewerImage?

    /** A small picture already in memory (the chat's thumbnail) to show while [image] decodes. */
    fun preview(key: String): Bitmap? = null

    /** The video's file in the app's storage; played through the media store. */
    fun videoFile(key: String): File?
}

internal object VideoAutoplay {
    const val KEY = "tatrak_autoplay_videos"

    @Composable
    fun rememberEnabled(): Boolean = rememberPreference(KEY) { it.getBoolean(KEY, false) }

    fun set(context: Context, enabled: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY, enabled).apply()
}

/**
 * Tatrak: the full-screen photo and video viewer. Swipe sideways through the chat's media, pinch or
 * double-tap to zoom, swipe down to close, tap to show or hide the bars. As in Telegram the picture grows out of its
 * thumbnail and goes back into it in 200 ms ([MediaPlaces]); without one on screen it fades in and leaves over the edge.
 */
@Composable
fun MediaViewerScreen(state: ViewerState, actions: ViewerActions, modifier: Modifier = Modifier) {
    if (state.items.isEmpty()) {
        Box(modifier.fillMaxSize().background(Color.Black))
        return
    }
    val autoplay = VideoAutoplay.rememberEnabled()
    // Keep the one-shot outside the pager: loading the gallery changes the tapped item's index.
    var opening by rememberSaveable { mutableStateOf(true) }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    var opened by rememberSaveable { mutableStateOf(false) }
    var closing by rememberSaveable { mutableStateOf(false) }
    /** 0: in its thumbnail's place, 1: full screen. */
    val shown = remember { Animatable(if (opened && !closing) 1f else 0f) }
    var place by remember { mutableStateOf(if (opened || closing) null else MediaPlaces.find(state.items[state.start].key)) }
    // the current page's picture: kept when the gallery loads round it, and its shape is what flies
    val kept = remember { mutableStateOf<Pair<String, ViewerImage>?>(null) }
    LaunchedEffect(Unit) {
        // built anew half way out: nothing is left to show
        if (closing) return@LaunchedEffect actions.close()
        if (opened) return@LaunchedEffect
        shown.animateTo(1f, tween(FLIGHT_MS, easing = AccelerateDecelerate))
        opened = true
    }
    // the list grows from the tapped item to the whole chat once loaded: start over on that page
    val pager =
        key(state.items.size, state.start) {
            rememberPagerState(initialPage = state.start.coerceIn(0, state.items.lastIndex)) { state.items.size }
        }
    val currentKey = state.items[pager.currentPage.coerceIn(0, state.items.lastIndex)].key
    val latestKey by rememberUpdatedState(currentKey)
    val latestPager by rememberUpdatedState(pager)
    val close = remember {
        {
            if (!closing) {
                closing = true
                scope.launch {
                    // between two pictures neither has a place to go back to
                    place = if (latestPager.currentPageOffsetFraction != 0f) null else MediaPlaces.find(latestKey)
                    val flyOff = place == null && dragY != 0f
                    shown.animateTo(0f, tween(FLIGHT_MS, easing = if (flyOff) FastOutLinearInEasing else AccelerateDecelerate))
                    MediaPlaces.taken = null
                    actions.close()
                }
            }
        }
    }
    BackHandler(enabled = !closing) { close() }
    LifecycleStartEffect(currentKey) {
        if (!closing) MediaPlaces.taken = currentKey
        onStopOrDispose { MediaPlaces.taken = null }
    }
    val origin = remember { arrayOf(Offset.Zero) }
    BoxWithConstraints(modifier.fillMaxSize().onPlaced { origin[0] = it.positionOnScreen() }) {
        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val flight = {
            place?.let {
                val picture = kept.value?.takeIf { (key) -> key == latestKey }?.second
                flight(it, origin[0], Size(constraints.maxWidth.toFloat(), height), aspectOf(picture, it.bitmap), dragY, shown.value)
            }
        }
        val flick = with(LocalDensity.current) { DISMISS_FLICK.toPx() }
        val dismiss =
            remember(height, flick) {
                var returning: Job? = null
                fun back(speed: Float) {
                    returning = scope.launch { animate(dragY, 0f, speed, spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> dragY = v } }
                }
                Dismiss(
                    drag = { dy ->
                        returning?.cancel()
                        dragY += dy
                    },
                    release = { speed ->
                        // a flick counts only away from the photo's place, not on the way back to it
                        if (abs(dragY) > height * DISMISS_FRACTION || abs(speed) > flick && speed * dragY > 0f) close() else back(speed)
                    },
                    cancel = { back(0f) },
                    closing = { closing },
                )
            }
        // read while drawing: a drag moves the page without composing it again
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = shown.value * (1f - abs(dragY) / (height * 0.6f)).coerceIn(0f, 1f)) })
        HorizontalPager(
            state = pager,
            key = { state.items[it].key },
            beyondViewportPageCount = 1,
            modifier =
                Modifier.fillMaxSize()
                    .inertWhile(closing)
                    .drawWithContent {
                        val now = if (shown.value < 1f) flight() else null
                        if (now == null) drawContent()
                        else clipPath(Path().apply { addRoundRect(RoundRect(now.clip, CornerRadius(now.radius))) }) { this@drawWithContent.drawContent() }
                    }
                    .graphicsLayer {
                        val now = if (shown.value < 1f) flight() else null
                        when {
                            now != null -> {
                                scaleX = now.scale
                                scaleY = now.scale
                                translationX = now.move.x
                                translationY = now.move.y
                            }
                            // Telegram: a photo without a place leaves over the edge it was dragged to
                            closing -> {
                                alpha = shown.value
                                translationY = lerp(if (dragY >= 0f) height else -height, dragY, shown.value)
                            }
                            else -> {
                                alpha = shown.value
                                translationY = dragY
                            }
                        }
                    },
        ) { page ->
            val item = state.items[page]
            val current = pager.settledPage == page
            if (item.video) {
                val first = opening && current && page == state.start
                if (first) SideEffect { opening = false }
                VideoPage(item, current, autoplay || first, chrome && !closing, actions, { chrome = !chrome }, dismiss, kept)
            } else {
                ImagePage(item, current, actions, { chrome = !chrome }, dismiss, kept)
            }
        }
        val dragged by remember { derivedStateOf { dragY != 0f } }
        val bars = chrome && !dragged && !closing
        AnimatedVisibility(
            bars,
            Modifier.graphicsLayer { alpha = shown.value },
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Chrome(currentKey, pager.currentPage + 1, state.items.size, !bars, actions, close)
        }
    }
}

/** Where the page is drawn on its way between the thumbnail and the full screen; [clip] in the screen's own coordinates. */
internal class Flight(val scale: Float, val move: Offset, val clip: Rect, val radius: Float)

/**
 * [progress] 0: the picture ([aspect], fitted into [page]) covers the thumbnail as the thumbnail crops it; 1: the whole page,
 * moved down by [dragY]. [origin]: the page's place on the screen.
 */
internal fun flight(place: MediaPlaces.Place, origin: Offset, page: Size, aspect: Float, dragY: Float, progress: Float): Flight {
    val fitted = if (page.width / page.height > aspect) Size(page.height * aspect, page.height) else Size(page.width, page.width / aspect)
    val bounds = place.bounds.translate(-origin)
    val cover = maxOf(bounds.width / fitted.width, bounds.height / fitted.height)
    val full = Rect(Offset((page.width - fitted.width) / 2f, (page.height - fitted.height) / 2f + dragY), fitted)
    return Flight(
        scale = lerp(cover, 1f, progress),
        move = lerp(bounds.center - page.center, Offset(0f, dragY), progress),
        clip = lerp(place.visible.translate(-origin), full, progress),
        radius = lerp(place.radius, 0f, progress),
    )
}

private fun aspectOf(image: ViewerImage?, thumbnail: Bitmap): Float {
    val (width, height) =
        when (image) {
            is ViewerImage.Still -> image.bitmap.width to image.bitmap.height
            is ViewerImage.Animated -> image.drawable.intrinsicWidth to image.drawable.intrinsicHeight
            null -> 0 to 0
        }
    return if (width > 0 && height > 0) width.toFloat() / height else thumbnail.width.toFloat() / thumbnail.height
}

/**
 * [release] when the finger lifts, with its speed down in px/s; [cancel] when the page's gestures go away mid-drag (playback failed): back, never close.
 * [closing]: the viewer is on its way out, a zoomed page goes back to fit.
 */
internal class Dismiss(val drag: (Float) -> Unit, val release: (Float) -> Unit, val cancel: () -> Unit, val closing: () -> Boolean = { false })

@Composable
private fun Chrome(key: String, position: Int, count: Int, leaving: Boolean, actions: ViewerActions, close: () -> Unit) {
    val info by produceState<ViewerInfo?>(null, key) { value = actions.info(key) }
    val canSave = remember(key) { actions.canSave(key) }
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .inertWhile(leaving)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = close) {
                Icon(painterResource(R.drawable.ic_arrow_back_24dp), stringResource(R.string.tatrak_chat_back), tint = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            val title = info?.title ?: stringResource(R.string.tatrak_viewer_counter, position, count)
            Box(Modifier.weight(1f)) {
                ChangeFade(title to info?.subtitle, CHANGE_MS) { (title, subtitle) ->
                    Column {
                        Text(
                            title,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrEmpty()) {
                            Text(subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1)
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.tatrak_ic_more_vert_24dp), stringResource(R.string.tatrak_more), tint = Color.White)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.open_with)) },
                        onClick = {
                            menu = false
                            actions.openWith(key)
                        },
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier =
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .inertWhile(leaving)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            IconButton(onClick = { actions.share(key) }) {
                Icon(painterResource(R.drawable.ic_share_24dp), stringResource(R.string.share), tint = Color.White)
            }
            if (count > 1) {
                ChangeFade(position, CHANGE_MS) {
                    Text(stringResource(R.string.tatrak_viewer_counter, it, count), color = Color.White, fontSize = 15.sp)
                }
            }
            if (canSave) {
                IconButton(onClick = { actions.save(key) }) {
                    Icon(painterResource(R.drawable.ic_save_24dp), stringResource(R.string.save), tint = Color.White)
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

// --- pages ------------------------------------------------------------------------------------

/** A missing or undecodable file: say so and offer another app instead of spinning forever. */
@Composable
internal fun BoxScope.LoadFailed(message: Int = R.string.tatrak_viewer_load_failed, openWith: () -> Unit) {
    Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_error_24dp), null, tint = Color.White, modifier = Modifier.size(48.dp))
        Text(stringResource(message), color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
        TextButton(onClick = openWith) { Text(stringResource(R.string.open_with), color = Color.White) }
    }
}

@Composable
private fun ImagePage(
    item: ViewerItem,
    current: Boolean,
    actions: ViewerActions,
    onTap: () -> Unit,
    dismiss: Dismiss,
    kept: MutableState<Pair<String, ViewerImage>?>,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // the page on screen gets twice the screen (sharp when zoomed); the preloaded neighbours
        // only the screen, a quarter of the pixels; the state keeps the smaller one meanwhile
        val screenPx = maxOf(constraints.maxWidth, constraints.maxHeight)
        val maxPx = (if (current) screenPx * 2 else screenPx).coerceAtMost(MAX_DECODE_PX)
        var failed by remember(item.key) { mutableStateOf(false) }
        // read on every pass: the host has none until its service is bound
        val preview = remember(item.key) { MediaPlaces.find(item.key)?.bitmap } ?: actions.preview(item.key)
        val image by produceState(kept.value?.takeIf { it.first == item.key }?.second, item.key, maxPx) {
            val decoded = actions.image(item.key, maxPx)
            if (decoded != null || value == null) value = decoded
            failed = value == null
        }
        val loaded = image
        if (current && loaded != null) SideEffect { kept.value = item.key to loaded }
        Gestures(zoomable = loaded != null, current = current, onTap = onTap, dismiss = dismiss) {
            when (loaded) {
                null ->
                    when {
                        failed -> LoadFailed { actions.openWith(item.key) }
                        preview != null ->
                            Image(
                                remember(preview) { preview.asImageBitmap() },
                                null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        else -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
                    }
                is ViewerImage.Still ->
                    Image(
                        remember(loaded) { loaded.bitmap.asImageBitmap() },
                        null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                is ViewerImage.Animated ->
                    AndroidView(
                        factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                        update = { view ->
                            view.setImageDrawable(loaded.drawable)
                            // preloaded neighbours stay still
                            (loaded.drawable as? MovingDrawable)?.let { if (current) it.start() else it.stop() }
                        },
                        onRelease = { view -> ((view.drawable) as? MovingDrawable)?.stop() },
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }
    }
}

@Composable
private fun VideoPage(
    item: ViewerItem,
    current: Boolean,
    autoplay: Boolean,
    chrome: Boolean,
    actions: ViewerActions,
    onTap: () -> Unit,
    dismiss: Dismiss,
    kept: MutableState<Pair<String, ViewerImage>?>,
) {
    // Sample autoplay only on entry. Leaving disposes the player and resets this visit's error.
    var failed by rememberSaveable(current) { mutableIntStateOf(0) }
    var started by remember(current) { mutableStateOf(current && (autoplay || failed != 0)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxPx = maxOf(constraints.maxWidth, constraints.maxHeight).coerceAtMost(MAX_DECODE_PX)
        val first = remember(item.key) { MediaPlaces.find(item.key)?.bitmap } ?: actions.preview(item.key)
        val poster by produceState(kept.value?.takeIf { it.first == item.key }?.second, item.key) {
            if (value == null) value = actions.image(item.key, maxPx)
        }
        poster?.let { if (current) SideEffect { kept.value = item.key to it } }
        val still = (poster as? ViewerImage.Still)?.bitmap ?: first
        if (started && failed == 0) {
            VideoSurface(item, current, chrome, still, actions, onTap, dismiss) { failed = it }
            return@BoxWithConstraints
        }
        Gestures(zoomable = false, current = current, onTap = onTap, dismiss = dismiss) {
            if (started) {
                LoadFailed(failed) { actions.openWith(item.key) }
            } else {
                still?.let { Poster(it) }
                PlayButton(Modifier.align(Alignment.Center)) { if (current) started = true }
            }
        }
    }
}

@Composable
private fun Poster(bitmap: Bitmap) =
    Image(remember(bitmap) { bitmap.asImageBitmap() }, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())

@Composable
private fun PlayButton(modifier: Modifier, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
    ) {
        Icon(
            painterResource(R.drawable.ic_play_arrow_24dp),
            stringResource(R.string.tatrak_viewer_play),
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}

/** A double-tap jump of [by] ms; [id] tells two equal jumps in a row apart. */
@Immutable private data class Skip(val by: Int, val id: Int)

/** The jump for a double tap at [x] on a page [width] wide: back on the left third, ahead on the right one. */
internal fun skipFor(x: Float, width: Int): Int =
    when {
        width <= 0 -> 0
        x < width / 3f -> -SKIP_MS
        x > width * 2 / 3f -> SKIP_MS
        else -> 0
    }

/** "-10 s" or "+10 s" on the tapped side, fading out; the sides are physical, as the tap zones are. */
@Composable
internal fun BoxScope.SkipHint(by: Int) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        visible = true
        delay(600)
        visible = false
    }
    AnimatedVisibility(
        visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(if (by < 0) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight).padding(horizontal = 32.dp),
    ) {
        Text(
            stringResource(if (by < 0) R.string.tatrak_viewer_skip_back else R.string.tatrak_viewer_skip_ahead),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

/**
 * One player, its store reader and audio focus (as `VideoView` had); [release] runs when the page
 * leaves or the read fails.
 */
private class VideoSession(context: Context) {
    val player = MediaPlayer()
    var media: MediaFile? = null
    var released = false
    private val audio = context.getSystemService(AudioManager::class.java)
    // called on the main looper: a call or another player takes over, the video pauses
    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener { change ->
                if ((change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) && !released) pause()
            }
            .build()

    /** Keeps [opened] for the player, or closes it when the page has already left. */
    @Synchronized fun take(opened: MediaFile): Boolean {
        if (released) opened.close() else media = opened
        return !released
    }

    /**
     * Set by [start], cleared by every pause, the end and an error: isPlaying may still say true
     * right after a pause, and a speed set on a paused player starts it again.
     */
    var shouldPlay = false
        private set

    /** The speed shown; a speed the device rejects goes back to the one playing. */
    var speed by mutableFloatStateOf(1f)
    private var applied = 1f

    fun start() {
        shouldPlay = true
        audio.requestAudioFocus(focus) // like VideoView, plays even when focus is refused
        player.start()
        applySpeed()
    }

    fun pause() {
        shouldPlay = false
        player.pause()
    }

    /** The video ended or failed: the player stopped by itself. */
    fun stopped() {
        shouldPlay = false
    }

    /** Takes [next] now while playing, otherwise at the next [start]. */
    fun changeSpeed(next: Float) {
        speed = next
        if (shouldPlay && !released) applySpeed()
    }

    private fun applySpeed() {
        try {
            player.playbackParams = player.playbackParams.setSpeed(speed)
            applied = speed
        } catch (e: IllegalArgumentException) {
            speed = applied // the device cannot play at this speed
        } catch (e: IllegalStateException) {
            speed = applied
        }
    }

    @Synchronized fun release() {
        shouldPlay = false
        released = true
        player.release()
        audio.abandonAudioFocusRequest(focus)
        media?.close()
    }
}

@Composable
private fun VideoSurface(
    item: ViewerItem,
    current: Boolean,
    chrome: Boolean,
    /** Shown until the player draws its first frame. */
    poster: Bitmap?,
    actions: ViewerActions,
    onTap: () -> Unit,
    dismiss: Dismiss,
    onFailed: (Int) -> Unit,
) {
    val context = LocalContext.current
    val session = remember(item.key) { VideoSession(context) }
    var prepared by remember { mutableStateOf(false) }
    var drawn by remember { mutableStateOf(false) }
    var aspect by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var hint by remember { mutableStateOf<Skip?>(null) }
    // the double tap's jump and TalkBack's: only a done one shows its hint
    val skipBy = { by: Int ->
        val done = prepared && !session.released && duration > 0
        if (done) {
            position = (session.player.currentPosition + by).coerceIn(0, duration)
            session.player.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
            hint = Skip(by, (hint?.id ?: 0) + 1)
        }
        done
    }
    DisposableEffect(session) { onDispose { session.release() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && prepared && !session.released) session.pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(session) {
        val file = actions.videoFile(item.key)
        // the session takes the reader on the I/O thread, so one opened while the page leaves is closed there
        val taken =
            withContext(Dispatchers.IO) {
                try { file?.let { session.take(EncryptedMediaStore.get().open(it)) } } catch (e: IOException) { null }
            }
        if (taken == false || session.released) return@LaunchedEffect
        val opened = session.media
        if (opened == null) { onFailed(R.string.tatrak_viewer_load_failed); return@LaunchedEffect }
        session.player.apply {
            setDataSource(opened.dataSource())
            setOnPreparedListener {
                duration = it.duration
                prepared = true
                // not when the app went to the background while the video was opening
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) session.start()
            }
            setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) aspect = w.toFloat() / h }
            // the platform may report a file damaged in the middle as a normal end
            setOnCompletionListener {
                session.stopped()
                if (opened.failed) onFailed(R.string.tatrak_viewer_load_failed) else playing = false
            }
            setOnErrorListener { _, what, extra ->
                session.stopped()
                onFailed(videoError(opened.failed, what, extra))
                true
            }
            prepareAsync()
        }
    }
    LaunchedEffect(prepared) {
        if (!prepared) return@LaunchedEffect
        val player = session.player
        while (!session.released) {
            if (seeking == null) position = player.currentPosition
            playing = player.isPlaying
            delay(200)
        }
    }
    VideoGestures(
        current = current,
        onTap = onTap,
        dismiss = dismiss,
        onSkip = skipBy,
        video = {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        surfaceTextureListener =
                            object : TextureView.SurfaceTextureListener {
                                var surface: Surface? = null

                                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                                    surface = Surface(texture).also { if (!session.released) session.player.setSurface(it) }
                                }

                                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}

                                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                                    if (!session.released) session.player.setSurface(null)
                                    surface?.release()
                                    surface = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                                    drawn = true
                                }
                            }
                    }
                },
                // as VideoView did, the screen stays on while the video plays
                update = { it.keepScreenOn = playing },
                // the video's aspect ratio, as large as the page allows
                modifier = Modifier.fillMaxSize().wrapContentSize().let { if (aspect > 0f) it.aspectRatio(aspect) else it },
            )
            if (!drawn) poster?.let { Poster(it) }
        },
    ) {
        AnimatedVisibility(
            chrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 60.dp).inertWhile(!chrome),
        ) {
            VideoBar(
                playing = playing,
                position = position,
                duration = duration,
                progress = seeking ?: if (duration > 0) position.toFloat() / duration else 0f,
                speed = session.speed,
                onPlayPause = {
                    if (prepared && !session.released) {
                        if (session.shouldPlay) session.pause() else session.start()
                        playing = session.shouldPlay
                    }
                },
                onSeek = { seeking = it },
                onSeekDone = {
                    val target = seeking
                    if (target != null && duration > 0 && prepared && !session.released) {
                        position = (target * duration).toInt()
                        session.player.seekTo(position)
                    }
                    seeking = null
                },
                onSpeed = session::changeSpeed,
                onSkip = skipBy,
            )
        }
        hint?.let { key(it.id) { SkipHint(it.by) } }
    }
}

/**
 * A playing video's page: [video] zooms with [Gestures]; [controls] (the bar, the jump hint) sit
 * beside the zoomed layer, not in it, so they keep their size and a pan of the zoomed video never
 * gets the seek bar's touches. As in Telegram, an unzoomed double tap on the left or right third
 * jumps back or ahead through [onSkip] and the middle zooms in; zoomed, it goes back to fit
 * anywhere, as on a photo.
 */
@Composable
internal fun VideoGestures(
    current: Boolean,
    onTap: () -> Unit,
    dismiss: Dismiss,
    onSkip: (Int) -> Boolean,
    video: @Composable BoxScope.() -> Unit,
    controls: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth
        Gestures(
            zoomable = true,
            current = current,
            onTap = onTap,
            dismiss = dismiss,
            onDoubleTap = { p ->
                // a jump while the video is still opening is dropped, as is its hint
                val by = skipFor(p.x, width)
                if (by != 0) onSkip(by)
                by != 0
            },
            content = video,
        )
        controls()
    }
}

/**
 * The text for a player error: a read that failed, a media server that died and an I/O, timeout or
 * damaged-stream error say the video could not be opened; the rest is a format the phone cannot play.
 */
internal fun videoError(readFailed: Boolean, what: Int, extra: Int): Int =
    if (
        readFailed ||
            what == MediaPlayer.MEDIA_ERROR_SERVER_DIED ||
            extra == MediaPlayer.MEDIA_ERROR_IO ||
            extra == MediaPlayer.MEDIA_ERROR_TIMED_OUT ||
            extra == MediaPlayer.MEDIA_ERROR_MALFORMED
    ) R.string.tatrak_viewer_load_failed
    else R.string.tatrak_viewer_video_unsupported

/** Play / pause, time, the seek bar and the speed under a playing video. */
@Composable
internal fun VideoBar(
    playing: Boolean,
    position: Int,
    duration: Int,
    progress: Float,
    speed: Float,
    onPlayPause: () -> Unit,
    onSeek: (Float) -> Unit,
    onSeekDone: () -> Unit,
    onSpeed: (Float) -> Unit,
    onSkip: (Int) -> Boolean,
) {
    val back = stringResource(R.string.tatrak_viewer_skip_back)
    val ahead = stringResource(R.string.tatrak_viewer_skip_ahead)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        IconButton(onClick = onPlayPause) {
            ChangeFade(playing, CHANGE_MS) {
                Icon(
                    painterResource(if (it) R.drawable.ic_pause_24dp else R.drawable.ic_play_arrow_24dp),
                    stringResource(if (it) R.string.tatrak_viewer_pause else R.string.tatrak_viewer_play),
                    tint = Color.White,
                )
            }
        }
        Text(time(position), color = Color.White, fontSize = 13.sp)
        Slider(
            value = progress,
            onValueChange = onSeek,
            onValueChangeFinished = onSeekDone,
            colors =
                SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                ),
            // TalkBack's double tap activates the focused control, so the ±10 s jumps are actions here
            modifier =
                Modifier.weight(1f).padding(horizontal = 8.dp).semantics {
                    customActions =
                        listOf(
                            CustomAccessibilityAction(back) { onSkip(-SKIP_MS) },
                            CustomAccessibilityAction(ahead) { onSkip(SKIP_MS) },
                        )
                },
        )
        Text(time(duration), color = Color.White, fontSize = 13.sp)
        val label = speedLabel(speed)
        val description = stringResource(R.string.tatrak_viewer_speed, label)
        var menu by remember { mutableStateOf(false) }
        Box {
            TextButton(
                onClick = { menu = true },
                modifier = Modifier.semantics {
                    contentDescription = description
                    role = Role.DropdownList
                },
            ) {
                Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                SPEEDS.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(speedLabel(s)) },
                        onClick = {
                            menu = false
                            onSpeed(s)
                        },
                        trailingIcon = if (s == speed) ({ Icon(painterResource(R.drawable.ic_check_24dp), null) }) else null,
                        modifier = Modifier.semantics { selected = s == speed },
                    )
                }
            }
        }
    }
}

/** The speeds offered, in Telegram's menu order. */
internal val SPEEDS = listOf(0.5f, 1f, 1.5f, 2f)

internal fun speedLabel(speed: Float): String =
    (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×"

private fun time(ms: Int): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

// --- gestures ---------------------------------------------------------------------------------

/**
 * Pinch and double-tap zoom with panning, swipe down to close, tap. A one-finger sideways drag on
 * an unzoomed page, or one that starts by pushing a zoomed photo past its side edge, is left alone,
 * so the pager turns the page. As in Telegram a pan past an edge moves a third as far, a lifted finger lets the page run on,
 * and what went too far or was zoomed too much comes back in 250 ms.
 */
@Composable
internal fun Gestures(
    zoomable: Boolean,
    current: Boolean,
    onTap: () -> Unit,
    dismiss: Dismiss,
    /** A double tap on an unzoomed page; true when it took the tap (a video's jump), else the page zooms. */
    onDoubleTap: ((Offset) -> Boolean)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val doubleTap by rememberUpdatedState(onDoubleTap)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    val slop = LocalViewConfiguration.current.touchSlop
    // the double tap's zoom; a pan, a pinch or leaving the page stops it
    var zoomAnimation by remember { mutableStateOf<Job?>(null) }
    var fling by remember { mutableStateOf<Job?>(null) }
    val decay = rememberSplineBasedDecay<Offset>()
    LaunchedEffect(current) {
        if (!current) {
            fling?.cancel()
            zoomAnimation?.cancel()
            scale = 1f
            offset = Offset.Zero
        }
    }
    fun clamp(o: Offset, s: Float): Offset {
        val maxX = (size.width * (s - 1f) / 2f).coerceAtLeast(0f)
        val maxY = (size.height * (s - 1f) / 2f).coerceAtLeast(0f)
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    fun zoomTo(toScale: Float, toOffset: Offset) {
        val fromScale = scale
        val fromOffset = offset
        zoomAnimation?.cancel()
        zoomAnimation = scope.launch {
            animate(0f, 1f, animationSpec = tween(SETTLE_MS, easing = Decelerate)) { f, _ ->
                scale = lerp(fromScale, toScale, f)
                offset = lerp(fromOffset, toOffset, f)
            }
        }
    }
    val closing = dismiss.closing()
    LaunchedEffect(closing) {
        if (closing && scale != 1f) {
            fling?.cancel()
            zoomTo(1f, Offset.Zero)
        }
    }
    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(zoomable) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap =
                        if (!zoomable) null
                        else zoom@{ p ->
                            if (scale <= FIT_SCALE && doubleTap?.invoke(p) == true) return@zoom
                            val center = Offset(size.width / 2f, size.height / 2f)
                            fling?.cancel()
                            val toScale = if (scale > FIT_SCALE) 1f else DOUBLE_TAP_SCALE
                            // keep the tapped point under the finger
                            val q = (p - center - offset) / scale
                            zoomTo(toScale, clamp(p - center - q * toScale, toScale))
                        },
                )
            }
            .pointerInput(zoomable) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    fling?.cancel()
                    val velocity = VelocityTracker()
                    var movedAt = 0L
                    fun track(at: Long, position: Offset) {
                        velocity.addPosition(at, position)
                        movedAt = at
                    }
                    var fingers = 1
                    var mode = Mode.UNDECIDED
                    var travel = Offset.Zero
                    var handoff = false
                    var panned = false
                    var lifted = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed == 0) {
                                // Compose ends a cut-short gesture (the page went away, a system cancel) with an up it
                                // has already consumed; a real lift arrives unconsumed
                                lifted = event.changes.none { it.isConsumed }
                                // held still before the lift: no flick
                                if (event.changes.first().uptimeMillis - movedAt > STOPPED_MS) velocity.resetTracking()
                                break
                            }
                            if (mode == Mode.UNDECIDED && event.changes.any { it.isConsumed }) mode = Mode.PASS
                            if (mode == Mode.PASS) continue
                            if (zoomable && (pressed >= 2 || scale > FIT_SCALE) && mode != Mode.DISMISS) mode = Mode.TRANSFORM
                            when (mode) {
                                Mode.TRANSFORM -> {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    // one finger moves a zoomed page only past the touch slop, so a shaky tap stays a tap
                                    if (pressed == 1 && !panned && !handoff) {
                                        travel += pan
                                        if (travel.getDistance() <= slop) continue
                                    }
                                    // one finger that starts by pushing a zoomed photo past its side edge turns the page:
                                    // leave the events unconsumed for the pager until the finger lifts. Decided once, so
                                    // a pan that reaches the edge midway does not hand its speed to the pager.
                                    if (pressed > 1) handoff = false
                                    else if (!handoff && !panned) {
                                        val maxX = size.width * (scale - 1f) / 2f
                                        val atEdge =
                                            (travel.x > 0 && offset.x >= maxX - 0.5f) || (travel.x < 0 && offset.x <= -maxX + 0.5f)
                                        handoff = atEdge && abs(travel.x) > abs(travel.y)
                                    }
                                    if (handoff) continue
                                    if (zoom != 1f || pan != Offset.Zero) {
                                        zoomAnimation?.cancel()
                                        if (pressed == 1) {
                                            // a drag begun inside goes on past the edge a third as far
                                            val inside = clamp(offset, scale)
                                            offset += Offset(
                                                if (offset.x != inside.x) pan.x / 3f else pan.x,
                                                if (offset.y != inside.y) pan.y / 3f else pan.y,
                                            )
                                        } else {
                                            val center = Offset(size.width / 2f, size.height / 2f)
                                            val centroid = event.calculateCentroid(useCurrent = true)
                                            val newScale = (scale * zoom).coerceAtLeast(MIN_PINCH_SCALE)
                                            val q = (centroid - center - offset) / scale
                                            offset = centroid - center - q * newScale + pan
                                            scale = newScale
                                        }
                                        if (pressed != fingers) velocity.resetTracking()
                                        fingers = pressed
                                        event.changes.firstOrNull { it.pressed }?.let { track(it.uptimeMillis, it.position) }
                                        panned = true
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                                Mode.DISMISS -> {
                                    event.changes.firstOrNull()?.let {
                                        // the way travelled: the page follows the finger, so a position in it stands still
                                        travel += it.positionChange()
                                        track(it.uptimeMillis, travel)
                                        dismiss.drag(it.positionChange().y)
                                        it.consume()
                                    }
                                }
                                else -> {
                                    travel += event.changes.first().positionChange()
                                    track(event.changes.first().uptimeMillis, travel)
                                    if (travel.getDistance() > slop) {
                                        mode = if (abs(travel.y) > abs(travel.x)) Mode.DISMISS else Mode.PASS
                                    }
                                }
                            }
                        }
                    } finally {
                        // a drag cut short (playback failed mid-drag) puts the page back and never closes it
                        if (mode == Mode.DISMISS) if (lifted) dismiss.release(velocity.calculateVelocity().y) else dismiss.cancel()
                    }
                    if (!panned) return@awaitEachGesture
                    val toScale = if (scale < FIT_SCALE) 1f else scale.coerceAtMost(MAX_SCALE)
                    // shrunk back to the most allowed round the middle of the screen
                    val toOffset = clamp(offset * (toScale / scale), toScale)
                    if (toScale != scale || toOffset != offset) zoomTo(toScale, toOffset)
                    else if (lifted && fingers == 1) {
                        val speed = velocity.calculateVelocity()
                        fling = scope.launch {
                            AnimationState(Offset.VectorConverter, offset, Offset(speed.x, speed.y)).animateDecay(decay) {
                                offset = clamp(value, scale)
                                if (offset.x != value.x && offset.y != value.y) cancelAnimation()
                            }
                        }
                    }
                }
            }
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
            content = content,
        )
    }
}

private enum class Mode {
    UNDECIDED,
    TRANSFORM,
    DISMISS,
    PASS,
}

/** Telegram's times (PhotoViewer): between the thumbnail and the full screen; back from too far. */
private const val FLIGHT_MS = 200
private const val SETTLE_MS = 250
/** Android's AccelerateDecelerateInterpolator, an animator's default, and DecelerateInterpolator(1.5). */
private val AccelerateDecelerate = Easing { (cos((it + 1) * PI) / 2 + 0.5).toFloat() }
private val Decelerate = Easing { 1f - (1f - it).pow(3) }
/** Only so a pinch never divides by zero; it comes back to 1 when the fingers lift. */
private const val MIN_PINCH_SCALE = 0.1f
/** Telegram's `PhotoViewer` title and controls. */
private const val CHANGE_MS = 200
/** Signal's `DragToDismiss`: a drag this far (of the height) or a flick this fast (per second) closes. */
private const val DISMISS_FRACTION = 0.15f
private val DISMISS_FLICK = 1000.dp
/** Compose's own limit: a finger still for longer than this has stopped. */
private const val STOPPED_MS = 40
private const val DOUBLE_TAP_SCALE = 2.5f
/** At or below this the page counts as fitted: one finger turns pages, a double tap may jump, a lift snaps to 1x. */
private const val FIT_SCALE = 1.05f
private const val MAX_SCALE = 5f
private const val MAX_DECODE_PX = 4096
private const val SKIP_MS = 10_000
