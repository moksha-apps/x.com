package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.sdk.reconcileLatest
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull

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

    override fun close(live: Live) = live.chats.tidy("found")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val chats = live.chats
        var again by remember { mutableIntStateOf(0) }
        val active = app.visits.top === this@FindChatScreen
        val search = findRecipients(live, { typed }, again, inbox = true) {
            app.visits.top === this@FindChatScreen && among != Among.MESSAGES
        }
        val open = opener(app)
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { open { app.back() } }
            SearchField(typed, "Search chats", Modifier.weight(1f).eager(app, typed.isEmpty())) { typed = it }
        }
        Chips(Modifier.padding(vertical = 4.dp)) { for (each in Among.entries) Chip(each.label, each == among) { among = each } }
        if (chats.lock.isNotEmpty()) return@Column Locked(app, chats.lock, Modifier.weight(1f))
        Label(when (among) {
            Among.MESSAGES -> "Searches loaded messages and inbox previews on this phone. Use X for older messages."
            Among.GROUPS -> "Searches the names of groups loaded here, and those X finds."
            Among.PEOPLE -> "Searches the names of chats loaded here, and people X finds."
            else -> "Searches names here and on X, and messages already loaded on this phone."
        }, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), 13.5, colors.quiet)
        val words = typed.trim()
        val includeText = among == Among.ALL || among == Among.MESSAGES
        val matches = loadedMatches(live, words, active && includeText)
        // Once a chat has supplied actual messages, its older inbox preview can be stale or deleted.
        val loaded = chats.loaded.filter { it.known }.mapTo(hashSetOf()) { it.path }
        val owner = live.account.self?.id ?: return@Column
        val requests = chats.requests.rows.mapTo(hashSetOf()) { it.path }
        val inbox = chats.inbox.rows.filter { it.key !in chats.inbox.gone && it.path !in requests }
        fun fits(path: String) = when (among) { Among.PEOPLE -> !several(path); Among.GROUPS -> several(path); else -> true }
        val here = inbox.filter { thread ->
            fits(thread.path) && (among != Among.MESSAGES && thread.name.contains(words, true) ||
                includeText && words.isNotEmpty() && thread.path !in loaded && thread.line.contains(words, true))
        }.distinctBy { it.key }
        val more = if (among == Among.MESSAGES) emptyList() else search.people.orEmpty().filter { person ->
            val target = chatTarget(owner, person)
            target != null && target.path !in requests && fits(target.path) && here.none { it.path == target.path }
        }.distinctBy { chatTarget(owner, it)?.path }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(here, { "chat ${it.key}" }, { "thread" }) { thread ->
                ThreadRow(thread, thread.unread, face = 44.dp) { open {
                    if (typed.trim() == words && live.account.open && chats.lock.isEmpty()) app.talk(thread.contact())
                } }
            }
            items(more, { "found ${it.path.ifEmpty { it.id }}" }, { "contact" }) { person ->
                ContactRow(person) { open {
                    if (typed.trim() == words && live.account.open && chats.lock.isEmpty()) app.talk(person)
                } }
            }
            items(matches.orEmpty(), { "message ${it.talk.path} ${it.key}" }, { "message" }) { hit ->
                MessageMatch(hit, words) { open {
                    if (typed.trim() == words && live.canRead(hit.talk) && hit.current() &&
                        chats.inbox.rows.any { it.path == hit.talk.path && it.key !in chats.inbox.gone } &&
                        chats.requests.rows.none { it.path == hit.talk.path }) app.open(TalkScreen(hit.talk.place, hit.key))
                } }
            }
            if (words.isNotEmpty() && here.isEmpty() && more.isEmpty() && matches.isNullOrEmpty()) {
                if (matches == null) item("wait") { Bones(people = 44.dp, count = 2) }
                else if (among == Among.MESSAGES) item("none") { Note("No loaded messages match “$words”.") }
                else if (search.people != null) item("none") { Note("No chats for “$words”") }
                else if (!search.failed) item("wait") { Bones(people = 44.dp, count = 2) }
            }
            if (search.failed && among != Among.MESSAGES) item("failed") {
                Line("Try searching X again", glyph = Icons.Reload, detail = "Chat search couldn’t load.") { again++ }
            }
            if (words.isNotEmpty() && includeText) item("messages") {
                Line("Search older messages on X", glyph = Icons.Search, detail = "Use the search field in Chat", out = true) {
                    open { app.reveal(Site.chat, "Chat") }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) = Label(text, Modifier.padding(horizontal = 16.dp, vertical = 20.dp), 15, colors.quiet)

/** Messages from people the reader does not know. */
@Stable
class RequestsScreen : Screen {
    override val heading get() = "Message requests"
    override val key = "chat:requests"
    override val place = Site.requests
    override suspend fun top(app: App) { app.live?.chats?.requests?.scroll?.glide() }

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

internal class RecipientSearch(val people: List<Contact>?, val failed: Boolean)

/** Never reuse an earlier search for the same spelling. The page echoes the attempt after X accepts the input. */
@Composable
internal fun findRecipients(live: Live, words: () -> String, again: Int, inbox: Boolean = false, shareFrom: Place? = null, showing: () -> Boolean): RecipientSearch {
    val chats = live.chats
    val owner = live.account.self?.id
    fun results() = if (inbox) chats.results else chats.people
    val visible by rememberUpdatedState(showing)
    val typed by rememberUpdatedState(words)
    var accepted by remember(live, owner, again) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(live, owner, again) {
        fun active() = owner != null && owner == live.account.self?.id && live.account.here &&
            !live.account.asleep && !live.account.visiting && chats.lock.isEmpty() && visible()
        snapshotFlow { if (active()) typed().trim() else "" }.onEach { accepted = null }.reconcileLatest(
            quietMs = 150,
            wanted = { query -> query.isNotEmpty() && active() && query == typed().trim() },
            read = { query, current ->
                val attempt = UUID.randomUUID().toString()
                if (shareFrom != null && current() && live.account.open && shareFrom.list !in live.feeds.changed &&
                    live.feeds.whole(shareFrom.list)) live.web.keepHistory(shareFrom)
                if (chats.view(Site.chat, if (inbox) "find" else "people", attempt, query, current) && current() &&
                    withTimeoutOrNull(8_000) {
                        snapshotFlow { results()?.matches(query, attempt) }.first { it == true }
                    } == true) attempt else ""
            },
            failed = { query, _ -> accepted = query to "" },
            publish = { query, attempt -> accepted = query to attempt }
        )
    }
    val query = words().trim()
    val attempt = accepted?.takeIf { it.first == query }?.second
    val found = if (live.account.open && attempt != null && attempt.isNotEmpty())
        results()?.takeIf { it.matches(query, attempt) }?.people else null
    return RecipientSearch(found, attempt == "")
}

internal fun Results.matches(query: String, expected: String) =
    expected.isNotEmpty() && attempt == expected && words == query

/** Chooses who to write to. */
@Stable
class NewMessageScreen : Screen {
    override val heading get() = "New message"
    override val key = "chat:new"
    override val place = Site.chat
    override val rises get() = true
    override val bare get() = true
    private var typed by mutableStateOf("")

    override fun close(live: Live) { live.chats.people = null; live.chats.tidy("nobody") }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val chats = live.chats
        var again by remember { mutableIntStateOf(0) }
        val open = opener(app)
        TopBar(app, "New message", close = true, leave = { open { app.back() } })
        if (chats.lock.isNotEmpty()) return@Column Locked(app, chats.lock, Modifier.weight(1f))
        val search = findRecipients(live, { typed }, again) { app.visits.top === this@NewMessageScreen }
        SearchField(typed, "Search people", Modifier.padding(horizontal = 16.dp, vertical = 10.dp).eager(app)) { typed = it }
        val asked = typed.trim()
        val owner = live.account.self?.id ?: return@Column
        LazyColumn(Modifier.fillMaxSize()) {
            if (asked.isEmpty()) item("group") {
                Line("Create a group", glyph = Icons.Communities, out = true) { open { app.onSite(Site.chat, "Create a group", "Press the button for a new chat, then “Create a group”.") } }
                Divider()
            }
            val inbox = chats.inbox
            val available = if (asked.isEmpty()) inbox.rows.filter { it.key !in inbox.gone && it.path.isNotBlank() }.map { it.contact() } else search.people.orEmpty()
            val contacts = available.filter { it.name.isNotBlank() && chatTarget(owner, it) != null }
                .distinctBy { chatTarget(owner, it)?.path }
            items(contacts, { "contact " + it.path.ifEmpty { it.id } }, { "contact" }) { person ->
                ContactRow(person) { open { if (typed.trim() == asked) select(app, live, person) } }
            }
            if (search.failed) item("failed") { Blank("Couldn’t search", "Check the connection, then try again.", action = "Try again", art = Art.HILLS) { again++ } }
            else if (asked.isEmpty()) { if (contacts.isEmpty()) item("start") { Note("Search for someone to write to.") } }
            else if (search.people == null) item("wait") { Bones(people = 44.dp, count = 2) }
            else if (contacts.isEmpty()) item("none") { Note("Nobody found for “$asked”") }
        }
    }

    private fun select(app: App, live: Live, person: Contact) {
        val self = live.account.self ?: return
        if (!live.account.here || live.chats.lock.isNotEmpty()) return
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
