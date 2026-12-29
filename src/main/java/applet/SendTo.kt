package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Opens the choice of who gets [words]. [first] is already ticked. */
fun App.passOn(live: Live, first: Thread?, words: String) {
    if (!live.account.shown) return
    val app = this
    show { SendSheet(app, live, first?.contact(), words) }
}

internal fun Thread.contact() = Contact(key, name, "", avatar, path)
private val Contact.mark get() = path.ifEmpty { id }

/** Recent conversations, or whoever X finds. What is passed on is copied, and X opens at that conversation. */
@Composable
private fun SendSheet(app: App, live: Live, first: Contact?, words: String) {
    val chats = live.chats
    var typed by remember { mutableStateOf("") }
    // What was written for the same words stays until X's page was really open.
    var note by remember { mutableStateOf(chats.note?.takeIf { it.first == words }?.second.orEmpty()) }
    var again by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    // X sends from the field of one conversation, so there is one at a time.
    var chosen by remember { mutableStateOf(first) }
    val asked = typed.trim()
    SheetTitle("Send to")
    if (chats.lock.isNotEmpty()) return Locked(app, chats.lock, sheet = true)
    DisposableEffect(chats) {
        val opened = chats.scope
        onDispose { chats.people = null; chats.tidy("nobody", opened) }
    }
    LaunchedEffect(chats, again) {
        snapshotFlow { typed.trim() }.conflate().collect { now ->
            failed = false
            if (now.isEmpty()) return@collect
            delay(150)
            if (now == typed.trim()) failed = !chats.view(Site.chat, "people", text = now) && now == typed.trim()
        }
    }
    SearchField(typed, "Find people or groups", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { typed = it }
    val recent = chats.inbox.rows.filter { it.key !in chats.inbox.gone && it.path.isNotBlank() && it.name.contains(asked, true) }.map { it.contact() }
    val found = chats.people?.takeIf { asked.isNotEmpty() && it.words == asked }?.people
    // Who is ticked stays in sight, whatever is searched for next.
    val rows = (listOfNotNull(chosen) + recent.take(SHOWN) + found.orEmpty()).distinctBy { it.mark }.take(SHOWN + 1)
    for (person in rows) {
        val on = chosen?.mark == person.mark
        key(person.mark) {
            Ticked(person.name, on, detail = person.detail, start = { Avatar(person.avatar, 44.dp) }) {
                chosen = if (it) person else null
            }
        }
    }
    when {
        failed -> Blank("Couldn’t search", "Check the connection, then try again.", action = "Try again") { again++ }
        asked.isNotEmpty() && found == null -> Bones(people = 44.dp, count = 1)
        rows.isEmpty() -> Label(if (asked.isEmpty()) "Search for someone to send this to." else "Nobody found for “$asked”", Modifier.padding(horizontal = 16.dp, vertical = 20.dp), 15, colors.quiet)
    }
    Divider()
    Label("Add a message", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), 13, colors.text, FontWeight.Bold)
    Field(note, "Optional", Modifier.padding(horizontal = 16.dp), max = NOTE_MAX, lines = 4, name = "Add a message") { note = it }
    Wide("Copy and open chat on X", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), enabled = chosen != null, glyph = Icons.Send) {
        val to = chosen ?: return@Wide
        app.hide()
        app.pass(live, to, note.trim(), words)
    }
}

private fun App.pass(live: Live, to: Contact, note: String, words: String) {
    val owner = live.account.self?.id?.takeIf { live.account.shown } ?: return
    val place = chatTarget(owner, to) ?: return tell("X doesn’t say which chat this is. Open it in Chat first.")
    live.chats.note = words to note
    copyWords(forwarded(note, words))
    onSite(place, to.name, "What you’re sending is copied. Paste it into the field at the bottom, then send it.") { live.chats.note = null }
}

private const val SHOWN = 6
private const val NOTE_MAX = 1000
