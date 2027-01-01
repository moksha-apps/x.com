package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

// Who can see a post, and who can reply to it.

const val EVERYONE = "Everyone"

fun audienceLine(who: String) = when (who) {
    EVERYONE -> "Everyone can reply"
    "Only accounts you mention" -> "Only accounts you mention can reply"
    else -> "${who.replace("&", "and")} can reply"
}

private val replyChoices = listOf(EVERYONE, "Accounts you follow", "Verified accounts", "Only accounts you mention")

/** Choosing a rule here edits only the local draft. A reply inherits its conversation's rules. */
@Composable
internal fun ReplyRules(app: App, screen: ComposerScreen) {
    val draft = screen.draft
    val parent = draft.replyTo
    SheetTitle("Who can reply?")
    if (parent != null) {
        if (!parent.bare && parent.audience.isNotEmpty() && audience(parent.audience).isNotEmpty()) {
            Label(limited(parent), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 15, colors.text)
        }
        Label("The original post sets the rules for this conversation. Check them on X before replying.",
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 14, colors.quiet)
        SheetRow("View the post", Icons.Reply) {
            app.hide()
            if (screen.editable(app) && draft.replyTo === parent) app.post(parent)
        }
        Wide("Back to reply", Modifier.padding(horizontal = 16.dp)) { app.hide() }
        return
    }
    for (who in replyChoices) Option(who, draft.audience == who) {
        if (screen.editable(app) && draft.open) draft.audience = who
        app.hide()
    }
    Label("This choice stays in your draft. Set it on X before posting.",
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13, colors.quiet)
}

/** Who sees the post, in as few words as it takes. It never says more than X has said about the account. */
internal fun Draft.seen(self: Self?, profileOnly: Boolean = false): String = when {
    !profileOnly && communityId.isNotEmpty() -> communityName.ifEmpty { "Community · $communityId" }
    community.isNotEmpty() -> replyTo?.context.orEmpty().ifBlank { "Community" }
    replyTo?.bare == true -> "Check the audience on X"
    self?.protectedPosts == true -> "Your followers"
    self?.protectedPosts == false -> EVERYONE
    else -> "Whoever can see your profile"
}

/**
 * Everyone, or one of the reader's communities. A post for a community is finished on its own page on X, because only
 * that page says for certain where the post goes.
 */
@Composable
internal fun SeenSheet(app: App, live: Live, draft: Draft, choose: (id: String, name: String) -> Unit) {
    val self = live.feeds.self()
    if (!draft.canChooseCommunity) {
        SheetTitle("Who can see this?")
        Option(draft.seen(self), true, detail = if (self?.protectedPosts == true) "Your posts are protected" else "") { app.hide() }
        Label(if (draft.replyTo != null) "A reply stays with the post it answers." else "Choose a community on a single new post without a scheduled time.",
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13, colors.quiet)
        return
    }
    val info = remember(live) { live.feeds.info("communities") }
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(live, self?.handle) {
        if (info.value?.optJSONArray("all") != null) return@LaunchedEffect
        val handle = self?.handle ?: live.account.self?.handle ?: run { late = true; return@LaunchedEffect }
        live.web.at(Site.communities(handle)) { withTimeoutOrNull(8_000) { while (info.value?.optJSONArray("all") == null) delay(60) } }
        late = info.value?.optJSONArray("all") == null
    }
    val mine = info.value?.optJSONArray("all").items { it }.filter {
        it.optString("id").matches(Regex("[1-9][0-9]{0,19}")) && it.optString("name").isNotBlank()
    }
    SheetTitle("Who can see this?")
    Option(draft.seen(self, profileOnly = true), draft.communityId.isEmpty(), detail = if (self?.protectedPosts == true) "Your posts are protected" else "") {
        app.hide()
        choose("", "")
    }
    if (info.value?.optJSONArray("all") == null && !late) Bones(Modifier.padding(top = 4.dp), 2, pictures = false)
    else if (late) Label("X didn’t list your communities. Try again in a moment.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13, colors.quiet)
    for (one in mine) Option(one.optString("name"), draft.communityId == one.optString("id"), detail = members(one)) {
        app.hide()
        choose(one.optString("id"), one.optString("name"))
    }
    if (draft.communityId.isNotEmpty() && mine.none { it.optString("id") == draft.communityId }) {
        Label("Your draft still targets a community. Check it before posting.", Modifier.padding(16.dp), 14, colors.quiet)
    }
}

private fun members(one: JSONObject): String {
    val count = one.optLong("members")
    return if (count > 0) "Community · ${short(count)} ${if (count == 1L) "member" else "members"}" else "Community"
}
