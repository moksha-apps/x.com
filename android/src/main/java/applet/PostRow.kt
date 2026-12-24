package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Text starts here in every row. */
private val Indent = 64.dp

/** The lists that leave out people the reader muted or blocked. */
private val Hiding = setOf("home", "post")

/** One post in a list. Without [edge], what follows belongs to the same item. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PostRow(app: App, live: Live, entry: Entry, from: Place, edge: Boolean = true) {
    val post = entry.post
    if (post == null) return Gone(entry)
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val bond = remember(post.author.id, live) { live.feeds.bond(post.author) }
    if (mark.deleted || from.list.substringBefore(':') in Hiding && (bond.muting || bond.blocking)) return Spacer(Modifier.height(1.dp)) // A row of no height would come back above the screen.
    if (mark.hidden) return Dismissed(app, post, from)
    val palette = colors
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = { app.options(post, from) }) { app.post(post) }.drawBehind {
        val x = 32.dp.toPx()
        val width = 2.dp.toPx()
        if (entry.above) drawRect(palette.line, Offset(x - width / 2, 0f), Size(width, 8.dp.toPx()))
        if (entry.below) drawRect(palette.line, Offset(x - width / 2, 40.dp.toPx()), Size(width, size.height - 40.dp.toPx()))
        else if (edge) drawRect(palette.divider, Offset(0f, size.height - 1f), Size(size.width, 1f))
    }.padding(top = 12.dp)) {
        val pinned = mark.kept && post.repostedBy.isEmpty() && from.list.startsWith("posts:")
        val reason = if (pinned) "Pinned" else post.repostedBy.ifEmpty { post.context }
        if (reason.isNotEmpty()) Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(56.dp), Alignment.CenterEnd) { Icon(if (pinned) Icons.Pin else if (post.repostedBy.isNotEmpty()) Icons.Repost else Icons.Person, palette.quiet, size = 14.dp) }
            Label(if (!pinned && post.repostedBy.isNotEmpty()) "${post.repostedBy} reposted" else reason, Modifier.padding(start = 8.dp, end = 12.dp), 13, palette.quiet, FontWeight.Bold, 1)
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp)) {
            Avatar(post.author.avatar, 48.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Open profile") { app.person(post.author.handle) }, post.author.square)
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Byline(post, Modifier.fillMaxWidth()) { app.options(post, from) }
                Body(app, live, post)
                ActionBar(app, live, post, from, Modifier.padding(end = 12.dp))
            }
        }
    }
}

/** Stands where a post was that the reader is not interested in. */
@Composable
private fun Dismissed(app: App, post: Post, from: Place) = Column {
    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label("Thanks. X will use this to make your timeline better.", Modifier.weight(1f), 15, colors.quiet)
        Pill("Undo", Modifier.padding(horizontal = 12.dp), quiet = true) { app.uninterested(post, false, from) }
    }
    Divider()
}

@Composable
private fun Gone(entry: Entry) = Column {
    Label("This post is unavailable.", Modifier.padding(start = 16.dp, end = 16.dp).padding(vertical = 14.dp).fillMaxWidth()
        .background(colors.field, RoundedCornerShape(12.dp)).padding(14.dp), 15, colors.quiet)
    if (!entry.below) Divider()
}

/** Name, seal, handle and age on one line. The handle gives way first, then the name. */
@Composable
fun Byline(post: Post, modifier: Modifier, small: Boolean = false, menu: (() -> Unit)? = null) =
    Row(modifier.height(with(LocalDensity.current) { maxOf(21.dp, 21.sp.toDp()) }), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Label(post.author.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
            Seals(post.author)
            Label(" @${post.author.handle}", Modifier.weight(1f, false), 16, colors.quiet, lines = 1)
            if (!post.ad) Label(" · ${ago(post.at)}", size = 16, color = colors.quiet, lines = 1)
        }
        if (post.ad) Label("Ad", Modifier.padding(start = 6.dp), 15, colors.quiet)
        if (menu != null) Box(Modifier.size(38.dp, 21.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Post options", role = Role.Button, onClick = menu), Alignment.Center) {
            Icon(Icons.More, colors.quiet, size = 18.dp, label = "Post options")
        } else if (!small) Spacer(Modifier.width(12.dp))
    }

@Composable
fun Seals(author: Author, size: Dp = 17.dp) {
    val tint = when (author.verified) { "blue" -> colors.accent; "business" -> Color(0xffe2b719); "government" -> Color(0xff829aab); else -> null }
    if (tint != null) Icon(if (author.verified == "government") Icons.Government else Icons.Seal, tint, Modifier.padding(start = 3.dp), size, "Verified account")
    if (author.locked) Icon(Icons.Lock, colors.strong, Modifier.padding(start = 3.dp), size, "Protected account")
    if (author.badge.isNotEmpty()) Picture(author.badge, 48, Modifier.padding(start = 3.dp).size(size - 1.dp), RoundedCornerShape(3.dp))
}

@Composable
private fun Body(app: App, live: Live, post: Post) {
    if (post.replyTo.isNotEmpty()) Row {
        Label("Replying to ", size = 15, color = colors.quiet)
        Label("@${post.replyTo}", size = 15, color = colors.link, lines = 1)
    }
    if (post.text.isNotEmpty()) Linked(post.words, 16, 21f, Modifier.padding(end = 12.dp), lines = 24, open = app::link)
    if (post.more) Label("Show more", Modifier.padding(top = 1.dp), 16, colors.link)
    Extras(app, live, post, Modifier.padding(end = 12.dp), playing = true)
}

/** What hangs below a post's text: pictures, a video, a link or a quoted post. */
@Composable
fun Extras(app: App, live: Live, post: Post, modifier: Modifier, playing: Boolean) {
    if (post.media.isNotEmpty()) Gallery(app, post, modifier.padding(top = 8.dp), playing)
    post.card?.let { if (post.media.isEmpty()) LinkCard(it, modifier.padding(top = 8.dp)) { app.link(it.url) } }
    post.quote?.let { QuoteCard(app, it, modifier.padding(top = 8.dp)) }
    if (post.quoteGone) Label("This post is unavailable.", modifier.padding(top = 8.dp).fillMaxWidth().border(1.dp, colors.divider, RoundedCornerShape(12.dp)).padding(12.dp), 15, colors.quiet)
    if (post.note.isNotEmpty()) Column(modifier.padding(top = 8.dp).fillMaxWidth().border(1.dp, colors.divider, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Label("Readers added context", size = 14, color = colors.strong, weight = FontWeight.Bold)
        Label(post.note, Modifier.padding(top = 4.dp), 14)
    }
}

@Composable
private fun Gallery(app: App, post: Post, modifier: Modifier, playing: Boolean) {
    var veiled by remember(post.id) { mutableStateOf(post.sensitive) }
    val shape = RoundedCornerShape(14.dp)
    val first = post.media[0]
    val ratio = if (first.width > 0 && first.height > 0) first.width.toFloat() / first.height else 1.5f
    Box(modifier) {
        if (post.media.size == 1) BoxWithConstraints {
            val width = constraints.maxWidth
            val spot = remember { Spot() }
            Box(Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.75f, 2.6f)).spot(spot).clip(shape).border(1.dp, colors.divider, shape)
                .then(if (veiled) Modifier else Modifier.clickable(onClickLabel = "Open") { app.media(post, 0, spot.bounds) })) {
                Picture(first.image, width, Modifier.fillMaxSize(), label = first.alt.ifEmpty { if (first.type == "photo") "Photo" else "Video" })
                if (first.type != "photo" && !veiled) Video(app, post, first, playing)
                else if (first.alt.isNotEmpty() && !veiled) AltTag(app, first.alt, Modifier.align(Alignment.BottomStart))
            }
        } else Row(Modifier.fillMaxWidth().clip(shape).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
            val height = 236.dp
            post.media.forEachIndexed { index, media ->
                val shape = RoundedCornerShape(14.dp)
                val width = height * (if (media.height > 0) media.width.toFloat() / media.height else 1f).coerceIn(.62f, 1.3f)
                val spot = remember { Spot() }
                Box(Modifier.size(width, height).spot(spot).clip(shape).border(1.dp, colors.divider, shape).clickable(onClickLabel = "Open") { app.media(post, index, spot.bounds) }) {
                    Picture(media.image, with(LocalDensity.current) { width.roundToPx() }, Modifier.fillMaxSize(), label = media.alt.ifEmpty { "Photo ${index + 1} of ${post.media.size}" })
                    if (media.type != "photo") Icon(Icons.Play, Color.White, Modifier.align(Alignment.Center).background(colors.accent, CircleShape).padding(12.dp), 28.dp, "Video")
                    else if (media.alt.isNotEmpty()) AltTag(app, media.alt, Modifier.align(Alignment.BottomStart))
                }
            }
        }
        if (veiled) Column(Modifier.matchParentSize().clip(shape).background(Color(0xff2a3036)).padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Label("Content warning: sensitive content", size = 15, color = Color.White, weight = FontWeight.Bold)
            Pill("Show", fill = Color.White, ink = Color.Black) { veiled = false }
        }
    }
}

@Composable
private fun BoxScope.Video(app: App, post: Post, media: Media, playing: Boolean) {
    val playback = app.playback
    val active = playing && playback.current == post.id
    if (active) Film(playback, post.id, media.video, Modifier.fillMaxSize().graphicsLayer { alpha = if (playback.drawn) 1f else 0f })
    if (media.type == "gif") Tag("GIF", Modifier.align(Alignment.BottomStart))
    else {
        if (media.ms > 0) Tag(length(media.ms), Modifier.align(Alignment.BottomStart))
        if (active) Box(Modifier.align(Alignment.BottomEnd).size(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { playback.sound() }, Alignment.Center) {
            Icon(if (playback.muted) Icons.SoundOff else Icons.SoundOn, Color.White, Modifier.background(Color.Black.copy(.6f), CircleShape).padding(6.dp), 13.dp, if (playback.muted) "Turn sound on" else "Turn sound off")
        } else Icon(Icons.Play, Color.White, Modifier.align(Alignment.Center).background(colors.accent, CircleShape).border(3.dp, Color.White, CircleShape).padding(14.dp), 24.dp, "Video")
    }
}

@Composable
fun Tag(text: String, modifier: Modifier) =
    Label(text, modifier.padding(8.dp).background(Color.Black.copy(.7f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp), 12, Color.White, FontWeight.Bold)

@Composable
private fun LinkCard(card: Card, modifier: Modifier, open: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    if (card.large && card.image.isNotEmpty()) Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.91f).clip(shape).border(1.dp, colors.divider, shape).clickable(onClick = open)) {
            Picture(card.image, constraints.maxWidth, Modifier.fillMaxSize())
            Label(card.title, Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(.72f), RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp), 14, Color.White, lines = 1)
        }
        Label("From ${card.site}", Modifier.padding(start = 4.dp, top = 3.dp), 13, colors.quiet, lines = 1)
    } else Row(modifier.fillMaxWidth().height(88.dp).clip(shape).border(1.dp, colors.divider, shape).clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
        if (card.image.isNotEmpty()) Picture(card.image, 240, Modifier.size(88.dp))
        else Box(Modifier.size(88.dp).background(colors.field), Alignment.Center) { Icon(Icons.Link, colors.quiet) }
        Column(Modifier.padding(horizontal = 12.dp)) {
            Label(card.site, size = 14, color = colors.quiet, lines = 1)
            Label(card.title, size = 15, color = colors.strong, lines = 2)
        }
    }
}

@Composable
fun QuoteCard(app: App, post: Post, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth().clip(shape).border(1.dp, colors.divider, shape).clickable(onClickLabel = "Open quoted post") { app.post(post) }) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(post.author.avatar, 20.dp, square = post.author.square)
                Byline(post, Modifier.padding(start = 6.dp).weight(1f), small = true)
            }
            if (post.text.isNotEmpty()) Linked(post.words, 16, 21f, Modifier.padding(top = 4.dp), 5)
        }
        post.media.firstOrNull()?.let { media ->
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio((if (media.height > 0) media.width.toFloat() / media.height else 1.6f).coerceIn(1.1f, 2.4f))) {
                Picture(media.image, constraints.maxWidth, Modifier.fillMaxSize(), label = media.alt)
                if (media.type != "photo") Icon(Icons.Play, Color.White, Modifier.align(Alignment.Center).background(colors.accent, CircleShape).padding(12.dp), 22.dp, "Video")
            }
        }
    }
}

/** Reply, Repost, Like, Grok, Bookmark and Share, at the same places in every row. */
@Composable
fun ActionBar(app: App, live: Live, post: Post, from: Place, modifier: Modifier = Modifier) {
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val quiet = colors.quiet
    Row(modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Act(Icons.Reply, "Reply", post.counts.reply, quiet, Modifier.weight(2f)) { app.reply(post) }
        Act(Icons.Repost, if (mark.reposted) "Reposted" else "Repost", mark.reposts, if (mark.reposted) colors.repost else quiet, Modifier.weight(2f), touched = "setReposted" in mark.busy, hold = { app.engagements(post) }) { app.reposting(post, from) }
        Heart(mark, Modifier.weight(2f)) { live.actions.like(post, from) }
        Act(Icons.Grok, "Explain this post", 0, quiet, Modifier.weight(1f)) { app.explain(post) }
        Save(app, live, post, mark, from, 18.dp, Modifier.weight(1f))
        Act(Icons.Share, "Share", 0, quiet, Modifier.width(30.dp)) { app.share(post) }
    }
}

/** [hold] opens who did this to the post. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Act(glyph: Glyph, name: String, count: Long, tint: Color, modifier: Modifier, size: Dp = 18.dp, touched: Boolean = false, hold: (() -> Unit)? = null, action: () -> Unit) =
    Row(modifier.fillMaxHeight().combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClickLabel = hold?.let { "Post activity" }, onLongClick = hold, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = if (count > 0) "$name, $count" else name }, verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, tint, size = size)
        if (count > 0) Count(count, tint, touched, Modifier.padding(start = 6.dp).clearAndSetSemantics { })
    }

/** Tap saves or removes. A long press goes straight to the folders. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Save(app: App, live: Live, post: Post, mark: Mark, from: Place, size: Dp, modifier: Modifier, count: Boolean = false, rest: Color = colors.quiet) =
    Row(modifier.fillMaxHeight().combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClickLabel = "Choose folders",
        onLongClick = { app.file(post, from) }) { app.save(post, from) }
        .semantics(mergeDescendants = true) { contentDescription = if (mark.saved) "Remove bookmark" else "Bookmark" }, verticalAlignment = Alignment.CenterVertically) {
        val tint = if (mark.saved) colors.accent else rest
        Icon(if (mark.saved) Icons.BookmarkFill else Icons.Bookmark, tint, size = size)
        if (count && mark.saves > 0) Count(mark.saves, colors.quiet, "setSaved" in mark.busy, Modifier.padding(start = 6.dp))
    }

/** Like, with a short burst for a tap. */
@Composable
fun Heart(mark: Mark, modifier: Modifier, size: Dp = 18.dp, rest: Color = colors.quiet, action: () -> Unit) {
    val tint = if (mark.liked) colors.like else rest
    val seen = remember(mark) { mark.burst }
    val swell = remember(mark) { Animatable(1f) }
    val ring = remember(mark) { Animatable(1f) }
    LaunchedEffect(mark.burst) {
        if (mark.burst == seen) return@LaunchedEffect
        launch { ring.snapTo(0f); ring.animateTo(1f, tween(280)) }
        swell.animateTo(1f, keyframes { durationMillis = 280; .3f at 0; 1.28f at 150; .94f at 220 })
    }
    val burst = colors.like
    Row(modifier.fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = (if (mark.liked) "Liked" else "Like") + if (mark.likes > 0) ", ${mark.likes}" else "" }, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (mark.liked) Icons.HeartFill else Icons.Heart, tint, Modifier.drawBehind {
            if (ring.value < 1f) drawCircle(burst, this.size.width * (.3f + ring.value * .7f), alpha = 1f - ring.value, style = Stroke(this.size.width * .16f * (1f - ring.value)))
        }.graphicsLayer { scaleX = swell.value; scaleY = swell.value }, size)
        if (mark.likes > 0) Count(mark.likes, tint, mark.burst != seen || "setLiked" in mark.busy, Modifier.padding(start = 6.dp).clearAndSetSemantics { })
    }
}
