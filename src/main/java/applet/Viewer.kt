package applet

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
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
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
class Frame(val url: String, val label: String, val ratio: Float, val alt: String = "", val film: Boolean = false,
            /** A picture of a chat. It is in memory only, so nothing offers to save or share it. */
            val image: ImageBitmap? = null)

/** The pictures of it and of what it quotes that X lets anybody save. A video goes by its first picture. */
fun Post.files(): Set<String> = own() + quote?.own().orEmpty()

/** The same without those of the post it quotes. */
fun Post.own(): Set<String> = if (sensitive || media.isEmpty()) emptySet() else media.filter { !it.downloadBlocked }.mapTo(HashSet()) { it.image }

fun Post.frames() = media.mapIndexed { index, it ->
    Frame(it.image, it.alt.ifEmpty { if (it.type != "photo") "Video" else if (media.size > 1) "Photo ${index + 1} of ${media.size}" else "Photo" },
        if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else 1.5f, it.alt, it.type != "photo")
}

/**
 * Pictures over the whole screen. Two fingers or two taps bring one nearer, a swipe to the side shows the next, and a
 * swipe up or down puts it back where it came from. [start] is that place on screen, for the picture at [index].
 */
@Stable
class ViewerScreen(private val frames: List<Frame>, private val index: Int, private val post: Post?, private val from: Place?, private var start: Rect?) : Screen {
    override val key = "view:${post?.id ?: frames[0].url}"
    /** A picture from a chat has no post, and one of a protected post is not for everybody. */
    override fun personal(feeds: Feeds?) = post?.let { feeds?.open(it) } != true
    override val bare = true
    override val tall = true
    override val clear = true
    override val alone = true
    /** A message leaves the buttons in reach. */
    override val foot = if (post == null) 16.dp else 124.dp
    private val pager = PagerState(index) { frames.size }
    private var controls by mutableStateOf(true)
    /** 0 is in its place on the page below and 1 fills the screen. */
    private val grown = Animatable(if (start == null) 1f else 0f)
    private var wide = 0f
    /** The pictures the reader asked for as large as they were posted. */
    private val whole = mutableStateMapOf<Int, ImageBitmap>()

    private fun enlarge(app: App, at: Int) {
        val url = originalPhoto(frames[at].url) ?: return
        app.scope.launch {
            val found = app.images.load(url, FULL)
            if (found == null) app.tell("Couldn’t load the full size") else { whole[at] = found; app.tell("Full size loaded") }
        }
    }

    /** Closes this picture and nothing else, whatever has come over it or taken its place. */
    private fun leave(app: App) { if (app.visits.top === this && app.sheet == null && app.question == null) app.back() }

    @Composable
    override fun Draw(app: App, live: Live) = Themed(night) {
        val scope = rememberCoroutineScope()
        val page = remember { Zoom() }
        val leaving = app.visits.leaving === this
        // Back takes it to its place again, however the reader went.
        LaunchedEffect(leaving) { if (!leaving) grown.animateTo(1f, Motion.page()) else if (start != null && pager.settledPage == index) grown.animateTo(0f, Motion.back()) }
        LaunchedEffect(pager.settledPage) { page.reset() }
        BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
            drawRect(Night, alpha = if (page.level > 1f) 1f else (1f - abs(page.shift.y) / size.height * 1.4f).coerceIn(0f, 1f) * grown.value)
        }) {
            // Turned on its side, the page below looks different and the picture has no place to go back to.
            if (wide != 0f && wide != constraints.maxWidth.toFloat()) start = null
            wide = constraints.maxWidth.toFloat()
            val area = Size(wide, constraints.maxHeight.toFloat())
            LaunchedEffect(area) { page.reset() }
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = page.level == 1f, pageSpacing = 16.dp, key = { it }) { at ->
                val frame = frames[at]
                val own = at == pager.settledPage
                Shown(app, frame, area, if (own) page else null, scope, if (at == index) start else null, grown, whole[at], { controls = !controls },
                    hold = { if (frame.image == null) app.show { PictureMenu(app, frame, post) { enlarge(app, at) } } }, play = { post?.let { app.play(it, at) } }) {
                    if (app.touches.holds) leave(app)
                }
            }
            Coming(controls, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
                fun shown(height: Float) = if (page.level == 1f) (1f - abs(page.shift.y) / height * 6f).coerceIn(0f, 1f) else 1f
                // Too faint to see, they aren't there at all. A second finger or a key could still press them otherwise.
                val faded by remember(area) { derivedStateOf { shown(area.height) < .1f } }
                if (!faded) Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown(size.height) }) {
                    val at = pager.currentPage
                    val picture = frames[at]
                    Box(Modifier.fillMaxWidth().shade(up = true).statusBarsPadding().displayCutoutPadding().height(48.dp)) {
                        Tap(Icons.Close, "Close", Modifier.align(Alignment.CenterStart), OnShade) { leave(app) }
                        if (frames.size > 1) Label("${at + 1} of ${frames.size}", Modifier.align(Alignment.Center), 14, OnShade, lines = 1)
                        if (picture.image == null) Tap(Icons.More, "Picture options", Modifier.align(Alignment.CenterEnd), OnShade) { app.show { PictureMenu(app, picture, post) { enlarge(app, at) } } }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().shade().navigationBarsPadding()) {
                        if (post != null) Credits(app, live, post, from ?: Site.post(post.author.handle, post.id), picture.alt)
                        else if (picture.alt.isNotEmpty()) Box(Modifier.padding(12.dp)) { AltButton(app, picture.alt) }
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
private fun Shown(app: App, frame: Frame, area: Size, zoom: Zoom?, scope: CoroutineScope, start: Rect?, grown: Animatable<Float, *>, whole: ImageBitmap?,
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
            // What a guard above took is not for this. The button of a video inside takes its press only later.
            awaitFirstDown(pass = PointerEventPass.Initial)
            var refused = false
            var moved = false
            var travel = Offset.Zero
            val speed = VelocityTracker()
            do {
                val event = awaitPointerEvent()
                // A plain positionChanged() is false for a move that was taken, which is the very one looked for here.
                refused = event.changes.any { it.isConsumed && (it.positionChangedIgnoreConsumed() || moved) }
                if (refused) break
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
                if (!refused && (abs(zoom.shift.y) > area.height * .12f || abs(speed.calculateVelocity().y) > 2_000f)) away() else scope.launch { zoom.glide(1f, Offset.Zero) }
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
        if (frame.image != null) { Image(frame.image, frame.label, modifier, contentScale = ContentScale.Fit); return@Box }
        val images = LocalImages.current
        // What a row already loaded stands in until the larger one is here.
        val small = remember(frame) { listOf(1_000, 400).firstOrNull { images.ready(Images.sized(frame.url, it)) != null } ?: 0 }
        Picture(frame.url, width, modifier, label = frame.label, back = Color.Transparent, before = small)
        if (zoom?.near == true) Picture(frame.url, width * 2, modifier, back = Color.Transparent, again = false)
        whole?.let { Image(it, null, modifier, contentScale = ContentScale.Fit) }
        if (frame.film) Box(Modifier.size(64.dp).clip(corner(32.dp)).clickable(role = Role.Button, onClickLabel = "Play video", onClick = play), Alignment.Center) { PlayMark(size = 64.dp) }
    }
}

/** What a picture or a video lies on. */
internal val Night = Color(0xff231a1d)
/** As wide as a full size picture is kept in memory. */
private const val FULL = 3_000

/** Darkens a tall picture under light words, at the bottom or [up] at the top. */
fun Modifier.shade(up: Boolean = false) = drawBehind { drawRect(Brush.verticalGradient(listOf(Color.Transparent, Night.copy(.8f)).let { if (up) it.reversed() else it })) }

/** Who posted a picture and the post's buttons, under it. */
@Composable
private fun Credits(app: App, live: Live, post: Post, from: Place, alt: String) {
    val marked = marked()
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        Row(Modifier.heightIn(min = 44.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (alt.isNotEmpty()) AltButton(app, alt)
            Row(Modifier.weight(1f).heightIn(min = 44.dp).clickable(onClickLabel = "Open profile") { app.person(post.author) }, verticalAlignment = Alignment.CenterVertically) {
                Label(post.author.name, Modifier.weight(1f, false), 14, OnShade, lines = 1)
                Seals(post.author)
            }
        }
        Buttons(Modifier.padding(start = 2.dp)) {
            Act(Icons.Reply, "Reply", mark.replies, OnShade, size = 20.dp) { app.reply(post) }
            Act(Icons.Repost, if (mark.reposted && marked) "Reposted" else "Repost", mark.reposts, if (mark.reposted && marked) colors.repost else OnShade, Modifier.acts(), 20.dp, on = mark.reposted && marked, known = marked, touched = "setReposted" in mark.busy) { app.reposting(post, from) }
            Heart(mark, size = 20.dp, rest = OnShade) { app.like(post, from, it) }
            Save(app, live, post, mark, from, size = 20.dp, rest = OnShade)
            Act(Icons.Share, "Share", 0, OnShade, size = 20.dp) { app.sharing(post, from) }
        }
    }
}

@Composable
private fun AltButton(app: App, alt: String) = corner(22.dp).let { shape ->
    Box(Modifier.heightIn(min = 44.dp).clip(shape).background(OnShade.copy(.1f)).border(1.dp, OnShade.copy(.5f), shape)
        .clickable(onClickLabel = "Read the description", role = Role.Button) { app.show { AltSheet(alt) } }.semantics(mergeDescendants = true) { contentDescription = "Picture description" }.padding(horizontal = 15.dp), Alignment.Center) {
        Label("ALT", Modifier.clearAndSetSemantics { }, 14, OnShade, FontWeight.Bold, 1)
    }
}

/** Says that somebody described the picture. A tap shows the words. */
@Composable
fun AltTag(app: App, alt: String, modifier: Modifier = Modifier) =
    Box(modifier.clickable(onClickLabel = "Read the description", role = Role.Button) { app.show { AltSheet(alt) } }.semantics(mergeDescendants = true) { contentDescription = "Picture description" }) { Tag("ALT", Modifier) }

@Composable
private fun AltSheet(alt: String) {
    SheetTitle("Description")
    Label(alt, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 15.5, colors.text, height = 24f)
}

@Composable
private fun PictureMenu(app: App, frame: Frame, post: Post?, full: () -> Unit) {
    val photo = originalPhoto(frame.url)
    val open = post != null && app.live?.feeds?.public(post) == true
    val original = photo?.takeIf { !frame.film && open && app.live?.feeds?.lends(post, setOf(frame.url)) == true }
    // Older phones let an app write to the shared pictures only with a permission this app does not ask for.
    if (original != null && android.os.Build.VERSION.SDK_INT >= 29) SheetRow("Save to this phone", Icons.Download) {
        app.hide()
        val may = app.lends(post!!, setOf(frame.url))
        app.scope.launch { app.tell(if (app.images.keep(frame.url, may)) "Saved to Pictures" else "Couldn’t save the picture") }
    }
    if (!frame.film && original == null) Label(if (post == null) "This picture isn’t part of a public post, so it can’t be saved or shared from here." else if (!open) "X doesn’t say that everyone may see this post, so its pictures can’t be saved or shared."
        else if (post.sensitive) "Pictures marked as sensitive can’t be saved or shared from here." else "X doesn’t say that this picture may be saved, so it can’t be saved or shared.", Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 13.5, colors.quiet)
    if (!frame.film && photo != null) SheetRow("Load full size", Icons.Full) { app.hide(); full() }
    if (original != null) {
        SheetRow("Copy picture", Icons.Copy) { app.hide(); app.sharePhoto(original, copy = true, app.lends(post!!, setOf(frame.url))) }
        SheetRow("Share picture", Icons.Share) { app.hide(); app.sharePhoto(original, copy = false, app.lends(post!!, setOf(frame.url))) }
    }
    if (frame.alt.isNotBlank()) SheetRow("Description", Icons.Info) { app.show { AltSheet(frame.alt) } }
    if (post != null) SheetRow("Open post", Icons.File) { app.hide(); app.post(post) }
}
