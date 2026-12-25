package applet

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class HomeList(val label: String, val place: Place) { val scroll = LazyListState() }

/** The names on Home's tabs after X's own two, in X's order. They are kept on this phone for each account, so Home starts with them. */
@Stable
class Pins(context: Context) {
    private val store = context.getSharedPreferences("home", Context.MODE_PRIVATE)
    private var key = ""
    var tabs by mutableStateOf(emptyList<String>())
        private set

    // They used to be kept without saying whose they are.
    init { if ("tabs" in store) store.edit().remove("tabs").apply() }

    fun open(owner: String) {
        key = ownerKey(owner)
        tabs = store.getString(key, "").orEmpty().lines().filter { it.isNotEmpty() }
    }

    fun forget() { key = ""; tabs = emptyList() }

    fun keep(next: List<String>) {
        if (next == tabs || key.isEmpty()) return
        tabs = next
        store.edit().putString(key, next.joinToString("\n")).apply()
    }
}

@Stable
class HomeScreen(private val pins: Pins) : Screen {
    override val key = "home"
    private val own = listOf(HomeList("For you", Site.forYou), HomeList("Following", Site.following))
    /** Every pinned topic or list keeps its place in its own list. */
    private val pinned = HashMap<String, HomeList>()
    private val lists by derivedStateOf { own + pins.tabs.map { tab -> pinned.getOrPut(tab) { HomeList(tab, Site.pinned(tab)) } } }
    private val pager = PagerState { lists.size }
    private val current get() = lists.getOrElse(pager.currentPage) { own[0] }
    override val place get() = lists.getOrElse(pager.settledPage) { own[0] }.place

    override suspend fun top(app: App) {
        val live = app.live ?: return
        val list = current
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
        val tabs = live.feeds.info("tabs").value
        LaunchedEffect(tabs) {
            val next = tabs?.getJSONArray("pins")?.let { names -> List(names.length()) { names.getString(it) } } ?: return@LaunchedEffect
            pins.keep(next)
            for (gone in pinned.keys - next.toSet()) pinned.remove(gone)?.let { live.feeds.forget(it.place.list) }
        }
        LaunchedEffect(pager.targetPage) { lists.getOrNull(pager.targetPage)?.let { app.bars.over(it.scroll) } }
        Box(Modifier.fillMaxSize().nestedScroll(swipe)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { lists[it].place.list }) { page ->
                val list = lists[page]
                val listing = live.feeds.follow(list.place.list)
                val seen by remember(page) { derivedStateOf { pager.currentPage == page || pager.isScrollInProgress } }
                Page(app, live, list, listing, seen, PaddingValues(top = top, bottom = bottom))
            }
            Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * (BarHeight + TabsHeight).toPx() }.background(colors.page).statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MenuButton(app, live)
                    Box(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null) { scope.launch { top(app) } }, Alignment.Center) { Icon(Icons.XLogo, colors.strong, size = 27.dp, label = "X") }
                    Tap(Icons.PersonAdd, "Find people") { app.suggestions() }
                }
                Tabs(app, scope)
            }
            Waiting(app, live, status)
        }
    }

    @Composable
    private fun Tabs(app: App, scope: CoroutineScope) {
        val edge = colors.divider
        Row(Modifier.fillMaxWidth().height(TabsHeight).drawBehind { drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f)) }) {
            Box(Modifier.weight(1f)) {
                WordTabs(lists.map { it.label }, pager) { index -> scope.launch { if (index == pager.currentPage) top(app) else pager.turn(index) } }
            }
            Tap(Icons.Plus, "Manage timelines", tint = colors.quiet, size = 20.dp) { app.timelines() }
        }
    }

    @Composable
    private fun Page(app: App, live: Live, list: HomeList, listing: Listing, seen: Boolean, padding: PaddingValues) {
        val scope = rememberCoroutineScope()
        val pull = remember(live, listing) {
            // Only X's own two tabs read their list again when they are pressed.
            Pull(scope) { if (!(if (list in own) live.actions.refresh(listing, list.place) else live.reload(list.place)) && listing.rows.isNotEmpty()) app.tell("Couldn’t load new posts") }
        }
        var late by remember(listing) { mutableStateOf(false) }
        LaunchedEffect(listing.known, late) { if (listing.known) late = false else if (!late) { delay(20_000); late = true } }
        val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
        val ringTop = padding.calculateTopPadding()
        Box(Modifier.fillMaxSize().nestedScroll(pull)) {
            Box(Modifier.fillMaxWidth().padding(top = ringTop + 12.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }, Alignment.TopCenter) {
                if (pulled) Ring()
            }
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }) {
                when {
                    listing.rows.isNotEmpty() -> Timeline(app, live, listing, list.scroll, list.place, padding)
                    listing.problem.isNotEmpty() || late -> Blank("Something went wrong", "X did not answer in a way this app understands.", Modifier.padding(padding), "Try again") { late = false; pull.run() }
                    !listing.known || listing.loading -> if (seen) Bones(Modifier.padding(padding))
                    else -> Blank("Nothing here yet", "Posts will show here as people post.", Modifier.padding(padding), "Refresh") { pull.run() }
                }
            }
        }
    }

    /** New posts wait behind this pill, so the page never moves by itself. */
    @Composable
    private fun BoxScope.Waiting(app: App, live: Live, status: androidx.compose.ui.unit.Dp) {
        val list = current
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
class DrawerSwipe(private val app: App) : NestedScrollConnection {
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
