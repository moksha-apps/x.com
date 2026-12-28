package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** A topic, one of the reader's lists, or a community they are in, that can have a tab on Home. */
class Offer(row: JSONObject) {
    val id: String = row.getString("id")
    val kind: String = row.getString("kind")
    val list = kind != "topic"
    val word = when (kind) { "list" -> "List"; "community" -> "Community"; else -> "Topic" }
    val name: String = row.getString("name")
    /** What its tab on Home says. */
    val tab: String = row.optString("tab")
    val glyph = if (kind == "list") Icons.Lists else if (list) Icons.Communities else TopicIcons.of(row.optString("icon"))
}

private val HOME = Place("/home")

/** Which topics and lists have a tab on Home. Local ordering leaves the website’s tabs alone. */
@Stable
class TimelinesScreen : Screen {
    override val key = "timelines"
    private val scroll = LazyListState()
    private var typed by mutableStateOf("")
    private var editing by mutableStateOf(false)
    private var open by mutableStateOf(true)
    private var tries by mutableIntStateOf(0)
    private var failed by mutableStateOf(false)
    /** What the reader chose here, until X's own answer says the same. */
    private val wanted = mutableStateMapOf<String, Boolean>()
    private val busy = mutableStateMapOf<String, Boolean>()

    override suspend fun top(app: App) = scroll.animateScrollToItem(0)

    override fun back() = editing.also { editing = false }

    private fun set(app: App, live: Live, offer: Offer, on: Boolean) {
        val target = "setTimeline ${offer.id}"
        val args = { now: Boolean -> JSONObject().put("id", offer.id).put("kind", offer.kind).put("name", offer.name).put("on", now) }
        live.actions.wish(target, on, { if (it) busy[offer.id] = true else busy.remove(offer.id) }, { wanted[offer.id] = it },
            { live.actions.write("setTimeline", target, args(it), HOME) }) { result, held ->
            shut(live)
            if (result == Outcome.FAILED) { wanted[offer.id] = held; app.tell("Couldn’t ${if (held) "unpin" else "pin"} ${offer.name}") }
            else { wanted.remove(offer.id); app.tell("Not confirmed by X", "Check on X") { reorder(app, live) } }
        }
    }

    private fun reorder(app: App, live: Live) {
        app.reveal(HOME, "Timelines") { sheet(live) }
        app.scope.launch {
            snapshotFlow { app.away }.run { first { it }; first { !it } }
            shut(live)
        }
    }

    /** Opens X's own page of timelines. A page loaded a moment ago still has a copy of Home that does not react, so it is asked again. */
    private suspend fun sheet(live: Live): Boolean {
        repeat(5) { if (live.actions.view("showTimelines", "sheet home", JSONObject().put("on", true))) return true }
        return false
    }

    /** X's own page of timelines stays open where it was left, and it would cover the buttons of posts. */
    private suspend fun shut(live: Live) { live.web.at(HOME) { live.actions.view("showTimelines", "shut home", JSONObject().put("on", false)) } }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val offers = live.feeds.info("offers")
        val source = live.feeds.info("tabs").value
        LaunchedEffect(source) {
            val names = source?.optJSONArray("pins") ?: return@LaunchedEffect
            app.pins.keep(List(names.length()) { names.getString(it) })
        }
        val tabs = app.pins.tabs
        // The tabs know a new order at once, and X's list of offers only after its page was loaded anew.
        val pinned = remember(offers.value, tabs) { offers.value?.optJSONArray("pinned").offers().sortedBy { tabs.indexOf(it.tab).let { at -> if (at < 0) tabs.size else at } } }
        val all = remember(offers.value, pinned) { (pinned + offers.value?.optJSONArray("all").offers()).distinctBy { it.id } }
        LaunchedEffect(offers.value) { wanted.keys.retainAll { it in busy } }
        LaunchedEffect(tries) {
            // What X said before this page opened arrives at once. X says it again only after its page was loaded anew.
            withTimeoutOrNull(400) { while (offers.value == null) delay(30) }
            if (offers.value != null) return@LaunchedEffect
            // X keeps a failed answer too, until its page is loaded anew.
            if (tries > 0) live.web.again(HOME)
            // X reads what it offers when its own sheet opens, and that sheet is never left open.
            withContext(NonCancellable) {
                live.web.at(HOME) {
                    if (sheet(live)) withTimeoutOrNull(6_000) { while (offers.value == null) delay(50) }
                    live.actions.view("showTimelines", "shut home", JSONObject().put("on", false))
                }
            }
            failed = offers.value == null
        }
        TopBar(app, "Timelines")
        Divider()
        when {
            offers.value != null -> Rows(app, live, pinned, all)
            failed -> Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { failed = false; tries++ }
            else -> Box(Modifier.fillMaxWidth().padding(top = 40.dp), Alignment.Center) { Ring() }
        }
    }

    @Composable
    private fun Rows(app: App, live: Live, pinned: List<Offer>, all: List<Offer>) {
        val was = remember(pinned) { pinned.mapTo(HashSet()) { it.id } }
        val fits = { offer: Offer -> offer.name.contains(typed.trim(), true) }
        val (on, off) = all.partition { wanted[it.id] ?: (it.id in was) }
        val mine = on.filter(fits)
        val tabs = app.pins.tabs
        val order = app.pins.tabOrder
        val canMove = editing && typed.isBlank() && busy.isEmpty() && tabs.size > 1 &&
            on.map { it.tab } == tabs
        val (others, topics) = off.filter(fits).partition { it.list }
        val parts = others.groupBy { it.word }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = bottom)) {
            item("search") { Search() }
            if (mine.isNotEmpty()) {
                item("pinned") {
                    Head("Pinned") {
                        Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { editing = !editing }.padding(horizontal = 16.dp), Alignment.Center) {
                            Label(if (editing) "Done" else "Edit", size = 16, color = if (editing) colors.link else colors.quiet)
                        }
                    }
                }
                if (canMove) item("local") {
                    Label("Move pinned tabs on this phone", Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
                }
                if (editing && typed.isNotBlank()) item("clear") {
                    SettingRow("Clear search to reorder tabs") { typed = "" }
                }
                items(mine, { "row ${it.id}" }) { offer ->
                    Column(Modifier.animateItem()) {
                        OfferRow(offer, Modifier, offer.word, editing, Icons.Minus, colors.danger, "Unpin") { set(app, live, offer, false) }
                        if (canMove) OrderButtons(offer.name, offer.tab, tabs) { order.change(app, it) }
                    }
                }
                if (editing && order.preference.isNotEmpty()) item("reset") {
                    SettingRow("Use X’s timeline order") { order.change(app, emptyList()) }
                }
                if (editing && on.size > 1) item("order") {
                    Label("Change the order on X", Modifier.fillMaxWidth().clickable(role = Role.Button) { reorder(app, live) }.padding(horizontal = 16.dp, vertical = 14.dp), 15, colors.link)
                }
            }
            for ((word, some) in parts) {
                item("part $word") { Head(if (word == "List") "Lists" else "Communities") }
                items(some, { "row ${it.id}" }) { offer -> OfferRow(offer, Modifier.animateItem(), "", true, Icons.Plus, colors.repost, "Pin") { set(app, live, offer, true) } }
            }
            if (topics.isNotEmpty()) {
                item("topics") {
                    Head("Topics", Modifier.clickable(onClickLabel = if (open) "Collapse" else "Expand", role = Role.Button) { open = !open }) {
                        Icon(Icons.Down, colors.strong, Modifier.padding(horizontal = 18.dp).graphicsLayer { rotationZ = if (open) 0f else -90f }, 20.dp)
                    }
                }
                if (open || typed.isNotBlank()) items(topics, { "row ${it.id}" }) { offer ->
                    OfferRow(offer, Modifier.animateItem(), "", true, Icons.Plus, colors.repost, "Pin") { set(app, live, offer, true) }
                }
            }
            if (mine.isEmpty() && others.isEmpty() && topics.isEmpty()) item("none") { Blank("No timelines found", "Try another word.") }
        }
    }

    @Composable
    private fun Search() {
        val focus = LocalFocusManager.current
        BasicTextField(typed, { typed = it.take(60) }, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp).semantics { contentDescription = "Search timelines" },
            textStyle = style(16, colors.text), singleLine = true, cursorBrush = SolidColor(colors.accent),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions { focus.clearFocus() }) { inner ->
            Row(Modifier.background(colors.field, CircleShape).heightIn(min = 48.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Search, colors.quiet, size = 22.dp)
                Box(Modifier.padding(horizontal = 14.dp).weight(1f)) {
                    if (typed.isEmpty()) Label("Search", size = 16, color = colors.quiet, lines = 1)
                    inner()
                }
                if (typed.isNotEmpty()) Tap(Icons.Close, "Clear", tint = colors.quiet, size = 18.dp) { typed = "" }
            }
        }
    }

    @Composable
    private fun Head(text: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) =
        Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(text, Modifier.padding(start = 16.dp).weight(1f).semantics { heading() }, 16, colors.strong, FontWeight.Bold, 1)
            end()
        }

    @Composable
    private fun OfferRow(offer: Offer, modifier: Modifier, kind: String, ready: Boolean, glyph: Glyph, fill: Color, word: String, change: () -> Unit) =
        Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(colors.field, RoundedCornerShape(12.dp)), Alignment.Center) { Icon(offer.glyph, colors.strong, size = 22.dp) }
            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                Label(offer.name, size = 16, color = colors.text, lines = 2)
                if (kind.isNotEmpty()) Label(kind, size = 14, color = colors.quiet, lines = 1)
            }
            if (ready) Box(Modifier.size(48.dp).clickable(offer.id !in busy, role = Role.Button, onClick = change).semantics { contentDescription = "$word ${offer.name}" }, Alignment.Center) {
                Box(Modifier.size(20.dp).background(fill, CircleShape), Alignment.Center) { Icon(glyph, colors.page, size = 14.dp) }
            }
        }
}

private fun JSONArray?.offers() = this?.let { rows -> List(rows.length()) { Offer(rows.getJSONObject(it)) } }.orEmpty()
