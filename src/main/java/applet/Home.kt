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
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class HomeList(val label: String, val place: Place) { val scroll = LazyListState() }

/** What a Home list showed before the last change the reader saw, and where they were in it. */
private class Before(val list: HomeList, val listing: Listing, val changed: Boolean) {
    val rows = listing.rows
    private val index = list.scroll.firstVisibleItemIndex.coerceAtMost(rows.lastIndex)
    private val offset = if (index == list.scroll.firstVisibleItemIndex) list.scroll.firstVisibleItemScrollOffset else 0

    /** Restore the same key in the current display order, or the next surviving row. */
    suspend fun go(current: List<Entry>, order: FollowingOrder) {
        val now = followingRows(current, order)
        val previous = followingRows(rows, order)
        val places = HashMap<String, Int>().apply { now.forEachIndexed { at, row -> put(row.key, at) } }
        val at = places[previous[index].key]
        if (at != null) return list.scroll.scrollToItem(at, offset)
        list.scroll.scrollToItem(previous.drop(index).firstNotNullOfOrNull { places[it.key] } ?: now.lastIndex.coerceAtLeast(0))
    }
}

/** X supplies the pinned tabs. Each account can choose their order after the two fixed Home tabs. */
@Stable
class Pins(context: Context) {
    private val store = context.getSharedPreferences("home", Context.MODE_PRIVATE)
    private var key = ""
    private var siteTabs by mutableStateOf(emptyList<String>())
    internal val tabOrder = PhoneOrder(context, "tabOrder")
    internal val accountOrder = PhoneOrder(context, "accountOrder")
    val tabs by derivedStateOf { displayOrder(siteTabs, tabOrder.preference) }

    internal var order by mutableStateOf(FollowingOrder.SITE)
        private set
    internal var paused by mutableStateOf(emptyMap<String, Long>())
        private set

    internal fun orderBy(value: FollowingOrder) {
        if (key.isEmpty()) return
        order = value
        store.edit().putString("$key.order", value.name).apply()
    }

    internal fun pause(until: Map<String, Long>) {
        if (key.isEmpty()) return
        val now = System.currentTimeMillis()
        paused = until.filterValues { it > now }
        store.edit().putStringSet("$key.paused", paused.map { "${it.value}:${it.key}" }.toSet()).apply()
    }

    // They used to be kept without saying whose they are.
    init { if ("tabs" in store) store.edit().remove("tabs").apply() }

    fun open(owner: String) {
        key = ownerKey(owner)
        val sort = store.getString("$key.order", null)
        order = FollowingOrder.entries.find { it.name == sort } ?: FollowingOrder.SITE
        val records = store.getStringSet("$key.paused", null).orEmpty()
        paused = activeTopics(records, System.currentTimeMillis())
        if (paused.size != records.size) pause(paused)
        tabOrder.open(key)
        accountOrder.open(key)
        siteTabs = store.getString(key, "").orEmpty().lines().filter { it.isNotEmpty() }
    }

    fun forget() {
        key = ""
        siteTabs = emptyList()
        tabOrder.open("")
        accountOrder.open("")
        order = FollowingOrder.SITE
        paused = emptyMap()
    }

    fun keep(next: List<String>) {
        if (next == siteTabs || key.isEmpty()) return
        siteTabs = next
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
    /** Only the last change can be undone, for a few seconds and as long as the reader stays on that list. */
    private var before by mutableStateOf<Before?>(null)
    /** Counts what was undone, so that a pull from before it no longer moves the list. */
    private var undone = 0

    /** Nothing of the last change is kept from here on. */
    private fun settle() {
        before?.listing?.past = emptyList()
        before = null
    }

    /** Opens on the list that was kept from the last time, and gives its place on the screen, which stays the same once the account is proven. */
    fun lead(list: String) { own.indexOfFirst { it.place.list == list }.let { if (it >= 0) pager.requestScrollToPage(it) } }
    fun reading(list: String) = (own.find { it.place.list == list } ?: own[0]).scroll

    override suspend fun top(app: App) { app.live?.let { newest(app, it, current) } }

    /** Goes to the top of a list, with what the website has there by now if posts wait or the reader [asked] for it. */
    private suspend fun newest(app: App, live: Live, list: HomeList, asked: Boolean = false) {
        val listing = live.feeds.follow(list.place.list)
        val rows = listing.rows
        val was = if (rows.isEmpty()) null else Before(list, listing, listing.waiting.isNotEmpty() || asked)
        if (listing.waiting.isNotEmpty() || asked) live.feeds.show(listing)
        // A few lines are not a place worth going back to.
        val away = list.scroll.run { firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > layoutInfo.viewportSize.height / 3 }
        if (was != null && (listing.rows !== rows || away)) { settle(); listing.past = was.rows; before = was }
        app.bars.show()
        glide(list.scroll)
    }

    private suspend fun undo(live: Live) {
        val was = before ?: return
        undone++
        live.feeds.restore(was.listing)
        settle()
        was.go(was.listing.rows, if (was.list === own[1]) pins.order else FollowingOrder.SITE)
    }

    /** A long way up is jumped, so it always takes the same short time. New rows above would move the list, so its place is set again first. */
    private suspend fun glide(scroll: LazyListState) {
        val far = scroll.firstVisibleItemIndex > 8
        scroll.scrollToItem(if (far) 8 else scroll.firstVisibleItemIndex, if (far) 0 else scroll.firstVisibleItemScrollOffset)
        scroll.animateScrollToItem(0)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
        val top = status + BarHeight + TabsHeight
        val swipe = remember(app) { DrawerSwipe(app) }
        LaunchedEffect(pins.paused) {
            val until = pins.paused.values.minOrNull() ?: return@LaunchedEffect
            while (until > System.currentTimeMillis()) delay((until - System.currentTimeMillis()).coerceAtLeast(1L))
            pins.pause(pins.paused)
        }
        val tabs = live.feeds.info("tabs").value
        LaunchedEffect(tabs) {
            val next = tabs?.getJSONArray("pins")?.let { names -> List(names.length()) { names.getString(it) } } ?: return@LaunchedEffect
            pins.keep(next)
            for (gone in pinned.keys - next.toSet()) pinned.remove(gone)?.let { live.feeds.forget(it.place.list) }
        }
        LaunchedEffect(live, pager.settledPage) { own.getOrNull(pager.settledPage)?.let { live.feeds.front = it.place.list } }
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
                    Tap(Icons.Search, "Search this timeline") { app.open(TimelineSearch(current.label, current.place)) }
                    Tap(Icons.PersonAdd, "Find people") { app.suggestions() }
                }
                Tabs(app, scope)
            }
            Waiting(app, live, status)
            Undo(app, live, bottom)
        }
    }

    @Composable
    private fun Tabs(app: App, scope: CoroutineScope) {
        val edge = colors.divider
        Row(Modifier.fillMaxWidth().height(TabsHeight).drawBehind { drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f)) }) {
            Box(Modifier.weight(1f)) {
                WordTabs(lists.map { it.label }, pager) { index ->
                    when {
                        index != pager.currentPage -> scope.launch { pager.turn(index) }
                        index == 0 -> app.show { SnoozeOptions(app) }
                        index == 1 -> app.show {
                            FollowingOptions(app) {
                                settle()
                                own[1].scroll.requestScrollToItem(0)
                            }
                        }
                        else -> scope.launch { top(app) }
                    }
                }
            }
            Tap(Icons.Plus, "Manage timelines", tint = colors.quiet, size = 20.dp) { app.timelines() }
        }
    }

    @Composable
    private fun Page(app: App, live: Live, list: HomeList, listing: Listing, seen: Boolean, padding: PaddingValues) {
        val scope = rememberCoroutineScope()
        val pull = remember(live, listing) {
            Pull(scope) {
                val began = undone
                // Only X's own two tabs read their list again when they are pressed.
                val done = if (list in own) live.actions.refresh(listing, list.place) else live.reload(list.place)
                // A reader who has moved on in the meantime keeps their place, and the new posts wait.
                if (!done) { if (listing.rows.isNotEmpty()) app.tell("Couldn’t load new posts") }
                else if (began == undone && current === list && app.visits.top === this@HomeScreen && !list.scroll.canScrollBackward) newest(app, live, list, asked = true)
            }
        }
        var late by remember(listing) { mutableStateOf(false) }
        LaunchedEffect(listing.known, late) { if (listing.known) late = false else if (!late) {
            delay(20_000)
            late = true
            // Posts from an earlier run stay, and their end offers another try.
            if (listing.rows.isNotEmpty()) listing.problem = "failed"
        } }
        val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
        val ringTop = padding.calculateTopPadding()
        Box(Modifier.fillMaxSize().nestedScroll(pull)) {
            Box(Modifier.fillMaxWidth().padding(top = ringTop + 12.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }, Alignment.TopCenter) {
                if (pulled) Ring()
            }
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }) {
                when {
                    listing.rows.isNotEmpty() -> {
                        val order = if (list === own[1]) pins.order else FollowingOrder.SITE
                        val rows = if (order == FollowingOrder.SITE) listing.rows else remember(listing.rows, order) { followingRows(listing.rows, order) }
                        Timeline(app, live, listing, list.scroll, list.place, padding, rows = rows,
                            newest = { scope.launch { newest(app, live, list) } })
                        // For you has no order, so it simply goes on where the older posts end.
                        val end by remember(list) { derivedStateOf { list.scroll.run { firstVisibleItemIndex > 0 && !canScrollForward } } }
                        if (list === own[0]) LaunchedEffect(end, listing.apart) { if (end && listing.apart) live.feeds.carry(listing) }
                    }
                    listing.problem.isNotEmpty() || late -> Blank("Something went wrong", "X did not answer in a way this app understands.", Modifier.padding(padding), "Try again") { late = false; pull.run() }
                    !listing.known || listing.loading -> if (seen) Bones(Modifier.padding(padding))
                    else -> Blank("Nothing here yet", "Posts will show here as people post.", Modifier.padding(padding), "Refresh") { pull.run() }
                }
            }
        }
    }

    /** New posts wait behind this pill, so the page never moves by itself. */
    @Composable
    private fun BoxScope.Waiting(app: App, live: Live, status: Dp) {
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
            scope.launch { newest(app, live, list) }
        }.semantics { contentDescription = "New posts" }.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.ArrowUp, colors.onAction, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) { for (face in faces) Avatar(face, 26.dp, Modifier.border(1.5.dp, colors.action, CircleShape)) }
        }
    }

    /** Takes back the last jump to newer posts, whoever caused it. It is gone after a few seconds, and nothing of it is kept. */
    @Composable
    private fun BoxScope.Undo(app: App, live: Live, bottom: Dp) {
        val was = before
        val here = current
        val time = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(UNDO, containsIcons = true, containsText = true, containsControls = true) ?: UNDO
        LaunchedEffect(was, here) {
            if (was != null && was.list === here) delay(time)
            if (before === was) settle()
        }
        DisposableEffect(live) { onDispose { settle() } }
        val shown = remember { Animatable(0f) }
        var last by remember { mutableStateOf<Before?>(null) }
        LaunchedEffect(was) {
            if (was != null) last = was
            shown.animateTo(if (was != null) 1f else 0f, if (was != null) Motion.rise() else Motion.fall())
            if (was == null) last = null
        }
        val drawn = was ?: last ?: return
        val scope = rememberCoroutineScope()
        // It stays clear of the button for a new post on the right.
        Row(Modifier.align(Alignment.BottomCenter).padding(start = 88.dp, end = 88.dp, bottom = bottom + 20.dp).graphicsLayer {
            translationY = app.bars.level * BarHeight.toPx() + (1f - shown.value) * 40.dp.toPx()
            alpha = shown.value
        }.shadow(6.dp, CircleShape).clip(CircleShape).background(colors.strong).clickable(was != null, role = Role.Button) { scope.launch { undo(live) } }
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Reload, colors.page, Modifier.graphicsLayer { scaleX = -1f }, 18.dp)
            Spacer(Modifier.width(8.dp))
            Label(if (drawn.changed) "Undo refresh" else "Back to your place", size = 15, color = colors.page, weight = FontWeight.Bold)
        }
    }

    private companion object { const val UNDO = 10_000L }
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
