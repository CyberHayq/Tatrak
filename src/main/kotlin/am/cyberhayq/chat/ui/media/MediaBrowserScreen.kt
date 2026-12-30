package am.cyberhayq.chat.ui.media

import am.cyberhayq.chat.ui.chat.BlockSwipeBack
import am.cyberhayq.chat.ui.chatlist.SwipeGate
import am.cyberhayq.chat.ui.common.BarFade
import am.cyberhayq.chat.ui.common.ChangeFade
import am.cyberhayq.chat.ui.common.EmptyText
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.listBottom
import am.cyberhayq.chat.ui.common.listPadding
import am.cyberhayq.chat.ui.theme.BarBackdrop
import androidx.activity.compose.BackHandler
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import am.cyberhayq.chat.ui.common.MenuEntry
import am.cyberhayq.chat.ui.common.changeProgress
import am.cyberhayq.chat.ui.common.mediaPlace
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Telegram's shared-media tabs; the legacy filter types map onto them. */
enum class MediaTab(@StringRes val label: Int) {
    MEDIA(R.string.tatrak_media_tab_media),
    FILES(R.string.tatrak_media_tab_files),
    AUDIO(R.string.tatrak_media_tab_audio),
}

@Immutable
data class MediaItem(
    /** Attachment uuid. */
    val key: String,
    val tab: MediaTab,
    val name: String,
    /** Size and date, for the file and audio lists. */
    val details: String,
    @DrawableRes val icon: Int,
    val video: Boolean = false,
    /** Whether a preview can be drawn; otherwise [icon] is shown. */
    val thumbnail: Boolean = false,
)

@Immutable
data class MediaState(
    val items: List<MediaItem> = emptyList(),
    val loaded: Boolean = false,
    /** The files of every chat, not of one. */
    val allChats: Boolean = false,
    /** The chat list's Media tab: the account the files are of (null: all accounts). */
    val account: String? = null,
)

interface MediaActions {
    fun back()

    fun open(key: String)

    fun share(keys: Set<String>)

    fun save(keys: Set<String>)

    fun delete(keys: Set<String>)

    /** Some of [keys] live in the app's private storage, so "save" can copy them out. */
    fun canSave(keys: Set<String>): Boolean

    /** A square preview of about [sizePx], or null; may be slow, called off the main thread. */
    suspend fun thumbnail(key: String, sizePx: Int): Bitmap?

    /** The same preview if it is in memory already, for the first frame. */
    fun cachedThumbnail(key: String, sizePx: Int): Bitmap? = null
}

/**
 * Shared media of a chat: photo / video grid, file list and audio list, with multi-select. With a [dock] it is the chat
 * list's Media tab: no back arrow, and Back first clears a selection.
 */
@Composable
fun MediaBrowserScreen(
    state: MediaState,
    actions: MediaActions,
    modifier: Modifier = Modifier,
    dock: (@Composable (BarBackdrop?) -> Unit)? = null,
) {
    val pager = rememberPagerState { MediaTab.entries.size }
    var selection by rememberSaveable { mutableStateOf(emptySet<String>()) }
    // the main tabs' swipe only past the first and the last media tab, and never while files are selected
    SwipeGate { forward -> selection.isEmpty() && !(if (forward) pager.canScrollForward else pager.canScrollBackward) }
    // the selection bar keeps its files while it fades out
    val lastSelected = remember { arrayOf(selection) }
    if (selection.isNotEmpty()) lastSelected[0] = selection
    val selected = lastSelected[0]
    BlockSwipeBack(selection.isNotEmpty())
    // the Activity's own Back finishes it, as before; a tab's Back would otherwise go to Chats with the files still selected
    BackHandler(dock != null && selection.isNotEmpty()) { selection = emptySet() }
    // drop keys of deleted files; only once loaded, as a recreated screen starts empty
    val present = remember(state.items) { state.items.mapTo(HashSet()) { it.key } }
    LaunchedEffect(present, state.loaded) { if (state.loaded && !present.containsAll(selection)) selection = selection.intersect(present) }
    val byTab = remember(state.items) { state.items.groupBy { it.tab } }
    val toggle: (String) -> Unit = { key -> selection = if (key in selection) selection - key else selection + key }
    val open: (String) -> Unit = { key -> if (selection.isEmpty()) actions.open(key) else toggle(key) }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        // floating: the tabs sit in their own pill, which draws the fill; glass bars: on the bars' glass
        val floating = LocalFloatingBars.current
        val tabFill = if (floating || LocalGlassBars.current) Color.Transparent else MaterialTheme.colorScheme.surface
        TatrakScaffold(
            topBar = {
                BarFade(selection.isEmpty()) { none ->
                    if (none) TatrakTopBar(title = stringResource(if (state.allChats) R.string.tatrak_media_tab_media else R.string.media_browser), onBack = if (dock == null) actions::back else null)
                    else SelectionBar(selected, byTab[MediaTab.entries[pager.currentPage]].orEmpty(), actions) { selection = it }
                }
            },
            bottomBar = dock,
            modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
            tabs = {
                PagerTabs(MediaTab.entries.map { it.label }, pager, tabFill, MaterialTheme.colorScheme.onSurfaceVariant) { if (!floating) HorizontalDivider() }
            },
        ) { top ->
            // swipes between the tabs as the Calls screen's pager
            HorizontalPager(state = pager, beyondViewportPageCount = 0, key = { MediaTab.entries[it] }) { page ->
                val tab = MediaTab.entries[page]
                val shown = byTab[tab].orEmpty()
                if (state.loaded && shown.isEmpty()) {
                    EmptyText(stringResource(R.string.tatrak_media_empty), Modifier.fillMaxSize().padding(listPadding(top)))
                } else {
                    MediaList(
                        tab,
                        shown,
                        actions::thumbnail,
                        actions::cachedThumbnail,
                        open,
                        Modifier.listBottom(),
                        listPadding(top),
                        selection,
                        toggle,
                    )
                }
            }
        }
    }
}

/** The tabs over [pager]'s pages; a tap scrolls it there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PagerTabs(labels: List<Int>, pager: PagerState, fill: Color, muted: Color, divider: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    PrimaryTabRow(selectedTabIndex = pager.currentPage, containerColor = fill, divider = divider) {
        labels.forEachIndexed { index, label ->
            Tab(
                selected = index == pager.currentPage,
                onClick = { scope.launch { pager.animateScrollToPage(index) } },
                text = { Text(stringResource(label)) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = muted,
            )
        }
    }
}

/** [items] of [tab]: the photo and video grid, or the file rows. Without [onLongClick] nothing is selected. */
@Composable
internal fun MediaList(
    tab: MediaTab,
    items: List<MediaItem>,
    thumbnail: suspend (key: String, sizePx: Int) -> Bitmap?,
    cached: (key: String, sizePx: Int) -> Bitmap?,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    pad: PaddingValues = PaddingValues(),
    selection: Set<String> = emptySet(),
    onLongClick: ((String) -> Unit)? = null,
) {
    if (tab == MediaTab.MEDIA) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(GRID_COLUMNS),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = modifier.fillMaxSize(),
            contentPadding = pad,
        ) {
            items(items, key = { it.key }) { item ->
                GridCell(item, item.key in selection, thumbnail, cached, { onClick(item.key) }, onLongClick?.let { { it(item.key) } })
            }
        }
    } else {
        LazyColumn(modifier.fillMaxSize(), contentPadding = pad) {
            items(items, key = { it.key }) { item ->
                FileRow(item, item.key in selection, { onClick(item.key) }, onLongClick?.let { { it(item.key) } })
            }
        }
    }
}

@Composable
private fun SelectionBar(
    selection: Set<String>,
    shown: List<MediaItem>,
    actions: MediaActions,
    onSelection: (Set<String>) -> Unit,
) {
    val canSave = remember(selection) { actions.canSave(selection) }
    TatrakTopBar(
        title = selection.size.toString(),
        onBack = { onSelection(emptySet()) },
        navigationIcon = R.drawable.ic_close_24dp,
        selection = true,
        menu = listOf(MenuEntry(stringResource(R.string.select_all)) { onSelection(selection + shown.map { it.key }) }),
    ) {
        IconButton(onClick = {
            actions.share(selection)
            onSelection(emptySet())
        }) {
            Icon(painterResource(R.drawable.ic_share_24dp), stringResource(R.string.share))
        }
        if (canSave) {
            IconButton(onClick = {
                actions.save(selection)
                onSelection(emptySet())
            }) {
                Icon(painterResource(R.drawable.ic_save_24dp), stringResource(R.string.save))
            }
        }
        IconButton(onClick = {
            actions.delete(selection)
        }) {
            Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.delete))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCell(
    item: MediaItem,
    selected: Boolean,
    thumbnail: suspend (key: String, sizePx: Int) -> Bitmap?,
    cached: (key: String, sizePx: Int) -> Bitmap?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val px = with(LocalDensity.current) { GRID_THUMBNAIL_DP.dp.toPx().roundToInt() }
    val bitmap by
        produceState(remember { if (item.thumbnail) cached(item.key, px) else null }, item.key, item.thumbnail) {
            value = if (item.thumbnail) thumbnail(item.key, px) else null
        }
    val inset = changeProgress(selected, SELECT_MS)
    Box(
        Modifier.aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                remember(image) { image.asImageBitmap() },
                null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1f - 20.dp.toPx() / size.width * inset()
                        scaleY = scaleX
                    }
                    .mediaPlace(item.key, image, 0.dp),
            )
        } else {
            Icon(
                painterResource(item.icon),
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(40.dp),
            )
        }
        Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) { ChangeFade(selected, SELECT_MS) { if (it) Check() } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(item: MediaItem, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    val tint = changeProgress(selected, SELECT_MS)
    val primary = MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .drawBehind { drawRect(primary, alpha = 0.12f * tint()) }
                .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Box(
            Modifier.size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(item.icon), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
            Box(Modifier.align(Alignment.BottomEnd)) { ChangeFade(selected, SELECT_MS) { if (it) Check() } }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) // the real extension stays in view
            Spacer(Modifier.height(2.dp))
            Text(item.details, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
    HorizontalDivider(Modifier.padding(start = 78.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Check() {
    Icon(
        painterResource(R.drawable.ic_check_circle_24dp),
        null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surface).size(22.dp),
    )
}

const val GRID_COLUMNS = 3
/** Telegram's `CheckBoxBase` and `SharedPhotoVideoCell2`. */
private const val SELECT_MS = 200
private const val GRID_THUMBNAIL_DP = 140
