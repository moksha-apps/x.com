package applet

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/*
 * Sending what the reader wrote. X's own composer, open on the hidden website, is brought to the same words, poll and
 * audience, and its own button is pressed once.
 */

/** What became of a draft. [taken] is how many posts of a thread X has, and [post] the first of them. */
class Sent(val outcome: Outcome, val taken: Int = 0, val post: Post? = null, val reason: String = "")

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

/** How X's pictures are doing, for each post. */
fun JSONObject.media(): List<List<String>> = optJSONArray("media")?.let { posts -> List(posts.length()) { at -> posts.getJSONArray(at).let { list -> List(list.length()) { list.getString(it) } } } }.orEmpty()

private fun texts(draft: Draft) = JSONObject().put("texts", JSONArray(draft.parts.map { it.text }))

suspend fun Live.arrange(draft: Draft) = actions.compose("texts", texts(draft))

/** Call inside [WebPage.at]. X leaves its composer once it has sent. */
private suspend fun Live.deliver(draft: Draft): Sent {
    val failed = { reason: String -> Sent(Outcome.FAILED, reason = reason) }
    composer(draft) ?: return failed("X didn’t open its composer")
    if (!arrange(draft)) return failed("X didn’t take the text")
    val info = feeds.info("composer")
    val wanted = draft.parts.map { it.shots.size }
    // A video can take a while to get ready.
    val held = withTimeoutOrNull(if (wanted.sum() > 0) 180_000 else 3_000) {
        while (true) {
            val media = info.value?.media().orEmpty()
            if (media.any { "failed" in it }) return@withTimeoutOrNull "failed"
            if (media.map { it.size } == wanted && media.all { post -> post.all { it == "ready" } }) return@withTimeoutOrNull "ready"
            delay(100)
        }
        @Suppress("UNREACHABLE_CODE") ""
    }
    if (held != "ready") return failed(if (wanted.sum() > 0) "X didn’t take the pictures" else "X still holds pictures from before")
    draft.parts.forEachIndexed { index, part -> part.shots.forEachIndexed { tile, shot ->
        val asked = JSONObject().put("index", index).put("tile", tile).put("text", shot.alt)
        if (shot.alt.isNotEmpty() && !(actions.compose("describing", asked) && actions.compose("describe", asked))) return failed("X didn’t take a description")
    } }
    val poll = draft.poll
    if (!actions.compose("poll", JSONObject().put("choices", JSONArray(poll?.choices?.map(String::trim).orEmpty())))) return failed("X didn’t take the poll")
    // X starts with a day.
    if (poll != null && poll.minutes != 1_440 && !pick("poll", "ends", quarter(System.currentTimeMillis() + poll.minutes * 60_000L))) return failed("X didn’t take the poll’s length")
    val open = draft.open
    if (open && !actions.compose("audience", JSONObject().put("text", draft.audience))) return failed("X didn’t take who can reply")
    if (draft.at > 0) {
        if (draft.at < System.currentTimeMillis() + 60_000) return failed("The time you chose has passed")
        if (!pick("post", "sends", draft.at)) return failed("X didn’t take the time")
    }
    val attempt = UUID.randomUUID().toString()
    val args = texts(draft).put("media", JSONArray(wanted)).put("poll", poll != null).put("audience", if (open) draft.audience else "").put("at", draft.at / 1000).put("scheduled", draft.scheduled)
    val before = feeds.info("sent")
    val outcome = actions.submit("sendPost", "send $attempt", args)
    // X leaves the composer with its answer, so the page is asked what that answer was.
    val taken = actions.revision("compose", "sent $attempt").toIntOrNull() ?: 0
    withTimeoutOrNull(1_000) { while (taken > 0 && before.value?.optString("token") != attempt) delay(20) }
    val post = before.value?.takeIf { it.optString("token") == attempt }?.optJSONObject("post")?.let { runCatching { Read.post(it) }.getOrNull() }
    val whole = if (draft.at > 0) 1 else draft.parts.size
    return if (outcome == Outcome.DONE || taken > whole) Sent(Outcome.DONE, whole, post) else Sent(outcome, taken, post)
}

private suspend fun Live.pick(what: String, choose: String, at: Long) =
    actions.compose("days", JSONObject().put("text", what)) && actions.compose(choose, JSONObject().put("at", at))

/** X's polls end at a quarter of an hour. */
private fun quarter(at: Long) = (at + 450_000) / 900_000 * 900_000

/**
 * Sends [draft] once and tells how it ended. The page is taken before this returns, so closing the composer does not
 * move it away first.
 */
fun App.send(draft: Draft) {
    val live = live ?: return
    live.drafts.keep(draft, Stage.SENDING)
    tell("Sending your post")
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        val sent = live.web.at(draft.place) { live.deliver(draft).also { live.web.lost() } } ?: Sent(Outcome.FAILED, reason = "X couldn’t be reached")
        val edit = { if (visits.top !is ComposerScreen) open(ComposerScreen(draft)) }
        when {
            sent.outcome == Outcome.DONE -> {
                live.drafts.remove(draft)
                val post = sent.post
                if (post != null) draft.replyTo?.let { live.feeds.replied(it, post) }
                when {
                    draft.at > 0 -> tell("Your post will be sent ${date("EEEdMMMjmm", draft.at)}", "View scheduled") { open(UnsentScreen(1)) }
                    post != null -> tell("Your post was sent", "View post") { post(post) }
                    else -> tell("Your post was sent")
                }
            }
            // The rest of a thread stays, and the posts X has are not sent twice.
            sent.taken > 0 -> {
                repeat(sent.taken.coerceAtMost(draft.parts.size - 1)) { draft.parts.removeAt(0) }
                val rest = Draft(sent.post).apply { parts.clear(); parts.addAll(draft.parts.map { Piece(it.text) }) }
                live.drafts.remove(draft)
                live.drafts.keep(rest, Stage.UNSURE)
                tell("X sent only the first ${sent.taken}", "View post") { sent.post?.let(::post) }
            }
            sent.outcome == Outcome.UNSURE -> {
                live.drafts.keep(draft, Stage.UNSURE)
                tell("Not confirmed by X. Your draft is kept.", "Check on X") { live.account.self?.let { reveal(Site.profile(it.handle), "@${it.handle}") } }
            }
            else -> { live.drafts.keep(draft, Stage.FAILED); tell(sent.reason.ifEmpty { "X didn’t send your post" }, "Edit") { edit() } }
        }
    }
}

/** Puts [draft] among X's own drafts. What X cannot keep stays on this phone. */
fun App.shelve(draft: Draft) {
    val live = live ?: return
    live.drafts.keep(draft, Stage.KEPT)
    if (draft.thread || draft.poll != null || draft.at > 0) return tell("Draft saved on this phone", "View") { open(UnsentScreen()) }
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        val saved = live.web.at(draft.place) {
            val ready = live.composer(draft) != null && live.arrange(draft)
            val attempt = UUID.randomUUID().toString()
            val done = ready && (live.actions.submit("saveDraft", "keep $attempt", JSONObject().put("text", draft.text0)) == Outcome.DONE
                || live.actions.revision("compose", "kept $attempt") == "1")
            live.web.lost()
            done
        }
        if (saved == true) { live.drafts.remove(draft); tell("Draft saved", "View") { open(UnsentScreen()) } }
        else tell("Draft saved on this phone", "View") { open(UnsentScreen()) }
    }
}

private val Draft.text0 get() = parts[0].text
