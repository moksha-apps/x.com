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

private fun Thread.contact() = Contact(key, name, "", avatar, path)
private val Contact.mark get() = path.ifEmpty { id }

/** Recent conversations, or whoever X finds. A message goes along with what is passed on. */
@Composable
private fun SendSheet(app: App, live: Live, first: Contact?, words: String) {
    val chats = live.chats
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var again by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val chosen = remember { mutableStateListOf<Contact>().apply { first?.let(::add) } }
    val asked = typed.trim()
    SheetTitle("Send to")
    if (chats.lock.isNotEmpty()) return Locked(app, chats.lock, sheet = true)
    DisposableEffect(chats) { onDispose { chats.people = null; chats.scope.launch { chats.view(Site.chat, "nobody") } } }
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
    val rows = (chosen + recent.take(SHOWN) + found.orEmpty()).distinctBy { it.mark }.take(SHOWN + chosen.size)
    for (person in rows) {
        val on = chosen.any { it.mark == person.mark }
        key(person.mark) {
            Ticked(person.name, on, detail = person.detail, enabled = on || chosen.size < SENDS, start = { Avatar(person.avatar, 44.dp) }) {
                if (it) chosen += person else chosen.removeAll { each -> each.mark == person.mark }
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
    Wide(chosen.sendLabel(), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), enabled = chosen.isNotEmpty(), glyph = Icons.Send) {
        val to = chosen.toList()
        app.hide()
        app.deliver(live, to, forwarded(note.trim(), words))
    }
}

private fun List<Contact>.sendLabel() = when (size) { 0 -> "Send"; 1 -> "Send to ${first().name.substringBefore(' ')}"; else -> "Send to $size chats" }

/** Sends to one chat after another. Nothing is said to be sent before X has said so. */
private fun App.deliver(live: Live, to: List<Contact>, text: String) {
    val owner = live.account.self?.id ?: return
    live.account.scope.launch {
        val done = mutableListOf<Contact>()
        val lost = mutableListOf<Contact>()
        val unsure = mutableListOf<Contact>()
        for (person in to) {
            if (!live.account.shown || live.account.self?.id != owner) { lost += person; continue }
            val place = chatTarget(owner, person)
            if (place == null) { lost += person; continue }
            live.chats.view(place, "latest")
            when (live.chats.write(place, "send", "", text)) {
                Outcome.DONE -> done += person
                Outcome.FAILED -> lost += person
                else -> unsure += person
            }
        }
        fun names(all: List<Contact>) = if (all.size == 1) all.first().name else "${all.size} chats"
        when {
            unsure.isNotEmpty() -> tell("X hasn’t confirmed the message to ${names(unsure)}", "Check in Chat") { talk(unsure.first()) }
            lost.isNotEmpty() -> tell("Not sent to ${names(lost)}", "Try again") { deliver(live, lost, text) }
            done.size == 1 -> tell("Sent to ${done.first().name}", "Open chat") { talk(done.first()) }
            else -> tell("Sent to ${names(done)}")
        }
    }
}

private const val SHOWN = 6
private const val SENDS = 10
private const val NOTE_MAX = 1000
