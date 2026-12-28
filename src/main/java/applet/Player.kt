package applet

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One video of a post over the whole screen, with sound. It never goes on to another video by itself. */
@Stable
class PlayerScreen(private val post: Post, private val index: Int, private val from: Place?) : Screen {
    private val id = "${post.id}/$index"
    override val key = "play:$id"
    override val bare = true
    override val tall = true
    override val clear = true
    private var controls by mutableStateOf(true)
    /** Turned on its side by the button, whichever way the phone is held. */
    private var wide by mutableStateOf(false)
    /** The chosen size, or 0 for the one that suits the screen. */
    private var size by mutableIntStateOf(0)
    private var renewed = false

    override fun back(): Boolean = wide.also { wide = false }

    override fun close(live: Live) { if (renewed) live.feeds.forget(Site.post(post.author.handle, post.id).list) }

    private fun media(live: Live) = (if (renewed) live.feeds.post(post.id) else null)?.media?.getOrNull(index) ?: post.media[index]

    private fun url(live: Live): String {
        val media = media(live)
        return (if (size == 0) media.films.lastOrNull { it.size <= 720 } else media.films.find { it.size == size })?.url ?: media.video
    }

    /** X gives a video's address only for a while, so trying again asks its page for a new one. */
    private suspend fun renew(live: Live, playback: Playback) {
        val place = Site.post(post.author.handle, post.id)
        renewed = true
        live.feeds.follow(place.list)
        live.web.again(place)
        delay(300)
        playback.want(id, loops)
    }

    private val loops = post.media[index].let { it.type == "gif" || it.ms in 1..60_000 }

    @Composable
    override fun Draw(app: App, live: Live) = Themed(Black) {
        val playback = app.playback
        val scope = rememberCoroutineScope()
        val media = post.media[index]
        val gif = media.type == "gif"
        val active = playback.current == id
        val top = app.visits.top === this || app.visits.leaving === this
        val view = LocalView.current
        LaunchedEffect(Unit) { if (playback.current != id) { if (!gif) playback.sound(true); playback.want(id, loops) } }
        DisposableEffect(Unit) { onDispose { if (playback.current == id) playback.stop(); playback.sound(false) } }
        LaunchedEffect(top) { if (!top && playback.current == id) playback.pause() }
        val running = active && playback.going && !playback.failed
        DisposableEffect(running) { view.keepScreenOn = running; onDispose { view.keepScreenOn = false } }
        val sideways = wide && top
        DisposableEffect(sideways) {
            val activity = app.context as Activity
            if (sideways) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
        // Somebody who hears the screen needs the buttons to stay.
        val spoken = remember { app.context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled }
        var touched by remember { mutableIntStateOf(0) }
        LaunchedEffect(controls, running, playback.drawn, touched, app.sheet == null) {
            if (controls && running && playback.drawn && !spoken && app.sheet == null) { delay(3_500); controls = false }
        }
        var drag by remember { mutableFloatStateOf(0f) }
        BoxWithConstraints(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = (1f - abs(drag) / this.size.height * 1.4f).coerceIn(0f, 1f)) }
            .draggable(rememberDraggableState { drag += it }, Orientation.Vertical, onDragStopped = { speed ->
                if (abs(drag) > view.height * .12f || abs(speed) > 2_000f) { wide = false; app.back() } else scope.launch { animate(drag, 0f, animationSpec = Motion.fall()) { it, _ -> drag = it } }
            })
            .combinedClickable(remember { MutableInteractionSource() }, null, onClickLabel = if (controls) "Hide controls" else "Show controls",
                onLongClickLabel = "Video options", onLongClick = { app.show { VideoMenu(app, live) } }) { controls = !controls }) {
            val flat = maxWidth > maxHeight
            DisposableEffect(flat && top) {
                val bars = WindowCompat.getInsetsController((app.context as Activity).window, view)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (flat && top) bars.hide(WindowInsetsCompat.Type.systemBars())
                onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
            }
            val ratio = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height else 16 / 9f
            val fit = Modifier.align(Alignment.Center).graphicsLayer { translationY = drag }
                .then(if (ratio > maxWidth / maxHeight) Modifier.fillMaxWidth().aspectRatio(ratio) else Modifier.fillMaxHeight().aspectRatio(ratio, true))
            Picture(media.image, constraints.maxWidth, fit, label = media.alt.ifEmpty { if (gif) "GIF" else "Video" }, back = Color.Transparent)
            if (active) key(playback.turn) { Film(playback, id, url(live), fit.graphicsLayer { alpha = if (playback.drawn) 1f else 0f }) }
            when {
                active && playback.failed -> Column(Modifier.align(Alignment.Center).background(Color.Black.copy(.7f), RoundedCornerShape(16.dp)).padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    var trying by remember { mutableStateOf(false) }
                    Label("This video can’t be played now", size = 16, color = colors.strong, weight = FontWeight.Bold)
                    if (trying) Ring() else Pill("Try again") { trying = true; scope.launch { renew(live, playback); trying = false } }
                }
                active && playback.waiting && playback.going -> Ring(Modifier.align(Alignment.Center), 40.dp)
                !running -> Box(Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(colors.accent).clickable(role = Role.Button) { if (active) playback.play() else playback.want(id, loops) }, Alignment.Center) {
                    Icon(Icons.Play, Color.White, size = 28.dp, label = "Play")
                }
            }
            AnimatedVisibility(controls, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - abs(drag) / this.size.height * 6f).coerceIn(0f, 1f) }) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().displayCutoutPadding().padding(4.dp), Arrangement.SpaceBetween) {
                        Over(Icons.Back, "Back") { wide = false; app.back() }
                        Over(Icons.More, "Video options") { app.show { VideoMenu(app, live) } }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().shade().navigationBarsPadding().padding(top = 24.dp)) {
                        // On its side there is only room for the video and its own controls.
                        if (!flat) Credits(app, live, post, from ?: Site.post(post.author.handle, post.id), Modifier)
                        if (!gif) Line(playback, id, media.ms.toInt()) { touched++ }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Tap(if (running) Icons.Pause else Icons.Play, if (running) "Pause" else "Play", tint = Color.White) {
                                touched++
                                if (running) playback.pause() else if (active && !playback.failed) playback.play() else playback.want(id, loops)
                            }
                            if (!gif) Left(playback, id, media.ms.toInt())
                            Spacer(Modifier.weight(1f))
                            if (!gif) {
                                Box(Modifier.size(56.dp, 48.dp).clickable(role = Role.Button) { touched++; playback.quicken(PACES[(PACES.indexOf(playback.speed) + 1) % PACES.size]) }
                                    .clearAndSetSemantics { contentDescription = "Speed, ${pace(playback.speed)}"; role = Role.Button }, Alignment.Center) { Label(pace(playback.speed), size = 15, color = Color.White, weight = FontWeight.Bold) }
                                Tap(if (playback.muted) Icons.SoundOff else Icons.SoundOn, if (playback.muted) "Turn sound on" else "Turn sound off", tint = Color.White, size = 20.dp) { touched++; playback.sound() }
                            }
                            if (ratio > 1f) Tap(if (wide) Icons.Shrink else Icons.Full, if (wide) "Leave full screen" else "Full screen", tint = Color.White, size = 22.dp) { touched++; wide = !wide; if (wide) controls = false }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun VideoMenu(app: App, live: Live) {
        val playback = app.playback
        val films = media(live).films
        var sizes by remember { mutableStateOf(false) }
        if (sizes) {
            SheetTitle("Quality")
            for (choice in listOf(0) + films.map { it.size }.reversed()) Option(if (choice == 0) "Auto" else "${choice}p", choice == size) {
                app.hide()
                val before = url(live)
                size = choice
                if (url(live) != before) playback.swap(url(live))
            }
            return
        }
        if (post.media[index].type == "video") {
            SheetTitle("Speed")
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(CircleShape).background(colors.field).padding(3.dp).selectableGroupOf()) {
                for (it in listOf(.5f) + PACES) Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape).background(if (it == playback.speed) colors.strong else Color.Transparent)
                    .clickable(role = Role.RadioButton) { playback.quicken(it) }.semantics { selected = it == playback.speed }, Alignment.Center) {
                    Label(pace(it), size = 15, color = if (it == playback.speed) colors.page else colors.strong, weight = FontWeight.Bold)
                }
            }
            if (films.size > 1) SheetRow(if (size == 0) "Quality: Auto" else "Quality: ${size}p", Icons.Settings) { sizes = true }
        }
        SheetRow("Share post", Icons.Share) { app.sharing(post, Site.post(post.author.handle, post.id)) }
        SheetRow("Open post", Icons.File) { app.hide(); app.post(post) }
        SheetRow("Open on X", Icons.Globe) { app.reveal(Site.post(post.author.handle, post.id), "Post") }
    }
}

private fun Modifier.selectableGroupOf() = semantics { selectableGroup() }

private val PACES = listOf(1f, 1.25f, 1.5f, 2f)
private fun pace(speed: Float) = "${if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()}x"

/** Asks where the video is a few times a second, only while its line or its time is on screen. */
@Composable
private fun moment(playback: Playback): State<Int> = produceState(playback.at, playback.going, playback.current) {
    while (true) { value = playback.at; delay(if (playback.going) 200 else 400) }
}

@Composable
private fun Left(playback: Playback, id: String, ms: Int) {
    val at by moment(playback)
    val whole = if (playback.current == id && playback.length > 0) playback.length else ms
    val left by remember(whole) { derivedStateOf { (whole - at).coerceAtLeast(0) / 1000 } }
    Label("-${left / 60}:${"%02d".format(left % 60)}", Modifier.widthIn(min = 56.dp).clearAndSetSemantics { contentDescription = "$left seconds left" }, 15, Color.White, FontWeight.Medium)
}

/** How far the video is. A drag along it moves the video when the finger lifts. */
@Composable
private fun Line(playback: Playback, id: String, ms: Int, touch: () -> Unit) {
    val at by moment(playback)
    var held by remember { mutableFloatStateOf(-1f) }
    var width by remember { mutableIntStateOf(1) }
    val whole = (if (playback.current == id && playback.length > 0) playback.length else ms).coerceAtLeast(1)
    fun go(part: Float) { playback.seek((part * whole).toInt()); touch() }
    Box(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 12.dp).onSizeChanged { width = it.width }
        .pointerInput(whole) { detectTapGestures { go(it.x / width) } }
        .pointerInput(whole) {
            detectHorizontalDragGestures({ held = (it.x / width).coerceIn(0f, 1f); touch() }, { go(held); held = -1f }, { held = -1f }) { change, by ->
                change.consume()
                held = (held + by / width).coerceIn(0f, 1f)
            }
        }
        .semantics {
            contentDescription = "Position in the video"
            progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat() / whole, 0f..1f)
            setProgress { go(it); true }
        }
        .drawBehind {
            val part = (if (held >= 0f) held else at.toFloat() / whole).coerceIn(0f, 1f)
            val thick = if (held >= 0f) 5.dp.toPx() else 3.dp.toPx()
            val middle = size.height / 2
            drawLine(Color.White.copy(.35f), Offset(0f, middle), Offset(size.width, middle), thick, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(Color.White, Offset(0f, middle), Offset(size.width * part, middle), thick, androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(Color.White, if (held >= 0f) 8.dp.toPx() else 5.dp.toPx(), Offset(size.width * part, middle))
        }) {
        if (held >= 0f) Label(length((held * whole).toLong()), Modifier.align(Alignment.TopCenter).offset(y = (-22).dp), 15, Color.White, FontWeight.Bold, align = TextAlign.Center)
    }
}
