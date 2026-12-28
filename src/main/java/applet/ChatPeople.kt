package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

// Finding somebody in Chat: a search through it, the requests, and who to write to.

/** What a search through Chat shows. */
private enum class Among(val label: String) { ALL("All"), PEOPLE("People"), GROUPS("Groups"), MESSAGES("Messages") }

/** Looks through the reader's conversations. What is listed already answers at once, and X adds the rest. */
@Stable
class FindChatScreen : Screen {
    override val key = "chat:find"
    override val place = Site.chat
    override val bare get() = true
    private var typed by mutableStateOf("")
    private var among by mutableStateOf(Among.ALL)

    override fun close(live: Live) { live.chats.scope.launch { live.chats.view(Site.chat, "found") } }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val chats = live.chats
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (typed.isEmpty()) focus.requestFocus() }
        LaunchedEffect(chats) {
            snapshotFlow { typed.trim() }.conflate().collect { words ->
                delay(150)
                if (words == typed.trim() && words != chats.results?.words.orEmpty()) chats.view(Site.chat, "find", text = words)
            }
        }
        val open = opener(app)
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { open { app.back() } }
            SearchField(typed, "Search chats", Modifier.weight(1f).focusRequester(focus)) { typed = it }
        }
        Chips(Modifier.padding(vertical = 4.dp)) { for (each in Among.entries) Chip(each.label, each == among) { among = each } }
        if (chats.lock.isNotEmpty()) return@Column Locked(app, chats.lock, Modifier.weight(1f))
        val words = typed.trim()
        val inbox = chats.inbox.rows.filter { it.key !in chats.inbox.gone }
        fun fits(path: String) = when (among) { Among.PEOPLE -> !several(path); Among.GROUPS -> several(path); else -> true }
        val here = inbox.filter { fits(it.path) && if (among == Among.MESSAGES) words.isNotEmpty() && it.line.contains(words, true) else it.name.contains(words, true) }
        val answer = chats.results?.takeIf { words.isNotEmpty() && it.words == words }
        val more = if (among == Among.MESSAGES) emptyList() else answer?.people.orEmpty().filter { person -> fits(person.path) && here.none { it.path == person.path } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(here, { it.key }, { "thread" }) { thread -> ThreadRow(thread, thread.unread, face = 44.dp) { open { app.talk(thread.path, thread.name, thread.avatar) } } }
            items(more, { "found ${it.path.ifEmpty { it.id }}" }, { "contact" }) { person -> ContactRow(person) { open { app.talk(person) } } }
            if (words.isNotEmpty() && here.isEmpty() && more.isEmpty()) {
                if (among == Among.MESSAGES) item("none") { Note("No recent message here has these words. X can look through all of them.") }
                else if (answer != null) item("none") { Note("No chats for “$words”") }
                else item("wait") { Bones(people = 44.dp, count = 2) }
            }
            // The words of messages are searched by X alone, whose field holds the same words by now.
            if (words.isNotEmpty() && (among == Among.ALL || among == Among.MESSAGES)) item("messages") {
                Line("Search messages for “$words”", glyph = Icons.Search, detail = "X looks through them on its own page", out = true) { open { app.reveal(Site.chat, "Chat") } }
            }
        }
    }
}

@Composable
private fun Note(text: String) = Label(text, Modifier.padding(horizontal = 16.dp, vertical = 20.dp), 15, colors.quiet)

/** Messages from people the reader does not know. */
@Stable
class RequestsScreen : Screen {
    override val key = "chat:requests"
    override val place = Site.requests
    override suspend fun top(app: App) { app.live?.chats?.requests?.scroll?.animateScrollToItem(0) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Message requests")
        if (live.chats.lock.isNotEmpty()) return@Column Locked(app, live.chats.lock, Modifier.weight(1f).padding(bottom = NavHeight))
        Threads(app, live, live.chats.requests, foot = {
            item("others", "line") { Line("Other requests", out = true) { app.reveal(place, "Message requests") }; Divider() }
            item("choose", "line") { Line("Who can message you") { app.open(chatSettings()) }; Divider() }
        }) {
            item("note", "note") {
                Label("They don’t know you’ve seen these until you accept.", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), 13.5, colors.quiet)
            }
        }
    }
}

/** Chooses who to write to. */
@Stable
class NewMessageScreen : Screen {
    override val key = "chat:new"
    override val place = Site.chat
    override val rises get() = true
    override val bare get() = true
    private var typed by mutableStateOf("")

    override fun close(live: Live) { live.chats.people = null; live.chats.scope.launch { live.chats.view(Site.chat, "nobody") } }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val chats = live.chats
        val focus = remember { FocusRequester() }
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        val open = opener(app)
        TopBar(app, "New message", close = true, leave = { open { app.back() } })
        if (chats.lock.isNotEmpty()) return@Column Locked(app, chats.lock, Modifier.weight(1f))
        LaunchedEffect(Unit) { focus.requestFocus() }
        LaunchedEffect(chats, again) {
            failed = false
            snapshotFlow { typed.trim() }.conflate().collect { asked ->
                if (asked.isNotEmpty()) delay(150)
                if (asked == typed.trim()) failed = !chats.view(Site.chat, "people", text = asked) && asked == typed.trim()
            }
        }
        SearchField(typed, "Search people", Modifier.padding(horizontal = 16.dp, vertical = 10.dp).focusRequester(focus)) { typed = it }
        val asked = typed.trim()
        val people = chats.people
        LazyColumn(Modifier.fillMaxSize()) {
            if (asked.isEmpty()) item("group") {
                Line("Create a group", glyph = Icons.Communities, out = true) { open { app.reveal(Site.chat, "Create a group") } }
                Divider()
            }
            val contacts = people?.takeIf { it.words == asked }?.people.orEmpty()
            items(contacts, { "contact " + it.path.ifEmpty { it.id } }, { "contact" }) { person ->
                ContactRow(person) { open { if (chats.people === people && typed.trim() == asked) select(app, live, person) } }
            }
            if (failed) item("failed") { Blank("Couldn’t search", "Check the connection, then try again.", action = "Try again", art = Art.HILLS) { again++ } }
            else if (people == null || people.words != asked) item("wait") { Bones(people = 44.dp, count = if (asked.isEmpty()) 6 else 2) }
            else if (people.people.isEmpty() && asked.isNotEmpty()) item("none") { Note("Nobody found for “$asked”") }
        }
    }

    private fun select(app: App, live: Live, person: Contact) {
        val self = live.account.self ?: return
        if (!live.account.shown || live.chats.lock.isNotEmpty()) return
        val target = chatTarget(self.id, person) ?: return app.tell("This conversation is unavailable")
        app.back()
        app.talk(target.path, person.name, person.avatar)
    }
}

@Composable
fun ContactRow(person: Contact, face: Dp = 44.dp, open: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClickLabel = "Open chat", role = Role.Button, onClick = open).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Face(person.name, person.avatar, face)
        Column(Modifier.weight(1f)) {
            Label(person.name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 1)
            if (person.detail.isNotEmpty()) Label(person.detail, size = 13, color = colors.quiet, lines = 1)
        }
    }
    Divider()
}

/** X's own search for GIFs. The chosen one waits in the message, as a photo does. */
@Stable
class GifScreen(private val talk: Talk) : Screen {
    override val key = "gifs:${talk.path}"
    override val place = talk.place
    override val rises get() = true
    override val bare get() = true
    private var typed by mutableStateOf("")

    private var chosen = false

    override fun close(live: Live) {
        live.chats.gifs = null
        if (!chosen) live.chats.scope.launch { live.chats.view(place, "nogifs") }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val chats = live.chats
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        LaunchedEffect(chats, again) {
            failed = false
            snapshotFlow { typed.trim() }.conflate().collect { asked ->
                if (asked.isNotEmpty()) delay(250)
                if (asked == typed.trim()) failed = !chats.view(place, "gifs", text = asked) && asked == typed.trim()
            }
        }
        GifPage(typed, chats.gifs?.all.orEmpty(), { typed = it }, { app.back() }, if (failed) { { again++ } } else null) { source, ratio -> if (!chosen) { chosen = true; app.attach(talk, source, ratio); app.back() } }
    }
}
