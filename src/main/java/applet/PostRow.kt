package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The faces of a list stand here, and the text of a post that leads to the next one starts here. */
internal val Edge = 16.dp
internal val Face = 40.dp
private val Indent = 52.dp

/** What the key of a reply starts with that the reader just sent. It stands out until X reads the page again. */
internal const val OWN = "own-"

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
    if (from.list.substringBefore(':') in Hiding && (bond.muting == true || bond.blocking == true)) return Spacer(Modifier.height(1.dp)) // A row of no height would come back above the screen.
    RowFrame(entry, edge, (if (live.feeds.open(post)) Modifier else Modifier.mine()).then(if (entry.key.startsWith(OWN)) Modifier.background(colors.soft) else Modifier).combinedClickable(onLongClick = { app.options(post, from) }) { app.post(post) }) { start ->
        Reason(app, post, pinned = mark.kept && post.repostedBy.isEmpty() && from.list.startsWith("posts:"))
        Byline(app, post) { app.options(post, from) }
        Column(Modifier.padding(start = start)) {
            Body(app, live, entry, post, from)
            ActionBar(app, live, post, from)
        }
    }
}

/** The room of a post in a list, with the line that leads from its face to the next one. [content] is told how far in its text starts. */
@Composable
fun RowFrame(entry: Entry, edge: Boolean = true, modifier: Modifier = Modifier, content: @Composable ColumnScope.(Dp) -> Unit) {
    val (line, divider) = colors.line to colors.divider
    // The face stands lower when a line of words says why the post is here.
    val reason = entry.post?.let { it.repostedBy.isNotEmpty() || it.context.isNotEmpty() } == true
    Column(Modifier.fillMaxWidth().then(modifier).drawBehind {
        val x = (Edge + Face / 2).toPx() - 1.dp.toPx()
        val face = (if (reason) 34.dp else 12.dp).toPx()
        if (entry.above) drawRect(line, Offset(x, 0f), Size(2.dp.toPx(), face - 4.dp.toPx()))
        if (entry.below) (face + (Face + 4.dp).toPx()).let { drawRect(line, Offset(x, it), Size(2.dp.toPx(), size.height - it)) }
        else if (edge) drawRect(divider, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
    }.padding(start = Edge, end = Edge, top = 12.dp, bottom = 3.dp)) { content(if (entry.below) Indent else 0.dp) }
}

/** Why a post is here: someone reposted it, it is pinned, or it comes from a community. */
@Composable
private fun Reason(app: App, post: Post, pinned: Boolean) {
    val words = if (pinned) "Pinned" else if (post.repostedBy.isNotEmpty()) "${post.repostedBy} reposted" else post.context
    if (words.isEmpty()) return
    val community = post.contextOf.takeIf { !pinned && post.repostedBy.isEmpty() && it.isNotEmpty() && it != "pin" }
    Row((if (community == null) Modifier.veiled() else Modifier.mine().clickable(null, null, role = Role.Button) { app.community(community) }).padding(bottom = 5.dp).heightIn(min = 17.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(if (pinned || post.repostedBy.isEmpty() && post.contextOf == "pin") Icons.Pin else if (community != null) Icons.Communities else if (post.repostedBy.isNotEmpty()) Icons.Repost else Icons.Person, colors.quiet, size = 15.dp)
        Label(words, size = 13, color = colors.quiet, weight = FontWeight.Medium, lines = 1, height = 17f)
    }
}

@Composable
private fun Gone(entry: Entry) = Column {
    Unavailable(entry.data?.optString("why").orEmpty(), Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
    if (!entry.below) Divider()
}

/** Stands for a post nobody can read here, and says [why] where X does. */
@Composable
fun Unavailable(why: String, modifier: Modifier = Modifier) =
    Label(when (why) {
        "deleted" -> "This post was deleted by its author."
        "limited" -> "This post is from an account that limits who can see its posts."
        else -> "This post is unavailable. It was deleted, or its author limits who can see it."
    }, modifier.fillMaxWidth().boxed().padding(horizontal = 16.dp, vertical = 14.dp), 14.5, colors.quiet)

/** The quiet box that quotes, links, notes and warnings share. */
@Composable
fun Modifier.boxed(back: Color = colors.field) = clip(corner(12.dp)).background(back).border(1.dp, colors.line, corner(12.dp))

/** The face, the name with its seal, and below them the handle and age. */
@Composable
fun Byline(app: App?, post: Post, modifier: Modifier = Modifier, end: (@Composable () -> Unit)? = null, menu: (() -> Unit)? = null) =
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        val author = post.author
        val face = remember { Spot() }
        val open = if (app == null) Modifier else Modifier.clickable(null, null, onClickLabel = "Open profile") { app.person(author, face.bounds) }
        Avatar(author.avatar, Face, Modifier.spot(face).then(open), author.square)
        Column(Modifier.padding(start = 11.dp).weight(1f)) {
            Row(open, verticalAlignment = Alignment.CenterVertically) {
                Label(author.name, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Bold, 1, height = 20f)
                Seals(author)
            }
            Row {
                Label("@${author.handle}", Modifier.weight(1f, false), 13, colors.quiet, lines = 1, height = 18f)
                Label(if (post.ad) " · Ad" else " · ${ago(post.at)}", size = 13, color = colors.quiet, lines = 1, height = 18f)
            }
        }
        end?.invoke()
        if (menu != null) Tap(Icons.More, "Post options", Modifier.offset(12.dp).size(44.dp), colors.quiet, action = menu)
    }

/** The square check of a verified account, a lock, and the picture of the company someone belongs to. */
@Composable
fun Seals(author: Author, size: Dp = 16.dp) {
    val tint = when (author.verified) { "" -> null; "business" -> if (colors.sharp) colors.accent else Color(0xffe2b719); "government" -> if (colors.sharp) colors.accent else Color(0xff829aab); else -> colors.accent }
    if (tint != null) Box(Modifier.padding(start = 5.dp).size(size).background(tint, corner(size / 2)).semantics { contentDescription = "Verified account" }, Alignment.Center) { Icon(Icons.Check, if (colors.dark) colors.page else colors.onAction, size = size * .7f) }
    if (author.id.isNotEmpty() && LocalFeeds.current?.shut(author.id) == true) Icon(Icons.Lock, colors.quiet, Modifier.padding(start = 5.dp), size - 1.dp, "Protected account")
    if (author.badge.isNotEmpty()) Picture(author.badge, 48, Modifier.padding(start = 5.dp).size(size), corner(size / 8))
}

/** The text of a post and what hangs below it. Without [live] nobody is known to read it yet. */
@Composable
fun Body(app: App, live: Live?, entry: Entry, post: Post, from: Place) {
    // The line from the post above already says whom this answers.
    if (post.replyTo.isNotEmpty() && !entry.above) Row(Modifier.padding(top = 3.dp).clickable(null, null, onClickLabel = "Open profile") { app.person(post.replyTo, post.replyToId) }) {
        Label("Replying to ", size = 13.5, color = colors.quiet)
        Label("@${post.replyTo}", size = 13.5, color = colors.link, weight = FontWeight.Medium, lines = 1)
    }
    val mark = remember(post.id, live) { live?.feeds?.mark(post) ?: Mark() }
    val words = spoken(mark, post)
    if (words.text.isNotEmpty()) {
        var cut by remember(words) { mutableStateOf(false) }
        Linked(words, 15.5, 23.25f, Modifier.padding(top = 4.dp), lines = 7, cut = { cut = it }, open = app::link)
        if (cut || clipped(mark, post)) Label("Show more", Modifier.padding(top = 4.dp, bottom = 4.dp), 14, colors.link, FontWeight.Bold)
    }
    if (post.translation != null) Translated(mark, post.translation)
    Extras(app, live, post, from)
}

/** What hangs below a post's text: pictures, a video, a link, a poll or a quoted post. The [whole] of it is on the post's own page. */
@Composable
fun Extras(app: App, live: Live?, post: Post, from: Place, whole: Boolean = false) {
    val room = Modifier.padding(top = 10.dp)
    if (post.ai) MediaDisclosure()
    if (post.media.isNotEmpty()) Gallery(app, post, room)
    post.article?.let { ArticleCard(it, room) { app.article(post) } }
    post.card?.let { if (post.media.isEmpty()) LinkCard(it, room) { app.link(it.url, post) } else LinkLine(it) { app.link(it.url, post) } }
    post.poll?.let { if (live != null) PollBox(app, live, post, it, from, room) }
    post.quote?.let { QuoteCard(app, it, room) }
    if (post.quoteGone) Unavailable(post.quoteWhy, room)
    post.note?.let { NoteCard(app, it, room) }
}

@Composable
internal fun MediaDisclosure(modifier: Modifier = Modifier) =
    Label("Includes AI-generated media", modifier.padding(top = 6.dp), 13, colors.quiet, FontWeight.Medium)

/** One picture as wide as the text, or up to four in a grid. A tap shows it large, unless it does [open] something else. */
@Composable
fun Gallery(app: App, post: Post, modifier: Modifier, open: (() -> Unit)? = null) {
    var veiled by remember(post.id) { mutableStateOf(post.sensitive) }
    val count = post.media.size
    // The pictures are not drawn at all until the reader asks for them.
    Swap(veiled, modifier, how = { Motion.swap using SizeTransform { _, _ -> Motion.quick() } }) { hidden ->
        if (hidden) Veil(if (post.media[0].type == "photo") if (count == 1) "photo" else "photos" else "video") { veiled = false }
        else if (count == 1) {
            val only = post.media[0]
            val ratio = if (only.width > 0 && only.height > 0) only.width.toFloat() / only.height else 1.5f
            Shot(app, post, 0, Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(if (open == null) .8f else 1.6f, 2.4f)), open)
        } else Row(Modifier.fillMaxWidth().height(if (count == 2) 190.dp else 228.dp), Arrangement.spacedBy(4.dp)) {
            for (side in 0..1) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                // Three pictures are a tall one and two beside it.
                val mine = if (count == 3) if (side == 0) listOf(0) else listOf(1, 2) else (side until minOf(count, 4) step 2).toList()
                for (index in mine) Shot(app, post, index, Modifier.fillMaxWidth().weight(1f), open)
            }
        }
    }
}

/** One picture or video of a post. It opens from where it stands. */
@Composable
private fun Shot(app: App, post: Post, index: Int, modifier: Modifier, open: (() -> Unit)?) = BoxWithConstraints(modifier) {
    val width = constraints.maxWidth
    val media = post.media[index]
    val spot = remember { Spot() }
    val photo = media.type == "photo"
    Box(Modifier.fillMaxSize().spot(spot).clip(corner(12.dp)).clickable(onClickLabel = "Open") { open?.invoke() ?: app.media(post, index, spot.bounds) }) {
        Picture(media.image, width, Modifier.fillMaxSize(), label = media.alt.ifEmpty { if (!photo) "Video" else if (post.media.size == 1) "Photo" else "Photo ${index + 1} of ${post.media.size}" }, again = photo)
        if (photo) { if (media.alt.isNotEmpty()) AltTag(app, media.alt, Modifier.align(Alignment.BottomStart)) }
        else if (post.media.size == 1) Video(app, post, media)
        else PlayMark(Modifier.align(Alignment.Center), 44.dp)
    }
}

/** Stands where sensitive pictures will be. */
@Composable
private fun Veil(what: String, show: () -> Unit) = Column(Modifier.fillMaxWidth().boxed(colors.soft).padding(16.dp)) {
    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Icon(Icons.Hidden, colors.strong, size = 21.dp)
        Label("Marked as sensitive", size = 16, color = colors.strong, weight = FontWeight.Bold)
    }
    Label("The author says ${if (what == "photos") "these photos" else "this $what"} may upset some people.", Modifier.padding(top = 2.dp), 14, colors.quiet)
    Pill("Show $what", Modifier.padding(top = 4.dp), quiet = true, height = 44.dp, action = show)
}

@Composable
fun PlayMark(modifier: Modifier = Modifier, size: Dp = 56.dp) =
    Box(modifier.size(size).background(Shade.copy(.72f), corner(size / 2)), Alignment.Center) { Icon(Icons.Play, OnShade, size = size * .43f, label = "Video") }

@Composable
private fun BoxScope.Video(app: App, post: Post, media: Media) {
    val playback = app.playback
    val active = playback.current == post.id && playback.seat == LocalSeat.current
    if (active) key(playback.turn) { Film(playback, post.id, media.video, Modifier.fillMaxSize().graphicsLayer { alpha = if (playback.drawn) 1f else 0f }) }
    if (media.type == "gif") Tag("GIF", Modifier.align(Alignment.BottomStart))
    else {
        if (media.ms > 0) Tag(length(media.ms), Modifier.align(Alignment.BottomStart))
        if (active) Box(Modifier.align(Alignment.BottomEnd).size(48.dp).kept(app, !playback.muted).clickable(null, null, role = Role.Button) { app.speaker() }.then(if (playback.muted) Modifier else Modifier.steady(playback)), Alignment.Center) {
            Icon(if (!playback.sounds) Icons.SoundOff else Icons.SoundOn, OnShade, Modifier.background(Shade.copy(.88f), corner(14.dp)).padding(6.dp), 16.dp, if (!playback.sounds) "Turn sound on" else "Turn sound off")
        } else PlayMark(Modifier.align(Alignment.Center))
    }
}

/** Ends a video that can be heard once it moves on the screen, whatever moved it. */
@Composable
private fun Modifier.steady(playback: Playback): Modifier {
    val first = remember(playback.turn) { arrayOfNulls<Offset>(1) }
    return onGloballyPositioned {
        val now = it.positionInWindow()
        if ((now - (first[0] ?: now.also { first[0] = now })).getDistance() > 1f) playback.stop()
    }
}

/** What lies on a picture keeps its colours in every theme. */
internal val Shade = Color(0xff22100c)
internal val OnShade = Color(0xfff7f1e6)

@Composable
fun Tag(text: String, modifier: Modifier) =
    Label(text, modifier.padding(8.dp).background(Shade.copy(.88f), corner(4.dp)).padding(horizontal = 7.dp, vertical = 4.dp), 12, OnShade, FontWeight.Bold, height = 14f)

/** Reply, Repost, Like, Grok, Save and Share, at the same places in every row. X explains no ads. */
@Composable
fun ActionBar(app: App, live: Live, post: Post, from: Place, modifier: Modifier = Modifier) {
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val quiet = colors.quiet
    val known = marked()
    val reposted = mark.reposted && known
    Buttons(modifier) {
        Act(Icons.Reply, "Reply", mark.replies, quiet) { app.reply(post) }
        Act(Icons.Repost, if (reposted) "Reposted" else "Repost", mark.reposts, if (reposted) colors.repost else quiet, Modifier.acts(), on = reposted, known = known, touched = PostToggle.REPOST.command in mark.busy, hold = { app.engagements(post) }) { app.reposting(post, from) }
        Heart(mark) { app.like(post, from, it) }
        if (post.explained) Act(Icons.Grok, "Ask Grok about this", 0, quiet) { app.explain(post) }
        Save(app, live, post, mark, from)
        Act(Icons.Share, "Share", 0, quiet) { app.sharing(post, from) }
    }
}

/** The room of a post's buttons. The first and last icon stand under the edges of the text. */
@Composable
fun Buttons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().layout { measurable, space ->
        val (left, right) = 8.dp.roundToPx() to 12.dp.roundToPx()
        val placed = measurable.measure(space.copy(minWidth = space.maxWidth + left + right, maxWidth = space.maxWidth + left + right))
        layout(space.maxWidth, placed.height) { placed.placeRelative(-left, 0) }
    }.padding(top = 2.dp).heightIn(min = 44.dp), Arrangement.SpaceBetween, Alignment.CenterVertically, content)

/** One button below a post. [hold] opens who did this to the post, and [on] says that the reader has, as far as that is [known]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Act(glyph: Glyph, name: String, count: Long, tint: Color, modifier: Modifier = Modifier, size: Dp = 19.dp, on: Boolean = false, known: Boolean = true, touched: Boolean = false, hold: (() -> Unit)? = null, action: () -> Unit) =
    Row(modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(corner(22.dp)).combinedClickable(role = Role.Button, onLongClickLabel = hold?.let { "Post activity" }, onLongClick = hold, onClick = action)
        .semantics(mergeDescendants = true) { contentDescription = if (count > 0) "$name, ${short(count)}" else name }.padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp, if (count > 0) Alignment.Start else Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icon(glyph, tint, Modifier.springs(on, known), size)
        if (count > 0) Count(count, tint, touched, Modifier.clearAndSetSemantics { }, weight = if (on) FontWeight.Bold else FontWeight.Medium)
    }

/**
 * Grows a little past its size and back when the reader turns it [on]. A row that simply appears that way stands still, and so
 * does one whose mark was hidden: only a change between two marks that are [known] is one the reader made here.
 */
fun Modifier.springs(on: Boolean, known: Boolean): Modifier = this then Springs(on.takeIf { known })

/** [mark] is null while nobody may see it. Every row has three of these, so nothing runs before one changes. */
private data class Springs(val mark: Boolean?) : ModifierNodeElement<SpringsNode>() {
    override fun create() = SpringsNode(mark)
    override fun update(node: SpringsNode) = node.turn(mark)
    override fun InspectorInfo.inspectableProperties() { name = "springs" }
}

private class SpringsNode(private var mark: Boolean?) : Modifier.Node(), DrawModifierNode {
    private var swell = 1f
    private var moving: Job? = null

    fun turn(next: Boolean?) {
        val before = mark
        if (next == before) return
        mark = next
        still()
        if (next == null || before == null || !isAttached) return
        moving = coroutineScope.launch {
            val spec: AnimationSpec<Float> = if (next) Motion.bounce() else Motion.quick()
            animate(if (next) .6f else .86f, 1f, animationSpec = spec) { value, _ -> swell = value; invalidateDraw() }
        }
    }

    private fun still() {
        moving?.cancel()
        moving = null
        if (swell != 1f) { swell = 1f; if (isAttached) invalidateDraw() }
    }

    override fun onDetach() = still()
    /** The icon is about to stand in another row, and what was on there is no change here. */
    override fun onReset() { mark = null }

    override fun ContentDrawScope.draw() { if (swell == 1f) drawContent() else scale(swell) { this@draw.drawContent() } }
}

/** Tap saves or removes. A long press chooses categories first. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Save(app: App, live: Live, post: Post, mark: Mark, from: Place, modifier: Modifier = Modifier, size: Dp = 19.dp, count: Boolean = false, rest: Color = colors.quiet) {
    val known = marked()
    val saved = live.library.contains(post.id) && known
    val tint = if (saved) colors.accent else rest
    val shown = count && mark.saves > 0
    Row(modifier.acts().heightIn(min = 44.dp).widthIn(min = 44.dp).clip(corner(22.dp)).combinedClickable(role = Role.Button, onLongClickLabel = "Choose categories",
        onLongClick = { app.file(post, from) }) { app.save(post, from, saved) }
        .semantics(mergeDescendants = true) { contentDescription = if (saved) "Saved" else "Save" }.padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp, if (shown) Alignment.Start else Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icon(if (saved) Icons.BookmarkFill else Icons.Bookmark, tint, Modifier.springs(saved, known), size)
        if (shown) Count(mark.saves, colors.quiet, false)
    }
}

/** Like, with a short burst for a tap. */
@Composable
fun Heart(mark: Mark, modifier: Modifier = Modifier, size: Dp = 19.dp, rest: Color = colors.quiet, action: (Boolean) -> Unit) {
    val known = marked()
    val liked = mark.liked && known
    val pending = known && "setLiked" in mark.busy
    val tint = if (liked) colors.like else rest
    val seen = remember(mark) { mark.burst }
    val ring = remember(mark) { mutableFloatStateOf(1f) }
    if (mark.burst != seen) LaunchedEffect(mark, mark.burst) { if (known) animate(0f, 1f, animationSpec = Motion.rise()) { value, _ -> ring.floatValue = value } }
    val burst = colors.like
    Row(modifier.acts().heightIn(min = 44.dp).widthIn(min = 44.dp).clip(corner(22.dp)).clickable(enabled = known && !pending, role = Role.Button) { action(liked) }
        .semantics(mergeDescendants = true) {
            contentDescription = (if (liked) "Liked" else "Like") + if (mark.likes > 0) ", ${short(mark.likes)}" else ""
            if (pending) stateDescription = if (liked) "Liking on X" else "Removing like on X"
        }.padding(horizontal = 8.dp),
        Arrangement.spacedBy(6.dp, if (mark.likes > 0) Alignment.Start else Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icon(if (liked) Icons.HeartFill else Icons.Heart, if (pending) tint.copy(alpha = .55f) else tint, Modifier.drawBehind {
            val grown = ring.floatValue
            if (grown < 1f) drawCircle(burst, this.size.width * (.3f + grown * .7f), alpha = 1f - grown, style = Stroke(this.size.width * .16f * (1f - grown)))
        }.springs(liked, known), size)
        if (mark.likes > 0) Count(mark.likes, tint, mark.burst != seen || "setLiked" in mark.busy, Modifier.clearAndSetSemantics { }, weight = if (liked) FontWeight.Bold else FontWeight.Medium)
    }
}
