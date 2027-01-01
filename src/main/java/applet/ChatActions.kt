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
internal fun chatTarget(self: String, person: Contact): Place? {
    if (!accountId.matches(self)) return null
    if (person.path.isEmpty()) return if (accountId.matches(person.id)) Site.talk(self, person.id) else null
    val place = runCatching { Site.talk(person.path) }.getOrNull() ?: return null
    val route = person.path.substringAfterLast('/').replace(':', '-')
    if (route.lowercase() in reserved) return null
    val pair = direct.matchEntire(route)
    if (pair != null) {
        val (one, other) = pair.destructured
        if (self != one && self != other) return null
        return Site.talk(one, other)
    }
    return place
}

private val accountId = Regex("[1-9][0-9]{0,19}")
private val direct = Regex("([1-9][0-9]{0,19})-([1-9][0-9]{0,19})")
private val reserved = setOf("new", "requests", "settings", "pin")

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
        Label("Copy and open X will copy your message and open this chat on X. Paste it there and send it. It also stays here until you clear it.", Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 15, colors.text)
        Wide("Copy and open X", Modifier.padding(horizontal = 16.dp)) {
            sure {
                hide()
                val here = live ?: return@sure
                if (here.account.self?.id != owner || !here.canRead(talk)) return@sure tell("Unlock this chat first")
                openForPaste(here, talk.place, talk.name.ifEmpty { "Chat" }, text,
                    valid = { here.canRead(talk) && talk.field.text.trim() == text })
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** The clipboard changes only when X has drawn this exact conversation. The person pastes and sends. */
internal fun App.openForPaste(
    live: Live,
    place: Place,
    title: String,
    content: String,
    valid: () -> Boolean,
    missed: () -> Unit = {},
    after: () -> Unit = {}
) {
    val owner = live.account.self?.id ?: return missed()
    val screen = visits.top
    fun current() = this.live === live && live.account.open && live.account.self?.id == owner &&
        !live.account.asleep && !live.account.visiting && !away && visits.top === screen && !covered &&
        live.chats.lock.isEmpty() && valid()
    reveal(place, title, Handoff("Check the recipient. Your text is copied. Paste it and send it on X.",
        instead = {
            missed()
            tell("Couldn’t confirm this chat. Your text is still here.")
        },
        missed = missed,
        other = missed,
        prepare = {
            val proof = live.account.proof.value
            if (proof == 0L || !current() || !live.chats.ready() || !current() ||
                live.actions.revision("chat", "chatField $owner ${place.path}") != "1" ||
                proof != live.account.proof.value || !current()) false
            else try {
                copyWords(content)
                true
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalStateException) {
                false
            }
        }, after = after))
}

/** Opens [talk] on X, where the person does what [todo] says. */
fun App.onChat(talk: Talk, todo: String) = onSite(talk.place, talk.name.ifEmpty { "Chat" }, todo)

/** X has no address for one message, so the person is told how to find it. */
internal fun App.onMessage(talk: Talk, item: Item, todo: String) {
    val words = (talk.edited[item.key] ?: item.words.text).replace(Regex("\\s+"), " ").trim().points(40)
    val which = if (words.isNotEmpty()) "the message “$words”" else if (item.at.isNotEmpty()) "the message from ${item.at}" else "the message"
    onChat(talk, "Look for $which. Hold it, then $todo.")
}

/** X's page inside this app cannot choose a file, record a voice or use the camera. A browser can. */
internal fun App.inBrowser(what: String, place: Place) = ask("Open X in your browser?", "$what doesn’t work on X’s page inside this app. It works in your browser, where you may have to sign in first.", "Open browser") { external("https://x.com${place.path}") }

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
    onSite(box.place, "Chat", "Look for the chat with ${thread.name.points(40)} in this list. Hold it to $what.")
