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
val Audiences = listOf(EVERYONE, "Accounts you follow", "Verified accounts", "Only accounts you mention", "Accounts you follow & who they follow")

fun audienceLine(who: String) = when (who) {
    EVERYONE -> "Everyone can reply"
    "Only accounts you mention" -> "Only accounts you mention can reply"
    else -> "${who.replace("&", "and")} can reply"
}

@Composable
fun AudienceSheet(app: App, now: String, choose: (String) -> Unit) {
    SheetTitle("Who can reply?")
    for (who in Audiences) Option(who.replace("&", "and"), now == who) { app.hide(); choose(who) }
    Label("Anyone you mention can always reply.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 13, colors.quiet)
}

/** Who sees the post, in as few words as it takes. It never says more than X has said about the account. */
internal fun Draft.seen(self: Self?): String = when {
    community.isNotEmpty() -> replyTo?.context.orEmpty().ifBlank { "Community" }
    replyTo?.bare == true -> "Checking who can see it"
    self?.protectedPosts == true -> "Your followers"
    self?.protectedPosts == false -> EVERYONE
    else -> "Whoever can see your profile"
}

/**
 * Everyone, or one of the reader's communities. A post for a community is finished on its own page on X, because only
 * that page says for certain where the post goes. With pictures in the draft the communities are not read, since X would
 * let go of the pictures.
 */
@Composable
internal fun SeenSheet(app: App, live: Live, draft: Draft, choose: (id: String, name: String) -> Unit) {
    val self = live.account.self
    val info = remember(live) { live.feeds.info("communities") }
    val free = draft.parts.all { it.shots.isEmpty() }
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(live) {
        if (!free || info.value?.optJSONArray("all") != null) return@LaunchedEffect
        val handle = self?.handle ?: return@LaunchedEffect
        live.web.at(Site.communities(handle)) { withTimeoutOrNull(8_000) { while (info.value?.optJSONArray("all") == null) delay(60) } }
        late = info.value?.optJSONArray("all") == null
    }
    val mine = info.value?.optJSONArray("all").items { it }
    SheetTitle("Who can see this?")
    Option(draft.seen(self), true, detail = if (self?.protectedPosts == true) "Your posts are protected" else "") { app.hide() }
    if (!free) Label("Your communities are listed here before you add pictures.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13, colors.quiet)
    else if (info.value?.optJSONArray("all") == null && !late) Bones(Modifier.padding(top = 4.dp), 2, pictures = false)
    else if (late) Label("X didn’t list your communities. Try again in a moment.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13, colors.quiet)
    for (one in mine) Option(one.optString("name"), false, detail = members(one)) { app.hide(); choose(one.optString("id"), one.optString("name")) }
}

private fun members(one: JSONObject): String {
    val count = one.optLong("members")
    return if (count > 0) "Community · ${short(count)} ${if (count == 1L) "member" else "members"}" else "Community"
}
