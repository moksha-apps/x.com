package applet

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * What the reader wrote goes out from X's own composer. The words are copied, X opens at the right post, and the draft
 * stays on this phone until the reader says that it was posted.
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

private val Draft.verb get() = if (replyTo != null) "Reply" else "Post"

/** What X's composer has to be told by hand besides the words. */
private fun Draft.extras(): List<String> = buildList {
    if (thread) add("Your ${parts.size} posts are copied together, with an empty line between them.")
    poll?.let { add("Add the poll again: ${it.choices.filter(String::isNotBlank).joinToString(" · ")}. It runs ${span(it.minutes)}.") }
    if (at > 0) add("Set the time again: ${date("EEEEdMMMMjmm", at)}.")
    if (open && audience != Draft.EVERYONE) add("Choose who can reply again: ${audience.replace("&", "and")}.")
}

/**
 * Opens X's composer for [draft] with its words copied. [adding] is what the reader wants to add there. [posted] runs
 * only after the reader said that it went out, while the same account is still here.
 */
fun App.postOnX(draft: Draft, adding: String = "", posted: () -> Unit) {
    val live = live ?: return
    val owner = live.account.self?.id ?: return
    fun mine() = this.live === live && live.account.shown && live.account.self?.id == owner && (draft.owner.isEmpty() || draft.owner == owner)
    if (!mine()) return
    val extras = draft.extras()
    val words = draft.parts.joinToString("\n\n") { it.text }.trim()
    val title = if (draft.replyTo != null) "Reply on X" else "Post on X"
    show {
        SheetTitle(title)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Label(if (words.isEmpty()) "X’s own composer opens next." else "Your words are copied. X’s own composer opens next, and you paste them there.", size = 15, color = colors.text)
            for (line in extras + listOf(adding).filter(String::isNotEmpty)) Label(line, size = 14, color = colors.quiet)
            Label("The draft stays here until you say it was posted.", size = 14, color = colors.quiet)
        }
        Wide(if (words.isEmpty()) "Open X" else "Copy and open X", Modifier.padding(horizontal = 16.dp)) {
            hide()
            if (!mine()) return@Wide
            scope.launch {
                // Stored first, so nothing that happens on X can lose it.
                if (!draft.empty && !live.drafts.keep(draft, Stage.OPEN).await() || !mine()) return@launch
                if (words.isNotEmpty()) copyWords(words)
                val todo = (listOf(if (words.isEmpty()) "Write it here and press ${draft.verb}." else "Paste your words, then press ${draft.verb}.") + adding).filter(String::isNotEmpty).joinToString(" ")
                onSite(draft.place, title, todo) { if (!draft.empty && mine()) settle(draft, ::mine, posted) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Only the reader knows what happened on X's page. */
private fun App.settle(draft: Draft, mine: () -> Boolean, posted: () -> Unit) =
    decide("Did you post it on X?", "The applet can’t see what you did there. If it’s posted, this draft can go.", "Yes, remove the draft", "Not yet, keep it", {}) {
        if (mine()) { live?.discard(draft); posted() }
    }

/** X may have it although it never said so. The reader's own profile shows which it is. */
fun App.checkSent() { live?.account?.self?.let { reveal(Site.profile(it.handle), "@${it.handle}") } }

/** The reader no longer wants [draft]. */
fun Live.discard(draft: Draft) { drafts.remove(draft) }

/** Puts [draft] away for later, on this phone. */
fun App.shelve(draft: Draft) {
    val live = live ?: return
    val kept = live.drafts.keep(draft, Stage.KEPT)
    scope.launch {
        if (kept.await()) tell("Draft saved", "Open drafts") { unsent() }
        else tell("Your draft couldn’t be saved on this phone", "Edit") { if (visits.top !is ComposerScreen) open(ComposerScreen(draft)) }
    }
}
