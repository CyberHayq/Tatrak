package am.cyberhayq.chat.ui.chatlist

import am.cyberhayq.chat.activity.ActivityStore
import am.cyberhayq.chat.ui.chat.SwipeBackLayout
import am.cyberhayq.chat.ui.common.EmptyText
import am.cyberhayq.chat.ui.common.ScrollToTopOn
import am.cyberhayq.chat.ui.common.TatrakScaffold
import am.cyberhayq.chat.ui.common.TatrakTopBar
import am.cyberhayq.chat.ui.common.listBottom
import am.cyberhayq.chat.ui.common.listPadding
import am.cyberhayq.chat.ui.theme.BarBackdrop
import am.cyberhayq.chat.ui.theme.LocalFloatingBars
import am.cyberhayq.chat.ui.theme.LocalGlassBars
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.siacs.conversations.R
import kotlinx.coroutines.launch

data class ActivityItem(
    val entry: ActivityStore.Entry,
    val account: String,
    val avatar: Bitmap?,
    val canAct: Boolean,
    val inRoster: Boolean = false,
    val joining: Boolean = false,
    @StringRes val error: Int? = null,
    val avatarPending: Boolean = false,
)

private enum class ActivityFilter(@StringRes val title: Int) {
    ALL(R.string.tatrak_tab_all),
    INVITATIONS(R.string.tatrak_activity_invitations),
    REQUESTS(R.string.tatrak_activity_contact_requests),
    ACCOUNTS(R.string.tatrak_activity_accounts),
}

/** With a [dock] it is a main tab: no back button and no swipe back of its own, [scrollToTop] from a tap on the current tab. */
@Composable
internal fun ActivityFeedScreen(
    connections: List<AccountConnection>,
    loaded: Boolean,
    onBack: () -> Unit,
    onAccount: (String) -> Unit,
    entries: List<ActivityItem> = emptyList(),
    onAccept: (ActivityStore.Entry) -> Unit = {},
    onReject: (ActivityStore.Entry) -> Unit = {},
    onDismiss: (ActivityStore.Entry) -> Unit = {},
    dock: (@Composable (BarBackdrop?) -> Unit)? = null,
    scrollToTop: Int = 0,
) {
    if (dock == null) BackHandler(onBack = onBack)
    val pager = rememberPagerState { ActivityFilter.entries.size }
    val strip = rememberScrollState()
    val onStrip = remember { booleanArrayOf(false) }
    // a main tab: the tabs' swipe only past the first and the last filter, and not while the strip can scroll under the finger
    SwipeGate { forward ->
        dock != null && !(if (forward) pager.canScrollForward else pager.canScrollBackward) &&
            !(onStrip[0] && if (forward) strip.canScrollForward else strip.canScrollBackward)
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current.density
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val sideInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val tabFill = if (LocalFloatingBars.current || LocalGlassBars.current) Color.Transparent else MaterialTheme.colorScheme.surface
    TatrakScaffold(
        topBar = { TatrakTopBar(stringResource(R.string.tatrak_activity_title), if (dock == null) onBack else null) },
        bottomBar = dock,
        // without a dock drawn in place of the chat list or Profile, so no SwipeBackLayout is around it: the swipe back is its own
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).claimHorizontalDrag(
            canClaim = { dx ->
                // right to left, the next page is on the left
                dock == null && dx > 0 && !(if (rtl) pager.canScrollForward else pager.canScrollBackward) &&
                    !(onStrip[0] && if (rtl) strip.canScrollForward else strip.canScrollBackward)
            },
            onEnd = { velocity, dx -> if (SwipeBackLayout.shouldFinish(dx, velocity * density, view.width)) onBack() },
            // the system's edge back took the finger and goes back itself
            onCancel = {},
        ),
        tabs = {
            PrimaryScrollableTabRow(
                selectedTabIndex = pager.currentPage,
                modifier = Modifier.windowInsetsPadding(sideInsets).trackTouch(onStrip),
                scrollState = strip,
                containerColor = tabFill,
                edgePadding = 0.dp,
                divider = {},
            ) {
                ActivityFilter.entries.forEach { tab ->
                    Tab(
                        selected = tab.ordinal == pager.currentPage,
                        onClick = { scope.launch { pager.animateScrollToPage(tab.ordinal) } },
                        text = { Text(stringResource(tab.title), maxLines = 1) },
                        selectedContentColor = MaterialTheme.colorScheme.primary,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    ) { top ->
        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f).windowInsetsPadding(sideInsets),
            key = { ActivityFilter.entries[it] },
        ) { page ->
            val filter = ActivityFilter.entries[page]
            val list = rememberLazyListState()
            ScrollToTopOn(scrollToTop, list)
            val events = remember(entries, filter) {
                when (filter) {
                    ActivityFilter.ALL -> entries
                    ActivityFilter.INVITATIONS -> entries.filter { it.entry.invite() }
                    ActivityFilter.REQUESTS -> entries.filterNot { it.entry.invite() }
                    ActivityFilter.ACCOUNTS -> emptyList()
                }
            }
            val accounts = if (filter == ActivityFilter.ALL || filter == ActivityFilter.ACCOUNTS) connections else emptyList()
            if (loaded && events.isEmpty() && accounts.isEmpty()) {
                EmptyText(
                    stringResource(R.string.tatrak_activity_empty),
                    Modifier.fillMaxSize().padding(top = top).listBottom(),
                )
            } else LazyColumn(
                modifier = Modifier.fillMaxSize().listBottom(),
                state = list,
                contentPadding = listPadding(top),
            ) {
                items(events, key = { it.entry.token() }) { item ->
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        ActivityRow(item, onAccept, onReject, onDismiss)
                    }
                    HorizontalDivider()
                }
                items(accounts, key = { it.uuid }) { connection ->
                    AccountConnectionRow(connection, onAccount)
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(
    item: ActivityItem,
    onAccept: (ActivityStore.Entry) -> Unit,
    onReject: (ActivityStore.Entry) -> Unit,
    onDismiss: (ActivityStore.Entry) -> Unit,
) {
    val entry = item.entry
    val context = LocalContext.current
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (item.avatar != null) {
            ChatAvatar(item.avatar, online = false, size = 40.dp)
        } else {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(entry.author().toString().take(1).uppercase())
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (entry.invite()) R.string.tatrak_activity_invitation else R.string.tatrak_activity_contact_request),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(styledAddress(context, entry.author()))
            if (entry.invite()) {
                Text(styledAddress(context, entry.address()))
                if (entry.source() != null) {
                    Text(
                        stringResource(R.string.tatrak_activity_room_source),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (!entry.note().isNullOrEmpty()) Text(entry.note())
            if (item.account.isNotEmpty()) Text(item.account, style = MaterialTheme.typography.bodySmall)
            if (!entry.invite() && !item.canAct) {
                Text(stringResource(R.string.tatrak_activity_wait_subscription), style = MaterialTheme.typography.bodySmall)
            }
            if (item.joining) {
                Text(stringResource(R.string.joining_conference), style = MaterialTheme.typography.bodySmall)
            } else {
                item.error?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                Row {
                    val accept = when {
                        entry.invite() -> R.string.join
                        item.inRoster -> R.string.allow
                        else -> R.string.add_back
                    }
                    TextButton({ onAccept(entry) }, enabled = item.canAct) { Text(stringResource(accept)) }
                    if (entry.invite() || !item.canAct) {
                        TextButton({ onDismiss(entry) }) { Text(stringResource(R.string.tatrak_activity_dismiss)) }
                    } else {
                        TextButton({ onReject(entry) }) { Text(stringResource(R.string.reject_request)) }
                    }
                }
            }
        }
    }
}
