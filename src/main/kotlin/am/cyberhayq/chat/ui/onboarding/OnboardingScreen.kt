package am.cyberhayq.chat.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.siacs.conversations.R
import kotlinx.coroutines.launch

/** [onFinish]: Skip, or the last page's button. Back leaves the first page to the activity. */
@Composable
fun OnboardingScreen(tour: OnboardingTour, onFinish: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val pager = rememberPagerState { tour.pages.size }
    val scope = rememberCoroutineScope()
    // the page this screen was built anew on (night chosen, the process gone): its scene has played, so it rests
    val settled = rememberSaveable { mutableIntStateOf(-1) }
    val rested = remember { mutableIntStateOf(settled.intValue) }
    LaunchedEffect(pager.settledPage) {
        if (rested.intValue != pager.settledPage) rested.intValue = -1
        settled.intValue = pager.settledPage
    }
    BackHandler(enabled = pager.currentPage > 0) {
        scope.launch { pager.animateScrollToPage((pager.settledPage - 1).coerceAtLeast(0)) }
    }
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            TextButton(onClick = onFinish, modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.skip))
            }
            if (tour == OnboardingTour.EXISTING || tour == OnboardingTour.CHOICES) {
                // without it the full screen could be taken for a logout
                Text(stringResource(R.string.tatrak_onboarding), fontSize = 15.sp, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
            }
            HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f)) { index ->
                Page(tour.pages[index], playing = pager.settledPage == index, rests = rested.intValue == index)
            }
            Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(tour.pages.size) {
                    Box(Modifier.size(8.dp).background(if (it == pager.currentPage) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.3f), CircleShape))
                }
            }
            Button(
                onClick = {
                    // the settled page, not the one scrolled to: a second tap during the scroll goes to the same page
                    val page = pager.settledPage
                    val last = tour.pages.lastIndex
                    // not while the last page scrolls away after Back
                    if (page == last && !pager.isScrollInProgress) onFinish()
                    else scope.launch { pager.animateScrollToPage((page + 1).coerceAtMost(last)) }
                },
                modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp).widthIn(max = 480.dp).fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        when {
                            pager.currentPage < tour.pages.lastIndex -> R.string.next
                            tour == OnboardingTour.NEW -> R.string.tatrak_onboarding_start
                            else -> R.string.done
                        }
                    )
                )
            }
        }
    }
}

/** The scene plays once each time its page settles, its choice again at every tap, and rests on the last frame ([rests]: at once). */
@Composable
private fun Page(page: OnboardingPage, playing: Boolean, rests: Boolean) {
    val progress = remember { Animatable(if (rests) 1f else 0f) }
    var taps by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing, taps) {
        if (!playing) taps = 0
        val from = if (taps > 0) page.choiceFrom else if (playing && rests) 1f else 0f
        progress.snapTo(from)
        if (playing) progress.animateTo(1f, tween((page.sceneMs * (1f - from)).toInt(), easing = LinearEasing))
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            OnboardingScene(page, { progress.value }, Modifier.fillMaxWidth().weight(1f))
            Column(
                // a long text in a large font takes room from the scene before it scrolls
                Modifier.heightIn(min = height * 0.4f, max = height * 0.6f).widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(page.title),
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().semantics { heading() },
                )
                Text(
                    stringResource(page.text),
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                when (page) {
                    OnboardingPage.LOOKS -> LooksChoice { taps++ }
                    OnboardingPage.REPLY -> ReplyChoice { taps++ }
                    OnboardingPage.ORDER -> ChatSwipeChoice { taps++ }
                    else -> Unit
                }
            }
        }
    }
}
