package applet

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Lists in tabs, as profiles, search, Explore and notifications have them.

/** One list, with what to say when nothing is in it. */
@Stable
class Section(val label: String, val place: Place, val empty: String, val detail: String = "", val grid: Boolean = false,
              val pictures: Boolean = false, val action: String = "", val scroll: LazyListState = LazyListState(),
              /** Draws a list the website does not have, in place of the one at [place]. */
              val draw: (@Composable (App, Live, PaddingValues) -> Unit)? = null, val link: NestedScrollConnection? = null,
              /** Shows above the first row, and scrolls away with the rows. */
              val head: (@Composable () -> Unit)? = null,
              /** What is drawn while there is nothing to show, and whether the rows are people. */
              val art: Art? = Art.ARCHES, val people: Boolean = false,
              /** Whether the rows are lists, each with its cover. */
              val covers: Boolean = false,
              /** Puts the rows in groups with a name each, in the order the names have. A row without a name is left out. */
              val groups: List<String> = emptyList(), val group: (Entry) -> String? = { null },
              /** Words X would rather look for when nothing was found, and what takes them. */
              val instead: (@Composable (Live) -> String)? = null, val take: (Live, String) -> Unit = { _, _ -> },
              val run: () -> Unit = {}) {
    /** Set while the list is on screen. */
    internal var pull by mutableStateOf<Pull?>(null)

    /** The shapes of the rows were there before the list was. */
    internal var stood = false

    /** What tapping the open tab does: up to the first row, and from there a new look at X. */
    suspend fun top(app: App, live: Live) {
        app.bars.show()
        if (scroll.canScrollBackward) { if (scroll.firstVisibleItemIndex > 8) scroll.scrollToItem(8); scroll.glide() }
        else pull?.run() ?: live.reload(place)
    }
}

/** How a page shows its lists' names: sharing the width, one after another, or as one choice of a few. */
enum class Tabs { EVEN, WORDS, SEGMENTS }

/** [sections] is asked each time, since the pager counts the tabs as they are now. */
@Composable
fun ColumnScope.Sections(app: App, live: Live, pager: PagerState, tabs: Tabs = Tabs.EVEN, names: List<String>? = null, sections: () -> List<Section>) {
    val scope = rememberCoroutineScope()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
    val choose = { index: Int -> scope.launch { if (index == pager.currentPage) sections()[index].scroll.glide() else pager.turn(index) }; Unit }
    val names = names ?: sections().map { it.label }
    if (names.size > 1 && tabs == Tabs.SEGMENTS) Segments(names, pager.targetPage.coerceAtMost(names.lastIndex), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), choose)
    else if (names.size > 1) WordTabs(names, pager, even = tabs == Tabs.EVEN, choose = choose)
    HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), key = { sections()[it].label }) { page -> Tabbed(pager, page) { sections()[page].Draw(app, live, PaddingValues(bottom = bottom)) } }
}

/** The tab [page], which knows whether the reader has settled on it and on the page that it is in. */
@Composable
fun Tabbed(pager: PagerState, page: Int, content: @Composable () -> Unit) {
    val around = LocalSettled.current
    CompositionLocalProvider(LocalSettled provides remember(pager, page, around) { { pager.settledPage == page && around() } }, content = content)
}

/**
 * The same under a [bar] that folds away as the reader moves down, while the tabs stay. With [picked] the rows are the
 * reader's, on a page whose frame is the same for everybody. Without a proof the shapes that the open tab loads with stand
 * in their place, so a page that is still waiting for its rows looks the same all the way.
 */
@Composable
fun FoldingSections(app: App, live: Live, pager: PagerState, sections: List<Section>, even: Boolean = true, picked: Boolean = false, instant: Boolean = false, bar: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
    val scope = rememberCoroutineScope()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight + TabsHeight
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
    LaunchedEffect(sections[pager.targetPage]) { app.bars.over(sections[pager.targetPage].scroll) }
    val veiled = @Composable { modifier: Modifier, stand: @Composable () -> Unit, content: @Composable () -> Unit -> if (picked) Veil(modifier, stand, content) else Box(modifier) { content() } }
    veiled(Modifier.fillMaxSize(), { sections[pager.currentPage].Shapes(Modifier.padding(top = top), stood = true) }) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { sections[it].label }) { page ->
            // A different search has the same tab names, but its own list, scroll and loading state.
            val section = sections[page]
            key(section) { Tabbed(pager, page) { section.Draw(app, live, PaddingValues(top = top, bottom = bottom)) } }
        }
    }
    Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * BarHeight.toPx() }.background(colors.page).statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(BarHeight).graphicsLayer { alpha = 1f - app.bars.level }.sealed(false) { app.bars.gone }) { bar() }
        WordTabs(sections.map { it.label }, pager, even = even) { index ->
            scope.launch {
                when {
                    index != pager.currentPage && instant -> pager.scrollToPage(index)
                    index != pager.currentPage -> pager.turn(index)
                    !picked || live.account.open -> sections[index].top(app, live)
                }
            }
        }
    }
}

/** What stands where the rows will be. */
@Composable
private fun Section.Shapes(modifier: Modifier = Modifier, stood: Boolean = this.stood) =
    if (covers) CoverBones(modifier, stood = stood) else Bones(modifier, count = 8, pictures = pictures, people = if (people) 44.dp else 0.dp, stood = stood)

@Composable
internal fun Section.Draw(app: App, live: Live, padding: PaddingValues) =
    if (draw == null) SectionList(app, live, this, padding)
    else Box(if (link == null) Modifier else Modifier.nestedScroll(link)) { draw(app, live, padding) }

/** Moves [content] down with the finger, and shows a ring above it. */
@Composable
fun Pulling(pull: Pull, modifier: Modifier = Modifier, top: Dp = 0.dp, content: @Composable () -> Unit) = Box(modifier.fillMaxSize()) {
    val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
    if (pulled) Ring(Modifier.align(Alignment.TopCenter).padding(top = top + 12.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) })
    Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }) { content() }
}

@Composable
private fun SectionList(app: App, live: Live, section: Section, padding: PaddingValues) {
    val place = section.place
    val listing = remember(live, live.account.self?.id, section) { live.feeds.follow(place.list) }
    val scope = rememberCoroutineScope()
    val pull = remember(live, section) { Pull(app, scope) { live.reload(place) }.also { section.pull = it } }
    var late by remember(section) { mutableStateOf(false) }
    var trying by remember(section) { mutableStateOf(false) }
    LaunchedEffect(listing.known) { if (listing.known) late = false }
    Overdue(app, !listing.known && !late, 20_000, section) { late = true }
    Pulling(pull, Modifier.nestedScroll(pull).then(section.link?.let { Modifier.nestedScroll(it) } ?: Modifier), padding.calculateTopPadding()) {
        when {
            listing.rows.isNotEmpty() && section.grid -> Grid(app, live, listing, section.scroll, place, padding)
            listing.rows.isNotEmpty() && section.groups.isNotEmpty() -> Grouped(app, live, listing, section, padding)
            listing.rows.isNotEmpty() -> Timeline(app, live, listing, section.scroll, place, padding, head = section.head)
            (listing.problem.isNotEmpty() || late) && !trying -> Failure(app, place, listing.problem, padding, section.head) {
                late = false
                trying = true
                scope.launch { try { live.reload(place) } finally { trying = false } }
            }
            trying || !listing.known -> Column(Modifier.padding(padding)) { section.head?.invoke(); section.Shapes() }
            else -> {
                val instead = section.instead?.invoke(live).orEmpty()
                if (instead.isEmpty()) Message(section.empty, section.detail, section.action, padding, section.head, art = section.art, run = section.run)
                else Message(section.empty, section.detail, "Search “$instead”", padding, section.head, art = section.art) { section.take(live, instead) }
            }
        }
    }
}

@Composable
private fun Grouped(app: App, live: Live, listing: Listing, section: Section, padding: PaddingValues) {
    val rows = remember(listing.rows, section) { section.groups.flatMap { name -> listing.rows.filter { section.group(it) == name } } }
    val first = remember(rows) { rows.distinctBy { section.group(it) }.mapTo(HashSet()) { it.key } }
    Timeline(app, live, listing, section.scroll, section.place, padding, rows = rows, head = section.head) { row, _ -> if (row.key in first) Eyebrow(section.group(row).orEmpty()) }
}

/** A reader at the first row stays there when newer ones join above it. */
@Composable
fun Stay(live: Live, section: Section) {
    val first = remember(live, live.account.self?.id) { live.feeds.follow(section.place.list) }.rows.firstOrNull()?.key
    DisposableEffect(first) {
        if (!section.scroll.canScrollBackward) section.scroll.requestScrollToItem(0)
        onDispose {}
    }
}

/** Slides to a page, or is simply there when the reader wants less motion. */
suspend fun PagerState.turn(page: Int) = if (Motion.calm) scrollToPage(page) else animateScrollToPage(page)

/** Says something in place of a list. It scrolls, so it can be pulled down as the list can. */
@Composable
fun Message(title: String, text: String, action: String = "", padding: PaddingValues = PaddingValues(), head: (@Composable () -> Unit)? = null, art: Art? = Art.ARCHES, glyph: Glyph? = null, more: (@Composable () -> Unit)? = null, run: () -> Unit = {}) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) { head?.invoke(); Blank(title, text, action = action, art = art, glyph = glyph, more = more, run = run) }

/** A list that did not come. It scrolls as [Message] does. */
@Composable
fun Failure(app: App, place: Place?, problem: String = "", padding: PaddingValues = PaddingValues(), head: (@Composable () -> Unit)? = null, retry: () -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) { head?.invoke(); Failed(app, place, problem, retry = retry) }

/** Says why something did not come, as far as that is known, and offers another try and X's own page. */
@Composable
fun Failed(app: App, place: Place?, problem: String = "", modifier: Modifier = Modifier, retry: () -> Unit) = when {
    problem == "limit" -> Blank("X is limiting how much you can load", "It clears by itself, usually within 15 minutes. Saved posts still open.", modifier, "Open saved", Art.DUSK,
        more = { Pill("Try again", quiet = true, height = 46.dp, action = retry) }) { app.open(SavedScreen()) }
    problem == "changed" -> Blank("X changed its pages", "This version can’t read this one yet. An update usually follows within a day.", modifier, if (place == null) "Try again" else "Open original page", Art.RINGS,
        more = place?.let { { Pill("Try again", quiet = true, height = 46.dp, action = retry) } }) { if (place == null) retry() else app.reveal(place, "Original page") }
    !online(app.context) -> Blank("You’re offline", "Connect to the internet, then try again. Saved posts still open.", modifier, "Try again", Art.HILLS, Icons.Reload,
        { Pill("Open saved", quiet = true, height = 46.dp) { app.open(SavedScreen()) } }, retry)
    else -> Blank("X didn’t answer", "Your connection is fine. This is usually short.", modifier, "Try again", Art.HILLS, Icons.Reload,
        place?.let { { Pill("Open original page", quiet = true, height = 46.dp) { app.reveal(it, "Original page") } } }, retry)
}

/** Whether the phone itself has a connection. */
fun online(context: Context): Boolean {
    val service = context.getSystemService(ConnectivityManager::class.java) ?: return true
    return service.getNetworkCapabilities(service.activeNetwork ?: return false)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}

/** How long X gets to answer once its page stands where the list is, and how long all of it may take. */
private const val ANSWERS = 8_000L
private const val WHOLE = 20_000L

/**
 * Loads the website's page again, until its list has started over. False when X would not have it, or gave no answer in
 * time. While the page is on its way or the reader is being proven X can't be heard, so that is not a part of its time.
 * [still] is asked once the website is free, right before anything is loaded. When it says no, nothing is.
 */
suspend fun Live.reload(place: Place, still: () -> Boolean = { true }): Boolean {
    val listing = feeds.follow(place.list)
    val before = listing.run
    listing.asked = true
    try {
        withTimeoutOrNull(WHOLE) {
            // A proof that came too late leaves the page halfway, on an address without this list.
            var begun = false
            if (!web.again(place) { still().also { begun = it } } && (!begun || web.cut || web.at(place) { true } != true)) return@withTimeoutOrNull
            var left = ANSWERS
            while (listing.asked && left > 0) { delay(50); if (account.open && !account.moving) left -= 50 }
        }
    } finally { listing.asked = false }
    return listing.run != before
}

/** The shapes of a page's tabs, with none of them chosen. */
@Composable
internal fun TabBones() = Row(Modifier.fillMaxWidth().height(TabsHeight).padding(horizontal = 16.dp).clearAndSetSemantics { }, Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
    for (width in listOf(56, 72, 48)) Spacer(Modifier.size(width.dp, 12.dp).background(colors.bones, corner(2.dp)))
}

/** Tabs with names, which slide sideways when they do not fit. With [even] they share the width when they do. The mark under them follows the finger between two. */
@Composable
fun WordTabs(labels: List<String>, pager: PagerState, modifier: Modifier = Modifier, even: Boolean = false, choose: (Int) -> Unit) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val slide = rememberScrollState()
    val ends = remember(labels) { mutableStateListOf(*Array(labels.size) { 0f to 0f }) }
    val width = constraints.maxWidth
    val edge = with(LocalDensity.current) { 16.dp.toPx() }
    val current = pager.currentPage.coerceIn(0, labels.lastIndex)
    LaunchedEffect(current, ends[current]) {
        val (from, to) = ends[current]
        if (to > 0f) slide.glide((edge + (from + to - width) / 2).roundToInt().coerceAtLeast(0), Motion.lasting(240))
    }
    val mark = colors.accent
    val side = if (even) 0.dp else 5.dp
    val inside = if (even) 8.dp else 11.dp
    val share = if (even) maxWidth / labels.size else 44.dp
    Column {
        Row(Modifier.horizontalScroll(slide).padding(horizontal = side).height(TabsHeight).drawBehind {
            val at = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, labels.lastIndex.toFloat())
            val (from, to) = ends[at.toInt()]
            val (nextFrom, nextTo) = ends[(at.toInt() + 1).coerceAtMost(labels.lastIndex)]
            val part = at - at.toInt()
            val inset = if (even) 0f else inside.toPx()
            val left = from + (nextFrom - from) * part + inset
            drawRect(mark, Offset(left, size.height - 2.dp.toPx()), Size(to + (nextTo - to) * part - inset - left, 2.dp.toPx()))
        }.selectableGroup()) {
            labels.forEachIndexed { index, label ->
                val chosen = index == current
                Box(Modifier.fillMaxHeight().widthIn(min = share).onPlaced { val from = it.positionInParent().x; ends[index] = from to from + it.size.width }
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { choose(index) }.semantics { selected = chosen }.padding(horizontal = inside), Alignment.Center) {
                    // The heavy word keeps its room at all times, so the row does not shift as the choice moves.
                    Label(label, Modifier.alpha(0f).clearAndSetSemantics { }, 14.5, weight = FontWeight.Bold, lines = 1)
                    Label(label, size = 14.5, color = animateColorAsState(if (chosen) colors.accent else colors.quiet, Motion.quick()).value, weight = if (chosen) FontWeight.Bold else FontWeight.Medium, lines = 1)
                }
            }
        }
        Divider()
    }
}
