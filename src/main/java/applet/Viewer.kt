package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Where a picture is on screen, so that a viewer can grow out of it. */
class Spot {
    internal var at: LayoutCoordinates? = null
    val bounds get() = at?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { it.width > 0f && it.height > 0f }
}

fun Modifier.spot(spot: Spot) = onPlaced { spot.at = it }

/** One picture in a viewer. [ratio] is how much wider than high it is, and [film] says it opens the player. */
@Immutable
class Frame(val url: String, val label: String, val ratio: Float, val alt: String = "", val film: Boolean = false, val downloadBlocked: Boolean = false)

fun Post.frames() = media.mapIndexed { index, it ->
    Frame(it.image, it.alt.ifEmpty { if (it.type != "photo") "Video" else if (media.size > 1) "Photo ${index + 1} of ${media.size}" else "Photo" },
        if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else 1.5f, it.alt, it.type != "photo", it.downloadBlocked)
}

/**
 * Pictures over the whole screen. Two fingers or two taps bring one nearer, a swipe to the side shows the next, and a
 * swipe up or down puts it back where it came from. [start] is that place on screen, for the picture at [index].
 */
@Stable
class ViewerScreen(private val frames: List<Frame>, private val index: Int, private val post: Post?, private val from: Place?, private var start: Rect?) : Screen {
    override val key = "view:${post?.id ?: frames[0].url}"
    override val bare = true
    override val tall = true
    override val clear = true
    private val pager = PagerState(index) { frames.size }
    private var controls by mutableStateOf(true)
    /** 0 is in its place on the page below and 1 fills the screen. */
    private val grown = Animatable(if (start == null) 1f else 0f)
    private var wide = 0f

    @Composable
    override fun Draw(app: App, live: Live) = Themed(Black) {
        val scope = rememberCoroutineScope()
        val page = remember { Zoom() }
        LaunchedEffect(Unit) { grown.animateTo(1f, Motion.page()) }
        LaunchedEffect(pager.settledPage) { page.reset() }
        BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
            drawRect(Color.Black, alpha = if (page.level > 1f) 1f else (1f - abs(page.shift.y) / size.height * 1.4f).coerceIn(0f, 1f) * grown.value)
        }) {
            // Turned on its side, the page below looks different and the picture has no place to go back to.
            if (wide != 0f && wide != constraints.maxWidth.toFloat()) start = null
            wide = constraints.maxWidth.toFloat()
            val area = Size(wide, constraints.maxHeight.toFloat())
            LaunchedEffect(area) { page.reset() }
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = page.level == 1f, pageSpacing = 16.dp, key = { it }) { at ->
                val frame = frames[at]
                val own = at == pager.settledPage
                Shown(app, frame, area, if (own) page else null, scope, if (at == index) start else null, grown, { controls = !controls },
                    hold = { app.show { PictureMenu(app, frame, post) } }, play = { post?.let { app.play(it, at) } }) {
                    if (at == index && start != null) scope.launch { grown.animateTo(0f, Motion.fall()) }
                    app.back()
                }
            }
            AnimatedVisibility(controls, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - abs(page.shift.y) / size.height * 6f).coerceIn(0f, 1f).takeIf { page.level == 1f } ?: 1f }) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().displayCutoutPadding().padding(4.dp), Arrangement.SpaceBetween) {
                        Over(Icons.Back, "Back") { app.back() }
                        Over(Icons.More, "Picture options") { app.show { PictureMenu(app, frames[pager.currentPage], post) } }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().shade()) {
                        val alt = frames[pager.currentPage].alt
                        if (alt.isNotEmpty()) AltTag(app, alt, Modifier.padding(start = 4.dp))
                        if (frames.size > 1) Row(Modifier.align(Alignment.CenterHorizontally).padding(8.dp).semantics { contentDescription = "${pager.currentPage + 1} of ${frames.size}" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            repeat(frames.size) { Spacer(Modifier.size(if (it == pager.currentPage) 8.dp else 6.dp).background(if (it == pager.currentPage) Color.White else Color.White.copy(.45f), CircleShape)) }
                        }
                        if (post != null) Credits(app, live, post, from ?: Site.post(post.author.handle, post.id))
                    }
                }
            }
        }
    }
}

/** How near a picture is and how far it was moved. */
@Stable
private class Zoom {
    var level by mutableFloatStateOf(1f)
    var shift by mutableStateOf(Offset.Zero)
    /** It was brought nearer once, so the sharper picture is worth loading. */
    var near by mutableStateOf(false)

    fun reset() { level = 1f; shift = Offset.Zero; near = false }

    suspend fun glide(to: Float, at: Offset) {
        val from = shift
        val before = level
        if (to > 1f) near = true
        animate(0f, 1f, animationSpec = Motion.rise()) { part, _ -> level = before + (to - before) * part; shift = from + (at - from) * part }
    }
}

@Composable
private fun Shown(app: App, frame: Frame, area: Size, zoom: Zoom?, scope: CoroutineScope, start: Rect?, grown: Animatable<Float, *>,
                  tap: () -> Unit, hold: () -> Unit, play: () -> Unit, leave: () -> Unit) {
    // The whole picture is seen, so a tall one is as high as the screen and not as wide.
    val fit = if (frame.ratio > area.width / area.height) Size(area.width, area.width / frame.ratio) else Size(area.height * frame.ratio, area.height)
    val middle = Offset(area.width / 2, area.height / 2)
    val away by rememberUpdatedState(leave)
    /** The picture never leaves the screen further than its own edge. */
    fun held(at: Offset, level: Float): Offset {
        val x = ((fit.width * level - area.width) / 2).coerceAtLeast(0f)
        val y = ((fit.height * level - area.height) / 2).coerceAtLeast(0f)
        return Offset(at.x.coerceIn(-x, x), at.y.coerceIn(-y, y))
    }
    /** Zooms so that what is under [point] stays there. */
    fun around(point: Offset, from: Float, to: Float, at: Offset) = (at - (point - middle)) * (to / from) + (point - middle)
    Box(Modifier.fillMaxSize().then(if (zoom == null) Modifier else Modifier.pointerInput(area, zoom) {
        detectTapGestures(onTap = { tap() }, onLongPress = { hold() }, onDoubleTap = { point ->
            val to = if (zoom.level > 1f) 1f else 2f
            scope.launch { zoom.glide(to, if (to == 1f) Offset.Zero else held(around(point, zoom.level, to, zoom.shift), to)) }
        })
    }.pointerInput(area, zoom) {
        awaitEachGesture {
            awaitFirstDown(false)
            var moved = false
            var travel = Offset.Zero
            val speed = VelocityTracker()
            do {
                val event = awaitPointerEvent()
                val pan = event.calculatePan()
                travel += pan
                event.changes.firstOrNull()?.let { speed.addPosition(it.uptimeMillis, travel) }
                if (!moved) {
                    if (event.changes.size > 1) moved = true
                    else if (travel.getDistance() > viewConfiguration.touchSlop) {
                        // To the side at its first size is a move to the next picture, which the pager follows.
                        if (zoom.level == 1f && abs(travel.x) > abs(travel.y)) break
                        moved = true
                    }
                }
                if (moved) {
                    val next = (zoom.level * event.calculateZoom()).coerceIn(1f, 5f)
                    zoom.shift = if (next > 1f) held(around(event.calculateCentroid().takeIf { it != Offset.Unspecified } ?: middle, zoom.level, next, zoom.shift) + pan, next)
                        else Offset(0f, zoom.shift.y + pan.y)
                    zoom.level = next
                    if (next > 1f) zoom.near = true
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
            if (moved && zoom.level == 1f) {
                if (abs(zoom.shift.y) > area.height * .12f || abs(speed.calculateVelocity().y) > 2_000f) away() else scope.launch { zoom.glide(1f, Offset.Zero) }
            }
        }
    }), Alignment.Center) {
        val width = area.width.toInt()
        val modifier = with(androidx.compose.ui.platform.LocalDensity.current) { Modifier.size(fit.width.toDp(), fit.height.toDp()) }.graphicsLayer {
            val level = zoom?.level ?: 1f
            val shift = zoom?.shift ?: Offset.Zero
            val part = grown.value
            if (start == null || part == 1f) { scaleX = level; scaleY = level; translationX = shift.x; translationY = shift.y; return@graphicsLayer }
            // The row shows the picture cut to its frame, so the cut opens while the picture grows.
            val small = maxOf(start.width / fit.width, start.height / fit.height)
            val scale = small + (level - small) * part
            val at = (start.center - middle) * (1f - part) + shift * part
            scaleX = scale; scaleY = scale; translationX = at.x; translationY = at.y
            val seen = Size(start.width / small + (fit.width - start.width / small) * part, start.height / small + (fit.height - start.height / small) * part)
            clip = true
            shape = GenericShape { size, _ -> addRect(Rect(Offset((size.width - seen.width) / 2, (size.height - seen.height) / 2), seen)) }
        }
        val images = LocalImages.current
        // What a row already loaded stands in until the larger one is here.
        val small = remember(frame) { listOf(1_000, 400).firstOrNull { images.ready(Images.sized(frame.url, it)) != null } ?: 0 }
        Picture(frame.url, width, modifier, label = frame.label, back = Color.Transparent, before = small)
        if (zoom?.near == true) Picture(frame.url, width * 2, modifier, back = Color.Transparent)
        if (frame.film) Box(Modifier.size(64.dp).clip(CircleShape).background(colors.accent).clickable(role = Role.Button, onClick = play), Alignment.Center) { Icon(Icons.Play, Color.White, size = 28.dp, label = "Play video") }
    }
}

/** Darkens a picture under white words. */
fun Modifier.shade() = drawBehind { drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.75f)))) }

/** Who posted it, the first words and the buttons, over a picture or a video. */
@Composable
fun Credits(app: App, live: Live, post: Post, from: Place, modifier: Modifier = Modifier.navigationBarsPadding()) {
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    val offered = remember(post.author.id, live) { post.author.id != live.account.self?.id && !live.feeds.bond(post.author).follows }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 12.dp, bottom = 8.dp)) {
        Row(Modifier.clickable(onClickLabel = "Open profile") { app.person(post.author.handle) }, verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.author.avatar, 40.dp, square = post.author.square)
            Column(Modifier.padding(horizontal = 8.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Label(post.author.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1); Seals(post.author) }
                Label("@${post.author.handle}", size = 14, color = colors.quiet, lines = 1)
            }
            if (offered) FollowButton(app, live, post.author, from)
        }
        if (post.text.isNotEmpty()) Linked(post.words, 15, 20f, Modifier.padding(top = 6.dp).clickable(onClickLabel = "Open post") { app.post(post) }, 2)
        Row(Modifier.padding(top = 10.dp).fillMaxWidth().height(40.dp), Arrangement.spacedBy(8.dp)) {
            Chip(Modifier.weight(1f)) { Act(Icons.Reply, "Reply", post.counts.reply, colors.text, Modifier, 20.dp) { app.reply(post) } }
            Chip(Modifier.weight(1f)) { Act(Icons.Repost, if (mark.reposted) "Reposted" else "Repost", mark.reposts, if (mark.reposted) colors.repost else colors.text, Modifier, 20.dp, "setReposted" in mark.busy) { app.reposting(post, from) } }
            Chip(Modifier.weight(1f)) { Heart(mark, Modifier, 20.dp, colors.text) { live.actions.like(post, from) } }
            Chip(Modifier.width(44.dp)) { Save(app, live, post, mark, from, 20.dp, Modifier, rest = colors.text) }
            Chip(Modifier.width(44.dp)) { Act(Icons.Share, "Share", 0, colors.text, Modifier, 20.dp) { app.share(post) } }
        }
    }
}

@Composable
private fun Chip(modifier: Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxHeight().clip(CircleShape).background(colors.line.copy(.75f)), Alignment.Center) { content() }

/** Says that somebody described the picture. A tap shows the words. */
@Composable
fun AltTag(app: App, alt: String, modifier: Modifier = Modifier) =
    Box(modifier.clickable(onClickLabel = "Read the description", role = Role.Button) { app.show { AltSheet(app, alt) } }.semantics(mergeDescendants = true) { contentDescription = "Image description" }) { Tag("ALT", Modifier) }

@Composable
private fun AltSheet(app: App, alt: String) {
    SheetTitle("Image description")
    Label(alt, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 16)
    Pill("Got it", Modifier.padding(horizontal = 24.dp).fillMaxWidth(), fill = colors.field, ink = colors.strong, height = 44.dp, wide = true) { app.hide() }
}

@Composable
private fun PictureMenu(app: App, frame: Frame, post: Post?) {
    // Older phones let an app write to the shared pictures only with a permission this app does not ask for.
    val original = if (!frame.film && !frame.downloadBlocked && post?.anyone == true && post.author.open && !post.sensitive) originalPhoto(frame.url) else null
    if (original != null) {
        SheetRow("Open full resolution", Icons.Globe) { app.hide(); app.link(original) }
        SheetRow("Copy photo", Icons.Copy) { app.hide(); app.sharePhoto(original, copy = true) }
        SheetRow("Share photo", Icons.Share) { app.hide(); app.sharePhoto(original, copy = false) }
    }
    if (frame.alt.isNotBlank()) {
        SheetRow("Image description", Icons.Info) { app.show { AltSheet(app, frame.alt) } }
        SheetRow("Copy description", Icons.Copy) { app.hide(); app.copyWords(frame.alt) }
    }
    if (!frame.film && !frame.downloadBlocked && (post == null || original != null) && android.os.Build.VERSION.SDK_INT >= 29) SheetRow("Save photo", Icons.Photo) {
        app.hide()
        app.scope.launch { if (app.images.keep(frame.url)) app.tell("Photo saved", glyph = Icons.Check) else app.tell("Couldn’t save the photo") }
    }
    if (post != null) {
        SheetRow("Share post", Icons.Share) { app.hide(); app.share(post) }
        SheetRow("Open post", Icons.Posts) { app.hide(); app.post(post) }
        SheetRow("Open on X", Icons.Globe) { app.reveal(Site.post(post.author.handle, post.id), "Post") }
    }
}
