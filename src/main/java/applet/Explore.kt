package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.json.JSONObject

/** What many people post about now: X's own stories, trends and posts, in tabs. */
@Stable
class ExploreScreen : Screen {
    override val key = "explore"
    private val sections = listOf(section("For you", Site.explore), section("Trending", Site.explore("trending")),
        section("News", Site.explore("news")), section("Sport", Site.explore("sports")))
    private val pager = PagerState { sections.size }
    override val place get() = sections[pager.settledPage].place

    private fun section(label: String, place: Place) = Section(label, place, "Nothing here for now", "Pull down to look again.")
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize().nestedScroll(remember(app) { DrawerSwipe(app) })) {
        FoldingSections(app, live, pager, sections, even = false) {
            Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                MenuButton(app, live)
                SearchBox("", Modifier.padding(start = 6.dp).weight(1f)) { app.open(SearchScreen()) }
                Tap(Icons.Settings, "Explore settings") { app.reveal(Place("/settings/explore"), "Explore settings") }
            }
        }
    }
}

/** The parts of one line, as in "2 · Travel · 12.4K posts". X joins its own with other dots. */
private fun joined(vararg parts: String) = parts.flatMap { it.split(" · ", " • ") }.map(String::trim).filter { it.isNotEmpty() && it != "·" }.joinToString(" · ")

/** Words many people post. A paid one says who paid for it. */
@Composable
fun TrendRow(app: App, data: JSONObject, place: Place) {
    val name = data.optString("name")
    val by = data.optString("by")
    val said = data.optString("detail")
    val about = joined(data.optString("rank"), data.optString("context").removePrefix("Trending in ").removeSuffix(" · Trending"), if (by.isEmpty()) said else "")
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Search") { app.search(data.optString("words")) }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 16.dp, top = 11.dp, bottom = 11.dp)) {
            Label(name, size = 15.5, color = colors.strong, weight = FontWeight.Medium, lines = 2, height = 22f)
            if (about.isNotEmpty()) Label(about, size = 13.5, color = colors.quiet, lines = 1)
            if (by.isNotEmpty()) { if (said.isNotEmpty()) Label(said, size = 13.5, lines = 2); Promoted(by) }
        }
        Tap(Icons.More, "Options for $name", tint = colors.quiet, size = 20.dp) { app.show { TrendSheet(app, name, data.optString("words"), place) } }
    }
    Divider()
}

/** X takes these answers only from its own list, so all but Share go on there. */
@Composable
private fun TrendSheet(app: App, name: String, words: String, place: Place) {
    SheetTitle(name)
    fun onX() { app.hide(); app.reveal(place, "Trends") }
    val out = @Composable { Icon(Icons.Expand, colors.quiet, size = 17.dp) }
    SheetRow("Not interested", Icons.Bad, end = out) { onX() }
    SheetRow("This is misleading or harmful", Icons.Warning, end = out) { onX() }
    SheetRow("These are the same trend", Icons.Merge, end = out) { onX() }
    SheetRow("Share", Icons.Share) { app.hide(); app.share(Site.search(words)) }
}

/** A story X wrote from posts. The [lead] of a page has its picture in full. */
@Composable
fun StoryRow(app: App, data: JSONObject, lead: Boolean = false) {
    val name = data.optString("name")
    val picture = data.optString("picture")
    val about = joined(data.optString("context"))
    val open = Modifier.fillMaxWidth().clickable(onClickLabel = "Open story") { app.open(StoryScreen(data.optString("id"), name, picture)) }
    if (lead && picture.isNotEmpty()) BoxWithConstraints(open) {
        val width = constraints.maxWidth
        Column {
            Picture(picture, width, Modifier.fillMaxWidth().height(210.dp))
            Eyebrow("Story")
            Label(name, Modifier.padding(horizontal = 16.dp), 20, colors.strong, FontWeight.Bold, 3, height = 26f)
            Label(about, Modifier.padding(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 16.dp), 13.5, colors.quiet, lines = 2)
        }
    } else Row(open.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 3, height = 21.5f)
            if (about.isNotEmpty()) Label(about, Modifier.padding(top = 3.dp), 13.5, colors.quiet, lines = 2)
        }
        if (picture.isNotEmpty()) Picture(picture, with(LocalDensity.current) { 68.dp.roundToPx() }, Modifier.size(68.dp), corner(8.dp))
    }
    Divider()
}

private val versus = Regex("\\s+(?:vs?\\.?|at|@)\\s+", RegexOption.IGNORE_CASE)
private val points = Regex("(\\d{1,3})\\s*[-–—:]\\s*(\\d{1,3})")

/** A match or another event, as X reported it in this batch. A later refresh can replace the score or remove it. */
@Composable
fun EventRow(app: App, data: JSONObject) {
    val name = data.optString("name")
    val score = data.optString("score")
    val by = data.optString("by")
    val detail = data.optString("detail")
    val at = data.optLong("startMs")
    val sides = name.split(versus).takeIf { it.size == 2 } ?: listOf(name)
    val counts = points.find(score)?.destructured?.toList()?.takeIf { sides.size == 2 }
    val start = data.optString("start").ifEmpty { if (at > 0) date("EEEdMMMjmm", at) else "" }
    val status = joined(if (counts == null) score else "", start, detail)
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Search") { app.search(data.optString("words")) }.padding(horizontal = 16.dp, vertical = 13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            sides.forEachIndexed { index, side ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(side, Modifier.weight(1f), 16, colors.strong, FontWeight.Bold, 2)
                    if (counts != null) Label(counts[index], Modifier.padding(start = 12.dp), 16, colors.strong, FontWeight.Bold)
                }
            }
            if (status.isNotEmpty()) Label(status, size = 13, color = colors.quiet, lines = 2)
            if (by.isNotEmpty()) Promoted(by)
        }
        val picture = data.optString("picture")
        if (picture.isNotEmpty() && counts == null) Picture(picture, with(LocalDensity.current) { 102.dp.roundToPx() }, Modifier.size(68.dp), corner(8.dp))
    }
    Divider()
}

@Composable
private fun Promoted(by: String) = Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    Icon(Icons.Boost, colors.quiet, size = 14.dp)
    Label("Promoted by $by", size = 13, color = colors.quiet, lines = 1)
}

/** What X wrote about a story, and the posts it comes from. [name] and [picture] are those of the row it was opened from. */
@Stable
class StoryScreen(private val id: String, private val name: String, private val picture: String = "") : Screen {
    override val key = "story:$id"
    private val fold = Fold()
    private var link: FoldScroll? = null
    private var sections = emptyList<Section>()
    private val pager = PagerState { 2 }
    private var whole by mutableStateOf(false)
    override val place get() = Site.story(id, if (pager.settledPage == 0) "top" else "latest")

    override suspend fun top(app: App) { fold.shift = 0f; app.live?.let { sections[pager.currentPage].top(app, it) } }

    override fun close(live: Live) {
        for (section in sections) live.feeds.forget(section.place.list)
        live.feeds.drop(key)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val link = link ?: FoldScroll(fold, app.bars).also { link = it }
        if (sections.isEmpty()) sections = listOf("Top" to "top", "Latest" to "latest").map { (label, side) ->
            Section(label, Site.story(id, side), "No posts yet", "Posts about this story will show up here.", pictures = true, link = link)
        }
        // A list can only be further down while the header is out of sight.
        LaunchedEffect(Unit) {
            snapshotFlow { fold.shift < fold.range }.collect { open -> if (open) sections.forEachIndexed { index, section -> if (index != pager.currentPage) section.scroll.requestScrollToItem(0) } }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, "Story") { Tap(Icons.Share, "Share") { app.share(Site.story(id, "top")) } }
            Layout({
                Header(live, Modifier.nestedScroll(link).scrollable(rememberScrollableState { by -> -sections[pager.currentPage].scroll.dispatchRawDelta(-by) }, Orientation.Vertical))
                Column(Modifier.background(colors.page)) { Sections(app, live, pager, Tabs.SEGMENTS) { sections } }
            }, Modifier.fillMaxSize().clipToBounds()) { parts, limits ->
                val header = parts[0].measure(Constraints.fixedWidth(limits.maxWidth))
                fold.resize(header.height.toFloat())
                val body = parts[1].measure(Constraints.fixed(limits.maxWidth, limits.maxHeight))
                layout(limits.maxWidth, limits.maxHeight) {
                    val top = header.height - fold.shift.roundToInt()
                    body.placeWithLayer(0, top)
                    header.placeWithLayer(0, top - header.height)
                }
            }
        }
    }

    @Composable
    private fun Header(live: Live, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val about = remember(live, live.account.self?.id) { live.feeds.info(key) }.value
        val listing = remember(live, live.account.self?.id) { live.feeds.follow(Site.story(id, "top").list) }
        val image = picture.ifEmpty { about?.optString("picture").orEmpty() }
        Column {
            if (image.isNotEmpty()) Picture(image, width, Modifier.fillMaxWidth().height(200.dp))
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                Label(name.ifEmpty { about?.optString("name").orEmpty() }, Modifier.semantics { heading() }, 23, colors.strong, FontWeight.Bold, height = 29f)
                if (about != null) {
                    var cut by remember { mutableStateOf(false) }
                    Column(Modifier.animateContentSize(Motion.quick())) { Text(about.optString("text"), if (whole) Int.MAX_VALUE else LINES) { if (it) cut = true } }
                    if (cut && !whole) Say("Show more", Modifier.offset(x = (-8).dp)) { whole = true }
                    Label(about.optString("note").ifEmpty { "Written by Grok from posts on X. It can be wrong." }, Modifier.padding(top = 10.dp), 13, colors.quiet)
                } else if (listing.problem.isEmpty()) Column(Modifier.padding(top = 14.dp).clearAndSetSemantics { contentDescription = "Loading" }, Arrangement.spacedBy(10.dp)) {
                    repeat(LINES) { Spacer(Modifier.fillMaxWidth(if (it == LINES - 1) .6f else 1f).height(12.dp).background(colors.bones, corner(4.dp))) }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    @Composable
    private fun Text(text: String, lines: Int, cut: (Boolean) -> Unit) = BasicText(text, Modifier.padding(top = 10.dp), maxLines = lines,
        overflow = TextOverflow.Ellipsis, style = style(15.5, colors.text, height = 23.5f), onTextLayout = { cut(it.hasVisualOverflow) })

    private companion object { const val LINES = 6 }
}
