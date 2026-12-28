package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** What X's list can show, by the name its own page has for each. */
private val filters = listOf("all" to "All", "unread" to "Unread", "oneonone" to "Direct", "groups" to "Groups")

/** The reader's conversations, and a search through them. */
@Stable
class ChatScreen : Screen {
    override val key = "chat"
    override val place = Site.chat
    private var typed by mutableStateOf(TextFieldValue())
    private var searching by mutableStateOf(false)

    override fun back(): Boolean = searching.also { if (it) stop() }
    private fun stop() { searching = false; typed = TextFieldValue() }
    override suspend fun top(app: App) { app.live?.chats?.inbox?.scroll?.animateScrollToItem(0) }

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize().then(if (searching) Modifier else Modifier.nestedScroll(remember(app) { DrawerSwipe(app) }))) {
        val chats = live.chats
        val box = chats.inbox
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (!searching) Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(88.dp)) { MenuButton(app, live) }
                Box(Modifier.weight(1f), Alignment.Center) { Label("Chat", Modifier.semantics { heading() }, 18, colors.strong, FontWeight.Bold, 1) }
                Box(Modifier.widthIn(min = 88.dp), Alignment.CenterEnd) {
                    if (chats.lock.isEmpty()) Row(Modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Choose what is listed", role = Role.DropdownList) { app.show { FilterSheet(app, live) } }, verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.border(1.dp, colors.line, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label(box.filter.ifEmpty { "All" }, size = 14, color = colors.strong, weight = FontWeight.Medium, lines = 1)
                            Icon(Icons.Down, colors.strong, Modifier.padding(start = 4.dp), 14.dp)
                        }
                    }
                }
            }
            when {
                chats.lock.isNotEmpty() -> Locked(app, chats.lock)
                searching -> Searching(app, live)
                else -> Threads(app, live, box) {
                    item("search", "search") {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().heightIn(min = 44.dp).clip(CircleShape).background(colors.field).clickable(role = Role.Button) { searching = true },
                            Arrangement.Center, Alignment.CenterVertically) {
                            Icon(Icons.Search, colors.quiet, size = 18.dp)
                            Label("Search", Modifier.padding(start = 8.dp), 16, colors.quiet, lines = 1)
                        }
                    }
                }
            }
        }
    }

    /** What X finds while the words are typed. The last answer stays until the next one is here. */
    @Composable
    private fun Searching(app: App, live: Live) {
        val chats = live.chats
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        DisposableEffect(chats) { onDispose { chats.scope.launch { chats.view(Site.chat, "found") } } }
        LaunchedEffect(chats) {
            snapshotFlow { typed.text.trim() }.conflate().collect { words ->
                delay(150)
                if (words == typed.text.trim() && words != chats.results?.words.orEmpty()) chats.view(Site.chat, "find", text = words)
            }
        }
        SearchLine(typed, { typed = it }, "Search", focus) { stop() }
        Divider()
        val words = typed.text.trim()
        val results = chats.results
        val open = opener(app)
        if (words.isEmpty() || results == null) Threads(app, live, chats.inbox, suggest = false) { }
        else LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = BarHeight)) {
            items(results.people, { it.id }) { person -> ContactRow(person) { open { app.talk(person) } } }
            if (results.words == words && results.people.isEmpty()) item { Blank("No conversations for “$words”", "Chat finds the people and groups you talk to.") }
            // The words of messages are searched by X alone, whose field holds the same words by now.
            item("messages") {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { open { app.reveal(Site.chat, "Chat") } }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Search, colors.accent, size = 20.dp)
                    Label("Search messages for “$words” on X", Modifier.padding(start = 16.dp), 16, colors.accent)
                }
            }
        }
    }
}

/** Opens something after the keyboard has gone, or its cursor handle stays on top. */
@Composable
private fun opener(app: App): (() -> Unit) -> Unit {
    val focus = LocalFocusManager.current
    return remember(app, focus) { { run -> focus.clearFocus(); run() } }
}

/** X asks for the passcode on its own page, and this app never sees it. */
@Composable
internal fun Locked(app: App, lock: String) =
    if (lock == "recovery") Blank("Your chats are locked", "X protects them with your passcode. Enter it on X, and they show here.", action = "Unlock on X") { app.reveal(Site.chat, "Chat") }
    else Blank("Set up Chat", "X keeps your messages encrypted and asks you to choose a passcode first.", action = "Set up on X") { app.reveal(Site.chat, "Chat") }

/** A list of conversations, with what X suggests below it. [head] stands above the first one. */
@Composable
private fun Threads(app: App, live: Live, box: Inbox, suggest: Boolean = true, head: LazyListScope.() -> Unit) {
    val chats = live.chats
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
    val open = opener(app)
    var late by remember(box) { mutableStateOf(false) }
    LaunchedEffect(box, box.known) { if (!box.known) { delay(20_000); late = true } else late = false }
    // X's list is empty at first, until it has decrypted the names.
    val chosen = box.filter.isNotEmpty() && box.filter != "All"
    var empty by remember(box) { mutableStateOf(false) }
    LaunchedEffect(box, box.known, box.rows.isEmpty()) { empty = false; if (box.known && box.rows.isEmpty()) { delay(4_000); empty = true } }
    LaunchedEffect(box) {
        snapshotFlow { box.scroll.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= box.rows.size - 5 } to box.rows.size }.collectLatest { (near, size) ->
            // X lists more only once its own list is scrolled, and says nothing when there are no more.
            if (near && size >= 15) chats.view(box.place, "more")
        }
    }
    LazyColumn(Modifier.fillMaxSize(), box.scroll, PaddingValues(bottom = bottom + 72.dp)) {
        head()
        items(box.rows.filter { it.key !in box.gone }, { it.key }, { "thread" }) { thread -> ThreadRow(thread, box.marked[thread.key] ?: thread.unread, { app.show { ThreadSheet(app, box, thread) } }) { open { app.talk(thread.path, thread.name, thread.avatar) } } }
        if (!box.known) item("wait") {
            if (late || box.failed) Blank("Chat didn’t load", "Check the connection, then try again.", action = "Try again") { late = false; box.failed = false; live.scope(app) { live.web.again(box.place) } }
            else Bones(people = 56.dp)
        } else if (box.rows.isEmpty()) item("none") {
            when {
                !empty && !box.empty && !chosen -> Bones(people = 56.dp)
                box === chats.requests -> Blank("No message requests", "You don’t have any message requests from accounts in your network.")
                chosen -> Blank("Nothing here", "No conversations match “${box.filter}”.")
                else -> Blank("Start a conversation", "Messages you send and get are listed here.", action = "New message") { app.open(NewMessageScreen()) }
            }
        }
        if (suggest && box.suggested.isNotEmpty()) {
            item("suggested") { Label("Suggested", Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp).semantics { heading() }, 18, colors.strong, FontWeight.Bold) }
            items(box.suggested, { "to ${it.id}" }, { "contact" }) { person -> ContactRow(person) { app.talk(person) } }
        }
    }
}

private fun Live.scope(app: App, run: suspend () -> Unit) { app.scope.launch { run() } }

@Composable
private fun ThreadRow(thread: Thread, unread: Boolean, hold: () -> Unit, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).combinedClickable(onLongClickLabel = "Conversation options", onLongClick = hold, onClick = open)
        .semantics(mergeDescendants = true) { if (unread) stateDescription = "Unread" }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(thread.avatar, 56.dp)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Label(thread.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
                    if (thread.pinned) Icon(Icons.Pin, colors.quiet, Modifier.padding(start = 4.dp), 14.dp, "Pinned")
                }
                Label(thread.time, Modifier.padding(start = 8.dp), 14, colors.quiet, lines = 1)
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(thread.line, Modifier.weight(1f), 15, if (unread) colors.strong else colors.quiet, if (unread) FontWeight.Medium else FontWeight.Normal, 1)
                if (unread) Spacer(Modifier.padding(start = 8.dp).size(10.dp).background(colors.chip, CircleShape))
            }
        }
    }

@Composable
fun ContactRow(person: Contact, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClickLabel = "Open conversation", onClick = open).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(person.avatar, 40.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Label(person.name, size = 16, color = colors.strong, weight = FontWeight.Bold, lines = 1)
            if (person.detail.isNotEmpty()) Label(person.detail, size = 14, color = colors.quiet, lines = 1)
        }
    }

@Composable
private fun FilterSheet(app: App, live: Live) {
    val chats = live.chats
    val now = chats.inbox.filter.ifEmpty { "All" }
    for ((id, label) in filters) Option(label, label == now) {
        app.hide()
        app.scope.launch { if (!chats.view(Site.chat, "filter", id, label)) app.tell("Couldn’t change the list") else chats.inbox.scroll.scrollToItem(0) }
    }
    Divider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
    SheetRow("Message requests", Icons.Chat) { app.open(RequestsScreen()) }
    SheetRow("Chat settings", Icons.Settings) { app.reveal(Place("/settings/direct_messages"), "Chat settings") }
    SheetRow("Mark all as read", Icons.Check) {
        app.hide()
        app.scope.launch { when (chats.write(Site.chat, "read", "")) { Outcome.DONE -> {} Outcome.FAILED -> app.tell("Couldn’t mark them as read"); else -> app.tell("Not confirmed by X") } }
    }
}

@Composable
private fun ThreadSheet(app: App, box: Inbox, thread: Thread) {
    val unread = box.marked[thread.key] ?: thread.unread
    SheetTitle(thread.name)
    // X answers a request on its own page.
    if (box.place == Site.requests) { SheetRow("Open on X", Icons.Globe) { app.reveal(Place(thread.path), thread.name) }; return }
    SheetRow(if (unread) "Mark as read" else "Mark as unread", Icons.Chat) { app.hide(); app.markRead(box, thread, unread) }
    SheetRow(if (thread.pinned) "Unpin conversation" else "Pin conversation", Icons.Pin) { app.hide(); app.pin(box, thread) }
    SheetRow("Conversation info", Icons.Info) { app.info(thread.path, thread.name, thread.avatar) }
    SheetRow("Delete conversation", Icons.Trash, colors.danger) { app.delete(box, thread) }
}

/** Messages from people the reader does not know. */
@Stable
class RequestsScreen : Screen {
    override val key = "chat:requests"
    override val place = Site.requests

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Message requests") { }
        if (live.chats.lock.isNotEmpty()) Locked(app, live.chats.lock) else Threads(app, live, live.chats.requests) {
            item("others", "choose") {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { app.reveal(place, "Message requests") }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("Other requests", Modifier.weight(1f), 16, colors.text)
                    Label("On X", size = 14, color = colors.quiet)
                    Icon(Icons.Right, colors.quiet, Modifier.padding(start = 6.dp), 16.dp)
                }
            }
            item("choose", "choose") {
                Row(Modifier.fillMaxWidth().background(colors.field).clickable(role = Role.Button) { app.reveal(Place("/settings/direct_messages"), "Chat settings") }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Settings, colors.quiet, size = 20.dp)
                    Label("Choose who can send you message requests.", Modifier.padding(horizontal = 12.dp).weight(1f), 15, colors.text)
                    Icon(Icons.Right, colors.quiet, size = 16.dp)
                }
            }
        }
    }
}

/** Chooses who to write to. [words] are then already in the field, as for a post that is sent on. */
@Stable
class NewMessageScreen(private val words: String = "") : Screen {
    override val key = "chat:new"
    override val place = Site.chat
    override val rises get() = true
    override val bare get() = true
    private var typed by mutableStateOf(TextFieldValue())

    override fun close(live: Live) { live.chats.people = null; live.chats.scope.launch { live.chats.view(Site.chat, "nobody") } }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val chats = live.chats
        val focus = remember { FocusRequester() }
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) { focus.requestFocus() }
        LaunchedEffect(chats, again) {
            failed = false
            snapshotFlow { typed.text.trim() }.conflate().collect { asked ->
                if (asked.isNotEmpty()) delay(150)
                if (asked == typed.text.trim()) failed = !chats.view(Site.chat, "people", text = asked) && asked == typed.text.trim()
            }
        }
        Box(Modifier.fillMaxWidth().height(BarHeight), Alignment.Center) { Label(if (words.isEmpty()) "New message" else "Send via Chat", Modifier.semantics { heading() }, 18, colors.strong, FontWeight.Bold, 1) }
        SearchLine(typed, { typed = it }, "Name or handle", focus) { app.back() }
        val open = opener(app)
        val asked = typed.text.trim()
        val people = chats.people
        LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp)) {
            if (chats.lock.isNotEmpty()) item { Locked(app, chats.lock) }
            else {
                if (asked.isEmpty() && words.isEmpty()) item("group") {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button) { open { app.reveal(Site.chat, "Create a group") } }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).background(colors.field, CircleShape), Alignment.Center) { Icon(Icons.PersonAdd, colors.strong, size = 20.dp) }
                        Label("Create a group on X", Modifier.padding(start = 12.dp).weight(1f), 16, colors.strong, FontWeight.Bold)
                        Icon(Icons.Right, colors.quiet, size = 18.dp)
                    }
                }
                if (words.isNotEmpty()) {
                    val recent = chats.inbox.rows.filter {
                        it.key !in chats.inbox.gone && it.path.isNotBlank() && it.name.contains(asked, ignoreCase = true)
                    }.distinctBy { it.path }.take(8)
                    if (recent.isNotEmpty()) item("recent") { Label("Recent conversations", Modifier.padding(16.dp), 16, colors.strong, FontWeight.Bold) }
                    items(recent, { "recent " + it.path }) { thread ->
                        val contact = Contact(thread.key, thread.name, "Conversation", thread.avatar, thread.path)
                        ContactRow(contact) { open {
                            if (thread.key !in chats.inbox.gone && thread in chats.inbox.rows) select(app, live, contact)
                        } }
                    }
                }
                val contacts = people?.takeIf { it.words == asked }?.people.orEmpty()
                items(contacts, { "contact " + it.path.ifEmpty { it.id } }, { "contact" }) { person ->
                    ContactRow(person) { open {
                        if (chats.people === people && typed.text.trim() == asked) select(app, live, person)
                    } }
                }
                if (failed) item("failed") { Blank("Couldn’t search", "Check the connection, then try again.", action = "Try again") { again++ } }
                else if (people == null) item("wait") { Bones(people = 40.dp) }
                else if (people.people.isEmpty() && people.words == asked && asked.isNotEmpty()) item("none") { Label("No people found for “$asked”", Modifier.fillMaxWidth().padding(32.dp), 15, colors.quiet, align = TextAlign.Center) }
            }
        }
    }

    private fun select(app: App, live: Live, person: Contact) {
        val self = live.account.self ?: return
        if (!live.account.shown || live.chats.lock.isNotEmpty()) return
        val target = chatTarget(self.id, person) ?: return app.tell("This conversation is unavailable")
        val talk = live.chats.talk(target.path)
        fun proceed() {
            if (!live.account.shown || live.account.self?.id != self.id || live.chats.lock.isNotEmpty()) return
            if (words.isNotEmpty()) {
                if (talk.edits != null) return app.tell("Finish editing the message in this chat first")
                val text = forwarded(talk.field.text, words)
                talk.field = TextFieldValue(text, TextRange(text.length))
            }
            app.back()
            app.talk(target.path, person.name, person.avatar)
        }
        when {
            words.isEmpty() -> proceed()
            talk.edits != null -> app.tell("Finish editing the message in this chat first")
            talk.field.text.isNotBlank() || talk.shots.isNotEmpty() || talk.answers != null ->
                app.ask("Add to the existing draft?", "The message will open for review before you send it.", "Add", run = ::proceed)
            else -> proceed()
        }
    }
}

/** X's own search for GIFs. The chosen one waits in the message, as a photo does. */
@Stable
class GifScreen(private val talk: Talk) : Screen {
    override val key = "gifs:${talk.path}"
    override val place = talk.place
    override val rises get() = true
    override val bare get() = true
    private var typed by mutableStateOf(TextFieldValue())

    private var chosen = false

    override fun close(live: Live) {
        live.chats.gifs = null
        if (!chosen) live.chats.scope.launch { live.chats.view(place, "nogifs") }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val chats = live.chats
        val focus = remember { FocusRequester() }
        var failed by remember { mutableStateOf(false) }
        var again by remember { mutableIntStateOf(0) }
        LaunchedEffect(chats, again) {
            failed = false
            snapshotFlow { typed.text.trim() }.conflate().collect { asked ->
                if (asked.isNotEmpty()) delay(250)
                if (asked == typed.text.trim()) failed = !chats.view(place, "gifs", text = asked) && asked == typed.text.trim()
            }
        }
        SearchLine(typed, { typed = it }, "Search for GIFs", focus) { app.back() }
        val gifs = chats.gifs?.all.orEmpty()
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(gifs.isEmpty()) { late = false; if (gifs.isEmpty()) { delay(10_000); late = true } }
        when {
            failed -> Blank("Couldn’t search", "Check the connection, then try again.", action = "Try again") { again++ }
            gifs.isNotEmpty() -> GifGrid(gifs) { source, ratio -> chosen = true; app.attach(talk, source, ratio); app.back() }
            late -> Blank("No GIFs", "X found none, or didn’t answer.")
            else -> Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
        }
    }
}

@Composable
private fun SearchLine(typed: TextFieldValue, type: (TextFieldValue) -> Unit, hint: String, focus: FocusRequester, cancel: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(typed, { if (it.text.length <= WORDS_MAX) type(it) }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
            textStyle = style(16, colors.text), singleLine = true, cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)) { inner ->
            Row(Modifier.background(colors.field, CircleShape).heightIn(min = 44.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Search, colors.quiet, size = 20.dp)
                Box(Modifier.padding(horizontal = 10.dp).weight(1f)) {
                    if (typed.text.isEmpty()) Label(hint, size = 16, color = colors.quiet, lines = 1)
                    inner()
                }
                if (typed.text.isNotEmpty()) Tap(Icons.Close, "Clear", Modifier.size(44.dp), colors.quiet, 18.dp) { type(TextFieldValue()) }
            }
        }
        Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = cancel).padding(horizontal = 14.dp), Alignment.Center) { Label("Cancel", size = 16, color = colors.strong) }
    }
