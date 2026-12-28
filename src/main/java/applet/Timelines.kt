package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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

/** A topic, one of the reader's lists, or a community they are in, that can have a tab on Home. */
class Offer(row: JSONObject) {
    val id: String = row.getString("id")
    val kind: String = row.getString("kind")
    val list = kind != "topic"
    val word = when (kind) { "list" -> "List"; "community" -> "Community"; else -> "Topic" }
    val name: String = row.getString("name")
    /** What its tab on Home says. */
    val tab: String = row.optString("tab")
    val glyph = if (kind == "list") Icons.Lists else if (list) Icons.Communities else Icons.Topic
}

private val HOME = Place("/home")

/** Which topics and lists have a tab on Home. Local ordering leaves the website’s tabs alone. */
@Stable
class TimelinesScreen : Screen {
    override val key = "timelines"
    private val scroll = LazyListState()
    private val rows = LazyListState()
    private var typed by mutableStateOf("")
    private var editing by mutableStateOf(false)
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
        AnimatedContent(editing, transitionSpec = { Motion.swap }, label = "editing") { edits ->
            if (edits) Column { Edit(app, live, pinned) }
            else Column {
                TopBar(app, "Timelines") { if (pinned.isNotEmpty()) Tap(Icons.Edit, "Edit pinned") { editing = true } }
                SearchField(typed, "Find a topic or list", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 60) { typed = it }
                when {
                    offers.value != null -> Rows(app, live, pinned, all)
                    failed -> Failed(app, null) { failed = false; tries++ }
                    else -> Bones(people = 22.dp, square = true)
                }
            }
        }
    }

    @Composable
    private fun Rows(app: App, live: Live, pinned: List<Offer>, all: List<Offer>) {
        val was = remember(pinned) { pinned.mapTo(HashSet()) { it.id } }
        val seeks = typed.isNotBlank()
        val held = { offer: Offer -> wanted[offer.id] ?: (offer.id in was) }
        val fits = all.filter { it.name.contains(typed.trim(), true) }
        // While the reader looks for one, those already pinned stand among the others with a check.
        val mine = if (seeks) emptyList() else fits.filter(held)
        val rest = if (seeks) fits else fits.filterNot(held)
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = bottom)) {
            if (!seeks) {
                item("pinned") {
                    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Eyebrow("Pinned", Modifier.weight(1f))
                        if (mine.isNotEmpty()) Say("Edit") { editing = true }
                    }
                }
                if (mine.isEmpty()) item("no pins") { Label("Pin a topic or list below to give it a tab on Home.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 13.5, colors.quiet) }
                items(mine, { "row ${it.id}" }) { offer -> OfferRow(offer, Modifier.animateItem(), offer.word, true) { set(app, live, offer, false) } }
            }
            for ((word, some) in listOf("Topics" to rest.filter { !it.list }, "Lists" to rest.filter { it.kind == "list" }, "Communities" to rest.filter { it.kind == "community" })) if (some.isNotEmpty()) {
                item("part $word") { Eyebrow(word, Modifier.animateItem()) }
                items(some, { "row ${it.id}" }) { offer -> OfferRow(offer, Modifier.animateItem(), if (held(offer)) "Pinned" else "", held(offer)) { set(app, live, offer, !held(offer)) } }
            }
            if (fits.isEmpty()) item("none") { Blank("Nothing called “${typed.trim()}”", "Try a shorter word.") }
        }
    }

    /** The tabs of Home in the order of this phone. X keeps its own, which is changed on its page. */
    @Composable
    private fun Edit(app: App, live: Live, pinned: List<Offer>) {
        val order = app.pins.tabOrder
        val tabs = app.pins.tabs
        val moves = remember(app) { Reorder(rows) { order.change(app, it) } }
        LaunchedEffect(tabs) { if (moves.held == null) moves.order = tabs }
        TopBar(app, "Edit pinned", close = true, leave = { editing = false }) { Pill("Done", Modifier.padding(end = 8.dp), fill = colors.action, ink = colors.onAction) { editing = false } }
        Label("Drag to change the order on this phone. For you and Following stay first.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), 14.5, colors.quiet)
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
        LazyColumn(Modifier.fillMaxSize(), rows, PaddingValues(bottom = bottom)) {
            items(moves.order.ifEmpty { tabs }, { it }) { tab ->
                val offer = pinned.find { it.tab == tab }
                Column((if (moves.held == tab) Modifier else Modifier.animateItem()).lifted(moves, tab).background(colors.page)) {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Handle(moves, tab, tab)
                        Label(offer?.name ?: tab, Modifier.weight(1f).padding(horizontal = 6.dp), 15, colors.strong, FontWeight.Medium, 2)
                        if (offer != null) Tap(Icons.Close, "Unpin ${offer.name}", tint = colors.danger, enabled = offer.id !in busy) { set(app, live, offer, false) }
                    }
                    Divider()
                }
            }
            if (order.preference.isNotEmpty()) item("reset") { Line("Use X’s order", detail = "Forget the order kept on this phone", leads = false) { order.change(app, emptyList()) } }
            item("site") { Line("Change the order on X", detail = "Opens x.com, for every place you use X") { reorder(app, live) } }
        }
    }

    @Composable
    private fun OfferRow(offer: Offer, modifier: Modifier, detail: String, on: Boolean, change: () -> Unit) = Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(offer.glyph, colors.accent)
            Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
                Label(offer.name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
                if (detail.isNotEmpty()) Label(detail, size = 13.5, color = colors.quiet)
            }
            Tap(if (on) Icons.Check else Icons.Pin, if (on) "${offer.name} is pinned. Unpin" else "Pin ${offer.name}", tint = if (on) colors.accent else colors.quiet, enabled = offer.id !in busy, action = change)
        }
        Divider()
    }
}

private fun JSONArray?.offers() = this?.let { rows -> List(rows.length()) { Offer(rows.getJSONObject(it)) } }.orEmpty()
