package am.cyberhayq.chat.ui.viewer

import am.cyberhayq.chat.ui.theme.rememberPreference
import androidx.compose.runtime.SideEffect
import androidx.preference.PreferenceManager
import android.graphics.Bitmap
import android.graphics.drawable.Animatable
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
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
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
import eu.siacs.conversations.R
import kotlin.math.abs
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
 * double-tap to zoom, swipe down to close, tap to show or hide the bars.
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
    // the list grows from the tapped item to the whole chat once loaded: start over on that page
    val pager =
        key(state.items.size, state.start) {
            rememberPagerState(initialPage = state.start.coerceIn(0, state.items.lastIndex)) { state.items.size }
        }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val dismiss =
            remember(height) {
                Dismiss(
                    drag = { dy -> dragY += dy },
                    release = {
                        if (abs(dragY) > height * DISMISS_FRACTION) {
                            actions.close()
                        } else {
                            scope.launch { animate(dragY, 0f) { v, _ -> dragY = v } }
                        }
                    },
                    cancel = { scope.launch { animate(dragY, 0f) { v, _ -> dragY = v } } },
                )
            }
        val fade = (1f - abs(dragY) / (height * 0.6f)).coerceIn(0f, 1f)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = fade)))
        HorizontalPager(
            state = pager,
            key = { state.items[it].key },
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize().graphicsLayer { translationY = dragY },
        ) { page ->
            val item = state.items[page]
            val current = pager.settledPage == page
            if (item.video) {
                val first = opening && current && page == state.start
                if (first) SideEffect { opening = false }
                VideoPage(item, current, autoplay || first, chrome, actions, { chrome = !chrome }, dismiss)
            } else {
                ImagePage(item, current, actions, { chrome = !chrome }, dismiss)
            }
        }
        val currentKey = state.items[pager.currentPage.coerceIn(0, state.items.lastIndex)].key
        AnimatedVisibility(chrome && dragY == 0f, enter = fadeIn(), exit = fadeOut()) {
            Chrome(currentKey, pager.currentPage + 1, state.items.size, actions)
        }
    }
}

/** [release] when the finger lifts; [cancel] when the page's gestures go away mid-drag (playback failed): back, never close. */
internal class Dismiss(val drag: (Float) -> Unit, val release: () -> Unit, val cancel: () -> Unit)

@Composable
private fun Chrome(key: String, position: Int, count: Int, actions: ViewerActions) {
    val info by produceState<ViewerInfo?>(null, key) { value = actions.info(key) }
    val canSave = remember(key) { actions.canSave(key) }
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = actions::close) {
                Icon(painterResource(R.drawable.ic_arrow_back_24dp), stringResource(R.string.tatrak_chat_back), tint = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    info?.title ?: stringResource(R.string.tatrak_viewer_counter, position, count),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = info?.subtitle
                if (!subtitle.isNullOrEmpty()) {
                    Text(subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1)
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
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            IconButton(onClick = { actions.share(key) }) {
                Icon(painterResource(R.drawable.ic_share_24dp), stringResource(R.string.share), tint = Color.White)
            }
            if (count > 1) {
                Text(stringResource(R.string.tatrak_viewer_counter, position, count), color = Color.White, fontSize = 15.sp)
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
private fun ImagePage(item: ViewerItem, current: Boolean, actions: ViewerActions, onTap: () -> Unit, dismiss: Dismiss) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // the page on screen gets twice the screen (sharp when zoomed); the preloaded neighbours
        // only the screen, a quarter of the pixels; the state keeps the smaller one meanwhile
        val screenPx = maxOf(constraints.maxWidth, constraints.maxHeight)
        val maxPx = (if (current) screenPx * 2 else screenPx).coerceAtMost(MAX_DECODE_PX)
        var failed by remember(item.key) { mutableStateOf(false) }
        val preview = remember(item.key) { actions.preview(item.key) }
        val image by produceState<ViewerImage?>(null, item.key, maxPx) {
            val decoded = actions.image(item.key, maxPx)
            if (decoded != null || value == null) value = decoded
            failed = value == null
        }
        val loaded = image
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
                            (loaded.drawable as? Animatable)?.let { if (current) it.start() else it.stop() }
                        },
                        onRelease = { view -> ((view.drawable) as? Animatable)?.stop() },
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
) {
    // Sample autoplay only on entry. Leaving disposes the player and resets this visit's error.
    var failed by rememberSaveable(current) { mutableIntStateOf(0) }
    var started by remember(current) { mutableStateOf(current && (autoplay || failed != 0)) }
    if (started && failed == 0) {
        VideoSurface(item, current, chrome, actions, onTap, dismiss) { failed = it }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxPx = maxOf(constraints.maxWidth, constraints.maxHeight).coerceAtMost(MAX_DECODE_PX)
        Gestures(zoomable = false, current = current, onTap = onTap, dismiss = dismiss) {
            if (started) {
                LoadFailed(failed) { actions.openWith(item.key) }
            } else {
                val poster by produceState<ViewerImage?>(null, item.key) { value = actions.image(item.key, maxPx) }
                (poster as? ViewerImage.Still)?.let {
                    Image(
                        remember(it) { it.bitmap.asImageBitmap() },
                        null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                PlayButton(Modifier.align(Alignment.Center)) { if (current) started = true }
            }
        }
    }
}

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
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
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
    actions: ViewerActions,
    onTap: () -> Unit,
    dismiss: Dismiss,
    onFailed: (Int) -> Unit,
) {
    val context = LocalContext.current
    val session = remember(item.key) { VideoSession(context) }
    var prepared by remember { mutableStateOf(false) }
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

                                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                            }
                    }
                },
                // as VideoView did, the screen stays on while the video plays
                update = { it.keepScreenOn = playing },
                // the video's aspect ratio, as large as the page allows
                modifier = Modifier.fillMaxSize().wrapContentSize().let { if (aspect > 0f) it.aspectRatio(aspect) else it },
            )
        },
    ) {
        AnimatedVisibility(
            chrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 60.dp),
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
            Icon(
                painterResource(if (playing) R.drawable.ic_pause_24dp else R.drawable.ic_play_arrow_24dp),
                stringResource(if (playing) R.string.tatrak_viewer_pause else R.string.tatrak_viewer_play),
                tint = Color.White,
            )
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
 * so the pager turns the page; a pan that reaches the edge midway stops there.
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
    LaunchedEffect(current) {
        if (!current) {
            zoomAnimation?.cancel()
            scale = 1f
            offset = Offset.Zero
        }
    }
    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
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
                            val fromScale = scale
                            val fromOffset = offset
                            val toScale = if (scale > FIT_SCALE) 1f else DOUBLE_TAP_SCALE
                            // keep the tapped point under the finger
                            val q = (p - center - fromOffset) / fromScale
                            val toOffset = clamp(p - center - q * toScale, toScale)
                            zoomAnimation?.cancel()
                            zoomAnimation = scope.launch {
                                animate(0f, 1f) { f, _ ->
                                    scale = lerp(fromScale, toScale, f)
                                    offset = lerp(fromOffset, toOffset, f)
                                }
                            }
                        },
                )
            }
            .pointerInput(zoomable) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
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
                                        val center = Offset(size.width / 2f, size.height / 2f)
                                        val centroid = event.calculateCentroid(useCurrent = true)
                                        val newScale = (scale * zoom).coerceIn(1f, MAX_SCALE)
                                        val q = (centroid - center - offset) / scale
                                        offset = clamp(centroid - center - q * newScale + pan, newScale)
                                        scale = newScale
                                        panned = true
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                                Mode.DISMISS -> {
                                    event.changes.firstOrNull()?.let {
                                        dismiss.drag(it.positionChange().y)
                                        it.consume()
                                    }
                                }
                                else -> {
                                    travel += event.changes.first().positionChange()
                                    if (travel.getDistance() > slop) {
                                        mode = if (abs(travel.y) > abs(travel.x)) Mode.DISMISS else Mode.PASS
                                    }
                                }
                            }
                        }
                    } finally {
                        // a drag cut short (playback failed mid-drag) puts the page back and never closes it
                        if (mode == Mode.DISMISS) if (lifted) dismiss.release() else dismiss.cancel()
                    }
                    if (scale < FIT_SCALE) {
                        scale = 1f
                        offset = Offset.Zero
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

private const val DISMISS_FRACTION = 0.18f
private const val DOUBLE_TAP_SCALE = 2.5f
/** At or below this the page counts as fitted: one finger turns pages, a double tap may jump, a lift snaps to 1x. */
private const val FIT_SCALE = 1.05f
private const val MAX_SCALE = 5f
private const val MAX_DECODE_PX = 4096
private const val SKIP_MS = 10_000
