package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private class HomeList(val label: String, val place: Place) { val scroll = LazyListState() }

@Stable
class HomeScreen : Screen {
    override val key = "home"
    private val lists = listOf(HomeList("For you", Site.forYou), HomeList("Following", Site.following))
    private val pager = PagerState { lists.size }
    override val place get() = lists[pager.settledPage].place

    override suspend fun top(app: App) {
        val live = app.live ?: return
        val list = lists[pager.currentPage]
        val listing = live.feeds.follow(list.place.list)
        if (listing.waiting.isNotEmpty()) live.feeds.show(listing)
        glide(list.scroll)
    }

    /** A long way up is jumped, so it always takes the same short time. */
    private suspend fun glide(scroll: LazyListState) {
        if (scroll.firstVisibleItemIndex > 8) scroll.scrollToItem(8)
        scroll.animateScrollToItem(0)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
        val top = status + BarHeight + TabsHeight
        val swipe = remember(app) { DrawerSwipe(app) }
        Box(Modifier.fillMaxSize().nestedScroll(swipe)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { page ->
                val list = lists[page]
                val listing = live.feeds.follow(list.place.list)
                val seen by remember { derivedStateOf { pager.currentPage == page || pager.isScrollInProgress } }
                Page(app, live, list, listing, seen, PaddingValues(top = top, bottom = bottom))
            }
            Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * (BarHeight + TabsHeight).toPx() }.background(colors.page).statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Open menu", role = Role.Button) { app.menu() }.semantics { contentDescription = "Menu" }, Alignment.Center) {
                        Avatar(live.account.self?.avatar.orEmpty(), 32.dp)
                    }
                    Box(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null) { scope.launch { top(app) } }, Alignment.Center) { Icon(Icons.XLogo, colors.strong, size = 27.dp, label = "X") }
                    Tap(Icons.PersonAdd, "Find people") { app.reveal(Place("/i/connect_people"), "Connect") }
                }
                Tabs(app, scope)
            }
            Waiting(app, live, status)
        }
    }

    @Composable
    private fun Tabs(app: App, scope: CoroutineScope) {
        val edge = colors.divider
        val mark = colors.strong
        Row(Modifier.fillMaxWidth().height(TabsHeight).drawBehind {
            drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f))
            val width = (size.width - 64.dp.toPx()) / lists.size
            val at = 8.dp.toPx() + (pager.currentPage + pager.currentPageOffsetFraction) * width
            drawRoundRect(mark, Offset(at, size.height - 2.dp.toPx()), Size(width, 2.dp.toPx()))
        }.padding(start = 8.dp, end = 4.dp)) {
            lists.forEachIndexed { index, list ->
                val chosen = pager.currentPage == index
                Row(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) {
                    scope.launch { if (chosen) top(app) else pager.animateScrollToPage(index) }
                }.semantics { selected = chosen }, Arrangement.Center, Alignment.CenterVertically) {
                    Label(list.label, size = 16, color = if (chosen) colors.strong else colors.quiet, weight = FontWeight.Bold, lines = 1)
                }
            }
            Tap(Icons.Plus, "Manage timelines", Modifier.width(52.dp), colors.quiet, 20.dp) { app.reveal(Site.forYou, "Timelines") }
        }
    }

    @Composable
    private fun Page(app: App, live: Live, list: HomeList, listing: Listing, seen: Boolean, padding: PaddingValues) {
        val scope = rememberCoroutineScope()
        val pull = remember(live) { Pull(scope) { live.actions.refresh(listing, list.place) } }
        val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
        val ringTop = padding.calculateTopPadding()
        Box(Modifier.fillMaxSize().nestedScroll(pull)) {
            Box(Modifier.fillMaxWidth().padding(top = ringTop + 12.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }, Alignment.TopCenter) {
                if (pulled) Ring()
            }
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }) {
                when {
                    listing.rows.isNotEmpty() -> Timeline(app, live, listing, list.scroll, list.place, padding)
                    !listing.known || listing.loading -> if (seen) Bones(Modifier.padding(padding))
                    listing.problem.isNotEmpty() -> Blank("Something went wrong", "X did not answer in a way this app understands.", Modifier.padding(padding), "Try again") { pull.run() }
                    else -> Blank("Nothing here yet", "Posts will show here as people post.", Modifier.padding(padding), "Refresh") { pull.run() }
                }
            }
        }
    }

    /** New posts wait behind this pill, so the page never moves by itself. */
    @Composable
    private fun BoxScope.Waiting(app: App, live: Live, status: androidx.compose.ui.unit.Dp) {
        val list = lists[pager.currentPage]
        val listing = live.feeds.follow(list.place.list)
        val away by remember(list) { derivedStateOf { list.scroll.firstVisibleItemIndex > 0 } }
        val shown = remember { Animatable(0f) }
        val visible = listing.waiting.isNotEmpty()
        LaunchedEffect(visible, away) { shown.animateTo(if (visible) 1f else 0f, Motion.rise()) }
        if (shown.value == 0f && !visible) return
        val scope = rememberCoroutineScope()
        val faces = remember(listing.waiting) { listing.waiting.mapNotNull { it.post?.author?.avatar }.distinct().take(3) }
        Row(Modifier.align(Alignment.TopCenter).padding(top = status + 8.dp).graphicsLayer {
            translationY = (1f - app.bars.level) * (BarHeight + TabsHeight).toPx() - (1f - shown.value) * 80.dp.toPx()
            alpha = shown.value
        }.shadow(6.dp, CircleShape).clip(CircleShape).background(colors.action).clickable(onClickLabel = "Show new posts", role = Role.Button) {
            scope.launch { live.feeds.show(listing); app.bars.show(); glide(list.scroll) }
        }.semantics { contentDescription = "New posts" }.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.ArrowUp, colors.onAction, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) { for (face in faces) Avatar(face, 26.dp, Modifier.border(1.5.dp, colors.action, CircleShape)) }
        }
    }
}

/** Swiping right on the first tab pulls the menu in, since there is no page further left. */
private class DrawerSwipe(private val app: App) : NestedScrollConnection {
    private var pulling = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (!pulling) return Offset.Zero
        app.dragMenu(available.x)
        return available
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.x <= 0f) return Offset.Zero
        pulling = true
        app.dragMenu(available.x)
        return Offset(available.x, 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!pulling) return Velocity.Zero
        pulling = false
        app.settleMenu(available.x)
        return available
    }
}

/** Pull down at the top of a list to run [refresh]. */
@Stable
class Pull(private val scope: CoroutineScope, private val refresh: suspend () -> Unit) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
        private set
    private var running = false
    private var motion: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (running || offset <= 0f || available.y >= 0f) return Offset.Zero
        val used = maxOf(available.y, -offset)
        move(used)
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (running || available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        move(available.y * .45f)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (running || offset <= 0f) return Velocity.Zero
        if (offset > THRESHOLD) run() else glide(0f)
        return available
    }

    fun run() {
        if (running) return
        running = true
        scope.launch {
            try {
                glide(THRESHOLD)
                refresh()
            } finally {
                running = false
                glide(0f)
            }
        }
    }

    private fun move(by: Float) {
        motion?.cancel()
        offset = (offset + by).coerceIn(0f, THRESHOLD * 2)
    }

    private fun glide(to: Float) {
        motion?.cancel()
        motion = scope.launch { animate(offset, to, animationSpec = Motion.quick()) { value, _ -> offset = value } }
    }

    private companion object { const val THRESHOLD = 150f }
}
