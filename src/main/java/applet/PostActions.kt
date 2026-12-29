package applet

// What the reader does to one post from its menu. X's own page makes each of these changes, see [Effects].

/** X says who can reply in two ways: a short name in its answers and these words in its menu. */
private val Policies = mapOf("Community" to "Accounts you follow", "MyNetwork" to "Accounts you follow & who they follow",
    "ByInvitation" to "Only accounts you mention", "Verified" to "Verified accounts")

fun audience(policy: String) = if (policy.isEmpty()) EVERYONE else Policies[policy].orEmpty()

/** Who else can reply, for somebody who can't. X's name for it says that, and an unknown one is not guessed at. */
fun limited(post: Post) = "@${post.author.handle}".let { author ->
    when (post.audience) {
        "ByInvitation" -> "Only people $author mentioned can reply."
        "Community" -> "Only people $author follows can reply."
        "MyNetwork" -> "Only people $author follows, and those they follow, can reply."
        "Verified" -> "Only verified accounts can reply."
        else -> "Only people $author chose can reply."
    }
}

private const val MENU = "Open this post’s menu, the three dots, and choose"

fun App.repost(post: Post, on: Boolean) =
    if (live?.feeds?.mark(post)?.reposted == on) Unit
    else if (on) onSite(post, "Repost", "To repost, press the repost button below this post.")
    else onSite(post, "Undo repost", "To take your repost back, press the repost button below this post.")

fun App.uninterested(post: Post) = onSite(post, "Not interested", "$MENU “Not interested”. X can then ask why.")

fun App.quietConversation(post: Post, on: Boolean) =
    onSite(post, if (on) "Mute this conversation" else "Unmute this conversation", "$MENU “${if (on) "Mute" else "Unmute"} this conversation”.")

fun App.pin(post: Post, on: Boolean) =
    if (on) onSite(post, "Pin to your profile", "$MENU “Pin to your profile”. It takes the place of a post you pinned before.")
    else onSite(post, "Unpin from your profile", "$MENU “Unpin from profile”.")

fun App.audience(post: Post) = onSite(post, "Who can reply", "$MENU “Change who can reply”.")

/** X lets nobody change a vote. */
fun App.vote(post: Post) = if (live?.feeds?.mark(post)?.vote != 0) Unit else onSite(post, "Vote", "Choose your answer in the poll here. X doesn’t let you change it later.")

fun App.delete(post: Post) = onSite(post, "Delete post", "$MENU “Delete”. X asks once more, and a deleted post can’t come back.")

fun App.history(post: Post) {
    if (post.edited) reveal(Place(Site.post(post.author.handle, post.id).path + "/history"), "Edit history")
}

/** Opens X at the post for one [row] of its own menu there. */
fun App.website(post: Post, row: String, title: String) = onSite(post, title, "$MENU “$row”.")
