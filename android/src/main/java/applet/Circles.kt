package applet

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Lists of people in tabs: the relationships of an account, and whom X suggests to follow.

/** One list of people, with what to say when nobody is in it. */
@Stable
private class Circle(val label: String, val place: Place, val empty: String, val detail: String = "") { val scroll = LazyListState() }

/** Who follows an account and whom it follows. X decides which of the tabs an account has. */
@Stable
class RelationsScreen(private val author: Author, own: Boolean, opened: String) : Screen {
    private val name = author.handle.lowercase()
    override val key = "relations:$name"
    private val at = "@${author.handle}"
    private val quiet = "When someone follows this account, they’ll show up here. Posting and interacting with others helps boost followers."
    private val all = mapOf(
        "verified" to Circle("Verified Followers", place("/verified_followers", "verified"), if (own) "No verified followers yet" else "$at doesn’t have any verified followers", if (own) quiet else "When someone verified follows them, they’ll be listed here."),
        "known" to Circle("Followers you know", place("/followers_you_follow", "known"), "$at doesn’t have any followers you know yet", "When someone you know follows them, they’ll be listed here."),
        "followers" to Circle("Followers", place("/followers", "followers"), "Looking for followers?", quiet),
        "following" to Circle("Following", place("/following", "following"), if (own) "Be in the know" else "$at isn’t following anyone", if (own) "Following accounts is an easy way to curate your timeline and know what’s happening with the topics and people you’re interested in." else "Once they follow accounts, they’ll show up here."),
        "affiliates" to Circle("Affiliates", place("/affiliates", "affiliates"), "No affiliates yet")
    )
    private var shown by mutableStateOf(all.filterKeys { it != "affiliates" && !(own && it == "known") }.keys.toList())
    private val pager = PagerState(shown.indexOf(opened).coerceAtLeast(0)) { shown.size }
    override val place get() = all.getValue(shown[pager.settledPage.coerceAtMost(shown.lastIndex)]).place

    private fun place(path: String, list: String) = Site.profile(author.handle, path, list)

    override fun close(live: Live) {
        for (circle in all.values) live.feeds.forget(circle.place.list)
        live.feeds.drop("tabs:$name")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val tabs = remember(live) { live.feeds.info("tabs:$name") }
        LaunchedEffect(tabs.value) {
            val said = tabs.value?.optJSONArray("tabs") ?: return@LaunchedEffect
            List(said.length()) { said.getString(it) }.filter { it in all }.takeIf { it.isNotEmpty() }?.let { shown = it }
        }
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
            TopBar(app, author.name) { Tap(Icons.PersonAdd, "Find people to follow") { app.suggestions() } }
            Circles(app, live, pager) { shown.map(all::getValue) }
        }
    }
}

/** People X thinks the reader may want to follow. */
@Stable
class SuggestionsScreen : Screen {
    override val key = "suggestions"
    private val circles = listOf(
        Circle("Who to follow", Place("/i/connect_people?show_topics=false", "connect:people"), "Nobody to suggest yet", "Follow or like something, and X will find people for you."),
        Circle("Creators for you", Place("/i/connect_people?is_creator_only=true", "connect:creators"), "Nobody to suggest yet", "Follow or like something, and X will find creators for you.")
    )
    private val pager = PagerState { circles.size }
    override val place get() = circles[pager.settledPage].place

    override fun close(live: Live) { for (circle in circles) live.feeds.forget(circle.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "Follow")
        Circles(app, live, pager) { circles }
    }
}

/** [circles] is asked each time, since the pager counts the tabs as they are now. */
@Composable
private fun ColumnScope.Circles(app: App, live: Live, pager: PagerState, circles: () -> List<Circle>) {
    val scope = rememberCoroutineScope()
    WordTabs(circles().map { it.label }, pager) { index -> scope.launch { if (index == pager.currentPage) circles()[index].scroll.animateScrollToItem(0) else pager.animateScrollToPage(index) } }
    HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), key = { circles()[it].label }) { page -> People(app, live, circles()[page]) }
}

@Composable
private fun People(app: App, live: Live, circle: Circle) {
    val place = circle.place
    val listing = remember(live, live.account.self?.id, circle) { live.feeds.follow(place.list) }
    val scope = rememberCoroutineScope()
    val pull = remember(live, circle) { Pull(scope) { live.reload(place) } }
    val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
    var late by remember(circle) { mutableStateOf(false) }
    LaunchedEffect(listing.known, late) { if (listing.known) late = false else if (!late) { delay(20_000); late = true } }
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        if (pulled) Ring(Modifier.align(Alignment.TopCenter).padding(top = 12.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) })
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }) {
            when {
                listing.rows.isNotEmpty() -> Timeline(app, live, listing, circle.scroll, place, PaddingValues(bottom = bottom))
                listing.problem.isNotEmpty() || late -> Message("Something went wrong", "X did not answer in a way this app understands.", "Try again") { late = false; scope.launch { live.reload(place) } }
                !listing.known -> Bones(count = 8, pictures = false)
                else -> Message(circle.empty, circle.detail)
            }
        }
    }
}

/** Says something in place of a list. It scrolls, so it can be pulled down as the list can. */
@Composable
fun Message(title: String, text: String, action: String = "", run: () -> Unit = {}) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { Blank(title, text, action = action, run = run) }

/** Loads the website's page again, until its list has started over. */
suspend fun Live.reload(place: Place) {
    val listing = feeds.follow(place.list)
    val before = listing.run
    web.again(place)
    withTimeoutOrNull(8_000) { while (listing.run == before) delay(50) }
}

/** Tabs with names. They share the width when they fit, and slide sideways when they do not. */
@Composable
fun WordTabs(labels: List<String>, pager: PagerState, choose: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val slide = rememberScrollState()
    val ends = remember(labels) { mutableStateListOf(*Array(labels.size) { 0f to 0f }) }
    val width = constraints.maxWidth
    val least = maxWidth
    val current = pager.currentPage.coerceAtMost(labels.lastIndex)
    LaunchedEffect(current, ends[current]) { val (from, to) = ends[current]; if (to > 0f) slide.animateScrollTo(((from + to - width) / 2).roundToInt().coerceAtLeast(0)) }
    val mark = colors.strong
    Column {
        Row(Modifier.horizontalScroll(slide).widthIn(min = least).height(TabsHeight).drawBehind {
            val at = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, labels.lastIndex.toFloat())
            val (from, to) = ends[at.toInt()]
            val (nextFrom, nextTo) = ends[(at.toInt() + 1).coerceAtMost(labels.lastIndex)]
            val part = at - at.toInt()
            val left = from + (nextFrom - from) * part
            drawRect(mark, Offset(left, size.height - 2.dp.toPx()), Size(to + (nextTo - to) * part - left, 2.dp.toPx()))
        }.selectableGroup(), Arrangement.SpaceAround) {
            labels.forEachIndexed { index, label ->
                val chosen = index == current
                Box(Modifier.fillMaxHeight().onPlaced { val from = it.positionInParent().x; ends[index] = from to from + it.size.width }
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { choose(index) }.semantics { selected = chosen }.padding(horizontal = 16.dp), Alignment.Center) {
                    Label(label, size = 15, color = if (chosen) colors.strong else colors.quiet, weight = FontWeight.Bold, lines = 1)
                }
            }
        }
        Divider()
    }
}
