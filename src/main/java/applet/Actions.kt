package applet

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONObject

object Json : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/** [CHANGED] is a wish the reader took back before X answered. */
enum class Outcome { DONE, FAILED, UNSURE, CHANGED }

/** What the page answers for a post that the open list does not hold. */
private const val ABSENT = 3

/**
 * Everything that makes the website do something.
 *
 * A toggle such as Like shows at once, then runs in the background. The website is asked first what the button says,
 * so a post that is already as wanted, or is not on the page, never becomes a write. A write whose answer was lost is
 * never sent again: the reader is told and can check on X. It stays on record until X's own page shows how it ended or
 * the reader decides what happens to it.
 *
 * Each part of the applet adds its own actions as extensions in its own file, over [write], [submit], [view] and [revision].
 * [submit] and [view] act on the page the website shows now, so call them inside [WebPage.at].
 */
class Actions(val session: Session, private val account: Account, val web: WebPage, val feeds: Feeds,
              private val journal: Journal, val tell: (String, String?, () -> Unit) -> Unit,
              private val check: (Post) -> Unit) {
    private val scope get() = account.scope
    private class Wish(var on: Boolean, var job: Job?) { val done = mutableListOf<Pair<Boolean, (Outcome) -> Unit>>() }
    private val wishes = HashMap<String, Wish>()

    fun like(post: Post, from: Place) {
        val mark = feeds.mark(post)
        toggle(post, "setLiked", "like", !mark.liked, from, "like", retry = { like(post, from) }) { on ->
            if (mark.liked != on) { mark.liked = on; mark.likes = (mark.likes + if (on) 1 else -1).coerceAtLeast(0) }
            if (on) mark.burst++
        }
    }

    /** Sends a like from before the account was proven. The heart is full at once, and the website gets the time to read [from] first. */
    fun liked(post: Post, from: Place) {
        val mark = feeds.mark(post)
        toggle(post, "setLiked", "like", true, from, "like", first = { feeds.settled(from.list) }) { on ->
            if (mark.liked != on) { mark.liked = on; mark.likes = (mark.likes + if (on) 1 else -1).coerceAtLeast(0) }
        }
    }

    fun repost(post: Post, from: Place) {
        val mark = feeds.mark(post)
        val wanted = !mark.reposted
        toggle(post, "setReposted", "retweet", wanted, from, "repost", retry = { repost(post, from) }, done = { result ->
            if (result == Outcome.DONE && mark.reposted == wanted) {
                tell(if (wanted) "Reposted" + account.self?.handle?.let { " as @$it" }.orEmpty() else "Repost removed", "Undo") {
                    if (mark.reposted == wanted && "setReposted" !in mark.busy) repost(post, from)
                }
            }
        }) { on ->
            if (mark.reposted != on) { mark.reposted = on; mark.reposts = (mark.reposts + if (on) 1 else -1).coerceAtLeast(0) }
        }
    }

    /** Whether X has this post saved now, read from its own button. Null when that could not be read. */
    suspend fun saved(post: Post, from: Place): Boolean? = shown(post, "bookmark", from)?.also { feeds.mark(post).said(it) }

    /** What X's own button says now, without pressing it. */
    private suspend fun shown(post: Post, button: String, from: Place): Boolean? {
        val own = Site.post(post.author.handle, post.id)
        for (place in listOf(from, own).distinct()) {
            val state = web.at(place) { find(button, post.id, last = place == own) } ?: 0
            if (state > 0) { review("$button ${post.id}"); return state == 2 }
        }
        return null
    }

    /** [done] runs with the result once X has answered. */
    fun save(post: Post, on: Boolean, from: Place, done: (Outcome) -> Unit) {
        val mark = feeds.mark(post)
        toggle(post, "setSaved", "bookmark", on, from, if (on) "save" else "remove", done) { now ->
            if (mark.saved != now) { mark.said(now); mark.saves = (mark.saves + if (now) 1 else -1).coerceAtLeast(0) }
        }
    }

    private fun toggle(post: Post, command: String, button: String, on: Boolean, from: Place, word: String, done: (Outcome) -> Unit = {}, first: (suspend () -> Unit)? = null, retry: (() -> Unit)? = null, show: (Boolean) -> Unit) {
        val mark = feeds.mark(post)
        // What X's own button said just before it was pressed last, and whether X may have changed anything since the tap.
        var was: Boolean? = null
        var changed = false
        // What X said about it in the meantime, which counts when its button was not found.
        var told: Boolean? = null
        wish("$command ${post.id}", on, { if (!it && !changed) told = mark.told(command); mark.busy(command, it, changed) }, show, { wanted ->
            val before = changed
            was = null
            press(post, command, button, wanted, from) {
                if (!changed) mark.recount(command)
                was = it
                changed = changed || it != wanted
            }.also { if (it == Outcome.FAILED) changed = before }
        }, {
            if (it == Outcome.DONE) when (button) { "bookmark" -> feeds.changed += Site.bookmarks.list; "like" -> feeds.changed += Site.likes.list }
            done(it)
        }, first) { result, held ->
            if (result == Outcome.FAILED) { show(was ?: told ?: held); tell("X didn’t take that $word. It’s been undone.", if (retry == null) null else "Try again") { retry?.invoke() } }
            else { shown(post, button, from)?.let(show); tell("Not confirmed by X", "Check on X") { check(post) } }
        }
    }

    /**
     * Shows [on] at once and then brings the website to it with [press]. [busy] is told while an answer is awaited.
     * With a [first] it waits for that, and what the website had before is not known yet, so it is asked even after taps
     * back and forth. When it did not work out, [failed] gets the result and the last state X confirmed.
     */
    fun wish(key: String, on: Boolean, busy: (Boolean) -> Unit, show: (Boolean) -> Unit, press: suspend (Boolean) -> Outcome,
             done: (Outcome) -> Unit = {}, first: (suspend () -> Unit)? = null, failed: suspend (Outcome, Boolean) -> Unit) {
        show(on)
        // A second tap while the first is on its way changes what is wanted. Taps back and forth cancel out.
        wishes[key]?.let { it.on = on; it.done += on to done; return }
        val wish = Wish(on, null)
        wish.done += on to done
        wishes[key] = wish
        busy(true)
        wish.job = scope.launch {
            var held = !on
            var result = Outcome.DONE
            try {
                first?.invoke()
                var known = first == null
                while (!known || wish.on != held) {
                    val next = wish.on
                    result = press(next)
                    if (result != Outcome.DONE) break
                    held = next
                    known = true
                }
            } finally {
                if (wishes[key] === wish) wishes.remove(key)
                busy(false)
            }
            if (result == Outcome.FAILED || result == Outcome.UNSURE) failed(result, held)
            for ((wanted, answer) in wish.done) answer(if (wanted == wish.on) result else Outcome.CHANGED)
        }
    }

    /** [found] is told what X's button says before it is pressed. */
    private suspend fun press(post: Post, command: String, button: String, on: Boolean, from: Place, found: (Boolean) -> Unit): Outcome {
        val own = Site.post(post.author.handle, post.id)
        for (place in listOf(from, own).distinct()) {
            val result = web.at(place) {
                val state = find(button, post.id, last = place == own)
                if (state > 0) found(state == 2)
                when (state) {
                    0 -> null
                    if (on) 2 else 1 -> Outcome.DONE
                    else -> submit(command, "$button ${post.id}", JSONObject().put("id", post.id).put("on", on))
                }
            }
            if (result != null) return result
        }
        return Outcome.FAILED
    }

    /**
     * 0 when the post cannot be brought onto the page, 1 when its button is off, 2 when it is on. A list that no longer
     * holds the post is given up at once. The post's own page is the [last] place to look, so it gets the time to load.
     */
    private suspend fun find(button: String, id: String, last: Boolean = false): Int {
        val target = "$button $id"
        val end = SystemClock.uptimeMillis() + if (last) 8_000 else 2_500
        var attempt = 0
        var gone = 0
        do {
            val state = revision("position", target).toIntOrNull() ?: 0
            if (state in 1..2) return state
            // Asked twice, because X may just be drawing the list.
            gone = if (state == ABSENT) gone + 1 else 0
            if (gone == 2 && !last) return 0
            // The first may only let in the posts X holds back, and the second then goes to the post.
            if (state == 0 && (attempt == 1 || attempt % 10 == 5)) view("position", target, JSONObject().put("id", id))
            attempt++
            delay(120)
        } while (SystemClock.uptimeMillis() < end)
        return 0
    }

    /** Brings a post onto the website's page. Call it inside [WebPage.at], and say when it is the [last] place to look. */
    suspend fun bring(id: String, last: Boolean = false) = find("like", id, last) > 0

    /** One write that is not a button of a post, with the website brought to [place] first. */
    suspend fun write(command: String, target: String, args: JSONObject, place: Place): Outcome =
        web.at(place) { submit(command, target, args) } ?: Outcome.FAILED

    /**
     * Sends one write once. Its identity is stored first, so a restart can still learn how it ended. [confirmed] keeps
     * what follows from X's answer, and the write stays on record until that is true.
     *
     * A [target] that is used again names a setting, which cannot be made twice. Whatever makes something new needs a target
     * of its own each time, so that asking again never takes an unanswered one off the record.
     */
    suspend fun submit(command: String, target: String, args: JSONObject, confirmed: suspend () -> Boolean = { true }): Outcome {
        val owner = account.self?.id ?: return Outcome.FAILED
        recalled?.join()
        // The reader asks for the same thing again, so the earlier one is no longer waited for. What cannot be taken back is not asked twice.
        held[target]?.let { if (command in ONCE) return Outcome.UNSURE; if (!clear(owner, it)) return Outcome.FAILED }
        val before = revision(command, target).ifEmpty { return Outcome.FAILED }
        val identity = Submission(PRIMARY, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        if (!journal.open(owner, identity)) return Outcome.FAILED
        val status = perform(identity, args.put("owner", owner))
        val outcome = outcome(status).let { if (it == Outcome.UNSURE && command in LEAVING) ended(identity) else it }
        if (outcome == Outcome.UNSURE) {
            held[target] = identity
            journal.told(owner, identity)
            trim(owner)
        } else if (outcome == Outcome.FAILED || confirmed()) clear(owner, identity)
        return outcome
    }

    /**
     * Keeps the record short, oldest first, both here and in Moksha, which takes no more writes once it holds too many.
     * The reader was told of each. A setting is read from X before it is pressed again, and something new has a target
     * that is never used again, so letting go of an old one cannot send it twice.
     */
    private suspend fun trim(owner: String) {
        for (old in held.values.filter { it.command !in ONCE }.dropLast(HELD_MAX)) {
            if (!clear(owner, old)) return
        }
    }

    private suspend fun perform(identity: Submission, args: JSONObject): String {
        // Of all that is done in Chat, only deleting a conversation leaves its page.
        val leaves = identity.command in LEAVING || args.optString("do") == "row" && args.optString("text") == "Delete conversation"
        if (leaves) account.leaving(30_000)
        return try { session.perform(identity, args, Json).await().status } catch (_: ClientFailure) { "uncertain" }
            finally { if (leaves) account.leaving(2_000) }
    }

    /** X can move its page before its answer is read, which leaves the write uncertain. The page still knows how it ended. */
    private suspend fun ended(identity: Submission): Outcome {
        repeat(30) {
            when (revision("compose", "ended ${identity.submissionId}")) { "1" -> return Outcome.DONE; "2" -> return Outcome.FAILED }
            delay(100)
        }
        return Outcome.UNSURE
    }

    /** One that Moksha does not know was cut off before it began. */
    private fun outcome(status: String?) = when (status) {
        "confirmed" -> Outcome.DONE
        "cancelled", "rejected", null -> Outcome.FAILED
        else -> Outcome.UNSURE
    }

    /** It is known by now how the write to [target] ended, or the reader has decided about it. */
    suspend fun review(target: String) {
        val owner = account.self?.id ?: return
        recalled?.join()
        held[target]?.let { clear(owner, it) }
    }

    /** Clears a finished write, which would otherwise hold back the next one for its target. While X moves its page, the account has to be proven again first. */
    private suspend fun reviewed(identity: Submission): Boolean {
        repeat(10) {
            if (runCatching { session.markReviewed(identity) }.isSuccess) return true
            // Moksha does not know one that was cut off before it began, so there is nothing to clear.
            if (runCatching { session.lookup(identity) }.let { it.isSuccess && it.getOrNull() == null }) return true
            delay(100)
        }
        return false
    }

    /** Those without an answer, and those that could not be cleared yet, by target. */
    private val held = LinkedHashMap<String, Submission>()

    private suspend fun clear(owner: String, identity: Submission): Boolean {
        val done = reviewed(identity)
        val target = identity.target
        if (!done) held[target] = identity
        else { if (held[target]?.submissionId == identity.submissionId) held.remove(target); journal.close(owner, identity) }
        return done
    }

    /** Set apart at each start, so that a view an earlier run left without an answer cannot hold back the same one now. */
    private val run = " ~" + System.currentTimeMillis().toString(36)

    /** Moves the website without changing anything there, so a lost answer needs no care. */
    suspend fun view(command: String, name: String, args: JSONObject): Boolean {
        val owner = account.self?.id ?: return false
        val target = name + run
        held[target]?.let { if (!clear(owner, it)) return false }
        val before = revision(command, target).ifEmpty { return false }
        val identity = Submission(PRIMARY, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        // Noted beside the work, so that the next start can clear it.
        val noted = scope.launch { journal.open(owner, identity, view = true) }
        val status = perform(identity, args.put("owner", owner))
        // Moksha keeps a finished one until it is cleared, and takes no more once it holds too many.
        if (status == "confirmed") scope.launch { noted.join(); clear(owner, identity) }
        else { noted.join(); clear(owner, identity) }
        return status == "confirmed"
    }

    /** The evidence for [target] now: a write's last answer, or what an area's `views` says. Empty when unknown. */
    suspend fun revision(command: String, target: String): String =
        try { session.actionRevision(PRIMARY, command, target) } catch (_: ClientFailure) { "" }

    /** The same just after a write, when X moves its page and the account has to be proven again first. */
    suspend fun answer(command: String, target: String): String {
        repeat(30) { revision(command, target).ifEmpty { null }?.let { return it }; delay(100) }
        return ""
    }

    suspend fun selectTab(list: String): Boolean {
        val target = "tab $list"
        // The website draws its tabs a moment after the page itself.
        repeat(20) {
            if (revision("selectTab", target) == "1") return true
            if (view("selectTab", target, JSONObject().put("list", list))) return true
            delay(150)
        }
        return false
    }

    fun more(listing: Listing, place: Place) {
        if (listing.loading || !listing.more) return
        listing.loading = true
        listing.problem = ""
        scope.launch {
            val held = listing.held
            try {
                val moved = web.at(place) { view("loadMore", "more ${listing.key}", JSONObject().put("list", listing.key)) } == true
                // The rows follow their count by a moment.
                withTimeoutOrNull(1_500) { while (listing.held == held && listing.more && listing.problem.isEmpty()) delay(30) }
                if (!moved) web.doubt()
                if (listing.held == held && listing.more && listing.problem.isEmpty()) listing.problem = if (moved) "stopped" else "failed"
            } finally { listing.loading = false }
        }
    }

    /** Presses X's button for more replies, which [row] stands for. */
    fun replies(listing: Listing, row: Entry, place: Place) {
        if (listing.opening.isNotEmpty() || listing.loading) return
        listing.opening = row.key
        scope.launch {
            val held = listing.held
            // The button stands below the last post of its conversation, or alone at the end of the page.
            val last = listing.rows.lastOrNull { it.group == row.group && it.post != null }?.post
            val args = JSONObject().put("list", listing.key).put("id", last?.id.orEmpty()).put("text", row.data?.optString("text"))
            try {
                val pressed = web.at(place) {
                    // X draws the end of a long page in parts, so its button can take another look to find. Nothing is changed by that.
                    val until = System.currentTimeMillis() + 10_000
                    var found: Boolean
                    do {
                        found = (last == null || bring(last.id)) && view("showReplies", "more ${listing.key}", args)
                        if (!found) delay(250)
                    } while (!found && listing.held == held && listing.problem.isEmpty() && System.currentTimeMillis() < until)
                    found
                } == true
                if (pressed) withTimeoutOrNull(2_000) { while (listing.held == held && listing.problem.isEmpty()) delay(30) }
                if (listing.held > held) listing.rows = listing.rows.filter { it.key != row.key }
                else { listing.problem = ""; tell("Couldn’t load these replies", null) {} }
            } finally { listing.opening = "" }
        }
    }

    /** Reads a Home list again from the top. Returns when the new rows are in, or it has failed. */
    suspend fun refresh(listing: Listing, place: Place): Boolean {
        listing.asked = true
        listing.refused = false
        try {
            // X has answered once this is true. Without anything new nothing arrives here, which is no failure.
            val done = web.at(place) { view("refresh", "refresh ${listing.key}", JSONObject().put("list", listing.key)) } == true
            if (done) withTimeoutOrNull(2_000) { while (listing.asked && !listing.refused) delay(30) } else web.doubt()
            if (!done) listing.ended = false
            return done && !listing.refused
        } finally { listing.asked = false }
    }

    private var recalled: Deferred<List<Left>?>? = null

    /** Reads what earlier runs left without an answer. New writes wait for it. */
    fun recall() {
        val owner = account.self?.id ?: return
        recalled = scope.async {
            journal.left(owner)?.filter { !it.identity.target.endsWith(run) }?.onEach { if (!it.view) held[it.identity.target] = it.identity }
        }
    }

    /**
     * Looks up how each of those ended. [ended] applies that for a write, and one that is answered and applied is
     * cleared. The others stay on record, and the reader is told of them once. Gives back the targets of all of them,
     * or null when the record could not be read.
     */
    suspend fun recover(ended: suspend (String, Outcome) -> Boolean): Set<String>? {
        val owner = account.self?.id ?: return null
        var unknown = false
        val recorded = recalled?.await() ?: return null
        for (left in recorded) {
            val identity = left.identity
            if (left.view) { clear(owner, identity); continue }
            // It was dealt with in the meantime.
            if (held[identity.target] !== identity) continue
            val outcome = try { outcome(session.lookup(identity)?.status) } catch (_: ClientFailure) { continue }
            val applied = ended(identity.target, outcome)
            if (outcome != Outcome.UNSURE) { if (applied) clear(owner, identity) }
            else {
                if (identity.command == "votePoll") feeds.shut(identity.target.substringAfter(' '))
                if (!left.told) { unknown = true; journal.told(owner, identity) }
            }
        }
        if (unknown) tell("Your last action was not confirmed by X", null) {}
        return recorded.mapTo(HashSet()) { it.identity.target }
    }

    fun stop() {
        wishes.values.forEach { it.job?.cancel() }
        wishes.clear()
        recalled = null
        held.clear()
    }

    private companion object {
        const val HELD_MAX = 40
        /** What X lets nobody take back. Without an answer it is left to the reader to look at on X. */
        val ONCE = setOf("votePoll")
        /** What makes X go to another address by itself: its forms open parts of themselves and close once they are answered. */
        val LEAVING = setOf("compose", "sendPost", "saveDraft", "saveList", "deleteList", "saveProfile", "deletePost", "selectTab", "showExplain", "openReport", "muteWord")
    }
}
