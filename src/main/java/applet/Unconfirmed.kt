package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Changes that were sent to X once and never got a clear answer. Each stays here, also after the reader has checked it. */
class UnconfirmedScreen : Screen {
    override val key = "unconfirmed"
    override val place: Place? = null
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Not confirmed by X", scroll) {
        val (checked, open) = live.actions.unsure.partition { it.away }
        val damaged = live.actions.damaged
        if (live.actions.unread) Banner("The record of these couldn’t be opened. Nothing in it was changed, and no change on X counts as settled.", Icons.Warning)
        else if (damaged > 0) Banner(if (damaged == 1) "One record can’t be read. It’s kept as it is, and what it names isn’t sent again." else "$damaged records can’t be read. They’re kept as they are, and what they name isn’t sent again.", Icons.Warning)
        if (open.isEmpty() && checked.isEmpty() && (live.actions.unread || damaged > 0)) return@SettingsBody
        if (open.isEmpty() && checked.isEmpty()) return@SettingsBody Label("Nothing is waiting. Every change X was asked for has a clear answer.", Modifier.padding(16.dp), 15, colors.quiet)
        Label("X was asked for these and didn’t say what happened. They aren’t sent again. Look on X to see how things stand.", Modifier.padding(16.dp), 14, colors.quiet)
        for (left in open) key(left.identity.submissionId) { Entry(app, live, left) }
        if (checked.isEmpty()) return@SettingsBody
        Eyebrow("You checked these")
        for (left in checked) key(left.identity.submissionId) { Entry(app, live, left) }
    }

    @Composable
    private fun Entry(app: App, live: Live, left: Left) {
        val action = PostToggle.entries.find { it.command == left.identity.command }
        val post = action?.postId(left.identity.target)
        val person = if (left.identity.command == Effects.FOLLOW) Effects.followId(left.identity.target) else null
        val author = person?.let(live.feeds::personById)
        var seen by remember(left) { mutableStateOf(false) }
        var state by remember(left) { mutableStateOf<Boolean?>(null) }
        var busy by remember(left) { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
            Label(author?.let { "Following or unfollowing @${it.handle}" } ?: name(left.identity.command), size = 16, color = colors.strong)
            Label("Not confirmed · ${date("EEEdMMMjmm", left.at)}", size = 13.5, color = colors.quiet)
            state?.let { on ->
                val now = when (action) {
                    PostToggle.LIKE -> if (on) "Liked" else "Not liked"
                    PostToggle.REPOST -> if (on) "Reposted" else "Not reposted"
                    else -> if (on) "Bookmarked" else "Not bookmarked"
                }
                Label("Last check on X · $now", size = 14, color = colors.text)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (post != null && !left.away) Say(if (busy) "Checking…" else "Check again", enabled = !busy) {
                    busy = true
                    scope.launch {
                        try {
                            state = live.actions.checkToggle(left)
                            if (state == null) app.tell("X couldn’t verify the button on this post")
                        } finally { busy = false }
                    }
                }
                val review = when {
                    post != null -> "Review post"
                    author != null -> "Review profile"
                    person != null -> "Review Following"
                    else -> "Check on X"
                }
                Say(review, enabled = !busy) {
                    if (post != null) {
                        val control = when (action) {
                            PostToggle.LIKE -> "heart"
                            PostToggle.REPOST -> "repost button"
                            else -> "bookmark"
                        }
                        app.reveal(Site.post("i", post), "Review post", Handoff(
                            "Check this post’s $control. Returning won’t repeat the change.",
                            instead = { app.tell("X couldn’t verify this post") },
                            after = { seen = true },
                        ))
                    } else if (person != null) {
                        // An older receipt has no handle. Show the reader's Following list instead of guessing it.
                        val known = live.feeds.personById(person)
                        if (known != null) app.person(known)
                        else live.account.self?.let { app.relations(it.author, "following") }
                        seen = app.visits.top !== this@UnconfirmedScreen
                    } else live.account.self?.let { app.reveal(Site.profile(it.handle), "@${it.handle}") }
                }
                if (!left.away && (seen || action == null && person == null)) Say("I’ve checked", enabled = !busy) {
                    app.scope.launch { if (!live.actions.putAway(left)) app.tell("Couldn’t store that. Try again.") }
                }
            }
        }
        Divider()
    }

    private fun name(command: String) = when (command) {
        "setLiked" -> "Adding or removing a like"
        "setSaved" -> "Adding or removing a bookmark on X"
        "setReposted", PostToggle.REPOST.command -> "Adding or removing a repost"
        "setFollowing", Effects.FOLLOW -> "Following or unfollowing an account"
        "sendPost" -> "Sending a post"
        "saveDraft", "deleteUnsent" -> "Changing a draft on X"
        "saveProfile" -> "Changing your profile"
        "vote" -> "Sending a vote"
        else -> "A change on X"
    }
}
