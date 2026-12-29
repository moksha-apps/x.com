package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import org.json.JSONObject

// What the reader does to one post from its menu, besides the buttons below it.

/** X says who can reply in two ways: a short name in its answers and these words in its menu. */
private val Policies = mapOf("Community" to "Accounts you follow", "MyNetwork" to "Accounts you follow & who they follow",
    "ByInvitation" to "Only accounts you mention", "Verified" to "Verified accounts")

fun audience(policy: String) = if (policy.isEmpty()) EVERYONE else Policies[policy].orEmpty()

/** Takes a post out of Home. The note that takes its place offers the way back. */
fun App.uninterested(post: Post, on: Boolean, from: Place) {
    val mark = live?.feeds?.mark(post) ?: return
    change(post, "hidePost", on, from, if (on) "hide this post" else "bring this post back", { mark.hidden = it; mark.reason = "" }) { next ->
        val args = JSONObject().put("id", post.id).put("on", next).put("ad", post.ad)
        // X's own note is only where the post was, so there is no second place to try.
        web.at(from) { if (next && !bring(post.id)) null else submit("hidePost", "hidePost ${post.id}", args) } ?: Outcome.FAILED
    }
}

/** Says why a hidden post was not wanted, once X has hidden it. [why] is one of the questions X's own note asks, [said] what the reader chose. */
fun App.tellMore(post: Post, why: String, said: String, from: Place) {
    val live = live ?: return
    val mark = live.feeds.mark(post)
    if (mark.reason.isNotEmpty() || "tellMore" in mark.busy) return
    mark.busy("tellMore", true)
    live.account.scope.launch {
        val args = JSONObject().put("id", post.id).put("on", true).put("why", why)
        val result = live.web.at(from) { live.actions.submit("tellMore", "tellMore ${post.id}", args) } ?: Outcome.FAILED
        mark.busy("tellMore", false)
        if (result == Outcome.DONE) mark.reason = said else explain(result, post, "tell X more about this post")
    }
}

fun App.quietConversation(post: Post, on: Boolean, from: Place) {
    val mark = live?.feeds?.mark(post) ?: return
    change(post, "setConversationMuted", on, from, if (on) "mute this conversation" else "unmute this conversation", { mark.quieted = it }) {
        press(post, "setConversationMuted", JSONObject().put("on", it), from)
    }
    tell(if (on) "You won’t get notifications about this conversation" else "Conversation unmuted", "Undo") { if (mark.quieted == on) quietConversation(post, !on, from) }
}

fun App.pin(post: Post, on: Boolean, from: Place) {
    val mark = live?.feeds?.mark(post) ?: return
    val top = visits.top
    fun go() = change(post, "setPinned", on, from, if (on) "pin this post" else "unpin this post", { mark.kept = it }, {
        if (on) live?.feeds?.pinned(post)
        // The reader sees it at the top of the profile, unless they went on to something else.
        if (on && visits.top === top) person(post.author.handle)
        tell(if (on) "Pinned to your profile" else "Unpinned from your profile", "Undo") {
            if (mark.kept == on && "setPinned" !in mark.busy) pin(post, !on, from)
        }
    }) { press(post, "setPinned", JSONObject().put("on", it), from) }
    go()
}

/** [who] is one of [Audiences]. */
fun App.audience(post: Post, who: String, from: Place) {
    val live = live ?: return
    val mark = live.feeds.mark(post)
    val before = mark.audience
    if (who == before || "setAudience" in mark.busy) return
    mark.audience = who
    mark.busy("setAudience", true)
    live.account.scope.launch {
        val result = live.actions.press(post, "setAudience", JSONObject().put("on", true).put("who", who), from)
        mark.busy("setAudience", false)
        if (result == Outcome.DONE) tell(audienceLine(who))
        else { mark.audience = before; explain(result, post, "change who can reply") }
    }
}

/** [choice] counts from 1. X lets nobody change a vote, so there is no way back once it is in. */
fun App.vote(post: Post, choice: Int, from: Place) {
    val live = live ?: return
    val mark = live.feeds.mark(post)
    if (mark.vote != 0) return
    mark.vote = choice
    mark.busy("votePoll", true)
    live.account.scope.launch {
        val result = live.actions.press(post, "votePoll", JSONObject().put("choice", choice), from)
        mark.busy("votePoll", false)
        // Without an answer the poll stays shut here until X shows the vote, since it may be in.
        if (result == Outcome.UNSURE) live.feeds.shut(post.id) else if (result != Outcome.DONE) mark.vote = 0
        if (result != Outcome.DONE) explain(result, post, "send your vote")
    }
}

/** The post leaves every list at once, and comes back if X did not delete it. */
fun App.delete(post: Post, from: Place) =
    ask("Delete this post?", "It goes from your profile, from timelines and from search. This can’t be undone.", "Delete") {
        val live = live ?: return@ask
        val mark = live.feeds.mark(post)
        mark.deleted = true
        if (visits.top.key == "post:${post.id}") {
            back()
            if (visits.top.key != "profile:${post.author.handle.lowercase()}") person(post.author.handle)
        }
        live.account.scope.launch {
            val result = live.actions.press(post, "deletePost", JSONObject().put("on", true), from)
            if (result == Outcome.DONE) { live.feeds.remove(post.id); tell("Post deleted") }
            else { mark.deleted = false; explain(result, post, "delete this post") }
        }
    }

fun App.history(post: Post) {
    if (post.edited) reveal(Place(Site.post(post.author.handle, post.id).path + "/history"), "Edit history")
}

/** Shows X's own page of a post with one row of its menu already chosen, or only the page when that does not work. */
fun App.website(post: Post, row: String, title: String) {
    val actions = live?.actions ?: return
    reveal(Site.post(post.author.handle, post.id), title) {
        if (actions.bring(post.id, last = true)) actions.view("openDialog", "dialog ${post.id}", JSONObject().put("id", post.id).put("row", row))
    }
}

/** Shows a change at once and takes it back when X did not make it. */
private fun App.change(post: Post, command: String, on: Boolean, from: Place, word: String, show: (Boolean) -> Unit, made: () -> Unit = {}, press: suspend Actions.(Boolean) -> Outcome) {
    val live = live ?: return
    val mark = live.feeds.mark(post)
    live.actions.wish("$command ${post.id}", on, { mark.busy(command, it) }, show, { live.actions.press(it) },
        { if (it == Outcome.DONE) made() }) { result, held -> show(held); explain(result, post, word) }
}

private fun App.explain(result: Outcome, post: Post, word: String) =
    if (result == Outcome.FAILED) tell("Couldn’t $word") else tell("Not confirmed by X", "Check on X") { reveal(Site.post(post.author.handle, post.id), "Post") }

/** One choice from the menu X draws for the post, where the reader sees it or else on its own page. */
private suspend fun Actions.press(post: Post, command: String, args: JSONObject, from: Place): Outcome {
    val own = Site.post(post.author.handle, post.id)
    for (place in listOf(from, own).distinct()) {
        web.at(place) { if (bring(post.id, last = place == own)) submit(command, "$command ${post.id}", args.put("id", post.id)) else null }?.let { return it }
    }
    return Outcome.FAILED
}
