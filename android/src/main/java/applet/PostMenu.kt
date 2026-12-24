package applet

import androidx.compose.runtime.Composable

@Composable
fun RepostSheet(app: App, live: Live, post: Post, from: Place) {
    val mark = live.feeds.mark(post)
    SheetRow(if (mark.reposted) "Undo repost" else "Repost", Icons.Repost, if (mark.reposted) colors.danger else colors.strong) { app.hide(); live.actions.repost(post, from) }
    SheetRow("Quote", Icons.Edit) { app.quote(post) }
}

/** The menu of a post. Rows that have no native screen yet open the post on X. */
@Composable
fun PostSheet(app: App, post: Post, from: Place) {
    SheetRow("Add to folder", Icons.Folder) { app.file(post, from) }
    SheetRow("Share post", Icons.Share) { app.hide(); app.share(post) }
    SheetRow("Open on X", Icons.Globe) { app.reveal(Site.post(post.author.handle, post.id), "Post") }
}
