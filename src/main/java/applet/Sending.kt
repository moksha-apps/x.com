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
private val Draft.visitTitle get() = when {
    replyTo != null -> "Reply on X"
    communityId.isNotEmpty() -> "Post in a community"
    at > 0 -> "Schedule on X"
    else -> "Post on X"
}
private val Draft.timedVisit get() = (lent?.at ?: at) > 0

/** What X's composer has to be told by hand besides the words. */
private fun Draft.extras(): List<String> = buildList {
    if (communityId.isNotEmpty()) add("Check the community and audience on X before posting in ${seen(null)}.")
    if (lost > 0) add("${lostWords()} Add them again before you post.")
    if (thread) add("Your ${parts.size} posts go into one copy, with an empty line between them.")
    poll?.let {
        add("On X, add a poll for ${span(it.minutes)}.")
        it.choices.forEachIndexed { index, choice -> add("${index + 1}. ${choice.ifBlank { "Empty choice" }}") }
    }
    if (at > 0) add("On X, schedule for ${plannedTime(at, zone)}. Check the time zone first.")
    if (open && audience != Draft.EVERYONE) add("Set who can reply to “${audience.replace("&", "and")}” on X before posting.")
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
    val screen = visits.top
    val title = draft.visitTitle
    show {
        val extras = draft.extras()
        val given = draft.content()
        val place = draft.place
        val handle = (draft.replyTo ?: draft.quote)?.author?.handle.orEmpty()
        val bare = given.words.isBlank()
        val review = adding.isEmpty() && draft.plainForReview() && draft.ready
        val manualFirst = review && given.replyTo != null
        val manual = {
            sure {
                if (visits.top === screen && draft.matchesChoice(owner, given, place, handle)) {
                    hide()
                    openManualDraft(live, owner, draft, adding, posted)
                }
            }
        }
        SheetTitle(title)
        if (given.communityId.isNotEmpty()) SheetRow("View community", Icons.Globe) {
            hide()
            if (visits.top === screen && live.account.open && draft.matchesChoice(owner, given, place, handle)) community(given.communityId)
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Label(when {
                manualFirst -> "Copy and open X copies your reply for you to paste. Check the post, account and audience on X. Only you can publish it there. Your draft stays here."
                review -> "Review on X puts your words in the empty composer without copying them. Check the account, post and audience. Only you can publish it there. Your draft stays here."
                bare -> "X opens next."
                else -> "Only your text will be copied. Your draft stays here. Check the account and any settings on X."
            }, size = 15, color = colors.text)
            if (manualFirst) Label("Review on X can fill an empty reply without copying when X confirms the audience.", size = 14, color = colors.quiet)
            for (line in extras + listOf(adding).filter(String::isNotEmpty)) Label(line, size = 14, color = colors.quiet)
            if (bare) Label("Your draft stays on this phone.", size = 14, color = colors.quiet)
        }
        if (manualFirst) Wide("Copy and open X", Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), action = manual)
        if (review) Wide("Review on X", Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), quiet = manualFirst) {
            sure {
                if (visits.top === screen && live.account.self?.id == owner && draft.matchesChoice(owner, given, place, handle) && draft.plainForReview() && draft.ready) {
                    hide()
                    reviewDraft(live, owner, draft, posted)
                }
            }
        }
        if (!manualFirst) Wide(if (bare) "Open X" else "Copy and open X", Modifier.padding(horizontal = 16.dp), quiet = review, action = manual)
        Spacer(Modifier.height(12.dp))
    }
}

/** Preserve the reader's explicit clipboard choice across the local save. A newer draft needs a new choice. */
internal fun Draft.matchesChoice(owner: String, given: Content, place: Place, handle: String): Boolean =
    (this.owner.isEmpty() || this.owner == owner) && !going && !fixed && !sent &&
        content() == given && this.place == place && (replyTo ?: quote)?.author?.handle.orEmpty() == handle

/** Use the same manual route from the editor and from a declined prefill. The person pastes and submits. */
private fun App.openManualDraft(live: Live, owner: String, draft: Draft, adding: String, posted: () -> Unit, outside: Boolean = false) {
    val screen = visits.top
    val given = draft.content()
    val place = draft.place
    val handle = (draft.replyTo ?: draft.quote)?.author?.handle.orEmpty()
    val title = draft.visitTitle
    fun current() = this.live === live && live.account.self?.id == owner && live.account.open &&
        !live.account.asleep && !live.account.visiting && visits.top === screen && !away && !covered &&
        draft.matchesChoice(owner, given, place, handle)
    if (!current() || !draft.free) return
    suspend fun mine() = this.live === live && live.account.still(owner)
    val turn = draft.take(OPENING)
    val words = given.words
    scope.launch {
        if (!lent(live, draft, given, turn, ::mine)) return@launch
        if (!current() || draft.turn !== turn || draft.hold.isEmpty()) return@launch missed(draft, turn)
        if (draft.timeable && given.at > 0 && !canSchedule(given.at, given.zone)) {
            tell("That time is no longer available. Choose another.")
            return@launch missed(draft, turn)
        }
        if (words.isNotBlank()) {
            val copied = try {
                copyWords(words)
                true
            } catch (_: SecurityException) { false }
              catch (_: IllegalStateException) { false }
            if (!copied) {
                missed(draft, turn)
                tell("Couldn’t copy the text. Your draft is still here.")
                return@launch
            }
        }
        fun told(vararg lines: String) = (lines.toList() + adding).filter(String::isNotEmpty).joinToString(" ")
        fun after() { if (live.account.self?.id == owner) settle(draft, turn, ::mine, posted) }
        fun missed() = missed(draft, turn)
        fun shown() { draft.release(turn) }
        if (outside) {
            // An external browser cannot report publication. Keep the same explicit decision on return.
            if (external(Site.address(place))) after() else missed()
            return@launch
        }
        val copied = if (words.isBlank()) "" else "Your words are copied."
        if (given.communityId.isNotEmpty()) return@launch onSite(place, title,
            told(copied, "Check the community, then open its composer. Confirm the audience before posting."), ::missed, ::shown, ::after)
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
        val next = when {
            given.at > 0 -> "Set the time, check the time zone and reply settings, then schedule on X."
            given.choices != null && given.audience != Draft.EVERYONE -> "Add the poll and set who can reply before posting."
            given.choices != null -> "Add the poll from your draft before posting."
            given.audience != Draft.EVERYONE -> "Set who can reply before posting."
            words.isBlank() -> "Write it here and press ${draft.verb}."
            else -> "Paste your words, then press ${draft.verb}."
        }
        reveal(place, title, Handoff(told(next),
            { onSite(about?.let { Site.post(it.author.handle.ifEmpty { "i" }, it.id) } ?: Place("/home"), title, told(way, copied, check), ::missed, ::shown, ::after) },
            listOfNotNull(reply?.let { "in_reply_to=${it.id}" }, quote?.let { "quote_tweet_id=${it.id}" }).joinToString("&").let { if (it.isEmpty()) "" else "#$it" }, missed = ::missed, shown = ::shown, after = ::after))
    }
}

/** Leave any draft with other settings or attachments to the manual route. */
internal fun Draft.plainForReview(): Boolean {
    if (!free || communityId.isNotEmpty() || thread || part.tooLong || part.text.isBlank() || '\r' in part.text || part.shots.isNotEmpty() ||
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
        draft.owner == owner && draft.turn === turn && draft.hold.isNotEmpty() && draft.matchesChoice(owner, given, place, handle) &&
        SystemClock.elapsedRealtime() < end
    scope.launch {
        if (!lent(live, draft, given, turn, ::mine)) return@launch
        var problem = "X couldn’t confirm the account or the intended post."
        fun failed() {
            if (!draft.release(turn)) return
            this@reviewDraft.scope.launch recovery@{
                if (draft.turn !== turn || this@reviewDraft.live !== live || live.account.self?.id != owner || draft.owner != owner) return@recovery
                if (draft.doubt && !free(live, draft)) return@recovery
                val released = draft.turn
                fun same() = this@reviewDraft.live === live && live.account.self?.id == owner &&
                    visits.top === screen && !covered && !away && draft.turn === released && draft.free &&
                    draft.matchesChoice(owner, given, place, handle)
                if (!same()) return@recovery
                decide("Your draft is still here",
                    "$problem Copy and open X will copy your text. Check the account, target and audience. Paste only if the field is empty.",
                    "Copy and open X", "Back to draft", {}) {
                    if (same()) openManualDraft(live, owner, draft, "", posted)
                }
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
                    "5" -> "X couldn’t confirm who can reply."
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
    val question = if (draft.timedVisit) "Did you schedule it on X?" else "Did you post it on X?"
    if (draft.turn === turn && draft.doubt && !draft.going) decide(question, "If you’re unsure, press Back to keep this draft marked for review.", "Yes, remove the draft", "No, keep the draft", { unsent(draft) }) {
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
        val timed = draft.timedVisit
        val status = if (timed) "It’s scheduled" else "It’s posted"
        SheetTitle(if (timed) "Was this scheduled?" else "Was this posted?")
        Label(if (timed) "Check Scheduled and your profile before trying again." else "Check your profile before trying again. X may already have this post.",
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 15, colors.text)
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            if (timed) Wide("Check scheduled posts") { hide(); open(UnsentScreen(1)) }
            val group = draft.lent?.communityId ?: draft.communityId
            if (group.isNotEmpty()) Wide("Check the community") { hide(); community(group) }
            Wide("Check your profile", quiet = timed) { hide(); checkSent(draft) }
            Wide("I checked, it isn’t there", quiet = true) { hide(); unsent(draft) }
            Harm(if (draft.unknown) "$status, keep these words as a draft" else if (draft.newer) "$status, keep only what I wrote since" else "$status, delete this draft") {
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

/** It never went out: the person looked and said so. */
private fun App.unsent(draft: Draft) { val live = live ?: return; scope.launch { free(live, draft) } }

/** X did not open for this [turn], so nothing went out. That says nothing once X was open or another turn began. */
private fun App.missed(draft: Draft, turn: Any) { if (draft.release(turn)) unsent(draft) }

/** X may have it although it never said so. The reader's own profile shows which it is. */
private fun App.checkSent(draft: Draft) {
    val account = live?.account ?: return
    val owner = account.self ?: return
    if (!account.open || draft.owner.isNotEmpty() && draft.owner != owner.id) return
    val replies = draft.lent?.replyTo != null || draft.replyTo != null
    open(ProfileScreen(owner.handle, id = owner.id, opened = if (replies) "/with_replies" else ""))
}

/** The reader no longer wants [draft]. */
fun Live.discard(draft: Draft) = drafts.remove(draft)

/** X's page in the applet can't take files. A browser or X's own app can, so the words go there by the clipboard. */
fun App.addFiles(draft: Draft, posted: () -> Unit = {}) {
    val live = live ?: return
    val owner = live.account.self?.id ?: return
    val screen = visits.top
    if (!live.account.open || draft.owner.isNotEmpty() && draft.owner != owner || stopped(draft, posted)) return
    show {
        val given = draft.content()
        val bare = given.words.isBlank()
        val place = draft.place
        val handle = (draft.replyTo ?: draft.quote)?.author?.handle.orEmpty()
        SheetTitle("Add photos or videos")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Label("The X page in this applet can’t take files from your phone. Your browser or X’s own app can.", size = 15, color = colors.text)
            if (!bare) Label("Copy and open outside will copy your text. Check what X shows before you use it.", size = 14, color = colors.quiet)
            for (line in draft.extras()) Label(line, size = 14, color = colors.quiet)
            if (appearance.describes) Label("Describe each picture there, for people who can’t see it.", size = 14, color = colors.quiet)
            Label("Another account may be signed in there. Check who you’re posting as.", size = 14, color = colors.quiet)
            Label("Your draft stays on this phone.", size = 14, color = colors.quiet)
        }
        Wide(if (bare) "Open outside this applet" else "Copy and open outside", Modifier.padding(horizontal = 16.dp)) {
            sure {
                if (visits.top === screen && draft.matchesChoice(owner, given, place, handle)) {
                    hide()
                    openManualDraft(live, owner, draft, "", posted, outside = true)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
