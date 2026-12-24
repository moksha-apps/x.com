package applet

import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What X tells about where an account comes from. */
@Stable
class AboutScreen(private val handle: String, private val own: Boolean) : Screen {
    private val name = handle.lowercase()
    override val key = "about:$name"
    override val place = Site.profile(handle, "/about")

    override fun close(live: Live) = live.feeds.drop(key)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, if (own) "About your account" else "About this account")
        val info = remember(live, live.account.self?.id) { live.feeds.info(key) }
        val author = remember(info.value) { info.value?.let { Read.author(it.getJSONObject("author")) } } ?: remember(live) { live.feeds.person(handle) }
        val scope = rememberCoroutineScope()
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = BarHeight).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(author?.avatar.orEmpty(), 96.dp, Modifier.padding(top = 28.dp), author?.square == true, 80.dp)
            Row(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(author?.name ?: "@$handle", Modifier.weight(1f, false).semantics { heading() }, 17, colors.strong, FontWeight.Bold, 2)
                if (author != null) Seals(author)
            }
            Label("@${author?.handle ?: handle}", size = 15, color = colors.quiet)
            Spacer(Modifier.height(40.dp))
            val facts = info.value
            when {
                facts != null -> {
                    fun month(key: String) = facts.optLong(key).let { if (it > 0) date("MMMMyyyy", it) else "" }
                    Line(Icons.Calendar, "Date joined", month("joined"))
                    Line(Icons.Location, "Account based in", facts.optString("based"), if (facts.optBoolean("exact", true)) "" else "X says this may not be accurate")
                    val changes = facts.optInt("changes")
                    if (changes > 0) Line(Icons.Edit, "$changes username ${if (changes == 1) "change" else "changes"}", month("changed").let { if (it.isEmpty()) "" else "Last on $it" })
                    if (month("since").isNotEmpty()) Line(Icons.SealLine, "Verified", "Since ${month("since")}")
                    val affiliate = facts.optString("affiliate")
                    if (affiliate.isNotEmpty()) Line(Icons.Work, "Affiliated with", "@$affiliate") { app.person(affiliate) }
                    Line(Icons.Globe, "Connected via", facts.optString("source"))
                }
                late -> Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { late = false; scope.launch { live.web.again(place) } }
                else -> Ring(Modifier.padding(top = 24.dp))
            }
        }
    }
}

@Composable
private fun Line(glyph: Glyph, title: String, value: String, note: String = "", open: (() -> Unit)? = null) {
    if (value.isEmpty()) return
    Row(Modifier.fillMaxWidth().then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open)).semantics(mergeDescendants = true) { }.heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, colors.strong, size = 22.dp)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Label(title, size = 16, color = colors.strong)
            Label(value, Modifier.padding(top = 1.dp), 14, if (open == null) colors.quiet else colors.link)
            if (note.isNotEmpty()) Label(note, size = 13, color = colors.quiet)
        }
    }
}

/** One picture over the whole screen. Two fingers or two taps bring it nearer, and dragging it down puts it away. */
@Stable
class PictureScreen(private val url: String, private val label: String, private val ratio: Float) : Screen {
    override val key = "picture:$url"
    override val bare = true
    override val tall = true
    override val clear = true

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        var zoom by remember { mutableFloatStateOf(1f) }
        var shift by remember { mutableStateOf(Offset.Zero) }
        var controls by remember { mutableStateOf(true) }
        BoxWithConstraints(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = if (zoom > 1f) 1f else (1f - abs(shift.y) / size.height * 1.4f).coerceIn(0f, 1f)) }) {
            val wide = constraints.maxWidth.toFloat()
            val high = constraints.maxHeight.toFloat()
            /** The picture never leaves the screen further than its own edge. */
            fun held(at: Offset, zoom: Float): Offset {
                val x = ((wide * zoom - wide) / 2).coerceAtLeast(0f)
                val y = ((wide / ratio * zoom - high) / 2).coerceAtLeast(0f)
                return Offset(at.x.coerceIn(-x, x), at.y.coerceIn(-y, y))
            }
            /** Zooms so that what is under [point] stays there. */
            fun around(point: Offset, from: Float, to: Float, at: Offset): Offset {
                val middle = Offset(wide / 2, high / 2)
                return (at - (point - middle)) * (to / from) + (point - middle)
            }
            suspend fun glide(toZoom: Float, to: Offset) {
                val from = shift
                val fromZoom = zoom
                animate(0f, 1f, animationSpec = Motion.rise()) { part, _ -> zoom = fromZoom + (toZoom - fromZoom) * part; shift = from + (to - from) * part }
            }
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onTap = { controls = !controls }, onDoubleTap = { point ->
                    val to = if (zoom > 1f) 1f else 2f
                    scope.launch { glide(to, if (to == 1f) Offset.Zero else held(around(point, zoom, to, shift), to)) }
                })
            }.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(false)
                    var moved = false
                    var travel = Offset.Zero
                    val speed = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    do {
                        val event = awaitPointerEvent()
                        val pan = event.calculatePan()
                        val grow = event.calculateZoom()
                        travel += pan
                        event.changes.firstOrNull()?.let { speed.addPosition(it.uptimeMillis, travel) }
                        if (!moved && (event.changes.size > 1 || travel.getDistance() > viewConfiguration.touchSlop)) moved = true
                        if (moved) {
                            val next = (zoom * grow).coerceIn(1f, 5f)
                            shift = when {
                                next > 1f -> held(around(event.calculateCentroid().takeIf { it != Offset.Unspecified } ?: Offset(wide / 2, high / 2), zoom, next, shift) + pan, next)
                                else -> Offset(0f, shift.y + pan.y)
                            }
                            zoom = next
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (moved && zoom == 1f) {
                        if (abs(shift.y) > high * .12f || abs(speed.calculateVelocity().y) > 2_000f) app.back() else scope.launch { glide(1f, Offset.Zero) }
                    }
                }
            }, Alignment.Center) {
                Picture(url, (wide * 1.5f).toInt(), Modifier.fillMaxWidth().aspectRatio(ratio).graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y }, label = label, back = Color.Transparent)
            }
            androidx.compose.animation.AnimatedVisibility(controls, Modifier.statusBarsPadding().padding(4.dp), enter = androidx.compose.animation.fadeIn(Motion.quick()), exit = androidx.compose.animation.fadeOut(Motion.quick())) {
                Over(Icons.Back, "Back") { app.back() }
            }
        }
    }
}
