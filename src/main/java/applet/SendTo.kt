package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** A selection is a set of conversation addresses. People and group names can repeat or change. */
@Stable
internal class ShareDraft(val owner: String, val words: String) {
    val chosen = mutableStateListOf<Contact>()
    var note by mutableStateOf("")
    var opened by mutableStateOf<Contact?>(null)
        private set

    fun address(person: Contact): String? = chatTarget(owner, person)?.path
    fun selected(person: Contact) = chosen.any { address(it) == address(person) }

    fun change(person: Contact, on: Boolean) {
        val path = address(person) ?: return
        if (opened != null) return
        if (on) {
            if (!selected(person)) chosen += person
        } else chosen.removeAll { address(it) == path }
    }

    /** Opening X proves nothing about delivery. Require a separate answer before the next visit. */
    fun review(person: Contact): Boolean {
        if (opened != null || chosen.none { it === person }) return false
        opened = person
        return true
    }

    fun finish(person: Contact, remove: Boolean) {
        if (opened !== person) return
        opened = null
        if (remove) change(person, false)
    }
}

internal fun Thread.contact() = Contact(key, name, "", avatar, path)

fun App.passOn(live: Live, words: String) {
    sure { if (this.live === live) show { SendSheet(this@passOn, live, words) } }
}

/** A post also offers the system chooser and link, including while X Chat is locked. */
@Composable
internal fun SendSheet(app: App, live: Live, words: String, link: Boolean = false) {
    val owner = live.account.self?.id ?: return
    val chats = live.chats
    val share = remember(owner, chats, words) {
        chats.sharing?.takeIf { it.owner == owner && it.words == words } ?: ShareDraft(owner, words)
    }
    if (share.opened != null) return Review(app, live, share)
    SheetTitle(if (link) "Share post" else "Send to")
    if (link) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) { SheetRow("Share via…", Icons.Expand) { app.sure { app.hide(); app.shareWords(words) } } }
            Box(Modifier.weight(1f)) { SheetRow("Copy link", Icons.Link) { app.sure { app.hide(); app.copy(words) } } }
        }
    }
    if (chats.lock.isNotEmpty()) {
        SheetRow("Open Chat on X", Icons.Lock, detail = "Unlock your chats to choose a recipient.") { app.reveal(Site.chat, "Chat") }
        return
    }
    var typed by remember { mutableStateOf("") }
    var again by remember { mutableIntStateOf(0) }
    val sheet = app.sheet
    val screen = app.visits.top
    val search = findRecipients(live, { typed }, again, shareFrom = screen.place) {
        app.sheet === sheet && app.visits.top === screen
    }
    DisposableEffect(chats) {
        val opened = chats.scope
        onDispose { chats.people = null; chats.tidy("nobody", opened) }
    }
    SearchField(typed, "Search people or groups", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { typed = it }
    val asked = typed.trim()
    val recent = chats.inbox.rows.filter { it.key !in chats.inbox.gone && it.path.isNotBlank() && it.name.contains(asked, true) }.map { it.contact() }
    val results = (recent + search.people.orEmpty()).filter { it.name.isNotBlank() && share.address(it) != null && !share.selected(it) }
        .distinctBy(share::address).take(SHOWN)
    val size = share.chosen.size
    if (size > 0) {
        val count = if (size == 1) "1 chat selected" else "$size chats selected"
        Label(count, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), 14, colors.strong, FontWeight.Bold)
        Field(share.note, "Add a message", Modifier.padding(horizontal = 16.dp), max = NOTE_MAX, lines = 4, name = "Add a message") { share.note = it }
        Wide("Review in Chat", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), glyph = Icons.Chat) {
            app.sure {
                if (live.account.self?.id == owner && chats.lock.isEmpty()) {
                    chats.sharing = share
                    app.show { Review(app, live, share) }
                }
            }
        }
    }
    for (person in share.chosen + results) key(share.address(person)) {
        Ticked(person.name, share.selected(person), detail = person.detail, start = { Avatar(person.avatar, 44.dp) }) {
            if (live.account.open && live.account.self?.id == owner && typed.trim() == asked) share.change(person, it)
        }
    }
    when {
        search.failed -> Blank("Couldn’t search", "Check the connection, then try again.", action = "Try again") { again++ }
        asked.isNotEmpty() && search.people == null -> Bones(people = 44.dp, count = 1)
        size == 0 && results.isEmpty() -> Label(if (asked.isEmpty()) "Search may require unlocking Chat on X." else "No matches for “$asked”. You may need to unlock Chat on X.",
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 14, colors.quiet)
    }
    Divider()
}

@Composable
private fun Review(app: App, live: Live, share: ShareDraft) {
    if (live.account.self?.id != share.owner || live.chats.sharing !== share) return
    SheetTitle("Send in Chat")
    if (live.chats.lock.isNotEmpty()) return Locked(app, live.chats.lock, sheet = true)
    val person = share.opened
    val inset = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    if (person != null) {
        Label("Did you send it to ${person.name}? X hasn’t confirmed delivery here.", inset)
        Wide("I sent it, remove this chat", inset) {
            share.finish(person, true)
            if (share.chosen.isEmpty()) { live.chats.sharing = null; app.hide() }
        }
        Wide("Keep this chat", inset, quiet = true) { share.finish(person, false) }
        return
    }
    Label("Open each chat separately. The text below is copied for you to paste. Check the recipient and send it on X.", inset)
    val content = forwarded(share.note, share.words)
    Label(content, inset, 15, colors.strong, FontWeight.Medium)
    for (to in share.chosen) key(share.address(to)) {
        SheetRow("Copy and open ${to.name}", Icons.Chat, detail = to.detail) {
            app.sure {
                if (live.chats.sharing !== share || live.account.self?.id != share.owner || live.chats.lock.isNotEmpty() ||
                    content != forwarded(share.note, share.words)) return@sure
                val place = chatTarget(share.owner, to) ?: return@sure
                if (!share.review(to)) return@sure
                val screen = app.visits.top
                fun resume() {
                    if (app.live === live && app.visits.top === screen && live.chats.sharing === share &&
                        live.account.open && live.account.self?.id == share.owner && !app.covered && !app.away) {
                        app.show { Review(app, live, share) }
                    }
                }
                app.openForPaste(live, place, to.name, content,
                    valid = { live.chats.sharing === share && share.opened === to },
                    missed = { share.finish(to, false); resume() },
                    after = ::resume)
            }
        }
    }
    SheetRow("Change recipients or message", Icons.Edit) { app.show { SendSheet(app, live, share.words) } }
    SheetRow("Clear selection", Icons.Close) { live.chats.sharing = null; app.hide() }
}

private const val SHOWN = 6
private const val NOTE_MAX = 1000
