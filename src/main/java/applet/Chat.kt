package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** What X's list can show, by the name its own page has for each. */
private val filters = listOf("all" to "All", "unread" to "Unread", "oneonone" to "Direct", "groups" to "Groups")
private val Inbox.narrowed get() = filter.isNotEmpty() && filter != "All"

private val pair = Regex("/\\d+-\\d+$")
/** X names a conversation of two after both of them, and a group after itself. */
internal fun several(path: String) = path.isNotEmpty() && !pair.containsMatchIn(path)

/** The reader's conversations. */
@Stable
class ChatScreen : Screen {
    override val key = "chat"
    override val place = Site.chat
    override suspend fun top(app: App) { app.live?.chats?.inbox?.scroll?.glide() }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().nestedScroll(remember(app) { DrawerSwipe(app) }).statusBarsPadding()) {
        val chats = live.chats
        val box = chats.inbox
        val locked = chats.lock.isNotEmpty()
        MainBar("Chat", start = { MenuButton(app, live) }) {
            if (!locked) {
                Tap(Icons.Search, "Search chats") { app.open(FindChatScreen()) }
                Tap(Icons.Settings, "Chat settings") { app.open(chatSettings()) }
            }
        }
        Divider()
        if (locked) return@Column Locked(app, chats.lock, Modifier.weight(1f).padding(bottom = NavHeight))
        val waiting = chats.requests.rows.size
        Chips(Modifier.padding(vertical = 4.dp)) {
            Chip(box.filter.ifEmpty { "All" }, box.narrowed) { app.show { FilterSheet(app, live) } }
            Chip(if (waiting > 0) "Requests $waiting" else "Requests", false) { app.open(RequestsScreen()) }
        }
        Divider()
        Threads(app, live, box)
    }
}

/** Opens something after the keyboard has gone, or its cursor handle stays on top. */
@Composable
internal fun opener(app: App): (() -> Unit) -> Unit {
    val focus = LocalFocusManager.current
    return remember(app, focus) { { run -> focus.clearFocus(); run() } }
}

/** X asks for the passcode on its own page, and this app never sees it. */
@Composable
internal fun Locked(app: App, lock: String, modifier: Modifier = Modifier, sheet: Boolean = false) = Column(modifier.fillMaxWidth().then(if (sheet) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(24.dp), Arrangement.Center) {
    val known = lock == "recovery"
    Icon(Icons.Lock, colors.accent, size = 28.dp)
    Label(if (known) "Unlock your chats" else "Set up Chat", Modifier.padding(top = 16.dp).semantics { heading() }, 24, colors.strong, FontWeight.Bold, height = 29f)
    Label(if (known) "Enter your X Chat passcode on X’s own page. It opens your encrypted messages on this phone." else "X encrypts your messages and asks you to choose a passcode first. You do that on X’s own page.",
        Modifier.padding(top = 8.dp, bottom = 20.dp), 15, colors.quiet, height = 22.5f)
    Wide(if (known) "Enter passcode" else "Set up on X") { app.reveal(Site.chat, "Chat passcode") }
}

/** A list of conversations. [head] stands above the first one and [foot] below the last. */
@Composable
internal fun Threads(app: App, live: Live, box: Inbox, foot: LazyListScope.() -> Unit = {}, head: LazyListScope.() -> Unit = {}) {
    val chats = live.chats
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
    var late by remember(box) { mutableStateOf(false) }
    LaunchedEffect(box, box.known) { if (box.known) late = false }
    Overdue(app, !box.known && !late, 20_000, box) { late = true }
    val front = facing(app)
    // X's list is empty at first, until it has decrypted the names.
    var empty by remember(box) { mutableStateOf(false) }
    LaunchedEffect(box, box.known, box.rows.isEmpty()) { empty = false }
    Overdue(app, box.known && box.rows.isEmpty() && !empty, 4_000, box) { empty = true }
    LaunchedEffect(box, front) {
        if (!front) return@LaunchedEffect
        snapshotFlow { box.scroll.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= box.rows.size - 5 } to box.rows.size }.collectLatest { (near, size) ->
            // X lists more only once its own list is scrolled, and says nothing when there are no more.
            if (near && size >= 15) chats.view(box.place, "more")
        }
    }
    LazyColumn(Modifier.fillMaxSize(), box.scroll, PaddingValues(bottom = bottom + 72.dp)) {
        if (box.known && box.failed) item("stale") { Banner("New messages may be missing", Icons.Warning, action = "Try again") { box.failed = false; app.scope.launch { live.web.again(box.place) } } }
        head()
        items(box.rows.filter { it.key !in box.gone }, { it.key }, { "thread" }) { thread ->
            ThreadRow(thread, box.marked[thread.key] ?: thread.unread, settling(), hold = { app.show { ThreadSheet(app, box, thread) } }) { app.talk(thread.path, thread.name, thread.avatar) }
        }
        if (!box.known) item("wait") {
            if (late || box.failed) Blank("Chat didn’t load", "Check the connection, then try again.", action = "Try again", art = Art.HILLS) { late = false; box.failed = false; app.scope.launch { live.web.again(box.place) } }
            else Bones(people = 48.dp)
        } else if (box.rows.isEmpty()) item("none") {
            when {
                !empty && !box.empty && !box.narrowed -> Bones(people = 48.dp)
                box === chats.requests -> Blank("No message requests", "When someone you don’t know writes to you, it waits here.", art = Art.STILL)
                box.narrowed -> Blank("Nothing here", "No chats match “${box.filter}”.", action = "Show all", art = Art.STILL) { app.narrow(chats, "all", "All") }
                else -> Blank("No messages yet", "Write to someone you follow.", action = "New message", art = Art.FLOWER) { app.open(NewMessageScreen()) }
            }
        }
        if (box === chats.inbox && box.suggested.isNotEmpty() && !box.narrowed) {
            item("suggested") { Heading("Suggested", Modifier.padding(top = 12.dp)) }
            items(box.suggested, { "to ${it.id}" }, { "contact" }) { person -> ContactRow(person) { app.talk(person) } }
        }
        foot()
    }
}

/** Somebody's picture, or the first letter of a chat without one. */
@Composable
internal fun Face(name: String, url: String, size: Dp, modifier: Modifier = Modifier) =
    if (url.isNotEmpty()) Avatar(url, size, modifier)
    else Box(modifier.size(size).background(colors.soft, corner(8.dp)), Alignment.Center) {
        Label(name.trim().points(1).uppercase().ifEmpty { "?" }, Modifier.clearAndSetSemantics { }, size.value * .38f, colors.accent, FontWeight.Bold, 1)
    }

@Composable
internal fun ThreadRow(thread: Thread, unread: Boolean, modifier: Modifier = Modifier, face: Dp = 48.dp, hold: (() -> Unit)? = null, open: () -> Unit) = Column(modifier) {
    Row(Modifier.fillMaxWidth().heightIn(min = 70.dp).combinedClickable(role = Role.Button, onLongClickLabel = if (hold != null) "Chat options" else null, onLongClick = hold, onClick = open)
        .semantics(mergeDescendants = true) { if (unread) stateDescription = "Unread" }.padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Face(thread.name, thread.avatar, face)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    Label(thread.name, Modifier.weight(1f, false), 15, colors.strong, if (unread) FontWeight.Bold else FontWeight.Medium, 1)
                    if (unread) Spacer(Modifier.size(8.dp).background(colors.chip, CircleShape))
                }
                Label(thread.time, Modifier.padding(start = 8.dp), 12.5, if (unread) colors.danger else colors.quiet, if (unread) FontWeight.Bold else FontWeight.Normal, 1)
                if (thread.pinned) Icon(Icons.Pin, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Pinned")
            }
            if (thread.line.isNotEmpty()) Label(thread.line, Modifier.padding(top = 2.dp), 13.5, if (unread) colors.calm else colors.quiet, lines = 1)
        }
    }
    Divider()
}

private fun App.narrow(chats: Chats, id: String, label: String) {
    hide()
    scope.launch { if (!chats.view(Site.chat, "filter", id, label)) tell("Couldn’t change the list") else chats.inbox.scroll.scrollToItem(0) }
}

@Composable
private fun FilterSheet(app: App, live: Live) {
    val chats = live.chats
    val now = chats.inbox.filter.ifEmpty { "All" }
    SheetTitle("Show")
    for ((id, label) in filters) Option(label, label == now) { app.narrow(chats, id, label) }
    SheetRow("Mark all as read", Icons.Check) {
        app.hide()
        app.onSite(Site.chat, "Chat", "Open the menu at the top of the list to mark everything as read.")
    }
}

/** Marks a row whose choice is finished on X's own page. */
@Composable
internal fun Out() = Icon(Icons.Expand, colors.quiet, size = 17.dp, label = "Opens on X")

@Composable
private fun ThreadSheet(app: App, box: Inbox, thread: Thread) {
    val unread = box.marked[thread.key] ?: thread.unread
    SheetTitle(thread.name)
    // X answers a request on its own page.
    if (box.place == Site.requests) { SheetRow("Open on X", Icons.Globe, end = { Out() }) { app.hide(); app.reveal(Place(thread.path), thread.name) }; return }
    val talk = app.live?.chats?.talk(thread.path) ?: return
    val muted = talk.settings["mute"] == true
    SheetRow(if (unread) "Mark as read" else "Mark as unread", Icons.Chat) { app.hide(); app.markRead(box, thread, unread) }
    SheetRow(if (thread.pinned) "Unpin" else "Pin to the top", Icons.Pin) { app.hide(); app.pin(box, thread) }
    SheetRow(if (muted) "Unmute" else "Mute", if (muted) Icons.Bell else Icons.BellOff) { app.hide(); talk.introduce(thread.name, thread.avatar); app.set(talk, "mute", !muted) }
    SheetRow("Archive", Icons.Archive, end = { Out() }) { app.hide(); app.reveal(Place("${thread.path}/info"), thread.name) }
    SheetRow("Delete chat", Icons.Trash, colors.danger) { app.hide(); app.delete(box, thread) }
}
