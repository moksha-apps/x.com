package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/** A video that plays on in a corner while the reader does something else. [from] is the list it came from. */
@Immutable
class Small(val clip: Clip, val from: Place?, val url: String) { val id get() = clip.id }

/** Ends the small window and the video in it. */
fun App.closeSmall() {
    if (small?.id == playback.current) playback.stop()
    small = null
}

@Composable
fun SmallHost(app: App, live: Live) {
    // While it leaves it still shows the last one.
    var last by remember { mutableStateOf(app.small) }
    app.small?.let { last = it }
    Box(Modifier.fillMaxSize().unreachable { app.covered }.imePadding().navigationBarsPadding().padding(end = 12.dp, bottom = NavHeight + 12.dp), Alignment.BottomEnd) {
        val here = app.small != null && !app.visits.top.alone
        Coming(here, Modifier.kept(app, here),
            enter = scaleIn(Motion.rise(), .6f, TransformOrigin(1f, 1f)) + fadeIn(Motion.quick()),
            exit = scaleOut(Motion.fall(), .8f, TransformOrigin(1f, 1f)) + fadeOut(Motion.fall())) {
            last?.let { SmallWindow(app, live, it) }
        }
    }
}

@Composable
private fun SmallWindow(app: App, live: Live, held: Small) {
    val playback = app.playback
    val scope = rememberCoroutineScope()
    val aside = remember(held) { Animatable(0f) }
    val active = playback.current == held.id
    val running = active && playback.going && !playback.failed
    val view = LocalView.current
    DisposableEffect(running) { view.keepScreenOn = running; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(playback.ended, live.account.open) {
        if (!playback.ended || !active || !app.appearance.follows || !live.account.open) return@LaunchedEffect
        val next = held.clip.next(live, held.from) ?: return@LaunchedEffect
        app.small = Small(next, held.from, next.media.video)
        playback.want(next.id, false)
    }
    val shape = corner(12.dp)
    fun full() = app.play(held.clip.post, held.clip.index, from = held.from)
    // A flick to either side sends it away. Its buttons go along, so nothing is heard from the first move on.
    Column((if (live.feeds.open(held.clip.post)) Modifier else Modifier.mine()).graphicsLayer { translationX = aside.value; alpha = 1f - (abs(aside.value) / size.width).coerceAtMost(1f) * .7f }
        .draggable(rememberDraggableState { by -> scope.launch { aside.snapTo(aside.value + by) } }, Orientation.Horizontal, onDragStarted = { playback.silence() }, onDragStopped = { speed ->
            val width = 204.dp.value * view.resources.displayMetrics.density
            if (app.touches.holds && (abs(aside.value) > width * .4f || abs(speed) > 1_600f)) {
                val way = if (abs(speed) > 1_600f) sign(speed) else sign(aside.value)
                aside.animateTo(way * width * 1.1f, Motion.settle(), speed)
                app.closeSmall()
            } else aside.animateTo(0f, Motion.settle(), speed)
        })
        .shadow(8.dp, shape).width(204.dp).clip(shape).background(Night).border(1.dp, OnShade.copy(.18f), shape)) {
        Box(Modifier.fillMaxWidth().height(114.dp).background(Color.Black).clickable(onClickLabel = "Open video", onClick = ::full).clipToBounds(), Alignment.Center) {
            Picture(held.clip.media.image, 600, Modifier.fillMaxSize(), label = held.clip.media.alt.ifEmpty { "Video" }, again = false)
            if (active) key(playback.turn) { Film(playback, held.id, held.url, Modifier.fillMaxSize().graphicsLayer { alpha = if (playback.drawn) 1f else 0f }) }
            if (active && playback.waiting && playback.going) Ring()
            if (active && playback.failed) Label("Can’t be played now", Modifier.background(Shade.copy(.88f), corner(4.dp)).padding(8.dp), 13, OnShade)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Tap(if (running) Icons.Pause else Icons.Play, if (running) "Pause" else "Play", tint = OnShade) {
                if (running) playback.pause()
                else if (active && !playback.failed) app.resume()
                else app.sure { if (app.small === held) playback.want(held.id, held.clip.short) }
            }
            Tap(Icons.Full, "Open video", tint = OnShade) { full() }
            Tap(Icons.Close, "Close video", tint = OnShade) { app.closeSmall() }
        }
    }
}
