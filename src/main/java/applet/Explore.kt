package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import kotlin.math.roundToInt

/** What many people post about now: X's own stories, trends and posts, in tabs. */
@Stable
class ExploreScreen : Screen {
    override val key = "explore"
    private val sections = listOf(section("Explore", Site.explore), section("Trending", Site.explore("trending")),
        section("News", Site.explore("news")), section("Sports", Site.explore("sports")))
    private val pager = PagerState { sections.size }
    override val place get() = sections[pager.settledPage].place

    private fun section(label: String, place: Place) = Section(label, place, "Nothing here for now", "Pull down to look again.")
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize().nestedScroll(remember(app) { DrawerSwipe(app) })) {
        FoldingSections(app, live, pager, sections) {
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MenuButton(app, live)
                SearchBox("", Modifier.padding(horizontal = 8.dp).weight(1f)) { app.open(SearchScreen()) }
                Tap(Icons.Settings, "Explore settings") { app.reveal(Place("/settings/explore"), "Explore settings") }
            }
        }
    }
}

/** Words many people post. A paid one says who paid for it. */
@Composable
fun TrendRow(app: App, data: JSONObject, place: Place) {
    val name = data.optString("name")
    val context = listOf(data.optString("rank"), data.optString("context")).filter { it.isNotEmpty() }.joinToString(" • ")
    val detail = data.optString("detail")
    val by = data.optString("by")
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Search") { app.search(data.optString("words")) }) {
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(3.dp)) {
            if (context.isNotEmpty()) Label(context, size = 14, color = colors.quiet, weight = FontWeight.Bold, lines = 1)
            Label(name, size = 16, color = colors.strong, weight = FontWeight.Bold, lines = 2)
            if (detail.isNotEmpty()) Label(detail, size = 14, color = if (by.isEmpty()) colors.quiet else colors.text, lines = 2)
            if (by.isNotEmpty()) Promoted(by, colors.quiet)
        }
        Tap(Icons.More, "Options for $name", tint = colors.quiet, size = 18.dp) { app.reveal(place, "Trends") }
    }
}

/** A story X wrote from posts. */
@Composable
fun StoryRow(app: App, data: JSONObject) = Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open story") { app.story(data.optString("id"), data.optString("name")) }) {
    val faces = remember(data) { data.optJSONArray("faces")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty() }
    Row(Modifier.padding(12.dp)) {
        Column(Modifier.weight(1f).heightIn(min = 78.dp).padding(end = 12.dp), Arrangement.SpaceBetween) {
            Label(data.optString("name"), size = 16, color = colors.strong, weight = FontWeight.Bold, lines = 3)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Faces(faces, 20.dp, Modifier.padding(end = 8.dp))
                Label(data.optString("context"), size = 14, color = colors.quiet, lines = 2)
            }
        }
        Picture(data.optString("picture"), with(LocalDensity.current) { 78.dp.roundToPx() }, Modifier.size(78.dp), RoundedCornerShape(8.dp))
    }
    Divider()
}

/** Show the event as X reported it in this batch. A later refresh can replace the score or remove it. */
@Composable
fun EventRow(app: App, data: JSONObject) {
    val picture = data.optString("picture")
    val ink = if (picture.isEmpty()) colors.text else Color.White
    val score = data.optString("score")
    val at = data.optLong("startMs")
    val status = when {
        score.isNotEmpty() -> score
        data.optString("start").isNotEmpty() -> data.optString("start")
        at > 0 -> date("EEEdMMMjmm", at)
        else -> ""
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clickable(onClickLabel = "Search") { app.search(data.optString("words")) }) {
        if (picture.isNotEmpty()) Picture(picture, constraints.maxWidth, Modifier.matchParentSize())
        val cover = if (picture.isEmpty()) Modifier else Modifier.heightIn(min = maxWidth * 9 / 16)
            .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .25f), 1f to Color.Black.copy(alpha = .85f)))
        Column(Modifier.fillMaxWidth().then(cover).padding(16.dp), Arrangement.spacedBy(4.dp, Alignment.Bottom)) {
            Label(data.optString("name"), size = 19, color = ink, weight = FontWeight.Bold, lines = 2)
            if (status.isNotEmpty()) Label(status, size = 16, color = ink, weight = FontWeight.Medium, lines = 2)
            val detail = data.optString("detail")
            if (detail.isNotEmpty()) Label(detail, size = 14, color = ink, lines = 2)
            val by = data.optString("by")
            if (by.isNotEmpty()) Promoted(by, ink)
        }
    }
}

@Composable
private fun Promoted(by: String, tint: Color) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.ArrowUp, tint, Modifier.border(1.dp, tint, RoundedCornerShape(3.dp)).padding(2.dp).rotate(45f), 11.dp)
    Label("Promoted by $by", Modifier.padding(start = 6.dp), 14, tint, lines = 1)
}

/** What X wrote about a story, and the posts it comes from. [name] is the title of the row it was opened from. */
@Stable
class StoryScreen(private val id: String, private val name: String) : Screen {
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
            TopBar(app, "") { Tap(Icons.Share, "Share") { app.share(Site.story(id, "top")) } }
            Layout({
                Header(live, Modifier.nestedScroll(link).scrollable(rememberScrollableState { by -> -sections[pager.currentPage].scroll.dispatchRawDelta(-by) }, Orientation.Vertical))
                Column(Modifier.background(colors.page)) { Sections(app, live, pager) { sections } }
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
    private fun Header(live: Live, modifier: Modifier) = Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val about = remember(live, live.account.self?.id) { live.feeds.info(key) }.value
        val listing = remember(live, live.account.self?.id) { live.feeds.follow(Site.story(id, "top").list) }
        Label(name, Modifier.semantics { heading() }, 24, colors.strong, FontWeight.ExtraBold)
        when {
            about != null -> {
                var cut by remember { mutableStateOf(false) }
                BasicLabel(about.optString("text"), if (whole) Int.MAX_VALUE else LINES) { if (it) cut = true }
                if (cut && !whole) Label("Show more", Modifier.clickable(role = Role.Button) { whole = true }.padding(vertical = 4.dp), 16, colors.link)
                val note = about.optString("note")
                if (note.isNotEmpty()) Label(note, Modifier.padding(top = 10.dp), 13, colors.quiet)
            }
            listing.problem.isEmpty() -> Column(Modifier.padding(top = 12.dp).clearAndSetSemantics { contentDescription = "Loading" }, Arrangement.spacedBy(8.dp)) {
                repeat(LINES) { Spacer(Modifier.fillMaxWidth(if (it == LINES - 1) .6f else 1f).height(13.dp).background(colors.field, RoundedCornerShape(4.dp))) }
                Spacer(Modifier.height(50.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    @Composable
    private fun BasicLabel(text: String, lines: Int, cut: (Boolean) -> Unit) = androidx.compose.foundation.text.BasicText(text, Modifier.padding(top = 10.dp), maxLines = lines,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = style(16, colors.text, height = 21f), onTextLayout = { cut(it.hasVisualOverflow) })

    private companion object { const val LINES = 5 }
}
