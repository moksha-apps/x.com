package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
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

/** What is written but not sent: X's own drafts, those that stay on this phone, and the posts X will send later. */
@Stable
class UnsentScreen(first: Int = 0) : Screen {
    override val key = "unsent"
    private val pager = PagerState(first) { 2 }
    override val place get() = if (pager.settledPage == 0) Site.unsent else Site.scheduled
    override val bare = true

    private var editing by mutableStateOf(false)
    private var ticked by mutableStateOf(emptySet<String>())
    /** The draft whose answered or quoted post is being read. */
    private var opening by mutableStateOf("")
    /** What X is deleting. It stays in sight until X no longer has it. */
    private var deleting by mutableStateOf(emptySet<String>())
    private val scrolls = List(2) { LazyListState() }

    override fun back(): Boolean { val was = editing; stop(); return was }
    private fun stop() { editing = false; ticked = emptySet() }

    override fun close(live: Live) { live.feeds.drop("unsent"); live.feeds.drop("scheduled") }

    override suspend fun top(app: App) = scrolls[pager.currentPage].animateScrollToItem(0)

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val lists = listOf("unsent", "scheduled").map { name ->
            val info = remember(live) { live.feeds.info(name) }
            val said = info.value
            info to remember(said) { said?.optJSONArray("posts").items(::Unsent) }
        }
        val here = live.drafts.list.filter { it.stage != Stage.OPEN }
        // One that is on its way can neither be opened nor deleted.
        val all = (if (pager.currentPage == 0) here.filter { it.stage != Stage.SENDING }.map { it.token } else emptyList()) + lists[pager.currentPage].second.map { it.id } - deleting
        LaunchedEffect(Unit) { snapshotFlow { pager.currentPage }.drop(1).collect { stop() } }
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            AnimatedContent(editing, transitionSpec = { Motion.swap }, label = "bar") { choosing ->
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
        LaunchedEffect(said == null, late, pager.settledPage) { if (said == null && !late && pager.settledPage == page) { delay(12_000); late = true } }
        val unread = page == 0 && live.drafts.unread
        if (!unread && said != null && posts.isEmpty() && here.isEmpty() && !said.optBoolean("more")) return Message(
            if (page == 0) "No drafts" else "Nothing scheduled",
            if (page == 0) "Leave a post half-written and it waits here." else "A post you give a time waits here until it goes out.",
            "Write a post", art = Art.STILL) { app.compose() }
        LazyColumn(Modifier.fillMaxSize(), scrolls[page]) {
            if (unread) item("unread") { Banner("The drafts on this phone couldn’t be opened. Nothing was deleted.", Icons.Warning, action = "Try again") { app.scope.launch { app.resume(live) } } }
            items(here, { it.token }) { draft ->
                val thread = if (draft.thread) "Thread · ${draft.parts.size} posts: " else ""
                val note = when (draft.stage) {
                    Stage.SENDING -> if (draft.attempt.startsWith("keep ")) "Saving" else "Sending"
                    Stage.UNSURE -> "Not confirmed by X. Check your profile before you send it again."
                    Stage.FAILED -> "Not sent. ${on(draft.changed)}"
                    else -> on(draft.changed)
                }
                Row(app, live, draft.token, thread + draft.parts[0].text, note, draft.replyTo?.author?.handle.orEmpty(), Modifier.animateItem(), draft.stage != Stage.SENDING) {
                    draft.notice = false
                    app.back()
                    app.open(ComposerScreen(draft))
                }
            }
            items(posts, { it.id }) { post ->
                val failed = post.at > 0 && post.state != "Scheduled" && post.state.isNotEmpty()
                val note = when {
                    failed -> "X couldn’t send this"
                    post.at > 0 -> date("EEEEdMMMMjmm", post.at)
                    post.quote.isNotEmpty() -> "Quote · Kept by X"
                    else -> "Kept by X"
                }
                Row(app, live, post.id, post.text, note, post.handle, Modifier.animateItem(), post.id !in deleting, if (post.at > 0) if (failed) Icons.Warning else Icons.Clock else null) {
                    if (post.at > 0) app.show { Timed(app, live, post) } else open(app, live, post)
                }
            }
            if (said == null) item("wait") {
                if (late || info.failed) Failed(app, place) { late = false; info.failed = false; app.scope.launch { live.web.again(place) } }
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
        SheetRow("Post now", Icons.Send, detail = "Opens on x.com") { app.hide(); app.reveal(Site.compose("", "", "", post.id), "Scheduled post") }
        SheetRow("Edit", Icons.Edit) { app.hide(); open(app, live, post) }
        SheetRow("Change the time", Icons.Clock) { app.hide(); open(app, live, post, "time") }
        SheetRow("Delete", Icons.Trash, colors.danger) { app.hide(); ask(app, live, setOf(post.id)) }
    }

    /** Words, a reply or a quote come back here. X's own composer opens the ones with pictures or a poll. */
    private fun open(app: App, live: Live, post: Unsent, first: String = "") {
        if (opening.isNotEmpty()) return
        opening = post.id
        val words = { reply: Post?, quote: Post? -> Draft(reply, quote, if (post.at > 0) "" else post.id, if (post.at > 0) post.id else "").apply { parts[0] = Piece(post.text); at = post.at } }
        app.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val reply = if (post.plain && post.reply.isNotEmpty()) live.other(post.reply, words(null, null)) else null
            val quote = if (post.plain && post.quote.isNotEmpty()) live.other(post.quote, words(null, null)) else null
            opening = ""
            if (app.visits.top !== this@UnsentScreen) return@launch
            val whole = post.plain && (post.reply.isEmpty() || reply != null) && (post.quote.isEmpty() || quote != null)
            if (!whole) return@launch app.reveal(words(null, null).place, if (post.at > 0) "Scheduled post" else "Draft")
            app.back()
            app.open(ComposerScreen(words(reply, quote), first))
        }
    }

    private fun ask(app: App, live: Live, which: Set<String>) {
        val page = pager.currentPage
        val local = live.drafts.list.filter { it.token in which && it.stage != Stage.SENDING }
        val theirs = which - live.drafts.list.map { it.token }.toSet()
        val what = if (page == 0) "draft" else "scheduled post"
        val text = when {
            page == 1 -> "${if (which.size == 1) "It" else "They"} won’t go out, and this can’t be undone."
            theirs.isEmpty() -> "${if (which.size == 1) "It’s" else "They’re"} only on this phone, so this can’t be undone."
            else -> "This can’t be undone."
        }
        app.ask(if (which.size == 1) "Delete this $what?" else "Delete ${which.size} ${what}s?", text, "Delete") {
            stop()
            local.forEach(live::discard)
            if (theirs.isNotEmpty()) delete(app, live, theirs, page == 1)
        }
    }

    private fun delete(app: App, live: Live, theirs: Set<String>, scheduled: Boolean) {
        val from = if (scheduled) Site.scheduled else Site.unsent
        deleting += theirs
        app.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val args = JSONObject().put("ids", JSONArray(theirs)).put("scheduled", scheduled)
            val outcome = live.actions.write("deleteUnsent", "discard ${UUID.randomUUID()}", args, from)
            // X says anew what is left.
            live.web.again(from)
            deleting -= theirs
            if (outcome == Outcome.FAILED) app.tell("X didn’t delete ${if (theirs.size == 1) "this" else "these"}") else if (outcome == Outcome.UNSURE) app.tell("Not confirmed by X. This is what it has now.")
        }
    }

    @Composable
    private fun Row(app: App, live: Live, id: String, text: String, note: String, to: String, modifier: Modifier, enabled: Boolean, glyph: Glyph? = null, open: () -> Unit) {
        val on = id in ticked
        val fill by animateColorAsState(if (on) colors.unread else colors.page, Motion.quick(), label = "chosen")
        val tick = { editing = true; ticked = if (on) ticked - id else ticked + id }
        Column(modifier.drawBehind { drawRect(fill) }) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(if (editing) Modifier.toggleable(on, enabled = enabled, role = Role.Checkbox) { tick() }
                else Modifier.combinedClickable(enabled = enabled, onClickLabel = "Open", onLongClickLabel = "Select", onLongClick = tick, onClick = open)).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (editing) Box(Modifier.padding(end = 12.dp)) { Tick(on) }
                else if (glyph != null) Icon(glyph, colors.accent, Modifier.padding(end = 12.dp), 20.dp)
                Column(Modifier.weight(1f).padding(vertical = 11.dp), Arrangement.spacedBy(2.dp)) {
                    if (to.isNotEmpty()) Label("Replying to @$to", size = 13, color = colors.quiet, lines = 1)
                    Label(text.ifBlank { "No text" }, size = 15, color = if (text.isBlank()) colors.quiet else colors.strong, weight = FontWeight.Medium, lines = 2)
                    Label(note, size = 13.5, color = colors.quiet)
                }
                when {
                    opening == id || id in deleting -> Box(Modifier.size(46.dp), Alignment.Center) { Ring(size = 20.dp) }
                    editing || !enabled -> Spacer(Modifier.width(12.dp))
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
