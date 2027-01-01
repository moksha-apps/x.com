package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** One draft or scheduled post that X keeps. Without [plain] it holds more than words. */
@Immutable
private class Unsent(json: JSONObject) {
    val id: String = json.optString("id")
    val text: String = json.optString("text")
    val at = json.optLong("at")
    val state: String = json.optString("state")
    val reply: String = json.optString("reply")
    val handle: String = json.optString("handle")
    val quote: String = json.optString("quote")
    val plain = json.optBoolean("plain")
}

/** Said wherever drafts are listed or counted and that may not be all of them. */
internal const val MISSED = "An earlier version of this applet may have kept more drafts than can be found."

/** What is written but not sent: X's own drafts, those that stay on this phone, and the posts X will send later. */
@Stable
class UnsentScreen(first: Int = 0) : Screen {
    override val heading get() = "Drafts"
    override val key = "unsent"
    private val pager = PagerState(first) { 2 }
    override val place get() = if (pager.settledPage == 0) Site.unsent else Site.scheduled
    override val bare = true

    private var editing by mutableStateOf(false)
    private var ticked by mutableStateOf(emptySet<String>())
    private val scrolls = List(2) { LazyListState() }

    override fun back(): Boolean { val was = editing; stop(); return was }
    private fun stop() { editing = false; ticked = emptySet() }

    override fun close(live: Live) { live.feeds.drop("unsent"); live.feeds.drop("scheduled") }

    override suspend fun top(app: App) = scrolls[pager.currentPage].glide()

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val lists = listOf("unsent", "scheduled").map { name ->
            val info = remember(live) { live.feeds.info(name) }
            val said = info.value
            info to remember(said) { said?.optJSONArray("posts").items(::Unsent) }
        }
        val here = live.drafts.list.filter { it.stage != Stage.OPEN }
        // X's own ones are deleted on X, so only those on this phone can be chosen.
        val all = if (pager.currentPage == 0) here.map { it.token } else emptyList()
        LaunchedEffect(Unit) { snapshotFlow { pager.currentPage }.drop(1).collect { stop() } }
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Swap(editing) { choosing ->
                if (choosing) TopBar(app, if (ticked.isEmpty()) "Select drafts" else "${ticked.size} selected", edge = false, close = true, leave = ::stop) {
                    if (all.size > 1) Say(if (ticked.size == all.size) "None" else "All") { ticked = if (ticked.size == all.size) emptySet() else all.toSet() }
                    Tap(Icons.Trash, "Delete", tint = if (ticked.isEmpty()) colors.quiet else colors.danger, enabled = ticked.isNotEmpty()) { ask(app, live, ticked) }
                } else TopBar(app, "Drafts", edge = false) {
                    if (all.isNotEmpty()) Tap(Icons.Edit, "Select drafts") { editing = true }
                }
            }
            WordTabs(listOf("Drafts", "Scheduled"), pager, even = true) { index -> scope.launch { if (index == pager.currentPage) top(app) else pager.turn(index) } }
            Divider()
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !editing) { page ->
                val (info, posts) = lists[page]
                List(app, live, page, info, if (page == 0) here else emptyList(), posts)
            }
        }
    }

    @Composable
    private fun List(app: App, live: Live, page: Int, info: Info, here: List<Draft>, posts: List<Unsent>) {
        val said = info.value
        val place = if (page == 0) Site.unsent else Site.scheduled
        var late by remember { mutableStateOf(false) }
        Overdue(app, said == null && !late && pager.settledPage == page, 12_000) { late = true }
        val unread = page == 0 && live.drafts.unread
        if (!unread && said != null && posts.isEmpty() && here.isEmpty() && (page == 1 || !live.drafts.marred) && !said.optBoolean("more")) return Message(
            if (page == 1) "Nothing scheduled" else if (live.drafts.sure) "No drafts" else "No drafts found",
            if (page == 0) (if (live.drafts.hinted) "Leave a post half-written and it waits here. $MISSED" else "Leave a post half-written and it waits here.") else "Posts scheduled on X appear here. Times saved on this phone stay in Drafts.",
            "Write a post", art = Art.STILL) { app.compose() }
        LazyColumn(Modifier.fillMaxSize(), scrolls[page]) {
            if (unread) item("unread") { Banner("The drafts on this phone couldn’t be opened. Nothing was deleted.", Icons.Warning, action = "Try again") { app.scope.launch { app.resume(live) } } }
            if (page == 0 && live.drafts.marred) item("broken") {
                val silent = live.drafts.silent && !unread
                Banner("Some draft storage couldn’t be read. It’s kept as it is.", Icons.Warning, action = if (silent) "Try again" else "") { if (silent) app.scope.launch { app.resume(live) } }
            }
            if (page == 0 && !unread && live.drafts.hinted) item("unsure") { Label(MISSED, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 13, colors.quiet) }
            items(here, { it.token }, { "draft" }) { draft ->
                val poll = draft.poll
                val title = when {
                    draft.communityId.isNotEmpty() -> draft.seen(null)
                    draft.thread -> "Thread · ${draft.parts.size} posts"
                    poll != null -> "Poll · ${span(poll.minutes)}"
                    draft.at > 0 -> "Draft · ${plannedTime(draft.at, draft.zone)}"
                    draft.audience != Draft.EVERYONE -> audienceLine(draft.audience)
                    else -> ""
                }
                val note = if (draft.failing) "The last change isn’t saved on this phone. Open it to try again." else when (draft.stage) {
                    Stage.FAILED -> "Not sent. ${on(draft.changed)}"
                    else -> if (draft.held) "An older copy. A newer one can’t be read right now." else if (draft.sent) "X confirmed this was posted. Delete it when you like." else if (draft.doubt) "It may already be on X. Check before you post it again."
                        else on(draft.changed) + if (draft.lost == 0) "" else if (draft.lost == 1) " · A photo or video is missing" else " · ${draft.lost} photos or videos are missing"
                }
                val summary = listOf(title, draft.parts[0].text).filter(String::isNotBlank).joinToString(" · ")
                Row(app, live, draft.token, summary, note, draft.replyTo?.author?.handle.orEmpty(), settling()) {
                    if (!draft.going) app.open(ComposerScreen(draft))
                }
            }
            items(posts, { it.id }, { "draft" }) { post ->
                val failed = post.at > 0 && post.state != "Scheduled" && post.state.isNotEmpty()
                val note = when {
                    failed -> "X couldn’t send this"
                    post.at > 0 -> date("EEEEdMMMMjmm", post.at)
                    post.quote.isNotEmpty() -> "Quote · Kept by X"
                    else -> "Kept by X"
                }
                Row(app, live, post.id, post.text, note, post.handle, settling(), false, if (post.at > 0) if (failed) Icons.Warning else Icons.Clock else null) {
                    if (post.at > 0) app.show { Timed(app, live, post) } else edit(app, live, false, post.text, "finish it there")
                }
            }
            if (said == null) item("wait") {
                if (late || info.failed) Failed(app, place) { late = false; info.failed = false; app.scope.launch { live.web.again(place) } }
                // Those on this phone stand above already.
                else if (page == 0) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Ring(size = 16.dp)
                    Label("Looking for drafts kept by X", size = 13.5, color = colors.quiet)
                }
                else Column { repeat(5) { Shape() } }
            } else if (said.optBoolean("more")) item("more") {
                Line("See the rest on X", out = true) { app.reveal(place, if (page == 0) "Drafts" else "Scheduled posts") }
            }
        }
    }

    /** What can be done with a post that X will send by itself. */
    @Composable
    private fun Timed(app: App, live: Live, post: Unsent) {
        SheetTitle(date("EEEEdMMMMjmm", post.at))
        fun on(todo: String) = edit(app, live, true, post.text, todo)
        SheetRow("Post now", Icons.Send, detail = "On x.com") { on("take its time off to post it now") }
        SheetRow("Edit", Icons.Edit, detail = "On x.com") { on("change it there") }
        SheetRow("Change the time", Icons.Clock, detail = "On x.com") { on("press its date to choose another time") }
        SheetRow("Delete", Icons.Trash, colors.danger, detail = "On x.com") { remove(app, live, true, post.text) }
    }

    /** Only the drafts on this phone. */
    private fun ask(app: App, live: Live, which: Set<String>) {
        val one = which.size == 1
        app.ask(if (one) "Delete this draft?" else "Delete ${which.size} drafts?", "${if (one) "It’s" else "They’re"} only on this phone, so this can’t be undone.", "Delete") {
            stop()
            live.drafts.list.filter { it.token in which && !it.going }.forEach(live::discard)
        }
    }

    /** X deletes its own from its own list. */
    private fun remove(app: App, live: Live, timed: Boolean, text: String) = find(app, live, timed, text, "delete it here")

    /** X's page never says which saved post its composer holds, so the reader opens the right one from the list. */
    private fun edit(app: App, live: Live, timed: Boolean, text: String, todo: String) = find(app, live, timed, text, "open it, then $todo")

    private fun find(app: App, live: Live, timed: Boolean, text: String, todo: String) {
        val from = if (timed) Site.scheduled else Site.unsent
        val what = if (text.isBlank()) "it" else "“${text.replace(Regex("\\s+"), " ").trim().points(40)}”"
        app.onSite(from, if (timed) "Scheduled posts" else "Drafts", "Look for $what in this list and $todo.") { app.scope.launch { live.web.again(from) } }
    }

    @Composable
    private fun Row(app: App, live: Live, id: String, text: String, note: String, to: String, modifier: Modifier, mine: Boolean = true, glyph: Glyph? = null, open: () -> Unit) {
        val on = id in ticked
        val fill by animateColorAsState(if (on) colors.unread else colors.page, Motion.quick(), label = "chosen")
        val tick = { editing = true; ticked = if (on) ticked - id else ticked + id }
        Column(modifier.drawBehind { drawRect(fill) }) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(if (editing) Modifier.toggleable(on, enabled = mine, role = Role.Checkbox) { tick() }
                else Modifier.combinedClickable(onClickLabel = "Open", onLongClickLabel = if (mine) "Select" else null, onLongClick = if (mine) tick else null, onClick = open)).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (editing && mine) Box(Modifier.padding(end = 12.dp)) { Tick(on) }
                else if (glyph != null) Icon(glyph, colors.accent, Modifier.padding(end = 12.dp), 20.dp)
                Column(Modifier.weight(1f).padding(vertical = 11.dp), Arrangement.spacedBy(2.dp)) {
                    if (to.isNotEmpty()) Label("Replying to @$to", size = 13, color = colors.quiet, lines = 1)
                    Label(text.ifBlank { "No text" }, size = 15, color = if (text.isBlank()) colors.quiet else colors.strong, weight = FontWeight.Medium, lines = 2)
                    Label(note, size = 13.5, color = colors.quiet)
                }
                when {
                    editing -> Spacer(Modifier.width(12.dp))
                    !mine -> Tap(Icons.Trash, "Delete on X", tint = colors.quiet, size = 20.dp) { remove(app, live, pager.currentPage == 1, text) }
                    else -> Tap(Icons.Trash, "Delete", tint = colors.quiet, size = 20.dp) { ask(app, live, setOf(id)) }
                }
            }
            Divider()
        }
    }

    /** A row that has not come yet. */
    @Composable
    private fun Shape() {
        Column(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            Spacer(Modifier.fillMaxWidth(.75f).height(13.dp).background(colors.bones, corner(4.dp)))
            Spacer(Modifier.fillMaxWidth(.3f).height(11.dp).background(colors.bones, corner(4.dp)))
        }
        Divider()
    }
}

/** When a draft was last changed. */
private fun on(at: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val day = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = java.time.LocalDate.now(zone)
    return when (day) {
        today -> "Today, ${date("jmm", at)}"
        today.minusDays(1) -> "Yesterday"
        else -> date(if (day.year == today.year) "dMMMM" else "dMMMyyyy", at)
    }
}
