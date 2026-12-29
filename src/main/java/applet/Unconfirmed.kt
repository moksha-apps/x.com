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
        if (open.isEmpty() && checked.isEmpty()) return@SettingsBody Label("Nothing is waiting. Every change X was asked for has a clear answer.", Modifier.padding(16.dp), 15, colors.quiet)
        Label("X was asked for these and didn’t say what happened. They aren’t sent again. Look on X to see how things stand.", Modifier.padding(16.dp), 14, colors.quiet)
        for (left in open) key(left.identity.submissionId) { Entry(app, live, left) }
        if (checked.isEmpty()) return@SettingsBody
        Eyebrow("You checked these")
        for (left in checked) key(left.identity.submissionId) { Entry(app, live, left) }
    }

    @Composable
    private fun Entry(app: App, live: Live, left: Left) {
        val target = left.identity.target
        val post = target.substringAfterLast(' ').takeIf { it.length in 1..20 && it.all { digit -> digit in '0'..'9' } && left.identity.command in setOf("setLiked", "setSaved") }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
            Label(name(left.identity.command), size = 16, color = colors.strong)
            Label("Not confirmed · ${date("EEEdMMMjmm", left.at)}", size = 13.5, color = colors.quiet)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Say("Check on X") {
                    if (post != null) app.reveal(Site.post("i", post), "Post")
                    else live.account.self?.let { app.reveal(Site.profile(it.handle), "@${it.handle}") }
                }
                if (!left.away) Say("I’ve checked") { app.scope.launch { if (!live.actions.putAway(left)) app.tell("Couldn’t store that. Try again.") } }
            }
        }
        Divider()
    }

    private fun name(command: String) = when (command) {
        "setLiked" -> "Adding or removing a like"
        "setSaved" -> "Adding or removing a bookmark on X"
        "setReposted" -> "Adding or removing a repost"
        "setFollowing" -> "Following or unfollowing an account"
        "sendPost" -> "Sending a post"
        "saveDraft", "deleteUnsent" -> "Changing a draft on X"
        "saveProfile" -> "Changing your profile"
        "vote" -> "Sending a vote"
        else -> "A change on X"
    }
}
