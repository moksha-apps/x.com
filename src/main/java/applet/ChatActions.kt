package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// What the reader does in Chat. X's own page makes every change, so each of these opens it at that conversation.

internal fun forwarded(draft: String, words: String) =
    if (draft.isBlank()) words else draft + "\n" + words

/** Prefer X's conversation address, including group chats. Never guess a replacement for an invalid address. */
internal fun chatTarget(self: String, person: Contact): Place? = runCatching {
    if (person.path.isEmpty()) Site.talk(self, person.id) else Site.talk(person.path)
}.getOrNull()

fun App.talk(person: Contact) {
    val target = chatTarget(live?.account?.self?.id ?: return, person)
    if (target == null) tell("This conversation is unavailable")
    else talk(target.path, person.name, person.avatar)
}

/** X sends a message only from its own field. The words stay in the field here until the person empties it. */
fun App.send(talk: Talk) {
    val text = talk.field.text.trim().ifEmpty { return }
    val owner = live?.account?.self?.id ?: return
    show {
        SheetTitle("Send this on X")
        Label("Your message is copied, and this chat opens on X. Paste it there and send it. It also stays here until you clear it.", Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 15, colors.text)
        Wide("Copy and open X", Modifier.padding(horizontal = 16.dp)) {
            hide()
            if (live?.account?.self?.id != owner || live?.canRead(talk) != true) return@Wide tell("Unlock this chat first")
            copyWords(text)
            onChat(talk, "Paste your message into the field at the bottom, then send it.")
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Opens [talk] on X, where the person does what [todo] says. */
fun App.onChat(talk: Talk, todo: String) = onSite(talk.place, talk.name.ifEmpty { "Chat" }, todo)

/** The reactions with the reader's own last taps, which X shows a moment later. */
fun Talk.reactions(item: Item): List<Reaction> {
    val taps = reacted[item.key]?.takeIf { it.isNotEmpty() } ?: return item.reactions
    val changed = item.reactions.mapNotNull { given ->
        val on = taps[given.emoji] ?: given.mine
        val count = given.count + (if (on) 1 else 0) - (if (given.mine) 1 else 0)
        if (count > 0) Reaction(given.emoji, count, on) else null
    }
    return changed + taps.filter { (emoji, on) -> on && item.reactions.none { it.emoji == emoji } }.map { Reaction(it.key, 1, true) }
}

/** Words of a message, which the phone's clipboard may show and share. */
fun App.copyWords(text: String) {
    val clip = ClipData.newPlainText("Message", text)
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < 33) tell("Copied")
}

/** X keeps these in the menu of the conversation in its own list. */
fun App.markRead(box: Inbox, thread: Thread, read: Boolean) = row(box, thread, if (read) "mark it as read" else "mark it as unread")
fun App.pin(box: Inbox, thread: Thread) = row(box, thread, if (thread.pinned) "unpin it" else "pin it")
fun App.delete(box: Inbox, thread: Thread) = row(box, thread, "delete it")

private fun App.row(box: Inbox, thread: Thread, what: String) =
    onSite(box.place, "Chat", "Hold the chat with ${thread.name.points(40)} to $what.")
