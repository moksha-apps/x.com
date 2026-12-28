package applet

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/*
 * Sending what the reader wrote. X's own composer, open on the hidden website, is brought to the same words, poll and
 * audience, and its own button is pressed once.
 */

private const val DUPLICATE = "You’ve already posted the same words. Change something and try again."

/** What became of a draft. [taken] is how many posts of a thread X has, always its first ones, and [posts] are those. */
class Sent(val outcome: Outcome, val taken: Int = 0, val posts: List<Post> = emptyList(), val reason: String = "")

/** One step in X's composer that sends nothing. True once it is done, also when there was nothing to do. */
suspend fun Actions.compose(what: String, args: JSONObject = JSONObject()): Boolean {
    val target = "compose ${UUID.randomUUID()}"
    return view("compose", target, args.put("do", what)) || revision("compose", target) == "1"
}

/** X's composer as it is now, once it is open for [draft]. Null when it does not open. */
suspend fun Live.composer(draft: Draft): JSONObject? {
    val info = feeds.info("composer")
    return withTimeoutOrNull(12_000) {
        while (info.value?.let { it.optBoolean("open") && it.optString("at") == draft.place.path } != true) delay(40)
        info.value
    }
}

/** The post [id] that [draft] answers or quotes. X's composer shows one that was not seen here yet, and the id of a post holds its time. */
suspend fun Live.other(id: String, draft: Draft): Post? = feeds.post(id) ?: web.at(draft.place) {
    val info = feeds.info("composer")
    composer(draft)
    val shown = withTimeoutOrNull(4_000) { while (info.value?.optJSONObject("other") == null) delay(40); info.value?.optJSONObject("other") }
    shown?.put("id", id)?.put("at", (id.toLong() shr 22) + 1_288_834_974_657)?.let(Read::post)
}

/** A picture X's composer holds: X's name for it, how it is doing, and whether it is a photo. */
class Tile(val id: String, val state: String, val photo: Boolean)

/** The pictures X's composer holds, for each post. */
fun JSONObject.media(): List<List<Tile>> = optJSONArray("media")?.let { posts -> List(posts.length()) { at -> posts.getJSONArray(at).items { Tile(it.optString("id"), it.optString("state"), it.optBoolean("photo")) } } }.orEmpty()

private fun texts(draft: Draft) = JSONObject().put("texts", JSONArray(draft.parts.map { it.text }))

suspend fun Live.arrange(draft: Draft) = actions.compose("texts", texts(draft))

private val Draft.tiles get() = parts.map { part -> part.shots.map { it.tile } }
private val Draft.answers get() = JSONArray(poll?.choices?.map(String::trim).orEmpty())

/** Brings X's own composer to everything in [draft] without sending it. Call inside [WebPage.at]. The answer is what X did not take, or nothing. */
internal suspend fun Live.prepare(draft: Draft, end: Long): String {
    composer(draft) ?: return "X didn’t open its composer"
    draft.step = .2f
    if (!arrange(draft)) return "X didn’t take the text"
    draft.step = .3f
    val info = feeds.info("composer")
    val other = draft.replyTo ?: draft.quote
    // X shows the answered or quoted post a moment after its composer.
    if (other != null) withTimeoutOrNull(8_000) { while (!info.value?.optJSONObject("other")?.optJSONObject("author")?.optString("handle").equals(other.author.handle, true)) delay(40) }
        ?: return (if (draft.replyTo != null) "X didn’t show the post you’re answering" else "X didn’t show the post you’re quoting")
    val wanted = draft.tiles
    val pictures = wanted.any { it.isNotEmpty() }
    // A video can take a while to get ready.
    val held = withTimeoutOrNull(if (pictures) 180_000 else 3_000) {
        while (true) {
            val media = info.value?.media().orEmpty()
            if (media.any { post -> post.any { it.state == "failed" } }) return@withTimeoutOrNull "failed"
            if (media.map { post -> post.map { it.id } } == wanted && media.all { post -> post.all { it.state == "ready" } }) return@withTimeoutOrNull "ready"
            draft.step = maxOf(draft.step, .3f + .4f * media.sumOf { post -> post.count { it.state == "ready" } } / wanted.sumOf { it.size }.coerceAtLeast(1))
            delay(100)
        }
        @Suppress("UNREACHABLE_CODE") ""
    }
    if (held != "ready") return (if (pictures) "X didn’t take the pictures" else "X still holds pictures from before")
    for (shot in draft.parts.flatMap { it.shots }) {
        val asked = JSONObject().put("tile", shot.tile).put("text", shot.alt)
        if (shot.alt.isNotEmpty() && !(actions.compose("describing", asked) && actions.compose("describe", asked))) return "X didn’t take a description"
    }
    draft.step = .75f
    val poll = draft.poll
    if (!actions.compose("poll", JSONObject().put("choices", draft.answers))) return "X didn’t take the poll"
    // X starts with a day.
    if (poll != null && poll.minutes != 1_440) {
        if (!validEnd(System.currentTimeMillis(), end)) return "Review the poll’s end time"
        if (!pick("poll", "ends", end)) return "X didn’t take the poll’s length"
    }
    val open = draft.open
    if (open && !actions.compose("audience", JSONObject().put("text", draft.audience))) return "X didn’t take who can reply"
    if (draft.at > 0) {
        if (draft.at < System.currentTimeMillis() + 60_000) return "The time you chose has passed"
        if (!pick("post", "sends", draft.at)) return "X didn’t take the time"
    }
    draft.step = .85f
    return ""
}

/** Call inside [WebPage.at]. X leaves its composer once it has sent. [kept] is whether the draft is stored, with the name of this attempt. */
private suspend fun Live.deliver(draft: Draft, kept: Deferred<Boolean>, end: Long): Sent {
    val failed = { reason: String -> Sent(Outcome.FAILED, reason = reason) }
    prepare(draft, end).let { if (it.isNotEmpty()) return failed(it) }
    if (!kept.await()) return failed("Not sent, because your draft couldn’t be saved on this phone")
    val attempt = draft.attempt.substringAfter(' ')
    // The page looks at all of this once more just before it presses X's button.
    val args = texts(draft).put("community", draft.community).put("path", draft.place.path).put("reply", draft.replyTo?.id.orEmpty()).put("quote", draft.quote?.id.orEmpty()).put("handle", (draft.replyTo ?: draft.quote)?.author?.handle.orEmpty())
        .put("media", JSONArray(draft.tiles.map(::JSONArray))).put("poll", draft.answers).put("pollEnd", end).put("audience", if (draft.open) draft.audience else "").put("at", draft.at / 1000).put("scheduled", draft.scheduled)
    draft.step = .95f
    val before = feeds.info("sent")
    val outcome = actions.submit("sendPost", draft.attempt, args) { drafts.remove(draft).await() }
    // X leaves the composer with its answer, so the page is asked what that answer was.
    val taken = actions.answer("compose", "sent $attempt").toIntOrNull() ?: 0
    withTimeoutOrNull(1_000) { while (taken > 0 && before.value?.optString("token") != attempt) delay(20) }
    val posts = before.value?.takeIf { it.optString("token") == attempt }?.optJSONArray("posts").items { Read.post(it) }
    if (outcome == Outcome.FAILED && taken == 0) {
        when (actions.revision("compose", "postRefusal $attempt")) {
            "2" -> return failed(DUPLICATE)
            "1" -> return failed("X rejected this post. Your draft is saved.")
        }
    }
    val whole = if (draft.at > 0) 1 else draft.parts.size
    return if (outcome == Outcome.DONE || taken > whole) Sent(Outcome.DONE, whole, posts) else Sent(outcome, taken, posts)
}

private suspend fun Live.pick(what: String, choose: String, at: Long) =
    actions.compose("days", JSONObject().put("text", what)) && actions.compose(choose, JSONObject().put("at", at))

/** The closest quarter hour within the five minute to seven day window. */
internal fun pollEnd(now: Long, minutes: Int): Long {
    val quarter = 900_000L
    val first = (now + 300_000 + quarter - 1) / quarter
    val last = (now + 604_800_000) / quarter
    val nearest = (now + minutes * 60_000L + quarter / 2) / quarter
    return nearest.coerceIn(first, last) * quarter
}

internal fun validEnd(now: Long, end: Long) = end % 900_000L == 0L && end - now in 300_000L..604_800_000L

/**
 * Sends [draft] once and tells how it ended. The page is taken before this returns, so closing the composer does not
 * move it away first.
 */
fun App.send(draft: Draft, end: Long = 0L) {
    val live = live ?: return
    live.dismiss(draft)
    draft.attempt = "send ${UUID.randomUUID()}"
    draft.step = .05f
    draft.notice = false
    draft.aimed = draft.destination(live.account.self)
    val kept = live.drafts.keep(draft, Stage.SENDING)
    // Home shows how far it is. Any other page is told once.
    if (visits.stack.lastOrNull { it !is ComposerScreen } !is HomeScreen) tell("Sending your post", glyph = Icons.Upload)
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        val sent = live.web.at(draft.place) { live.deliver(draft, kept, end).also { live.web.lost() } } ?: Sent(Outcome.FAILED, reason = "X couldn’t be reached")
        val name = live.account.self?.handle.orEmpty()
        when {
            sent.outcome == Outcome.DONE -> {
                draft.step = 1f
                // X's page can say that it was sent although the answer was lost.
                if (live.drafts.remove(draft).await()) live.dismiss(draft)
                val post = sent.posts.firstOrNull()
                if (post != null) draft.replyTo?.let { live.feeds.replied(it, post) }
                when {
                    draft.at > 0 -> tell("Goes out ${date("EEEEdMMMjmm", draft.at)}", "See") { open(UnsentScreen(1)) }
                    // The reply already stands under the post it answers.
                    post != null && visits.top.key == "post:${draft.replyTo?.id}" -> tell("Reply sent", glyph = Icons.Check)
                    post != null -> tell(if (draft.replyTo != null) "Replied as @$name" else "Posted as @$name", "View") { post(post) }
                    else -> tell("Posted as @$name", glyph = Icons.Check)
                }
            }
            // The rest of a thread stays as it was, to go on below the last post X has. Nobody knows yet how the attempt ended, so it stays with the rest.
            sent.taken > 0 && sent.posts.size == sent.taken -> {
                val rest = Draft(sent.posts.last()).apply { parts.clear(); parts.addAll(draft.parts.drop(sent.taken)); attempt = draft.attempt; notice = true }
                if (live.drafts.keep(rest, Stage.UNSURE).await()) live.drafts.remove(draft).await()
                tell("X confirmed only the first ${sent.taken}. The rest is in your drafts.", "View") { post(sent.posts.first()) }
            }
            // X has some of it, so the whole must not look unsent.
            sent.outcome == Outcome.UNSURE || sent.taken > 0 -> {
                draft.notice = true
                live.drafts.keep(draft, Stage.UNSURE)
                if (visits.top !is HomeScreen) tell("Not confirmed by X. Your draft is kept.", "Check") { checkSent() }
            }
            else -> {
                draft.notice = true
                live.drafts.keep(draft, Stage.FAILED)
                val edit = { if (visits.top !is ComposerScreen) open(ComposerScreen(draft)) }
                if (sent.reason == DUPLICATE) { draft.notice = false; ask("X won’t post this twice", DUPLICATE, "Edit", "OK") { edit() } }
                else if (visits.top is HomeScreen) draft.why = sent.reason
                else tell(sent.reason.ifEmpty { "X didn’t send your post" }, "Edit") { edit() }
            }
        }
    }
}

/** X may have it although it never said so. The reader's own profile shows which it is. */
fun App.checkSent() { live?.account?.self?.let { reveal(Site.profile(it.handle), "@${it.handle}") } }

/** Sends a post again that X certainly does not have. One that needs a second look opens in the composer instead. */
fun App.retry(draft: Draft) {
    val live = live ?: return
    val self = live.account.self
    val same = live.account.shown && self?.id == draft.owner && draft.destination(self) == draft.aimed
    val plain = draft.parts.all { it.shots.isEmpty() } && draft.poll.let { it == null || it.minutes == 1_440 } && (draft.at == 0L || draft.at > System.currentTimeMillis() + 120_000)
    if (draft.stage == Stage.FAILED && !draft.thread && same && plain && draft.ready) send(draft) else { draft.notice = false; open(ComposerScreen(draft)) }
}

/** The reader has decided about [draft], so an attempt that X never confirmed is no longer waited for. */
private fun Live.dismiss(draft: Draft) {
    val attempt = draft.attempt.ifEmpty { return }
    account.scope.launch { actions.review(attempt) }
}

/** The reader no longer wants [draft]. */
fun Live.discard(draft: Draft) { drafts.remove(draft); dismiss(draft) }

/** Whether [this] is kept on this phone. X keeps the ones that hold pictures, which it already has, and those that came from its own drafts. */
internal val Draft.stays get() = thread || poll != null || at > 0 || unsent.isEmpty() && parts.all { it.shots.isEmpty() }

/** Puts [draft] away for later. */
fun App.shelve(draft: Draft) {
    val live = live ?: return
    live.dismiss(draft)
    val here = draft.stays
    draft.attempt = if (here) "" else "keep ${UUID.randomUUID()}"
    // While X has it, it cannot be opened, so what X takes is what is removed here.
    val kept = live.drafts.keep(draft, if (here) Stage.KEPT else Stage.SENDING)
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        if (here) return@launch shelved(draft, kept.await())
        val saved = live.web.at(draft.place) {
            val ready = live.composer(draft) != null && live.arrange(draft)
            val done = ready && (live.actions.submit("saveDraft", draft.attempt, JSONObject().put("path", draft.place.path).put("text", draft.text0).put("handle", (draft.replyTo ?: draft.quote)?.author?.handle.orEmpty())
                .put("reply", draft.replyTo?.id.orEmpty()).put("quote", draft.quote?.id.orEmpty()).put("media", JSONArray(draft.parts[0].shots.map { it.tile }))) { live.drafts.remove(draft).await() } == Outcome.DONE
                || live.actions.answer("compose", "kept ${draft.attempt.substringAfter(' ')}") == "1")
            live.web.lost()
            done
        }
        if (saved == true) { if (live.drafts.remove(draft).await()) live.dismiss(draft); tell("Draft saved", "Open drafts") { unsent() } }
        else shelved(draft, live.drafts.keep(draft, Stage.KEPT).await())
    }
}

private fun App.shelved(draft: Draft, kept: Boolean) =
    if (kept) tell("Draft saved", "Open drafts") { unsent() }
    else tell("Your draft couldn’t be saved on this phone", "Edit") { if (visits.top !is ComposerScreen) open(ComposerScreen(draft)) }

private val Draft.text0 get() = parts[0].text
