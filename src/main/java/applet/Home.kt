package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private class HomeList(val label: String, val place: Place) {
    val scroll = LazyListState()
    /** The first row the reader had seen when newer ones came above it, and when it was posted. */
    var seen by mutableStateOf("" to 0L)
}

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
class Pins(private val store: Stored) {
    private var key = ""
    private var siteTabs by mutableStateOf(emptyList<String>())
    internal val tabOrder = PhoneOrder(store, "tabOrder")
    internal val accountOrder = PhoneOrder(store, "accountOrder")
    val tabs by derivedStateOf { displayOrder(siteTabs, tabOrder.preference) }

    internal var order by mutableStateOf(FollowingOrder.SITE)
        private set
    internal var paused by mutableStateOf(emptyMap<String, Long>())
        private set
    /** Stored topics that can't be read. They are stored again beside every later choice, as they are. */
    private var strays = emptySet<String>()

    internal fun orderBy(value: FollowingOrder) {
        if (key.isEmpty()) return
        order = value
        store.edit { putString("$key.order", value.name) }
    }

    internal fun pause(until: Map<String, Long>) {
        if (key.isEmpty()) return
        val now = System.currentTimeMillis()
        paused = until.filterValues { it > now }
        store.edit { putStringSet("$key.paused", paused.map { "${it.value}:${it.key}" }.toSet() + strays) }
    }

    /** Topics whose time is over count no longer. What is stored changes with the next choice. */
    internal fun lapse() { val now = System.currentTimeMillis(); paused = paused.filterValues { it > now } }

    // They used to be kept without saying whose they are.
    init { if ("tabs" in store) store.edit { remove("tabs") } }

    fun open(owner: String) {
        key = ownerKey(owner)
        val sort = store.read<String>("$key.order")
        order = FollowingOrder.entries.find { it.name == sort } ?: FollowingOrder.SITE
        val records = store.words("$key.paused")
        paused = activeTopics(records, System.currentTimeMillis())
        strays = records.filterTo(HashSet()) { snoozed(it) == null }
        tabOrder.open(key)
        accountOrder.open(key)
        siteTabs = store.read<String>(key).orEmpty().lines().filter { it.isNotEmpty() }
    }

    fun forget() {
        key = ""
        siteTabs = emptyList()
        tabOrder.open("")
        accountOrder.open("")
        order = FollowingOrder.SITE
        paused = emptyMap()
        strays = emptySet()
    }

    fun keep(next: List<String>) {
        if (next == siteTabs || key.isEmpty()) return
        siteTabs = next
        if (!store.odd<String>(key)) store.edit { putString(key, next.joinToString("\n")) }
    }
}

@Stable
class HomeScreen(private val pins: Pins) : Screen {
    override val key = "home"
    /** Its frame may stay, but what X picked for the reader, and which list they read last, stand behind [Veil] and [mine]. */
    override fun personal(feeds: Feeds?) = false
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

    /** Opens on the list that was kept from the last time. Only somebody proven may be shown which one that was. */
    fun lead(list: String) { own.indexOfFirst { it.place.list == list }.let { if (it >= 0) pager.requestScrollToPage(it) } }

    override suspend fun top(app: App) {
        val live = app.live ?: return
        val list = current
        if (live.feeds.follow(list.place.list).withdrawn) afresh(app, live, list) else newest(app, live, list)
    }

    /**
     * The website took back what a pinned list held, since it may have been another's. It stands at that tab already and has
     * no more to say of it, so coming to the list or pressing its tab once more loads the page again. The website can be busy
     * first. By the time it is free the reader can be elsewhere, or the list can have come, and then nothing is loaded.
     */
    private suspend fun afresh(app: App, live: Live, list: HomeList) {
        val listing = live.feeds.follow(list.place.list)
        val problem = listing.problem
        var begun = false
        listing.problem = ""
        listing.known = false
        try {
            live.reload(list.place) {
                begun = app.visits.top === this && !app.away && lists.getOrNull(pager.settledPage) === list && !listing.known && listing.rows.isEmpty()
                begun
            }
        } finally {
            // Nothing was loaded, so the list says again what was wrong with it, and is tried once more on the next visit.
            if (!begun && !listing.known && listing.rows.isEmpty() && listing.problem.isEmpty()) listing.problem = problem
        }
    }

    /** Goes to the top of a list, with what the website has there by now if posts wait or the reader [asked] for it. */
    private suspend fun newest(app: App, live: Live, list: HomeList, asked: Boolean = false) {
        val listing = live.feeds.follow(list.place.list)
        val rows = listing.rows
        val was = if (rows.isEmpty()) null else Before(list, listing, listing.waiting.isNotEmpty() || asked)
        if (listing.waiting.isNotEmpty() || asked) live.feeds.show(listing)
        // A few lines are not a place worth going back to.
        val away = list.scroll.run { firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > layoutInfo.viewportSize.height / 3 }
        if (was != null && (listing.rows !== rows || away)) { settle(); listing.past = was.rows; before = was }
        if (rows.isNotEmpty() && listing.rows.firstOrNull()?.key != rows[0].key) rows.firstOrNull { it.post != null }?.let { list.seen = it.key to it.post!!.at }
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
        scroll.glide()
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
        var strip by remember { mutableIntStateOf(0) }
        val top = status + BarHeight + TabsHeight + with(LocalDensity.current) { strip.toDp() }
        val swipe = remember(app) { DrawerSwipe(app) }
        LaunchedEffect(pins.paused) {
            val until = pins.paused.values.minOrNull() ?: return@LaunchedEffect
            while (until > System.currentTimeMillis()) delay((until - System.currentTimeMillis()).coerceAtLeast(1L))
            pins.lapse()
        }
        val tabs = live.feeds.info("tabs").value
        LaunchedEffect(tabs) {
            val next = tabs?.getJSONArray("pins")?.let { names -> List(names.length()) { names.getString(it) } } ?: return@LaunchedEffect
            pins.keep(next)
            for (gone in pinned.keys - next.toSet()) pinned.remove(gone)?.let { live.feeds.forget(it.place.list) }
        }
        LaunchedEffect(live, pager.settledPage) { own.getOrNull(pager.settledPage)?.let { live.feeds.front = it.place.list } }
        val settled = LocalSettled.current
        val facing by remember(settled) { derivedStateOf { settled() } }
        LaunchedEffect(live, pager.settledPage, facing) {
            if (facing) lists.getOrNull(pager.settledPage)?.takeIf { live.feeds.follow(it.place.list).withdrawn }?.let { afresh(app, live, it) }
        }
        LaunchedEffect(pager.targetPage) { lists.getOrNull(pager.targetPage)?.let { app.bars.over(it.scroll) } }
        Box(Modifier.fillMaxSize().nestedScroll(swipe)) {
            Veil(Modifier.fillMaxSize(), { Bones(Modifier.padding(top = top)) }) {
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { lists[it].place.list }) { page ->
                    val list = lists[page]
                    val listing = live.feeds.follow(list.place.list)
                    val seen by remember(page) { derivedStateOf { pager.currentPage == page || pager.isScrollInProgress } }
                    Tabbed(pager, page) { Page(app, live, list, listing, seen, PaddingValues(top = top, bottom = bottom)) }
                }
            }
            Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * (BarHeight + TabsHeight).toPx() }.background(colors.page).statusBarsPadding()) {
                Column(Modifier.sealed(false) { app.bars.gone }) {
                    MainBar("Home", Modifier.clickable(null, null, onClickLabel = "Go to the top") { scope.launch { top(app) } }, { MenuButton(app, live) }) {
                        Tap(Icons.Search, "Search this timeline") { app.open(TimelineSearch(current.label, current.place)) }
                        Tap(Icons.Lists, "Timelines") { app.timelines() }
                    }
                    Tabs(app, scope)
                }
                Box(Modifier.onSizeChanged { strip = it.height }) { if (live.account.here) HomeStrip(app, live.feeds.follow(current.place.list).read) }
            }
            Waiting(app, live, status + with(LocalDensity.current) { strip.toDp() })
            Undo(app, live, bottom)
        }
    }

    @Composable
    private fun Tabs(app: App, scope: CoroutineScope) {
        val edge = colors.divider
        Veil(Modifier.fillMaxWidth().height(TabsHeight).drawBehind { drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f)) }, { TabBones() }) {
            WordTabs(lists.map { it.label }, pager) { index ->
                when {
                    index != pager.currentPage -> scope.launch { pager.turn(index) }
                    index == 0 && !own[0].scroll.canScrollBackward -> app.show { SnoozeOptions(app) }
                    else -> scope.launch { top(app) }
                }
            }
        }
    }

    /** What stands above the first post of a list: how Following is ordered. */
    @Composable
    private fun Head(app: App, live: Live, list: HomeList) {
        if (list === own[1]) Column {
            Chips(Modifier.padding(vertical = 6.dp)) {
                Chip(pins.order.label, false, glyph = Icons.Sort, opens = true) {
                    app.show { FollowingOptions(app) { settle(); own[1].scroll.requestScrollToItem(0) } }
                }
                Chip("Manage", false, glyph = Icons.Filters) { app.timelines() }
            }
            Divider()
        }
    }

    /** Where the posts end that came since the reader last looked. */
    @Composable
    private fun Seen(at: Long) = Column {
        Row(Modifier.mine().fillMaxWidth().background(colors.unread).padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Check, colors.accent, size = 20.dp)
            Column {
                Label("That’s everything since ${since(at)}", size = 14.5, color = colors.strong, weight = FontWeight.Bold)
                Label("Older posts carry on below.", size = 13, color = colors.quiet)
            }
        }
        Divider()
    }

    @Composable
    private fun Page(app: App, live: Live, list: HomeList, listing: Listing, seen: Boolean, padding: PaddingValues) {
        val scope = rememberCoroutineScope()
        val pull = remember(live, listing) {
            Pull(app, scope) {
                val began = undone
                // Only X's own two tabs read their list again when they are pressed.
                val done = if (list in own) live.actions.refresh(listing, list.place) else live.reload(list.place)
                // A reader who has moved on in the meantime keeps their place, and the new posts wait.
                if (!done) { if (listing.rows.isNotEmpty()) app.tell("Couldn’t load new posts") }
                else if (began == undone && current === list && app.visits.top === this@HomeScreen && !list.scroll.canScrollBackward) newest(app, live, list, asked = true)
            }
        }
        var late by remember(listing) { mutableStateOf(false) }
        LaunchedEffect(listing.known) { if (listing.known) late = false }
        Overdue(app, !listing.known && !late, 20_000, listing) {
            late = true
            // Posts from an earlier run stay, and their end offers another try.
            if (listing.rows.isNotEmpty()) listing.problem = "failed"
        }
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
                        val (last, at) = list.seen
                        Timeline(app, live, listing, list.scroll, list.place, padding, rows = rows,
                            newest = { scope.launch { newest(app, live, list) } }, over = { row, first ->
                                if (first && list !== own[0]) Head(app, live, list)
                                if (!first && list === own[1] && row.key == last && order != FollowingOrder.TRENDING) Seen(at)
                            })
                        // For you has no order, so it simply goes on where the older posts end.
                        val settled = LocalSettled.current
                        val end by remember(list, settled) { derivedStateOf { settled() && list.scroll.run { firstVisibleItemIndex > 0 && !canScrollForward } } }
                        if (list === own[0]) LaunchedEffect(end, listing.apart) { if (end && listing.apart) live.feeds.carry(listing) }
                    }
                    listing.problem.isNotEmpty() || late -> Failed(app, place, listing.problem, Modifier.padding(padding)) { late = false; pull.run() }
                    !listing.known || listing.loading -> if (seen) Bones(Modifier.padding(padding))
                    list === own[1] -> Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
                        Head(app, live, list)
                        Blank("Follow someone to fill this", "Their posts show here, newest first.", action = "Find people", art = Art.FLOWER) { app.suggestions() }
                    }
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
        val shown = remember { Animatable(0f) }
        val visible = listing.waiting.isNotEmpty()
        LaunchedEffect(visible) { shown.animateTo(if (visible) 1f else 0f, Motion.rise()) }
        val gone by remember { derivedStateOf { shown.value == 0f } }
        if (gone && !visible) return
        val scope = rememberCoroutineScope()
        val count = listing.waiting.count { it.post != null }
        // While it leaves it still says what it said.
        var said by remember { mutableIntStateOf(count) }
        if (count > 0) said = count
        // It fades with the bars. Too faint to see, it isn't there at all, so it takes neither a touch nor the focus.
        val faded by remember { derivedStateOf { app.bars.level > .9f } }
        if (faded) return
        val shape = corner(20.dp)
        Row(Modifier.align(Alignment.TopCenter).padding(top = status).mine().graphicsLayer {
            val part = shown.value * (1f - app.bars.level)
            translationY = (BarHeight + TabsHeight + 10.dp).toPx() * part - (1f - part) * 48.dp.toPx()
            alpha = part
        }.shadow(4.dp, shape).clip(shape).background(colors.action).clickable(visible, "Show new posts", Role.Button) {
            scope.launch { newest(app, live, list) }
        }.heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(Icons.ArrowUp, colors.onAction, size = 17.dp)
            Label(if (said == 1) "1 new post" else "$said new posts", size = 14, color = colors.onAction, weight = FontWeight.Bold)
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
        val shape = corner(24.dp)
        Row(Modifier.align(Alignment.BottomCenter).padding(start = 88.dp, end = 88.dp, bottom = bottom + 20.dp).mine().graphicsLayer {
            translationY = app.bars.level * NavHeight.toPx() + (1f - shown.value) * 40.dp.toPx()
            alpha = shown.value
        }.shadow(4.dp, shape).clip(shape).background(colors.toast).clickable(was != null, role = Role.Button) { scope.launch { undo(live) } }
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Reload, colors.onToast, Modifier.graphicsLayer { scaleX = -1f }, 18.dp)
            Spacer(Modifier.width(8.dp))
            Label(if (drawn.changed) "Undo refresh" else "Back to your place", size = 15, color = colors.onToast, weight = FontWeight.Bold)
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
class Pull(private val app: App, private val scope: CoroutineScope, private val refresh: suspend () -> Unit) : NestedScrollConnection {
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
        if (offset > THRESHOLD && app.touches.holds) run() else glide(0f)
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
        if (offset <= THRESHOLD && offset + by > THRESHOLD) app.tick()
        offset = (offset + by).coerceIn(0f, THRESHOLD * 2)
    }

    private fun glide(to: Float) {
        motion?.cancel()
        motion = scope.launch { animate(offset, to, animationSpec = Motion.quick()) { value, _ -> offset = value } }
    }

    private companion object { const val THRESHOLD = 150f }
}

/** "09:41" for today, and the day for anything older. */
private fun since(at: Long): String {
    val day = { time: Long -> java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
    val gone = java.time.temporal.ChronoUnit.DAYS.between(day(at), day(System.currentTimeMillis()))
    return when (gone) { 0L -> date("jmm", at); 1L -> "yesterday"; else -> date("dMMM", at) }
}
