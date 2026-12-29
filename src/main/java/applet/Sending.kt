package applet

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * What the reader wrote goes out from X's own composer. The words are copied, X opens at the right post, and the draft
 * stays on this phone until the reader says that it was posted. Before the words leave the applet the draft is stored as one
 * that X may have. Only the reader's answer frees it again, also when the applet ended before they gave it.
 */

/** The closest quarter hour within the five minute to seven day window. */
internal fun pollEnd(now: Long, minutes: Int): Long {
    val quarter = 900_000L
    val first = (now + 300_000 + quarter - 1) / quarter
    val last = (now + 604_800_000) / quarter
    val nearest = (now + minutes * 60_000L + quarter / 2) / quarter
    return nearest.coerceIn(first, last) * quarter
}

internal fun validEnd(now: Long, end: Long) = end % 900_000L == 0L && end - now in 300_000L..604_800_000L

private const val UNSURE = "We couldn’t verify the composer."

private val Draft.verb get() = if (replyTo != null) "Reply" else "Post"

/** What X's composer has to be told by hand besides the words. */
private fun Draft.extras(): List<String> = buildList {
    if (lost > 0) add("${lostWords()} Add them again before you post.")
    if (thread) add("Your ${parts.size} posts go into one copy, with an empty line between them.")
    poll?.let { add("Add the poll again: ${it.choices.filter(String::isNotBlank).joinToString(" · ")}. It runs ${span(it.minutes)}.") }
    if (at > 0) add("Set the time again: ${date("EEEEdMMMMjmm", at)}.")
    if (open && audience != Draft.EVERYONE) add("Choose who can reply again: ${audience.replace("&", "and")}.")
}

internal fun Draft.lostWords() = if (lost == 1) "This draft had a photo or video that isn’t on this phone any more." else "This draft had $lost photos or videos that aren’t on this phone any more."

/**
 * Opens X's composer for [draft] with its words copied. [adding] is what the reader wants to add there. [posted] runs
 * only after the reader said that it went out, while the same account is still here.
 */
fun App.postOnX(draft: Draft, adding: String = "", posted: () -> Unit) {
    val live = live ?: return
    val owner = live.account.self?.id ?: return
    if (!live.account.open || draft.owner.isNotEmpty() && draft.owner != owner || stopped(draft, posted)) return
    suspend fun mine() = this.live === live && live.account.still(owner)
    val extras = draft.extras()
    val words = draft.parts.joinToString("\n\n") { it.text }.trim()
    val title = if (draft.replyTo != null) "Reply on X" else "Post on X"
    show {
        SheetTitle(title)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Label(if (words.isEmpty()) "X opens next." else "Copy and open X will copy your text. Your draft stays here.", size = 15, color = colors.text)
            for (line in extras + listOf(adding).filter(String::isNotEmpty)) Label(line, size = 14, color = colors.quiet)
            if (words.isEmpty()) Label("The draft stays here until you say it was posted.", size = 14, color = colors.quiet)
        }
        Wide(if (words.isEmpty()) "Open X" else "Copy and open X", Modifier.padding(horizontal = 16.dp)) {
            hide()
            if (!live.account.open || !draft.free) return@Wide
            scope.launch {
                // Stored first, so nothing that happens on X can lose it.
                if (!mine()) return@launch tell("X couldn’t confirm your account. Your draft is still here.")
                if (!draft.free || !lend(live, draft)) return@launch
                if (!mine()) { unsent(draft); return@launch tell("X couldn’t confirm your account. Your draft is still here.") }
                if (words.isNotEmpty()) copyWords(words)
                fun told(vararg lines: String) = (lines.toList() + adding).filter(String::isNotEmpty).joinToString(" ")
                fun after() { if (!draft.empty && live.account.self?.id == owner) settle(draft, ::mine, posted) }
                fun missed() = unsent(draft)
                val copied = if (words.isEmpty()) "" else "Your words are copied."
                // Nothing on X's page proves which saved post its composer holds, so the reader opens it from X's own list.
                val list = if (draft.scheduled.isNotEmpty()) Site.scheduled else if (draft.unsent.isNotEmpty()) Site.unsent else null
                if (list != null) return@launch onSite(list, title, told("Look for it in this list and open it.", copied, "Check that it’s the right one before you change it."), ::missed, ::after)
                // X may show another composer than the one asked for, or none. Then only the way to it is told, and what to check.
                val reply = draft.replyTo
                val quote = draft.quote
                val about = reply ?: quote
                val way = when {
                    reply != null && quote != null -> "$UNSURE Check the post, then open Reply yourself and add the quoted post."
                    reply != null -> "$UNSURE Check the post, then open Reply yourself."
                    quote != null -> "$UNSURE Check the post, then open Repost yourself and choose “Quote”."
                    else -> "$UNSURE Start a new post yourself."
                }
                val check = if (reply != null && quote != null) "Check who it answers and what it quotes before you use it." else if (reply != null) "Check who it answers before you use it." else if (quote != null) "Check what it quotes before you use it." else "Check that it’s empty and answers nobody before you use it."
                reveal(draft.place, title, Handoff(told(if (words.isEmpty()) "Write it here and press ${draft.verb}." else "Paste your words, then press ${draft.verb}."),
                    { onSite(about?.let { Site.post(it.author.handle.ifEmpty { "i" }, it.id) } ?: Place("/home"), title, told(way, copied, check), ::missed, ::after) },
                    listOfNotNull(reply?.let { "in_reply_to=${it.id}" }, quote?.let { "quote_tweet_id=${it.id}" }).joinToString("&").let { if (it.isEmpty()) "" else "#$it" }, missed = ::missed, after = ::after))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Only the reader knows what happened on X's page. */
private fun App.settle(draft: Draft, mine: suspend () -> Boolean, posted: () -> Unit) =
    decide("Did you post it on X?", "The applet can’t see what you did there. If it’s posted, this draft can go.", "Yes, remove the draft", "Not yet, keep it", { unsent(draft) }) {
        val live = live
        if (live != null) scope.launch {
            if (!mine()) return@launch tell("X couldn’t confirm your account. Your draft is still here.")
            if (live.discard(draft).await() && mine()) posted()
        }
    }

/**
 * True when X has [draft] or may have it, so nothing may lead to sending it again. Then the person hears why. Only they
 * can say that it never went out, and until then it can be checked, changed and deleted. [posted] runs once it is gone.
 */
internal fun App.stopped(draft: Draft, posted: () -> Unit = {}): Boolean {
    if (draft.free) return false
    if (draft.fixed) tell("This is an older copy. Choose “Edit a copy” to go on with it.")
    else if (draft.sent) tell("X confirmed this was posted, so it isn’t sent again.")
    else if (!draft.going && draft.stage != Stage.SENDING) show {
        SheetTitle("Was this posted?")
        Label("X was opened with it before, or never confirmed it. Look at your profile before you decide, so it isn’t posted twice.", Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 15, colors.text)
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            Wide("Check your profile") { hide(); checkSent() }
            Wide("It isn’t there, I can post it again", quiet = true) { hide(); unsent(draft) }
            Harm("It’s posted, delete this draft") {
                hide()
                scope.launch { if (live?.discard(draft)?.await() == true) posted() }
            }
        }
    }
    return true
}

/** Stores [draft] as one that X may have, before its words leave the applet. False when that can't be stored, and then nothing leaves. */
private suspend fun lend(live: Live, draft: Draft): Boolean {
    if (draft.empty) return true
    draft.own()
    draft.doubt = true
    draft.chosen = true
    return live.drafts.keep(draft, Stage.OPEN).await().also { if (!it) draft.doubt = false }
}

/** The same for a page of X that is not its composer. Words are copied and [open] runs once that is stored. */
internal fun App.lend(draft: Draft, posted: () -> Unit, open: (missed: () -> Unit, after: () -> Unit) -> Unit) {
    val live = live ?: return
    val owner = live.account.self?.id ?: return
    val words = draft.parts.joinToString("\n\n") { it.text }.trim()
    suspend fun mine() = this.live === live && live.account.still(owner)
    scope.launch {
        if (!mine()) return@launch tell("X couldn’t confirm your account. Your draft is still here.")
        if (!draft.free || !lend(live, draft)) return@launch
        if (!mine()) { unsent(draft); return@launch tell("X couldn’t confirm your account. Your draft is still here.") }
        if (words.isNotEmpty()) copyWords(words)
        open({ unsent(draft) }) { if (!draft.empty && live.account.self?.id == owner) settle(draft, ::mine, posted) }
    }
}

/** It never went out: the person looked, or X did not open. That holds once it is stored. */
private fun App.unsent(draft: Draft) {
    val live = live ?: return
    if (!draft.doubt) return
    draft.doubt = false
    draft.own()
    scope.launch { if (!live.drafts.keep(draft, if (draft.empty) Stage.KEPT else Stage.OPEN).await()) draft.doubt = true }
}

/** X may have it although it never said so. The reader's own profile shows which it is. */
fun App.checkSent() { live?.account?.self?.let { reveal(Site.profile(it.handle), "@${it.handle}") } }

/** The reader no longer wants [draft]. */
fun Live.discard(draft: Draft) = drafts.remove(draft)

/** X's page in the applet can't take files. A browser or X's own app can, so the words go there by the clipboard. */
fun App.addFiles(draft: Draft, posted: () -> Unit = {}) {
    if (stopped(draft, posted)) return
    val words = draft.parts.joinToString("\n\n") { it.text }.trim()
    show {
        SheetTitle("Add photos or videos")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Label("The X page in this applet can’t take files from your phone. Your browser or X’s own app can.", size = 15, color = colors.text)
            if (words.isNotEmpty()) Label("Copy and open outside will copy your text. Check what X shows before you use it.", size = 14, color = colors.quiet)
            if (appearance.describes) Label("Describe each picture there, for people who can’t see it.", size = 14, color = colors.quiet)
            Label("Another account may be signed in there. Check who you’re posting as.", size = 14, color = colors.quiet)
            Label("The draft stays here until you say it was posted.", size = 14, color = colors.quiet)
        }
        Wide(if (words.isEmpty()) "Open outside this applet" else "Copy and open outside", Modifier.padding(horizontal = 16.dp)) {
            hide()
            // The question waits here for when the person comes back.
            lend(draft, posted) { missed, after -> if (external(Site.address(draft.place))) after() else missed() }
        }
        Spacer(Modifier.height(12.dp))
    }
}
