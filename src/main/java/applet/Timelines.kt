package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** What a tab of Home shows: a "list", a "topic" or a "community", and the number X knows it by. */
private class Pinned(val kind: String, val id: String)

/** What the page could prove of a tab. X never says it, so a tab without a name of its own, or one that wasn't opened yet, has nothing here. */
private fun pinned(live: Live, tab: String): Pinned? {
    val tabs = live.feeds.info("kinds").value?.optJSONArray("tabs") ?: return null
    return List(tabs.length()) { tabs.optJSONObject(it) }.find { it?.optString("tab") == tab }?.let { Pinned(it.optString("kind"), it.optString("id")) }
}

private fun Pinned.words(live: Live) = when (kind) {
    "list" -> joined("List", live.rolls[id].people)
    "community" -> "Community"
    "topic" -> "Topic"
    else -> ""
}

/** Says above the posts of a tab that they are from a list or a community, and opens its own page. */
@Composable
internal fun PinnedHead(app: App, live: Live, tab: String) {
    val what = pinned(live, tab) ?: return
    val list = what.kind == "list"
    if (what.id.isEmpty() || !list && what.kind != "community") return
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(if (list) Icons.Lists else Icons.Communities, colors.quiet, size = 18.dp)
            Label(what.words(live), Modifier.weight(1f), 14, colors.quiet)
            Say(if (list) "Open list" else "Open community") { if (list) app.list(what.id) else app.community(what.id) }
        }
        Divider()
    }
}

/** The tabs of Home and their order on this phone. X's own page is where a topic or list gets a tab or loses it. */
@Stable
class TimelinesScreen : Screen {
    override val heading get() = "Timelines"
    override val key = "timelines"
    private val rows = LazyListState()

    override suspend fun top(app: App) = rows.glide()

    private fun choose(app: App, live: Live) = app.onSite(Place("/home"), "Timelines", "Press the button at the end of the tabs to pin, unpin or move them.") { app.scope.launch { live.web.again(Place("/home")) } }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val source = live.feeds.info("tabs").value
        LaunchedEffect(source) {
            val names = source?.optJSONArray("pins") ?: return@LaunchedEffect
            app.pins.keep(List(names.length()) { names.getString(it) })
        }
        val order = app.pins.tabOrder
        val tabs = app.pins.tabs
        val moves = remember(app) { Reorder(rows) { order.change(app, it) } }
        LaunchedEffect(tabs) { if (moves.held == null) moves.order = tabs }
        TopBar(app, "Timelines")
        SearchBox("", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), "Find a topic or list") { app.open(FindTimelineScreen()) }
        Label(if (tabs.isEmpty()) "Topics and lists you pin on X get a tab on Home." else "Drag to change the order on this phone. For you and Following stay first.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), 14.5, colors.quiet)
        if (tabs.isNotEmpty()) Eyebrow("Pinned")
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
        LazyColumn(Modifier.fillMaxSize(), rows, PaddingValues(bottom = bottom)) {
            items(moves.order.ifEmpty { tabs }, { it }) { tab ->
                Column((if (moves.held == tab) Modifier else settling()).lifted(moves, tab).background(colors.page)) {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Handle(moves, tab, tab)
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 8.dp)) {
                            Label(tab, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
                            val words = pinned(live, tab)?.words(live).orEmpty()
                            if (words.isNotEmpty()) Label(words, Modifier.padding(top = 1.dp), 13, colors.quiet)
                        }
                        Tap(Icons.Close, "Unpin $tab on X", tint = colors.quiet) { choose(app, live) }
                    }
                    Divider()
                }
            }
            if (order.preference.isNotEmpty()) item("reset") { Line("Use X’s order", detail = "Forget the order kept on this phone", leads = false) { order.change(app, emptyList()) } }
            item("site") { Line("Pin a topic or list", detail = "Opens x.com, for every place you use X", out = true) { choose(app, live) } }
        }
    }
}

/** Looks for something to pin: what is on Home already, the reader's own Lists, and the Lists X finds for the words. */
@Stable
class FindTimelineScreen : Screen {
    override val key = "timelines:find"
    override val bare = true
    private var typed by mutableStateOf("")
    private var own by mutableStateOf<Section?>(null)
    private var found by mutableStateOf<Section?>(null)
    override val place get() = (found ?: own)?.place

    override suspend fun top(app: App) { app.live?.let { (found ?: own)?.top(app, it) } }
    override fun back() = typed.isNotEmpty().also { typed = "" }
    override fun close(live: Live) { for (section in listOfNotNull(own, found)) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val self = live.account.self ?: return@Column
        LaunchedEffect(self.handle) {
            own = Section("Your lists", Site.lists(self.handle), "No lists yet", "Search for one above, or make your own on the Lists page.", art = Art.BANDS, covers = true)
        }
        LaunchedEffect(typed) {
            val words = typed.trim()
            if (words.isNotEmpty()) delay(500)
            if (words == found?.label.orEmpty()) return@LaunchedEffect
            val old = found
            found = if (words.isEmpty()) null else Section(words, Site.search(words, "list", "lists"), "No list called “$words”", "Try another name. X keeps its topics on Home.", art = Art.BANDS, covers = true, head = { Here(app, words) })
            old?.let { live.feeds.forget(it.place.list) }
        }
        TopBar(app, "Find a timeline")
        SearchField(typed, "Search your tabs and X’s lists", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), WORDS_MAX) { typed = it }
        val shown = found ?: own ?: return@Column
        key(shown.label) { Sections(app, live, remember { PagerState { 1 } }) { listOf(shown) } }
    }

    /** The tabs of Home that have the words, above the Lists X finds. */
    @Composable
    private fun Here(app: App, words: String) = Column {
        val tabs = app.pins.tabs.filter { it.contains(words, true) }
        if (tabs.isNotEmpty()) {
            Eyebrow("On Home already")
            for (tab in tabs) { Line(tab, glyph = Icons.Pin) { app.timelines() }; Divider() }
        }
        Line("Look for a topic", detail = "X shows its topics on Home, behind the button at the end of the tabs", out = true) {
            app.onSite(Place("/home"), "Topics", "Press the button at the end of the tabs, then look for “${words.points(40)}” and press the pin next to it.") { app.scope.launch { app.live?.web?.again(Place("/home")) } }
        }
        Divider()
        Eyebrow("Lists")
    }
}
