package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.FailureCode
import computer.nirvana.moksha.runtime.FileFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// What the reader does in Chat. Everything shows at once and X's page does it after. One whose answer was lost is never repeated.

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

/** Sends what is typed, or saves it as the message being edited. */
fun App.send(talk: Talk) {
    val text = talk.field.text.trim()
    val edit = talk.edits
    if (edit != null) { talk.endEdit(); if (text.isNotEmpty() && text != edit.words.text) edit(talk, edit, text); return }
    val parcel = Parcel(text, talk.answers, talk.shots.toList(), live?.web?.visits ?: 0)
    talk.field = TextFieldValue()
    talk.answers = null
    talk.shots.clear()
    if (text.isEmpty() && parcel.shots.isEmpty()) return
    talk.parcels += parcel
    deliver(talk, parcel)
}

fun App.deliver(talk: Talk, parcel: Parcel) {
    val chats = live?.chats ?: return
    val saved = talk.savedDraft?.takeIf { it.text.trim() == parcel.text }
    parcel.state = Going.SENDING
    scope.launch {
        // X answers a message only while it draws it.
        if (parcel.answers != null) chats.view(talk.place, "bring", parcel.answers.key) else if (!talk.low) chats.view(talk.place, "latest")
        when (chats.write(talk.place, if (parcel.answers == null) "send" else "reply", parcel.answers?.key.orEmpty(), parcel.text, kinds = parcel.shots.map { it.kind }, token = parcel.token, visit = parcel.visit)) {
            // The files were lent to X's page and may be gone from it, so they have to be chosen again.
            Outcome.FAILED -> {
                parcel.state = Going.FAILED
                if (parcel.shots.isNotEmpty() && talk.rewrite(parcel)) tell("Not sent. Add the ${if (parcel.shots.size == 1) "photo or GIF" else "photos"} again.")
            }
            Outcome.UNSURE, Outcome.CHANGED -> parcel.state = Going.UNSURE
            Outcome.DONE -> {
                if (saved != null) changeChatDraft(talk, saved, null)
                // X's own bubble takes its place as soon as it is read.
                delay(5_000)
                talk.parcels -= parcel
            }
        }
    }
}

/** Puts a message that was not sent back into the composer. One that somebody uses already is left alone, and the message stays where it is. */
fun Talk.rewrite(parcel: Parcel): Boolean {
    if (parcel.state != Going.FAILED || parcel !in parcels) return false
    if (field.text.isNotEmpty() || edits != null || answers != null || shots.isNotEmpty()) return false
    field = TextFieldValue(parcel.text, TextRange(parcel.text.length))
    answers = parcel.answers
    parcels -= parcel
    return true
}

/** Puts the reader's own files into X's message field. They are lent only to the page that is open, so the conversation has to be there first. */
fun App.attach(talk: Talk) {
    val live = live ?: return
    scope.launch {
        if (live.web.at(talk.place) { live.chats.ready() } != true) { tell("X didn’t answer. Try again."); return@launch }
        val files = try { live.session.pickFiles(ComposerScreen.TYPES, multiple = true) } catch (failure: FileFailure) { if (failure.code != FailureCode.cancelled) tell("Couldn’t open your photos"); return@launch }
        val room = (SHOTS_MAX - talk.shots.size).coerceAtLeast(0)
        if (files.size > room) tell("Send up to $SHOTS_MAX at a time")
        files.drop(room).forEach { runCatching { live.session.release(it) } }
        val chosen = files.take(room).map { file ->
            val picture = try { live.session.preview(file, 1024, 1024).asImageBitmap() } catch (_: ClientFailure) { null } catch (_: FileFailure) { null }
            file to Upload(if (picture == null) "video" else "photo", picture, "", picture?.let { it.width.toFloat() / it.height } ?: 1.6f)
        }
        for ((file, shot) in chosen) { hold(talk, shot, "attach", files = listOf(file.handle)); runCatching { live.session.release(file) } }
    }
}

fun App.attach(talk: Talk, gif: String, ratio: Float) { scope.launch { hold(talk, Upload("gif", null, gif, ratio), "gif", gif) } }

private suspend fun App.hold(talk: Talk, shot: Upload, what: String, text: String = "", files: List<String> = emptyList()) {
    val chats = live?.chats ?: return
    val held = talk.shots.count { it.state == "ready" }
    talk.shots += shot
    if (chats.view(talk.place, what, text = text, files = files, count = held)) shot.state = "ready"
    else if (talk.shots.remove(shot)) tell(if (shot.kind == "gif") "X didn’t take this GIF" else "X didn’t take this file")
}

fun App.detach(talk: Talk, shot: Upload) {
    val at = talk.shots.indexOf(shot)
    talk.shots.remove(shot)
    // One that X keeps after all holds back the next message, which counts them.
    if (shot.state == "ready") scope.launch { live?.chats?.view(talk.place, "detach", "$at") }
}

private fun App.edit(talk: Talk, item: Item, text: String) {
    val chats = live?.chats ?: return
    talk.edited[item.key] = text
    scope.launch {
        chats.view(talk.place, "bring", item.key)
        val result = chats.write(talk.place, "edit", item.key, text)
        if (result == Outcome.DONE) delay(2_000)
        talk.edited.remove(item.key)
        if (result == Outcome.FAILED) {
            // The new words are not lost, whatever is in the field by now.
            tell("Couldn’t edit this message", "Edit again") { talk.edit(item, text) }
        } else if (result == Outcome.UNSURE) unsure(talk)
    }
}

fun App.react(talk: Talk, item: Item, emoji: String) {
    val live = live ?: return
    fun show(on: Boolean?) { talk.reacted[item.key] = talk.reacted[item.key].orEmpty().let { if (on == null) it - emoji else it + (emoji to on) } }
    live.actions.wish("chat ${item.key} $emoji", !talk.reactions(item).any { it.emoji == emoji && it.mine }, {}, ::show, press = {
        live.chats.view(talk.place, "bring", item.key)
        live.chats.write(talk.place, "react", item.key, emoji, it)
    }, done = { if (it == Outcome.DONE) scope.launch { delay(2_000); show(null) } }) { result, _ ->
        show(null)
        if (result == Outcome.FAILED) tell("Couldn’t change your reaction") else unsure(talk)
    }
}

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

/** Takes a message out of the reader's own copy of the conversation. */
fun App.delete(talk: Talk, item: Item) {
    val chats = live?.chats ?: return
    talk.gone[item.key] = true
    scope.launch {
        chats.view(talk.place, "bring", item.key)
        val result = chats.write(talk.place, "delete", item.key)
        if (result == Outcome.DONE) return@launch
        talk.gone.remove(item.key)
        if (result == Outcome.FAILED) tell("Couldn’t delete this message") else unsure(talk)
    }
}

/** Words of a message, which the phone's clipboard may show and share. */
fun App.copyWords(text: String) {
    val clip = ClipData.newPlainText("Message", text)
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < 33) tell("Copied")
}

private fun App.unsure(talk: Talk) = tell("Not confirmed by X", "Check on X") { reveal(talk.place, talk.name) }

/** Marks a conversation as read or unread, as X's own menu for it does. */
fun App.markRead(box: Inbox, thread: Thread, read: Boolean) {
    val live = live ?: return
    live.actions.wish("chat read ${thread.key}", read, {}, { box.marked[thread.key] = !it }, {
        live.chats.write(box.place, "row", thread.key, if (it) "Mark as read" else "Mark as unread", !it)
    }) { result, _ ->
        box.marked.remove(thread.key)
        if (result == Outcome.FAILED) tell("Couldn’t change this conversation") else tell("Not confirmed by X", "Check on X") { reveal(box.place, "Chat") }
    }
}

fun App.pin(box: Inbox, thread: Thread) {
    val chats = live?.chats ?: return
    val word = if (thread.pinned) "Unpin" else "Pin"
    scope.launch {
        when (chats.write(box.place, "row", thread.key, "$word conversation")) {
            Outcome.DONE -> tell(if (thread.pinned) "Unpinned" else "Pinned")
            Outcome.FAILED -> tell("Couldn’t ${word.lowercase()} this conversation")
            else -> tell("Not confirmed by X", "Check on X") { reveal(box.place, "Chat") }
        }
    }
}

fun App.delete(box: Inbox, thread: Thread) = ask("Delete this chat?", "It’s removed for you. ${if (several(thread.path)) "The others keep" else "${thread.name.substringBefore(' ')} keeps"} their copy.", "Delete") {
    val live = live ?: return@ask
    val chats = live.chats
    val owner = live.account.self?.id ?: return@ask
    val address = runCatching { chatAddress(owner, thread.path) }.getOrNull()
    box.gone[thread.key] = true
    // X deletes it from the list, so its own pages step aside first.
    if (visits.top is TalkInfoScreen) choose(Tab.CHAT)
    scope.launch {
        val result = chats.write(box.place, "row", thread.key, "Delete conversation")
        // X has taken it out of its own list by now.
        if (result == Outcome.DONE) {
            chats.evict(thread.path)
            if (address != null) live.chatDrafts.remove(address)
            delay(2_000)
        }
        box.gone.remove(thread.key)
        if (result == Outcome.FAILED) tell("Couldn’t delete this conversation") else if (result != Outcome.DONE) tell("Not confirmed by X", "Check on X") { reveal(box.place, "Chat") }
    }
}
