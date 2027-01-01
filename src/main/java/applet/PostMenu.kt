package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun RepostSheet(app: App, live: Live, post: Post, from: Place) {
    // The press does what the row said, also when X says otherwise in between.
    val mark = live.feeds.mark(post)
    val owner = remember(live) { live.account.self?.id }
    val reposted = remember(mark) { mark.reposted }
    SheetRow(if (reposted) "Undo repost" else "Repost", Icons.Repost, if (reposted) colors.danger else colors.strong) {
        app.hide()
        if (app.live === live && live.account.self?.id == owner && reposted == mark.reposted)
            live.actions.toggle(post, PostToggle.REPOST, !reposted, from)
    }
    SheetRow("Quote", Icons.Edit) { app.quote(post) }
    if (mark.reposts > 0) {
        SheetRow("See who shared it", Icons.Communities) { app.engagements(post) }
    }
}

private class MenuRow(val label: String, val glyph: Glyph, val detail: String = "", val harm: Boolean = false, val run: () -> Unit)

/** The menu of a post. [from] is the website page the reader sees it on. */
@Composable
fun PostSheet(app: App, live: Live, post: Post, from: Place) {
    val mine = post.author.id == live.account.self?.id
    SheetTitle(if (mine) "Your post" else if (post.ad) "Ad from ${post.author.name}" else post.author.name)
    val rows = if (mine) own(app, live, post, from) else theirs(app, live, post, from)
    var more by remember(post.id) { mutableStateOf(false) }
    XBookmarkRow(app, live, post, from)
    Rows(rows)
    if (!more) SheetRow("More", Icons.Down) { more = true }
    Coming(more) { Column { Rows(others(app, live, post, from, mine)) } }
}

/** The bookmark on the account is separate from the copy in the local library. */
@Composable
private fun XBookmarkRow(app: App, live: Live, post: Post, from: Place) {
    val mark = live.feeds.mark(post)
    val owner = remember(live) { live.account.self?.id }
    val saved = mark.saved
    val pending = PostToggle.BOOKMARK.command in mark.busy
    val label = when {
        pending -> if (saved) "Adding to X bookmarks…" else "Removing from X bookmarks…"
        saved -> "Remove from X bookmarks"
        else -> "Add to X bookmarks"
    }
    SheetRow(label, if (saved) Icons.BookmarkFill else Icons.Bookmark,
        detail = "Your saved copy here stays separate", enabled = !pending) {
        if (!pending && app.live === live && owner != null && live.account.self?.id == owner &&
            mark.saved == saved && PostToggle.BOOKMARK.command !in mark.busy)
            live.bookmarks.website(post, !saved, from)
    }
}

@Composable
private fun Rows(rows: List<MenuRow>) = rows.forEach { row ->
    SheetRow(row.label, row.glyph, if (row.harm) colors.danger else colors.strong, row.detail, action = row.run)
}

private fun own(app: App, live: Live, post: Post, from: Place) = buildList {
    val mark = live.feeds.mark(post)
    fun row(label: String, glyph: Glyph, detail: String = "", harm: Boolean = false, run: () -> Unit) = add(MenuRow(label, glyph, detail, harm) { run() })
    if (post.editableUntil > System.currentTimeMillis()) row("Edit", Icons.Edit, "Premium, for an hour after posting") {
        if (post.editableUntil > System.currentTimeMillis()) app.website(post, "Edit post", "Edit post")
        else { app.hide(); app.tell("X no longer allows edits to this post") }
    }
    val kept = mark.kept
    row(if (kept) "Unpin from your profile" else "Pin to your profile", Icons.Pin) { app.pin(post, !kept) }
    row("Change who can reply", Icons.Reply, if (mark.audience.isEmpty()) "" else mark.audience.replace("&", "and")) { app.audience(post) }
    row("See how it’s doing", Icons.Poll) { app.reveal(Place(Site.post(post.author.handle, post.id).path + "/analytics"), "How it’s doing") }
    row("See reposts and quotes", Icons.Repost) { app.engagements(post) }
    row("See hidden replies", Icons.Hidden) { app.hiddenReplies(post) }
    row("Say it’s an ad or made with AI", Icons.Tag) { app.reveal(Site.post(post.author.handle, post.id), "Say what this is") }
    row("Boost on X", Icons.Boost) { app.reveal(Site.post(post.author.handle, post.id), "Boost") }
    row("Delete", Icons.Trash, harm = true) { app.delete(post) }
}

private fun theirs(app: App, live: Live, post: Post, from: Place) = buildList {
    val bond = live.feeds.bond(post.author)
    val stood = bond.stand()
    val name = "@${post.author.handle}"
    fun row(label: String, glyph: Glyph, harm: Boolean = false, run: () -> Unit) = add(MenuRow(label, glyph, harm = harm) { run() })
    // X offers this only where it chose the post itself.
    if (from.list.startsWith("home:")) row("Not interested in this ${if (post.ad) "ad" else "post"}", Icons.Bad) { app.uninterested(post) }
    if (post.ad) row("Why this ad?", Icons.Info) { app.website(post, "Why this ad?", "Why this ad?") }
    if (!post.ad) {
        // Someone blocked can only be unblocked, which has a row of its own.
        if (bond.changing) {
            // Keep the next row in place if this menu opens while a profile action is pending.
            row("Updating $name…", Icons.Clock) { app.hide(); app.tell("Waiting for X") }
        } else if (stood != Stand.BLOCKED) {
            val label = when {
                stood == Stand.REQUESTED -> "Take back your follow request"
                stood == Stand.UNKNOWN || bond.shut == null -> "View $name’s profile"
                stood == Stand.FOLLOWS -> "Unfollow $name"
                bond.shut == true -> "Ask to follow $name"
                else -> "Follow $name"
            }
            row(label, if (stood == Stand.FOLLOWS) Icons.PersonOff else Icons.PersonAdd) { app.follow(post.author, stood, from) }
        }
        row("Add to or remove from lists", Icons.Lists) { app.enlist(post.author) }
    }
    // X hides it from its own menu, where the reader sees what becomes of the reply.
    if (post.replyTo.isNotEmpty() && live.feeds.own(post.replyTo, post.replyToId)) row("Hide this reply", Icons.Hidden) { app.reveal(Site.post(post.author.handle, post.id), "Hide this reply") }
    val muting = bond.muting == true
    val blocking = stood == Stand.BLOCKED
    row(if (muting) "Unmute $name" else "Mute $name", if (muting) Icons.SoundOn else Icons.SoundOff) { app.mute(post.author, !muting) }
    row(if (blocking) "Unblock $name" else "Block $name", Icons.Block) { app.block(post.author, !blocking) }
    if (!post.ad) {
        row("See reposts and quotes", Icons.Repost) { app.engagements(post) }
        row("See hidden replies", Icons.Hidden) { app.hiddenReplies(post) }
        row("Ask for a community note", Icons.Note) { app.reveal(Place("/i/communitynotes/noterequest/${post.id}"), "Community note") }
    }
    row(if (post.ad) "Report ad" else "Report post", Icons.Flag, true) { app.website(post, if (post.ad) "Report ad" else "Report post", if (post.ad) "Report ad" else "Report post") }
}

/** What is asked for less often. */
private fun others(app: App, live: Live, post: Post, from: Place, mine: Boolean) = buildList {
    val mark = live.feeds.mark(post)
    fun row(label: String, glyph: Glyph, detail: String = "", run: () -> Unit) = add(MenuRow(label, glyph, detail) { run() })
    val quieted = mark.quieted
    row(if (quieted) "Unmute this conversation" else "Mute this conversation", if (quieted) Icons.BellFill else Icons.BellOff) { app.quietConversation(post, !quieted) }
    if (mine) row("Highlight on your profile", Icons.Spark) { app.website(post, "Highlight on your profile", "Highlight") }
    if (post.edited) row("See earlier versions", Icons.Clock) { app.history(post) }
    if (app.visits.top.key == "post:${post.id}" && app.visits.top.place == from && post.canCollect() && live.feeds.public(post)) row("Save the whole thread", Icons.Bookmark) { app.hide(); app.reviewThread(live, from, post) }
    row("Embed post", Icons.Code) { app.website(post, "Embed post", "Embed post") }
    row("Show the original page", Icons.Globe) { app.reveal(Site.post(post.author.handle, post.id), "Post") }
}

/** Every way to pass a post on. The people are those the reader wrote with last. */
@Composable
fun ShareSheet(app: App, live: Live, post: Post, from: Place) {
    val address = Site.address(Site.post(post.author.handle, post.id))
    SendSheet(app, live, address, link = true)
    // A picture would outlive the author's own choice of who may read them.
    if (live.feeds.public(post)) SheetRow("Save as a picture", Icons.Photo) { app.show { PostPicture(app, post) } }
    else Label("X doesn’t say that everyone may see all of this post, so it can’t be saved as a picture.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13.5, colors.quiet)
    SheetRow("Save to a category", Icons.Bookmark) { app.file(post, from) }
}

/** The post as it would look in a picture, with what to do with it. */
@Composable
private fun PostPicture(app: App, post: Post) {
    // X can say while this is open that not everybody may read it any more.
    if (app.live?.feeds?.public(post) != true) return Label("X no longer says that everyone may see this post.", Modifier.padding(16.dp), 14, colors.quiet)
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun make(run: suspend (ImageBitmap) -> Unit) {
        if (busy) return
        busy = true
        scope.launch { try { run(layer.toImageBitmap()) } finally { busy = false } }
    }
    val may = remember(post) { app.lends { it.lends(post) } }
    SheetTitle("Save as a picture")
    Column(Modifier.padding(16.dp).border(1.dp, colors.line, corner(8.dp)).clip(corner(8.dp)).drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
        .background(colors.page).clearAndSetSemantics { contentDescription = "Preview of the picture" }.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.author.avatar, 44.dp, square = post.author.square)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Label(post.author.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1); Seals(post.author) }
                Label("@${post.author.handle}", size = 13.5, color = colors.quiet, lines = 1)
            }
            Icon(Icons.XLogo, colors.strong, size = 18.dp)
        }
        if (post.text.isNotEmpty()) Label(post.text, Modifier.padding(top = 12.dp), 18, colors.text, height = 27f)
        val media = post.media.firstOrNull()
        if (media != null && !post.sensitive && !media.downloadBlocked) Box(Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio((if (media.height > 0) media.width.toFloat() / media.height else 1.6f).coerceIn(.75f, 2.4f)).boxed()) {
            Picture(media.image, 900, Modifier.fillMaxSize())
        }
        post.quote?.let { QuoteCard(null, it, Modifier.padding(top = 12.dp), it.media.firstOrNull()?.downloadBlocked != true) }
        if (post.at > 0) Label(moment(post.at), Modifier.padding(top = 12.dp), 12.5, colors.quiet)
    }
    if (listOfNotNull(post, post.quote).any { !it.sensitive && it.media.firstOrNull()?.downloadBlocked == true })
        Label("A photo or video is left out, because X doesn’t say that it may be saved.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), 13.5, colors.quiet)
    Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        Pill("Share", Modifier.weight(1f), quiet = true, enabled = !busy, wide = true) { make { app.sharePicture(it, may); app.hide() } }
        Pill("Save picture", Modifier.weight(1f), enabled = !busy, wide = true) { make { app.keepPicture(it, may); app.hide() } }
    }
}
