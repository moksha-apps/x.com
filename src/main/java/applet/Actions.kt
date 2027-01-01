package applet

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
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

/** A record as it is stored. Reading it this way cannot fail over what it says, so damage is not taken for a store that does not answer. */
object Raw : Codec<String> {
    override fun encode(value: String) = value
    override fun decode(json: String) = json
}

/** Null when it is no object at all. */
internal fun parsed(raw: String): JSONObject? = try { JSONObject(raw) } catch (_: Exception) { null }

/** The words of a field that has to be text and has to say something. */
internal fun JSONObject.word(name: String): String? = (opt(name) as? String)?.ifEmpty { null }

enum class Outcome { DONE, FAILED, UNSURE }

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
 * Each part of the applet adds its own actions as extensions in its own file, over [submit], [view] and [revision].
 * [submit] and [view] act on the page the website shows now, so call them inside [WebPage.at].
 */
class Actions(val session: Session, private val account: Account, val web: WebPage, val feeds: Feeds,
              private val journal: Journal, val tell: (String, String?, () -> Unit) -> Unit,
              private val check: (Post) -> Unit, private val look: () -> Unit) {
    private val scope get() = account.scope

    /** One gesture sets one explicit state. The local library is never involved in a website bookmark. */
    fun toggle(post: Post, action: PostToggle, on: Boolean, from: Place) {
        val owner = account.self?.id ?: return
        if (!account.open || account.asleep || account.visiting || action.postId(action.target(post.id)) == null) return
        val target = action.target(post.id)
        if (held.containsKey(target) || target in reserved) {
            tell("An earlier change is still unconfirmed", "Review", look)
            return
        }
        val mark = feeds.mark(post)
        val previous = mark.selected(action)
        if (!mark.start(action, on)) return
        val end = SystemClock.elapsedRealtime() + 15_000
        fun current() = account.open && !account.asleep && !account.visiting && account.self?.id == owner && SystemClock.elapsedRealtime() < end
        if (action == PostToggle.BOOKMARK) tell(if (on) "Adding to X bookmarks…" else "Removing from X bookmarks…", null) {}
        scope.launch {
            var before = previous
            var found = false
            var outcome = Outcome.FAILED
            try {
                val own = Site.post(post.author.handle.takeIf { it.matches(Regex("[A-Za-z0-9_]{1,15}")) } ?: "i", post.id)
                for (place in listOf(from, own).distinct()) {
                    val result = web.at(place, ::current) {
                        val proof = account.proof.value
                        fun valid() = current() && proof != 0L && account.proof.value == proof
                        val state = find(action.button, post.id, last = place == own)
                        if (!valid()) return@at Outcome.FAILED
                        if (state == 0) return@at null
                        found = true
                        before = state == 2
                        mark.recount(action.command)
                        if (on == before) return@at Outcome.DONE
                        val args = JSONObject().put("id", post.id).put("on", on)
                        if (action == PostToggle.REPOST) {
                            // Open the menu separately. A missing or unrecognizable option never starts a write.
                            val menu = UUID.randomUUID().toString()
                            args.put("menu", menu)
                            if (!view("openRepostMenu", "repostMenu $menu", args, ::valid) || !valid()) return@at Outcome.FAILED
                        }
                        submit(action.command, target, args, ::valid)
                    }
                    // Only a missing control can lead to a second lookup. Never repeat a dispatch.
                    if (result != null) { outcome = result; break }
                    if (!current()) break
                }
            } finally {
                mark.finish(action, before, outcome)
            }
            if (account.self?.id != owner) return@launch
            when (outcome) {
                Outcome.DONE -> {
                    action.history?.let { feeds.changed(it, post.id, on) }
                    if (action == PostToggle.BOOKMARK) tell(if (on) "Added to X bookmarks" else "Removed from X bookmarks", null) {}
                    if (action == PostToggle.REPOST) {
                        if (!on) tell("Repost undone", null) {}
                        else if (before) tell("Already reposted", null) {}
                        else tell("Reposted as @${account.self?.handle}", "Undo") {
                            if (account.self?.id == owner && mark.reposted) toggle(post, action, false, from)
                        }
                    }
                }
                Outcome.FAILED -> if (found && action == PostToggle.LIKE) {
                    tell("Couldn’t change this on X", "Try again") {
                        if (account.self?.id == owner && mark.selected(action) != on) toggle(post, action, on, from)
                    }
                } else tell("Couldn’t verify this button on X", "Open post") { check(post) }
                Outcome.UNSURE -> tell("Not confirmed by X", "Review", look)
            }
        }
    }

    internal fun followHeld(id: String) = "follow $id" in held || "follow $id" in reserved

    /** Prefer a button already on the current page. Only a missing button may lead to a profile lookup. */
    suspend fun follow(author: Author, on: Boolean, from: Place, still: () -> Boolean): Outcome {
        val owner = account.self?.id ?: return Outcome.FAILED
        val id = author.id
        val handle = author.handle
        val target = "follow $id"
        if (Effects.followId(target) == null || owner == id || !Site.profileName(handle)) return Outcome.FAILED
        if (followHeld(id)) return Outcome.UNSURE
        val end = SystemClock.elapsedRealtime() + 15_000
        fun current() = still() && account.open && !account.asleep && !account.visiting && account.self?.id == owner &&
            !feeds.clash(id, handle) && SystemClock.elapsedRealtime() < end
        suspend fun press(wait: Boolean): Outcome? {
            val proof = account.proof.value
            fun valid() = proof != 0L && current() && proof == account.proof.value
            val until = minOf(end, SystemClock.elapsedRealtime() + 6_000)
            while (valid()) {
                val state = revision("selectTab", "followButton $id/$handle")
                if (!valid()) return Outcome.FAILED
                if (state == "1" || state == "2") {
                    if ((state == "2") == on) return Outcome.DONE
                    val args = JSONObject().put("id", id).put("handle", handle).put("on", on)
                    return submit(Effects.FOLLOW, target, args, ::valid)
                }
                if (!wait || SystemClock.elapsedRealtime() >= until) return null
                delay(150)
            }
            return Outcome.FAILED
        }
        val profile = Site.profile(handle, list = "posts")
        if (profile.path != from.path && current()) {
            var answer: Outcome? = null
            web.here(from) { answer = press(false) }
            answer?.let { return it }
        }
        return web.at(profile, ::current) { press(true) } ?: Outcome.FAILED
    }

    /** Whether X has this post saved now, read from its own button. Null when that could not be read. */
    suspend fun saved(post: Post, from: Place): Boolean? = shown(post, "bookmark", from)?.also { feeds.mark(post).said(it) }

    /** What X's own button says now, without pressing it. */
    private suspend fun shown(post: Post, button: String, from: Place): Boolean? {
        val own = Site.post(post.author.handle, post.id)
        for (place in listOf(from, own).distinct()) {
            val state = web.at(place) { find(button, post.id, last = place == own) } ?: 0
            if (state > 0) return state == 2
        }
        return null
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

    /**
     * Sends one write once. Its identity is stored first, so a restart can still learn how it ended. [confirmed] keeps
     * what follows from X's answer, and the write stays on record until that is true.
     *
     * Whatever is not in [Effects] never gets as far as the page. An unanswered write to the same [target] holds back the
     * next one until the person has looked at it.
     */
    suspend fun submit(command: String, target: String, args: JSONObject, valid: () -> Boolean, confirmed: suspend () -> Boolean = { true }): Outcome {
        if (!Effects.on(command) || !valid()) return Outcome.FAILED
        val owner = account.self?.id ?: return Outcome.FAILED
        // Until every earlier write is named and looked up, this one may be the same thing sent twice.
        val earlier = recalled?.await()
        if (earlier == null || null in earlier.damaged || !recovered || account.self?.id != owner || !valid()) return Outcome.FAILED
        // Nobody knows how the earlier one ended. Asking again is no answer to that, so the person settles it first.
        if (held[target] != null || target in reserved) return Outcome.UNSURE
        val before = revision(command, target).ifEmpty { return Outcome.FAILED }
        val identity = Submission(PRIMARY, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        if (!valid() || !journal.open(owner, identity)) return Outcome.FAILED
        if (account.self?.id != owner || !valid()) {
            journal.close(owner, identity)
            return Outcome.FAILED
        }
        currentCoroutineContext().ensureActive()
        val status = perform(identity, args.put("owner", owner))
        val outcome = outcome(status).let { if (it == Outcome.UNSURE && command in LEAVING) ended(identity) else it }
        if (outcome == Outcome.UNSURE) {
            held[target] = identity
            journal.told(owner, identity)
            unsure.add(Left(identity, view = false, told = true))
        } else if (outcome == Outcome.FAILED || confirmed()) clear(owner, identity)
        return outcome
    }

    private suspend fun perform(identity: Submission, args: JSONObject): String {
        return try { session.perform(identity, args, Json).await().status } catch (_: ClientFailure) { "uncertain" }
    }

    /** X can move its page before its answer is read, which leaves the write uncertain. The page still knows how it ended. */
    private suspend fun ended(identity: Submission): Outcome {
        repeat(30) {
            when (revision("position", "ended ${identity.submissionId}")) { "1" -> return Outcome.DONE }
            delay(100)
        }
        return Outcome.UNSURE
    }

    /**
     * Only one that was called off before anything was pressed is known not to have happened. An earlier version took any
     * refusal it could read for that. One that Moksha does not know may have been pressed too, since its record can be lost.
     */
    private fun outcome(status: String?) = when (status) {
        "confirmed" -> Outcome.DONE
        "cancelled" -> Outcome.FAILED
        else -> Outcome.UNSURE
    }

    /** Clears a finished write, which would otherwise hold back the next one for its target. While X moves its page, the account has to be proven again first. */
    private suspend fun reviewed(identity: Submission): Boolean {
        repeat(10) {
            if (runCatching { session.markReviewed(identity) }.isSuccess) return true
            // Moksha holds nothing for one that it does not know.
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

    /** A navigation can also leave a receipt. Record it before handing work to the page. */
    suspend fun view(command: String, name: String, args: JSONObject, valid: () -> Boolean = { true }): Boolean {
        val owner = account.self?.id ?: return false
        val target = name + run
        held[target]?.let { if (!clear(owner, it)) return false }
        if (!valid()) return false
        val before = revision(command, target).ifEmpty { return false }
        val identity = Submission(PRIMARY, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        if (!valid() || !journal.open(owner, identity, view = true)) return false
        if (account.self?.id != owner || !valid()) {
            journal.close(owner, identity)
            return false
        }
        currentCoroutineContext().ensureActive()
        val status = perform(identity, args.put("owner", owner))
        if (status == "confirmed") scope.launch { clear(owner, identity) }
        else clear(owner, identity)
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

    /** Asks for the next rows. Once [still] says that nobody looks at the list any more, it stops and nothing is reported. */
    fun more(listing: Listing, place: Place, still: () -> Boolean = { true }) {
        if (listing.loading || !listing.more) return
        listing.loading = true
        listing.problem = ""
        scope.launch {
            val held = listing.held
            try {
                val moved = web.at(place, still) { view("loadMore", "more ${listing.key}", JSONObject().put("list", listing.key)) } == true
                // The rows follow their count by a moment.
                withTimeoutOrNull(1_500) { while (still() && listing.held == held && listing.more && listing.problem.isEmpty()) delay(30) }
                if (!still()) return@launch
                if (!moved) web.doubt()
                if (listing.held == held && listing.more && listing.problem.isEmpty()) listing.problem = if (moved) "stopped" else "failed"
            } finally { listing.loading = false }
        }
    }

    /** Presses X's button for more replies, which [row] stands for. */
    fun replies(listing: Listing, row: Entry, place: Place, still: () -> Boolean, elsewhere: () -> Unit) {
        if (listing.opening.isNotEmpty() || listing.loading) return
        // The button stands below the last post of its conversation. Without one, nothing says which button is meant.
        val last = listing.rows.lastOrNull { it.group == row.group && it.post != null }?.post ?: return elsewhere()
        listing.opening = row.key
        scope.launch {
            val held = listing.held
            val args = JSONObject().put("list", listing.key).put("id", last.id).put("text", row.data?.optString("text"))
            try {
                val pressed = web.at(place, still) {
                    // X draws the end of a long page in parts, so its button can take another look to find. Nothing is changed by that.
                    val until = System.currentTimeMillis() + 10_000
                    var found: Boolean
                    do {
                        found = bring(last.id) && view("showReplies", "more ${listing.key}", args)
                        if (!found) delay(250)
                    } while (!found && still() && listing.held == held && listing.problem.isEmpty() && System.currentTimeMillis() < until)
                    found
                } == true
                if (pressed) withTimeoutOrNull(2_000) { while (listing.held == held && listing.problem.isEmpty()) delay(30) }
                if (listing.held > held) listing.rows = listing.rows.filter { it.key != row.key }
                else if (still()) { listing.problem = ""; tell("Couldn’t load these replies here", "Open on X", elsewhere) }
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

    /** Changes whose end nobody knows, for [UnconfirmedScreen]. Those the person has put away are still on the list. */
    val unsure = mutableStateListOf<Left>()

    /** Read the exact post again without pressing a button or changing an uncertain receipt. */
    suspend fun checkToggle(left: Left): Boolean? {
        val owner = account.self?.id ?: return null
        val identity = left.identity
        val action = PostToggle.entries.find { it.command == identity.command } ?: return null
        val id = action.postId(identity.target) ?: return null
        val place = Site.post("i", id)
        return web.at(place, { account.open && account.self?.id == owner && left in unsure }) {
            val proof = account.proof.value
            val state = find(action.button, id, last = true)
            if (state !in 1..2 || revision("selectTab", "opened ${place.path}") != "2" ||
                proof == 0L || proof != account.proof.value || account.self?.id != owner) null
            else state == 2
        }
    }

    /** The person has looked at this one. It is kept as not confirmed, and only stops holding back the next. */
    suspend fun putAway(left: Left): Boolean {
        val owner = account.self?.id ?: return false
        if (!account.open || left !in unsure || left.away || !journal.reviewing(owner, left.identity)) return false
        if (account.self?.id != owner || !reviewed(left.identity) || account.self?.id != owner || !journal.away(owner, left.identity)) return false
        if (held[left.identity.target]?.submissionId == left.identity.submissionId) held.remove(left.identity.target)
        val at = unsure.indexOfFirst { it.identity.submissionId == left.identity.submissionId }
        if (at >= 0) unsure[at] = Left(left.identity, view = false, told = true, away = true, at = left.at)
        return true
    }

    /** How many records of such changes can't be read. They stay as they are, and hold back nothing but what they name. */
    var damaged by mutableIntStateOf(0)
        private set
    /** None of those records could be opened, which is not the same as there being none. */
    var unread by mutableStateOf(false)
        private set
    /** What a damaged record still names. Nobody knows how that ended, so nothing new is sent for it. */
    private val reserved = HashSet<String>()

    private var recalled: Deferred<Record?>? = null
    /** [recover] has gone through all of them for this account. */
    private var recovered = false

    /** Reads what earlier runs left without an answer. New writes wait for it. */
    fun recall() {
        val owner = account.self?.id ?: return
        recovered = false
        recalled = scope.async {
            val record = journal.left(owner)
            unread = record == null
            damaged = record?.damaged?.size ?: 0
            record?.damaged?.mapNotNullTo(reserved) { it }
            record?.left?.filter { !it.identity.target.endsWith(run) }?.onEach { if (it.away) unsure.add(it) else if (!it.view) held[it.identity.target] = it.identity }
                ?.let { Record(it, record.damaged) }
        }
    }

    /**
     * Looks up how each of those ended. [ended] is told that for a write, and one that is answered and that nothing
     * here needs any more is cleared. The others stay on record, see [settled]. One that is not among them is not taken
     * for never sent, because a record can be lost.
     */
    suspend fun recover(ended: (String, Outcome) -> Boolean) {
        val owner = account.self?.id ?: return
        val fresh = mutableListOf<Submission>()
        val recorded = recalled?.await() ?: return
        for (left in recorded.left) {
            val identity = left.identity
            if (left.view) { clear(owner, identity); continue }
            if (left.away || held[identity.target] !== identity) continue
            // After a lost acknowledgement repeat only the review. A failure keeps the target blocked.
            if (left.reviewing) {
                unsure.add(left)
                putAway(left)
                continue
            }
            // What cannot be looked up is no more known than what X never answered.
            val outcome = try { outcome(session.lookup(identity)?.status) } catch (_: ClientFailure) { Outcome.UNSURE }
            val applied = ended(identity.target, outcome)
            if (outcome != Outcome.UNSURE) { if (applied) clear(owner, identity) else answered[identity.target] = identity }
            else {
                if (unsure.none { it.identity.submissionId == identity.submissionId }) unsure.add(left)
                if (!left.told) fresh += identity
            }
        }
        if (account.self?.id != owner) return
        recovered = true
        if (fresh.isNotEmpty()) {
            tell("Something you did wasn’t confirmed by X", "Look") { look() }
            // Said once. It stays unconfirmed, and Settings goes on counting it until the reader has checked it.
            scope.launch { fresh.forEach { journal.told(owner, it) } }
        }
    }

    /** Writes of earlier runs whose end is known, while a draft here still shows it. */
    private val answered = HashMap<String, Submission>()

    /** The reader has changed or removed what the write to [target] was for, and that is stored. */
    fun settled(target: String) {
        val owner = account.self?.id ?: return
        val identity = answered.remove(target) ?: return
        scope.launch { clear(owner, identity) }
    }

    fun stop() {
        answered.clear()
        recalled = null
        recovered = false
        held.clear()
        reserved.clear()
        unsure.clear()
        damaged = 0
        unread = false
    }

    private companion object {
        /** What makes X go to another address by itself: its composer closes once a post is sent. */
        val LEAVING = setOf("sendPost", "selectTab")
    }
}
