package applet

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun RepostSheet(app: App, live: Live, post: Post, from: Place) {
    val mark = live.feeds.mark(post)
    SheetRow(if (mark.reposted) "Undo repost" else "Repost", Icons.Repost, if (mark.reposted) colors.danger else colors.strong) { app.hide(); live.actions.repost(post, from) }
    SheetRow("Quote", Icons.Edit) { app.quote(post) }
}

/** The menu of a post. [from] is the website page the reader sees it on. */
@Composable
fun PostSheet(app: App, live: Live, post: Post, from: Place) {
    val mark = live.feeds.mark(post)
    val row: @Composable (String, Glyph, () -> Unit) -> Unit = { label, glyph, run -> SheetRow(label, glyph) { app.hide(); run() } }
    val muteConversation = @Composable {
        row(if (mark.quieted) "Unmute this conversation" else "Mute this conversation", if (mark.quieted) Icons.SoundOn else Icons.SoundOff) { app.quietConversation(post, !mark.quieted, from) }
    }
    val lists = @Composable { row("Add/remove from Lists", Icons.Lists) { app.enlist(post.author) } }
    if (post.author.id == live.account.self?.id) {
        if (post.editableUntil > System.currentTimeMillis()) {
            row("Edit on X", Icons.Edit) {
                if (post.editableUntil > System.currentTimeMillis() && live.account.shown && live.account.self?.id == post.author.id)
                    app.website(post, "Edit post", "Edit post")
                else app.tell("Check whether X still allows edits")
            }
        }
        row(if (mark.kept) "Unpin from profile" else "Pin to your profile", Icons.Pin) { app.pin(post, !mark.kept, from) }
        row("Highlight on your profile", Icons.Spark) { app.website(post, "Highlight on your profile", "Highlight") }
        SheetRow("Change who can reply", Icons.Chat) { app.show { AudienceSheet(app, mark.audience) { app.audience(post, it, from) } } }
        muteConversation()
        lists()
        SheetRow("Delete", Icons.Trash, colors.danger) { app.delete(post, from) }
        Gap()
        row("View post activity", Icons.Views) { app.engagements(post) }
        row("View post analytics", Icons.Poll) { app.reveal(Place(Site.post(post.author.handle, post.id).path + "/analytics"), "Post analytics") }
    } else {
        val bond = live.feeds.bond(post.author)
        val name = "@${post.author.handle}"
        // X offers this only where it chose the post itself.
        if (from.list.startsWith("home:")) {
            row("Not interested in this ${if (post.ad) "ad" else "post"}", Icons.Close) { app.uninterested(post, true, from) }
            Gap()
        }
        row(if (bond.follows) "Unfollow $name" else if (bond.requested) "Discard follow request" else "Follow $name", if (bond.follows) Icons.Person else Icons.PersonAdd) { app.follow(post.author, from) }
        lists()
        row(if (bond.muting) "Unmute $name" else "Mute $name", if (bond.muting) Icons.SoundOn else Icons.SoundOff) { app.mute(post.author, !bond.muting) }
        muteConversation()
        row(if (bond.blocking) "Unblock $name" else "Block $name", Icons.Block) { app.block(post.author, !bond.blocking) }
        Gap()
        row("View post activity", Icons.Views) { app.engagements(post) }
        row("Report ${if (post.ad) "ad" else "post"}", Icons.Flag) { app.website(post, if (post.ad) "Report ad" else "Report post", "Report") }
    }
    // X offers this only on the page of the post itself.
    if (from.list.startsWith("post:${post.id}")) row("View hidden replies", Icons.Reply) { app.hiddenReplies(post) }
    if (post.edited) row("View edit history", Icons.Views) { app.history(post) }
    row("Copy post link", Icons.Copy) { app.copy(Site.address(Site.post(post.author.handle, post.id))) }
    row("Send via Chat", Icons.Chat) { app.open(NewMessageScreen(Site.address(Site.post(post.author.handle, post.id)))) }
    row("Request Community Note", Icons.Note) { app.reveal(Place("/i/communitynotes/noterequest/${post.id}"), "Community Note") }
    row("Embed post", Icons.Link) { app.website(post, "Embed post", "Embed post") }
    Gap()
    if (app.visits.top.key == "post:${post.id}" && app.visits.top.place == from && post.canCollect()) {
        row("Save posts from this thread", Icons.Bookmark) { app.reviewThread(live, from, post) }
    }
    row("Folders and private note", Icons.Folder) { app.file(post, from) }
    row(if (mark.saved) "Remove bookmark on X" else "Bookmark on X", Icons.Bookmark) {
        live.bookmarks.website(post, !mark.saved, from)
    }
    row("Open on X", Icons.Globe) { app.reveal(Site.post(post.author.handle, post.id), "Post") }
}

/** Between groups of rows in a menu. */
@Composable
private fun Gap() = Divider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
