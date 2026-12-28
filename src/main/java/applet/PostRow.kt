package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.ceil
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
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = { app.options(post, from) }) { app.post(post) }.edges(entry, palette, edge).padding(top = 12.dp)) {
        val pinned = mark.kept && post.repostedBy.isEmpty() && from.list.startsWith("posts:")
        val reason = if (pinned) "Pinned" else post.repostedBy.ifEmpty { post.context }
        val community = post.contextOf.takeIf { !pinned && post.repostedBy.isEmpty() && it.isNotEmpty() && it != "pin" }
        if (reason.isNotEmpty()) Row(Modifier.then(if (community == null) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { app.community(community) }).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(56.dp), Alignment.CenterEnd) { Icon(if (pinned || post.repostedBy.isEmpty() && post.contextOf == "pin") Icons.Pin else if (community != null) Icons.Communities else if (post.repostedBy.isNotEmpty()) Icons.Repost else Icons.Person, palette.quiet, size = 14.dp) }
            Label(if (!pinned && post.repostedBy.isNotEmpty()) "${post.repostedBy} reposted" else reason, Modifier.padding(start = 8.dp, end = 12.dp), 13, palette.quiet, FontWeight.Bold, 1)
        }
        Threaded(entry) {
            // Pictures pass under the face when they are swiped sideways.
            Avatar(post.author.avatar, 48.dp, Modifier.zIndex(1f).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open profile") { app.person(post.author.handle) }, post.author.square)
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Byline(post, Modifier.fillMaxWidth()) { app.options(post, from) }
                Body(app, live, entry, post, from)
                ActionBar(app, live, post, from)
            }
        }
    }
}

/** The lines above and below a post. */
private fun Modifier.edges(entry: Entry, palette: Palette, edge: Boolean) = drawBehind {
    val x = 32.dp.toPx()
    val width = 2.dp.toPx()
    if (entry.above) drawRect(palette.line, Offset(x - width / 2, 0f), Size(width, 8.dp.toPx()))
    if (edge && !entry.below) drawRect(palette.divider, Offset(0f, size.height - 1f), Size(size.width, 1f))
}

/** Holds the face and the text beside it, with the line that leads from the face to the next post. */
@Composable
private fun Threaded(entry: Entry, content: @Composable RowScope.() -> Unit) {
    val line = colors.line
    Row(Modifier.fillMaxWidth().drawBehind {
        val from = 52.dp.toPx()
        if (entry.below) drawRect(line, Offset(31.dp.toPx(), from), Size(2.dp.toPx(), size.height - from))
    }.padding(start = 8.dp), content = content)
}

/** The room of a [PostRow] that takes no taps. */
@Composable
fun RowFrame(entry: Entry, content: @Composable RowScope.() -> Unit) =
    Box(Modifier.fillMaxWidth().edges(entry, colors, true).padding(top = 12.dp)) { Threaded(entry, content) }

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

/** Name, seal, handle and age on one line. The handle gives way first, then the name. The age always stays. */
@Composable
fun Byline(post: Post, modifier: Modifier, small: Boolean = false, menu: (() -> Unit)? = null) =
    Row(modifier.height(with(LocalDensity.current) { maxOf(21.dp, 21.sp.toDp()) }), verticalAlignment = Alignment.CenterVertically) {
        // A shortened text takes all the room it was offered, so what follows it goes by where its words end.
        val ends = remember { IntArray(2) }
        Layout({
            BasicText(post.author.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style(16, colors.strong, FontWeight.Bold), onTextLayout = { ends[0] = it.end() })
            Row(verticalAlignment = Alignment.CenterVertically) { Seals(post.author) }
            BasicText(" @${post.author.handle}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = style(16, colors.quiet), onTextLayout = { ends[1] = it.end() })
            Label(if (post.ad) "" else " · ${ago(post.at)}", size = 16, color = colors.quiet, lines = 1)
        }, Modifier.weight(1f)) { (name, seals, handle, age), space ->
            val free = Constraints()
            val seal = seals.measure(free)
            val time = age.measure(free)
            val room = (space.maxWidth - seal.width - time.width).coerceAtLeast(0)
            val first = name.measure(Constraints(maxWidth = room))
            // A handle of one or two letters says nothing.
            val left = (room - minOf(first.width, ends[0])).takeIf { it > 28.dp.roundToPx() } ?: 0
            val second = handle.measure(Constraints(maxWidth = left))
            val high = maxOf(first.height, seal.height, time.height)
            layout(space.maxWidth, high) {
                var x = 0
                fun put(part: Placeable, width: Int) { part.placeRelative(x, (high - part.height) / 2); x += width }
                put(first, minOf(first.width, ends[0]))
                put(seal, seal.width)
                put(second, minOf(second.width, ends[1]))
                put(time, time.width)
            }
        }
        if (post.ad) Label("Ad", Modifier.padding(start = 6.dp), 15, colors.quiet)
        if (menu != null) Box(Modifier.size(38.dp, 21.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Post options", role = Role.Button, onClick = menu), Alignment.Center) {
            Icon(Icons.More, colors.quiet, size = 18.dp, label = "Post options")
        } else if (!small) Spacer(Modifier.width(12.dp))
    }

private fun TextLayoutResult.end() = if (lineCount == 0) 0 else ceil(getLineRight(0)).toInt()

@Composable
fun Seals(author: Author, size: Dp = 17.dp) {
    val tint = when (author.verified) { "blue" -> colors.accent; "business" -> Color(0xffe2b719); "government" -> Color(0xff829aab); else -> null }
    if (tint != null) Icon(if (author.verified == "government") Icons.Government else Icons.Seal, tint, Modifier.padding(start = 3.dp), size, "Verified account")
    if (author.locked) Icon(Icons.Lock, colors.strong, Modifier.padding(start = 3.dp), size, "Protected account")
    if (author.badge.isNotEmpty()) Picture(author.badge, 48, Modifier.padding(start = 3.dp).size(size - 1.dp), RoundedCornerShape(3.dp))
}

/** The text of a post and what hangs below it. Without [live] nobody is known to read it yet. */
@Composable
fun Body(app: App, live: Live?, entry: Entry, post: Post, from: Place) {
    // The line from the post above already says whom this answers.
    if (post.replyTo.isNotEmpty() && !entry.above) Row {
        Label("Replying to ", size = 15, color = colors.quiet)
        Label("@${post.replyTo}", size = 15, color = colors.link, lines = 1)
    }
    val mark = remember(post.id, live) { live?.feeds?.mark(post) ?: Mark() }
    val words = spoken(mark, post)
    if (post.translation != null) Translated(mark, post.translation)
    if (words.text.isNotEmpty()) Linked(words, 16, 21f, Modifier.padding(end = 12.dp), lines = 24, tail = if (clipped(mark, post)) "Show\u00A0more" else "", open = app::link)
    Extras(app, live, post, from, Modifier.padding(end = 12.dp), Indent)
}

/** What hangs below a post's text: pictures, a video, a link, a poll or a quoted post. [start] is the room to its left on the screen, and the [whole] of it is on the post's own page. */
@Composable
fun Extras(app: App, live: Live?, post: Post, from: Place, modifier: Modifier, start: Dp, whole: Boolean = false) {
    if (post.ai) MediaDisclosure(modifier)
    if (post.media.isNotEmpty()) Gallery(app, post, modifier.padding(top = 8.dp), start)
    post.article?.let { ArticleCard(it, modifier.padding(top = 8.dp)) { app.article(post) } }
    post.card?.let { if (post.media.isEmpty()) LinkCard(it, modifier.padding(top = 8.dp)) { app.link(it.url, post) } else LinkLine(it, modifier) { app.link(it.url, post) } }
    post.poll?.let { if (live != null) PollBox(app, live, post, it, from, modifier.padding(top = 8.dp)) }
    post.quote?.let { QuoteCard(app, it, modifier.padding(top = 8.dp)) }
    if (post.quoteGone) Label("This post is unavailable.", modifier.padding(top = 8.dp).fillMaxWidth().border(1.dp, colors.divider, RoundedCornerShape(12.dp)).padding(12.dp), 15, colors.quiet)
    post.note?.let { NoteCard(app, it, modifier.padding(top = 8.dp), whole) }
}

@Composable
internal fun MediaDisclosure(modifier: Modifier = Modifier) =
    Label("Includes AI-generated media", modifier.padding(top = 6.dp), 14, colors.quiet, FontWeight.Medium)

@Composable
private fun Gallery(app: App, post: Post, modifier: Modifier, start: Dp) {
    var veiled by remember(post.id) { mutableStateOf(post.sensitive) }
    val shape = RoundedCornerShape(12.dp)
    val first = post.media[0]
    val ratio = if (first.width > 0 && first.height > 0) first.width.toFloat() / first.height else 1.5f
    val tall = if (ratio >= 1.2f) 224.dp else if (ratio >= .9f) 248.dp else 288.dp
    // The pictures are not drawn at all until the reader asks for them. The warning takes the room they will need.
    if (veiled) return Veil(modifier.then(if (post.media.size == 1) Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.75f, 2.6f)) else Modifier.fillMaxWidth().height(tall)).clip(shape)) { veiled = false }
    if (post.media.size == 1) BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val spot = remember { Spot() }
        Box(Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.75f, 2.6f)).spot(spot).clip(shape).border(1.dp, colors.divider, shape).clickable(onClickLabel = "Open") { app.media(post, 0, spot.bounds) }) {
            Picture(first.image, width, Modifier.fillMaxSize(), label = first.alt.ifEmpty { if (first.type == "photo") "Photo" else "Video" })
            if (first.type != "photo") Video(app, post, first)
            else if (first.alt.isNotEmpty()) AltTag(app, first.alt, Modifier.align(Alignment.BottomStart))
        }
    } else Row(modifier.bleed(start, 12.dp).nestedScroll(Kept).horizontalScroll(rememberScrollState()).padding(start = start, end = 12.dp), Arrangement.spacedBy(4.dp)) {
        post.media.forEachIndexed { index, media ->
            val shape = RoundedCornerShape(8.dp)
            val width = tall * (if (media.height > 0) media.width.toFloat() / media.height else 1f).coerceIn(.68f, 1.2f)
            val spot = remember { Spot() }
            Box(Modifier.size(width, tall).spot(spot).clip(shape).border(1.dp, colors.divider, shape).clickable(onClickLabel = "Open") { app.media(post, index, spot.bounds) }) {
                Picture(media.image, with(LocalDensity.current) { width.roundToPx() }, Modifier.fillMaxSize(), label = media.alt.ifEmpty { "Photo ${index + 1} of ${post.media.size}" })
                if (media.type != "photo") Icon(Icons.Play, Color.White, Modifier.align(Alignment.Center).background(colors.accent, CircleShape).padding(12.dp), 28.dp, "Video")
                else if (media.alt.isNotEmpty()) AltTag(app, media.alt, Modifier.align(Alignment.BottomStart))
            }
        }
    }
}

/** Stands where sensitive pictures will be. */
@Composable
private fun Veil(modifier: Modifier, show: () -> Unit) = Column(modifier.background(colors.field).padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    Label("Content warning: sensitive content", Modifier.padding(bottom = 12.dp), 15, colors.strong, FontWeight.Bold, align = TextAlign.Center)
    Pill("Show", quiet = true, action = show)
}

/** A swipe over the pictures stays theirs. What is left of it at the last one does not turn to the next tab. */
private object Kept : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available.copy(y = 0f)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available.copy(y = 0f)
}

/** Reaches past the margins of the text to both edges of the screen. */
private fun Modifier.bleed(start: Dp, end: Dp) = layout { measurable, space ->
    val left = start.roundToPx()
    val wide = space.maxWidth + left + end.roundToPx()
    val placed = measurable.measure(space.copy(minWidth = wide, maxWidth = wide))
    layout(space.maxWidth, placed.height) { placed.placeRelative(-left, 0) }
}

@Composable
private fun BoxScope.Video(app: App, post: Post, media: Media) {
    val playback = app.playback
    val active = playback.current == post.id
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
    Label(text, modifier.padding(8.dp).background(Color.Black.copy(.7f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp), 11, Color.White, family = Mono)

/** Reply, Repost, Like, Grok, Bookmark and Share, at the same places in every row. X explains no ads. */
@Composable
fun ActionBar(app: App, live: Live, post: Post, from: Place, modifier: Modifier = Modifier) {
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val quiet = colors.quiet
    Row(modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Act(Icons.Reply, "Reply", post.counts.reply, quiet, Modifier.weight(2f)) { app.reply(post) }
        Act(Icons.Repost, if (mark.reposted) "Reposted" else "Repost", mark.reposts, if (mark.reposted) colors.repost else quiet, Modifier.weight(2f), touched = "setReposted" in mark.busy, hold = { app.engagements(post) }) { app.reposting(post, from) }
        Heart(mark, Modifier.weight(2f)) { live.actions.like(post, from) }
        if (post.explained) Act(Icons.Grok, "Explain this post", 0, quiet, Modifier.weight(1f)) { app.explain(post) } else Spacer(Modifier.weight(1f))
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
        if (count > 0) Count(count, tint, touched, Modifier.padding(start = 4.dp).clearAndSetSemantics { })
    }

/** Tap saves or removes. A long press goes straight to the folders. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Save(app: App, live: Live, post: Post, mark: Mark, from: Place, size: Dp, modifier: Modifier, count: Boolean = false, rest: Color = colors.quiet) {
    val saved = live.library.contains(post.id)
    Row(modifier.fillMaxHeight().combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClickLabel = "Choose folders",
        onLongClick = { app.file(post, from) }) { app.save(post, from) }
        .semantics(mergeDescendants = true) { contentDescription = if (saved) "Remove saved copy" else "Save on this phone" }, verticalAlignment = Alignment.CenterVertically) {
        val tint = if (saved) colors.accent else rest
        Icon(if (saved) Icons.BookmarkFill else Icons.Bookmark, tint, size = size)
        if (count && mark.saves > 0) Count(mark.saves, colors.quiet, "setSaved" in mark.busy, Modifier.padding(start = 4.dp))
    }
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
        launch { ring.snapTo(0f); ring.animateTo(1f, Motion.lasting(280)) }
        swell.animateTo(1f, keyframes { durationMillis = 280; .3f at 0; 1.28f at 150; .94f at 220 })
    }
    val burst = colors.like
    Row(modifier.fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = (if (mark.liked) "Liked" else "Like") + if (mark.likes > 0) ", ${mark.likes}" else "" }, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (mark.liked) Icons.HeartFill else Icons.Heart, tint, Modifier.drawBehind {
            if (ring.value < 1f) drawCircle(burst, this.size.width * (.3f + ring.value * .7f), alpha = 1f - ring.value, style = Stroke(this.size.width * .16f * (1f - ring.value)))
        }.graphicsLayer { scaleX = swell.value; scaleY = swell.value }, size)
        if (mark.likes > 0) Count(mark.likes, tint, mark.burst != seen || "setLiked" in mark.busy, Modifier.padding(start = 4.dp).clearAndSetSemantics { })
    }
}
