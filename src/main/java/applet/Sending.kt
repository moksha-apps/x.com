package applet

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/*
 * What the reader wrote goes out from X's own composer. X opens for review or a manual paste. The draft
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

private const val OPENING = "Opening X"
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
 * Opens X's composer for [draft]. [adding] is what the reader wants to add there. [posted] runs
 * only after the reader said that it went out, while the same account is still here.
 */
fun App.postOnX(draft: Draft, adding: String = "", posted: () -> Unit) {
    val live = live ?: return
    val owner = live.account.self?.id ?: return
    if (!live.account.here || draft.owner.isNotEmpty() && draft.owner != owner || stopped(draft, posted)) return
    suspend fun mine() = this.live === live && live.account.still(owner)
    val title = if (draft.replyTo != null) "Reply on X" else "Post on X"
    show {
        val extras = draft.extras()
        val bare = draft.content().words.isBlank()
        val review = adding.isEmpty() && draft.plainForReview() && draft.ready
        SheetTitle(title)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Label(when {
                review -> "Review on X puts your words in the empty composer without copying them. Check the account, post and audience. Only you can publish it there. Your draft stays here."
                bare -> "X opens next."
                else -> "Copy and open X will copy your text. Your draft stays here."
            }, size = 15, color = colors.text)
            for (line in extras + listOf(adding).filter(String::isNotEmpty)) Label(line, size = 14, color = colors.quiet)
            if (bare) Label("The draft stays here until you say it was posted.", size = 14, color = colors.quiet)
        }
        if (review) Wide("Review on X", Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
            sure {
                if (live.account.self?.id == owner && draft.plainForReview() && draft.ready) {
                    hide()
                    reviewDraft(live, owner, draft, posted)
                }
            }
        }
        Wide(if (bare) "Open X" else "Copy and open X", Modifier.padding(horizontal = 16.dp), quiet = review) {
            sure { hide(); if (draft.free) { val turn = draft.take(OPENING); val given = draft.content(); val words = given.words; scope.launch {
                // Stored first, so nothing that happens on X can lose it.
                if (!lent(live, draft, given, turn, ::mine)) return@launch
                if (words.isNotBlank()) copyWords(words)
                fun told(vararg lines: String) = (lines.toList() + adding).filter(String::isNotEmpty).joinToString(" ")
                fun after() { if (live.account.self?.id == owner) settle(draft, turn, ::mine, posted) }
                fun missed() = missed(draft, turn)
                fun shown() { draft.release(turn) }
                val copied = if (words.isBlank()) "" else "Your words are copied."
                // Nothing on X's page proves which saved post its composer holds, so the reader opens it from X's own list.
                val list = if (draft.scheduled.isNotEmpty()) Site.scheduled else if (draft.unsent.isNotEmpty()) Site.unsent else null
                if (list != null) return@launch onSite(list, title, told("Look for it in this list and open it.", copied, "Check that it’s the right one before you change it."), ::missed, ::shown, ::after)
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
                reveal(draft.place, title, Handoff(told(if (words.isBlank()) "Write it here and press ${draft.verb}." else "Paste your words, then press ${draft.verb}."),
                    { onSite(about?.let { Site.post(it.author.handle.ifEmpty { "i" }, it.id) } ?: Place("/home"), title, told(way, copied, check), ::missed, ::shown, ::after) },
                    listOfNotNull(reply?.let { "in_reply_to=${it.id}" }, quote?.let { "quote_tweet_id=${it.id}" }).joinToString("&").let { if (it.isEmpty()) "" else "#$it" }, missed = ::missed, shown = ::shown, after = ::after))
            } } }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Leave any draft with other settings or attachments to the manual route. */
internal fun Draft.plainForReview(): Boolean {
    if (!free || thread || part.tooLong || part.text.isBlank() || '\r' in part.text || part.shots.isNotEmpty() ||
        lost != 0 || at != 0L || poll != null || audience != Draft.EVERYONE || scheduled.isNotEmpty() ||
        unsent.isNotEmpty() || replyTo != null && quote != null || replyTo?.noReplies == true) return false
    val target = replyTo ?: quote ?: return true
    return target.id.matches(Regex("[1-9][0-9]{0,19}")) && target.author.handle.matches(Regex("[A-Za-z0-9_]{1,15}"))
}

/** The only input is the person's text. The visit is the first time anyone can press X's Post button. */
private fun App.reviewDraft(live: Live, owner: String, draft: Draft, posted: () -> Unit) {
    val screen = visits.top
    val given = draft.content()
    val place = draft.place
    val handle = (draft.replyTo ?: draft.quote)?.author?.handle.orEmpty()
    val turn = draft.take("Opening X")
    val end = SystemClock.elapsedRealtime() + 20_000
    suspend fun mine() = this.live === live && live.account.still(owner)
    fun current() = this.live === live && live.account.self?.id == owner && live.account.open &&
        !live.account.asleep && !live.account.visiting && !away && visits.top === screen && !covered &&
        draft.owner == owner && draft.turn === turn && draft.hold.isNotEmpty() && draft.content() == given && draft.place == place &&
        !draft.going && !draft.fixed && SystemClock.elapsedRealtime() < end
    scope.launch {
        if (!lent(live, draft, given, turn, ::mine)) return@launch
        var problem = "X couldn’t confirm the account or the intended post."
        fun failed() {
            if (draft.turn !== turn || draft.hold.isEmpty()) return
            missed(draft, turn)
            if (this@reviewDraft.live === live && live.account.self?.id == owner && visits.top === screen && !covered && !away) {
                notice("Your draft is still here", "$problem Check the composer on X before pasting. To finish manually, choose Copy and open X.", "Back to draft")
            }
        }
        if (!current()) {
            problem = "The draft, account or screen changed before X opened."
            return@launch failed()
        }
        val target = "prepared ${UUID.randomUUID()}"
        val args = JSONObject().put("path", place.path).put("text", given.words).put("handle", handle)
            .put("reply", given.replyTo.orEmpty()).put("quote", given.quote.orEmpty())
        reveal(place, "Review on X", Handoff(
            "Check the account, text and audience. Press Post yourself when you’re ready.",
            instead = { failed() },
            other = ::failed,
            prepare = {
                val proof = live.account.proof.value
                fun valid() = current() && proof != 0L && proof == live.account.proof.value
                // X can attach the target before it finishes drawing the field and audience. Only reads can repeat.
                var state = ""
                for (attempt in 0..15) {
                    if (!valid()) break
                    state = live.actions.revision("selectTab", "editorState $owner")
                    if (state !in setOf("2", "3", "5") || attempt == 15) break
                    delay(140)
                }
                problem = when (state) {
                    "2" -> "X didn’t show a single visible composer."
                    "3" -> "X didn’t show one editable text field."
                    "4" -> "The field on X already contains text. It was left alone."
                    "5" -> "X didn’t show Everyone as the reply audience."
                    "6" -> "X showed an attachment or another draft setting."
                    "1" -> "X couldn’t confirm the target or the text transfer."
                    else -> "X couldn’t confirm your account."
                }
                if (state != "1" || !valid() || !live.actions.view("preparePost", target, args, ::valid)) false
                else {
                    problem = "X didn’t keep the same verified composer and text."
                    valid() && live.actions.revision("selectTab", target) == "1" && valid()
                }
            },
            missed = ::failed,
            shown = { draft.release(turn) },
            after = { if (live.account.self?.id == owner) settle(draft, turn, ::mine, posted) }
        ))
    }
}

/** Only the reader knows what happened on X's page. Nothing is asked once they said it for this [turn], or gave X the draft again. */
private fun App.settle(draft: Draft, turn: Any, mine: suspend () -> Boolean, posted: () -> Unit) {
    draft.release(turn)
    if (draft.turn === turn && draft.doubt && !draft.going) decide("Did you post it on X?", "The applet can’t see what you did there. If it’s posted, this draft can go.", "Yes, remove the draft", "Not yet, keep it", { unsent(draft) }) {
        val live = live
        if (live != null) scope.launch {
            if (!mine()) return@launch tell("X couldn’t confirm your account. Your draft is still here.")
            if (draft.turn === turn && over(draft) && mine()) posted()
        }
    }
}

/**
 * The person said that [draft] went out. It is removed, and true means that it is gone. What they wrote in it since X was
 * given the words has not gone out, so that stays and is a draft like any other from then on.
 */
private suspend fun App.over(draft: Draft): Boolean {
    val live = live ?: return false
    if (!draft.newer) return live.discard(draft).await()
    val unknown = draft.unknown
    if (free(live, draft) { draft.base = null }) tell(if (unknown) "Your words may be newer than what was posted, so they stay here as a draft." else "What you changed since then is still here as a draft.")
    return false
}

/** Stores that X does not have what [draft] says. Until that is stored, nothing here may send it. */
private suspend fun free(live: Live, draft: Draft, more: () -> Unit = {}): Boolean {
    if (draft.hold.isNotEmpty() || !draft.doubt) return false
    val turn = draft.take("Saving")
    val lent = draft.lent
    val base = draft.base
    draft.own()
    draft.doubt = false
    draft.lent = null
    more()
    val stored = live.drafts.keep(draft, if (draft.empty) Stage.KEPT else Stage.OPEN).await()
    if (!stored) { draft.doubt = true; draft.lent = lent; draft.base = base }
    draft.release(turn)
    return stored
}

/**
 * True when X has [draft] or may have it, so nothing may lead to sending it again. Then the person hears why. Only they
 * can say that it never went out, and until then it can be checked, changed and deleted. [posted] runs once it is gone.
 */
internal fun App.stopped(draft: Draft, posted: () -> Unit = {}): Boolean {
    if (draft.free) return false
    if (draft.fixed) tell("This is an older copy. Choose “Edit a copy” to go on with it.")
    else if (draft.sent) tell("X confirmed this was posted, so it isn’t sent again.")
    else if (draft.hold.isNotEmpty()) tell("Wait a moment. This draft is still being opened or saved.")
    else if (!draft.going && draft.stage != Stage.SENDING) show {
        SheetTitle("Was this posted?")
        Label("X was opened with it before, or never confirmed it. Look at your profile before you decide, so it isn’t posted twice.", Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 15, colors.text)
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            Wide("Check your profile") { hide(); checkSent() }
            Wide("It isn’t there, I can post it again", quiet = true) { hide(); unsent(draft) }
            Harm(if (draft.unknown) "It’s posted, keep these words as a draft" else if (draft.newer) "It’s posted, keep only what I wrote since" else "It’s posted, delete this draft") {
                hide()
                scope.launch { if (over(draft)) posted() }
            }
        }
    }
    return true
}

/** Stores [draft] as one that X may have, before [given] leaves the applet. False when that can't be stored or it says something else by now, and then nothing leaves. */
private suspend fun lend(live: Live, draft: Draft, given: Content): Boolean {
    if (draft.content() != given) return false
    if (draft.empty) return true
    draft.lend(given)
    return live.drafts.keep(draft, Stage.OPEN).await().also { if (!it) { draft.doubt = false; draft.lent = null } }
}

/** [lend] for one [turn], with the account proven before and after. Where that fails the draft is the person's again. */
private suspend fun App.lent(live: Live, draft: Draft, given: Content, turn: Any, mine: suspend () -> Boolean): Boolean {
    // What could not be stored is said where it is stored.
    if (mine()) if (!lend(live, draft, given)) { draft.release(turn); return false } else if (mine()) return true
    missed(draft, turn)
    tell("X couldn’t confirm your account. Your draft is still here.")
    return false
}

/** The same for a page of X that is not its composer. Words are copied and [open] runs once that is stored. */
internal fun App.lend(draft: Draft, posted: () -> Unit, open: (given: String, missed: () -> Unit, shown: () -> Unit, after: () -> Unit) -> Unit) {
    val live = live ?: return
    val owner = live.account.self?.id ?: return
    suspend fun mine() = this.live === live && live.account.still(owner)
    if (!draft.free) return
    val turn = draft.take(OPENING)
    val given = draft.content()
    scope.launch {
        if (!lent(live, draft, given, turn, ::mine)) return@launch
        if (given.words.isNotBlank()) copyWords(given.words)
        open(given.words, { missed(draft, turn) }, { draft.release(turn) }) { if (live.account.self?.id == owner) settle(draft, turn, ::mine, posted) }
    }
}

/** It never went out: the person looked and said so. */
private fun App.unsent(draft: Draft) { val live = live ?: return; scope.launch { free(live, draft) } }

/** X did not open for this [turn], so nothing went out. That says nothing once X was open or another turn began. */
private fun App.missed(draft: Draft, turn: Any) { if (draft.release(turn)) unsent(draft) }

/** X may have it although it never said so. The reader's own profile shows which it is. */
fun App.checkSent() { live?.account?.self?.let { reveal(Site.profile(it.handle), "@${it.handle}") } }

/** The reader no longer wants [draft]. */
fun Live.discard(draft: Draft) = drafts.remove(draft)

/** X's page in the applet can't take files. A browser or X's own app can, so the words go there by the clipboard. */
fun App.addFiles(draft: Draft, posted: () -> Unit = {}) {
    if (stopped(draft, posted)) return
    show {
        val bare = draft.content().words.isBlank()
        SheetTitle("Add photos or videos")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Label("The X page in this applet can’t take files from your phone. Your browser or X’s own app can.", size = 15, color = colors.text)
            if (!bare) Label("Copy and open outside will copy your text. Check what X shows before you use it.", size = 14, color = colors.quiet)
            if (appearance.describes) Label("Describe each picture there, for people who can’t see it.", size = 14, color = colors.quiet)
            Label("Another account may be signed in there. Check who you’re posting as.", size = 14, color = colors.quiet)
            Label("The draft stays here until you say it was posted.", size = 14, color = colors.quiet)
        }
        Wide(if (bare) "Open outside this applet" else "Copy and open outside", Modifier.padding(horizontal = 16.dp)) {
            hide()
            // The question waits here for when the person comes back.
            lend(draft, posted) { _, missed, _, after -> if (external(Site.address(draft.place))) after() else missed() }
        }
        Spacer(Modifier.height(12.dp))
    }
}
