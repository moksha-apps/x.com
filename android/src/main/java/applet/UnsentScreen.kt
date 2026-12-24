package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
    private var tab by mutableIntStateOf(first)
    override val place get() = if (tab == 0) Site.unsent else Site.scheduled
    override val bare = true
    override val rises = true

    private var editing by mutableStateOf(false)
    private var ticked by mutableStateOf(emptySet<String>())
    /** The draft whose answered or quoted post is being read. */
    private var opening by mutableStateOf("")
    private var deleting by mutableStateOf(false)
    private val scrolls = List(2) { LazyListState() }

    override fun back(): Boolean { val was = editing; stop(); return was }
    private fun stop() { editing = false; ticked = emptySet() }

    override fun close(live: Live) { live.feeds.drop("unsent"); live.feeds.drop("scheduled") }

    @Composable
    override fun Draw(app: App, live: Live) {
        val saved = remember(live) { live.feeds.info("unsent") }
        val timed = remember(live) { live.feeds.info("scheduled") }
        val said = (if (tab == 0) saved else timed).value
        val posts = remember(said) { said?.optJSONArray("posts").items(::Unsent) }
        val here = if (tab == 0) live.drafts.list.filter { it.stage != Stage.OPEN } else emptyList()
        var late by remember(tab) { mutableStateOf(false) }
        LaunchedEffect(tab, said == null, late) { if (said == null && !late) { delay(12_000); late = true } }
        val all = here.filter { it.stage != Stage.SENDING }.map { it.token } + posts.map { it.id }
        Column(Modifier.fillMaxSize().background(colors.page).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (editing) Word("Cancel") { stop() } else Tap(Icons.Back, "Back") { app.back() }
                Label(if (editing) "" else "Drafts", Modifier.padding(start = 8.dp).weight(1f), 20, colors.strong, FontWeight.Bold, 1)
                if (deleting) Ring(Modifier.padding(end = 14.dp), 22.dp)
                else if (editing) Word(if (ticked.size == all.size) "Deselect all" else "Select all") { ticked = if (ticked.size == all.size) emptySet() else all.toSet() }
                else if (all.isNotEmpty()) Word("Edit") { editing = true }
            }
            Row(Modifier.fillMaxWidth().height(TabsHeight)) {
                listOf("Saved", "Scheduled").forEachIndexed { index, name ->
                    Column(Modifier.weight(1f).fillMaxHeight().selectable(tab == index, role = Role.Tab) { stop(); tab = index }, Arrangement.Bottom, Alignment.CenterHorizontally) {
                        Label(name, size = 15, color = if (tab == index) colors.strong else colors.quiet, weight = if (tab == index) FontWeight.Bold else FontWeight.Medium, lines = 1)
                        Spacer(Modifier.padding(top = 10.dp).size(56.dp, 4.dp).background(if (tab == index) colors.accent else androidx.compose.ui.graphics.Color.Transparent, CircleShape))
                    }
                }
            }
            Divider()
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), scrolls[tab]) {
                items(here, { it.token }) { draft ->
                    val note = when (draft.stage) {
                        Stage.SENDING -> "Sending"
                        Stage.UNSURE -> "Not confirmed by X. Check your profile before you send it again."
                        Stage.FAILED -> "Not sent. On this phone"
                        else -> "On this phone"
                    }
                    Line(draft.token, draft.parts.joinToString("\n") { it.text }, note, draft.replyTo?.author?.handle.orEmpty(), draft.stage != Stage.SENDING) {
                        app.back()
                        app.open(ComposerScreen(draft))
                    }
                }
                items(posts, { it.id }) { post ->
                    val note = when {
                        post.at > 0 && post.state != "Scheduled" && post.state.isNotEmpty() -> "X couldn’t send this"
                        post.at > 0 -> "Will send on ${date("EEEdMMMyyyyjmm", post.at)}"
                        post.quote.isNotEmpty() -> "Quote"
                        else -> ""
                    }
                    Line(post.id, post.text, note, post.handle, true) { open(app, live, post) }
                }
                if (said == null) item("wait") {
                    if (late) Blank("Something went wrong", "X did not show your drafts.", action = "Try again") { late = false; app.scope.launch { live.web.again(place) } }
                    else Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { Ring() }
                } else if (all.isEmpty()) item("none") {
                    if (tab == 0) Blank("No Drafts", "Your drafts will appear here") else Blank("No scheduled posts", "Posts you schedule will appear here")
                }
            }
            if (editing) {
                Divider()
                Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.End) {
                    Word("Delete", ticked.isNotEmpty() && !deleting, colors.danger) {
                        app.ask("Discard unsent posts", "This can’t be undone and you’ll lose your unsent posts.", "Delete") { delete(app, live, posts.map { it.id }) }
                    }
                }
            }
        }
    }

    /** Words, a reply or a quote come back here. X's own composer opens the ones with pictures or a poll. */
    private fun open(app: App, live: Live, post: Unsent) {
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
            app.open(ComposerScreen(words(reply, quote)))
        }
    }

    /** The post [id] that a draft answers or quotes. X's composer shows one that was not seen here yet, and the id of a post holds its time. */
    private suspend fun Live.other(id: String, draft: Draft): Post? = feeds.post(id) ?: web.at(draft.place) {
        val info = feeds.info("composer")
        composer(draft)
        val shown = withTimeoutOrNull(4_000) { while (info.value?.optJSONObject("other") == null) delay(40); info.value?.optJSONObject("other") }
        shown?.put("id", id)?.put("at", (id.toLong() shr 22) + 1_288_834_974_657)?.let(Read::post)
    }

    private fun delete(app: App, live: Live, theirs: List<String>) {
        val asked = ticked.filter { it in theirs }
        live.drafts.list.filter { it.token in ticked }.forEach(live.drafts::remove)
        val scheduled = tab == 1
        val from = place
        stop()
        if (asked.isEmpty()) return
        deleting = true
        app.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val args = JSONObject().put("ids", JSONArray(asked)).put("scheduled", scheduled)
            val outcome = live.actions.write("deleteUnsent", "discard ${UUID.randomUUID()}", args, from)
            // X says anew what is left.
            live.web.again(from)
            deleting = false
            if (outcome == Outcome.FAILED) app.tell("X didn’t delete these") else if (outcome == Outcome.UNSURE) app.tell("Not confirmed by X. This is what it has now.")
        }
    }

    @Composable
    private fun Line(id: String, text: String, note: String, to: String, enabled: Boolean, open: () -> Unit) {
        val on = id in ticked
        val tick = { ticked = if (on) ticked - id else ticked + id }
        Row(Modifier.fillMaxWidth().then(if (editing) Modifier.toggleable(on, enabled, Role.Checkbox) { tick() } else Modifier.clickable(enabled, onClickLabel = "Open draft", onClick = open)).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (editing) Box(Modifier.padding(end = 14.dp).size(22.dp).then(if (on) Modifier.background(colors.accent, CircleShape) else Modifier.border(2.dp, colors.quiet, CircleShape)), Alignment.Center) { if (on) Icon(Icons.Check, colors.onAction, size = 14.dp) }
            Column(Modifier.weight(1f)) {
                if (note.isNotEmpty()) Label(note, size = 14, color = colors.quiet)
                if (to.isNotEmpty()) Label("Replying to @$to", size = 14, color = colors.quiet, lines = 1)
                Label(text.ifBlank { "No text" }, size = 16, color = if (text.isBlank()) colors.quiet else colors.text, lines = 4)
            }
            if (opening == id) Ring(Modifier.padding(start = 12.dp), 20.dp)
        }
        Divider()
    }

    @Composable
    private fun Word(text: String, enabled: Boolean = true, tint: androidx.compose.ui.graphics.Color = colors.strong, action: () -> Unit) =
        Box(Modifier.heightIn(min = 48.dp).clickable(enabled, role = Role.Button, onClick = action).padding(horizontal = 14.dp), Alignment.Center) { Label(text, size = 16, color = if (enabled) tint else colors.quiet, weight = FontWeight.Bold, lines = 1) }
}
