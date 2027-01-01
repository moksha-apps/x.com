package applet

import android.view.accessibility.AccessibilityManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One video over the whole screen, muted until the reader turns its sound on. When it ends the next one of its list follows, if the reader wants that.
 * It grows out of [start], its place on the page below.
 */
@Stable
class PlayerScreen(first: Clip, private val from: Place?, private var start: Rect?, private val restoringFor: String? = null) : Screen {
    override val key = "play:${first.id}"
    override fun personal(feeds: Feeds?) = feeds?.open(clip.post) != true
    override val bare = true
    override val tall = true
    override val clear = true
    override val alone = true
    internal var clip by mutableStateOf(first)
        private set
    private var controls by mutableStateOf(true)
    /** Turned on its side by the button, whichever way the phone is held. */
    private var wide by mutableStateOf(false)
    /** The chosen size, or 0 for the one that suits the screen. */
    private var size by mutableIntStateOf(0)
    private val renewed = mutableSetOf<Place>()
    /** 0 is in its place on the page below and 1 fills the screen. */
    private val grown = Animatable(if (start == null) 1f else 0f)
    private var across = 0f

    override fun back(): Boolean = wide.also { wide = false }

    override fun close(live: Live) = renewed.forEach { live.feeds.forget(it.list) }

    private val post get() = clip.post
    private val own get() = Site.post(post.author.handle, post.id)
    override val place get() = if (clip.media.video.isEmpty()) own else null

    /** A restored Home tile can open the player in one tap. Only play the exact clip in the current public post. */
    @Composable
    private fun Restore(app: App, live: Live, place: Place) {
        val listing = remember(live, place) {
            renewed += place
            live.feeds.follow(place.list)
        }
        val row = remember(listing.rows) {
            listing.rows.singleOrNull { it.post?.id == post.id || it.kind == "gone" && it.key.endsWith("tweet-${post.id}") }
        }
        val fresh = row?.post
        val media = fresh?.media?.getOrNull(clip.index)
        val matching = fresh != null && media != null && media.video.startsWith(VIDEOS) &&
            fresh.author.id == post.author.id && !fresh.sensitive && !fresh.ad && live.feeds.open(fresh) &&
            media.type == clip.media.type && media.image == clip.media.image &&
            fresh.media.count { it.type == media.type && it.image == media.image } == 1 &&
            clip.now(live.feeds)?.video == media.video
        var expired by remember { mutableStateOf(false) }
        val failed = expired || listing.problem.isNotEmpty() || listing.known && !matching ||
            live.account.open && live.account.self?.id != restoringFor
        Overdue(app, !matching && !failed, 10_000) { expired = true }
        val ready = matching && !failed && facing(app) && app.ahead && app.visits.still && !app.covered &&
            live.account.open && live.account.self?.id == restoringFor
        LaunchedEffect(ready, fresh) {
            if (ready && fresh != null && app.faces(this@PlayerScreen) && app.live === live &&
                live.account.open && live.account.self?.id == restoringFor) clip = Clip(fresh, clip.index)
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(Night), contentAlignment = Alignment.Center) {
            if (live.feeds.open(post) && !failed) Picture(clip.media.image, constraints.maxWidth,
                Modifier.aspectRatio(clip.ratio), label = "Video", back = Color.Transparent, again = false)
            if (failed) Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Label("This video isn’t available here", size = 16, color = OnShade)
                Pill("View post") { app.swap(this@PlayerScreen, PostScreen(post.id, post.author.handle, null)) }
            } else Ring(Modifier, 40.dp)
            Tap(Icons.Close, "Close", Modifier.align(Alignment.TopStart).statusBarsPadding().displayCutoutPadding(), tint = OnShade) { app.back() }
        }
    }

    private fun media(live: Live) = (if (own in renewed) clip.now(live.feeds) else null) ?: clip.media

    private fun url(live: Live): String {
        val media = media(live)
        return (if (size == 0) media.films.lastOrNull { it.size <= 720 } else media.films.find { it.size == size })?.url ?: media.video
    }

    /** X gives a video's address only for a while, so trying again asks its page for a new one. */
    private suspend fun renew(app: App, live: Live) {
        val owner = live.account.self?.id ?: return
        val wanted = clip
        val place = own
        val before = live.feeds.post(post.id)
        fun current() = app.live === live && app.faces(this) && clip === wanted && live.account.self?.id == owner &&
            app.playback.current == wanted.id && app.playback.failed
        if (!current()) return
        renewed += place
        val listing = live.feeds.follow(place.list)
        val loaded = live.web.again(place, ::current)
        if (loaded == true) withTimeoutOrNull(8_000) {
            snapshotFlow {
                !current() || live.account.open && (live.feeds.post(wanted.post.id) !== before ||
                    listing.rows.any { it.kind == "gone" && it.key.endsWith("tweet-${wanted.post.id}") })
            }.first { it }
        }
        if (!current() || !live.account.open || !app.ahead || app.covered) return
        val fresh = live.feeds.post(wanted.post.id)
        if (loaded != true || fresh == null || fresh === before || fresh.sensitive != wanted.post.sensitive ||
            listing.rows.none { it.post?.id == fresh.id && it.post.author.id == fresh.author.id } ||
            listing.rows.any { it.kind == "gone" && it.key.endsWith("tweet-${fresh.id}") } ||
            wanted.now(live.feeds)?.video?.startsWith(VIDEOS) != true) {
            app.tell("Couldn’t refresh this video")
            return
        }
        app.playback.want(wanted.id, loops(app, live))
    }

    /** A short video plays again and again, unless another one follows it. */
    private fun loops(app: App, live: Live) = clip.gif || clip.short && (!app.appearance.follows || clip.next(live, from) == null)

    /** The video goes on in a corner of the page below. */
    private fun shrink(app: App, live: Live) {
        wide = false
        // Nothing else takes the sound to another place.
        if (app.playback.current == clip.id) app.playback.pass(heard = true)
        app.small = Small(clip, from, url(live))
        app.back()
    }

    @Composable
    override fun Draw(app: App, live: Live) = Themed(night) {
        val playback = app.playback
        val scope = rememberCoroutineScope()
        val media = clip.media
        val gif = clip.gif
        val active = playback.current == clip.id
        val leaving = app.visits.leaving === this
        val top = app.visits.top === this || leaving
        val view = LocalView.current
        LaunchedEffect(leaving) { if (!leaving) grown.animateTo(1f, Motion.page()) else if (start != null) grown.animateTo(0f, Motion.back()) }
        place?.let {
            Restore(app, live, it)
            return@Themed
        }
        // Under another page nothing starts by itself. Each video starts once, so what was stopped there stays so on the way back.
        val front = facing(app)
        var begun by remember { mutableStateOf<Clip?>(null) }
        LaunchedEffect(clip, front) {
            if (!front || begun === clip) return@LaunchedEffect
            begun = clip
            if (playback.current == clip.id) playback.repeat(loops(app, live))
            else playback.want(clip.id, loops(app, live))
        }
        LaunchedEffect(playback.ended, front) {
            if (!front || !playback.ended || playback.current != clip.id || !app.appearance.follows || !live.account.open) return@LaunchedEffect
            // It has no place on the page below to go back to.
            clip.next(live, from)?.let { start = null; size = 0; clip = it }
        }
        DisposableEffect(Unit) { onDispose { if (app.small == null && playback.current == clip.id) playback.stop() } }
        LaunchedEffect(top) { if (!top && app.small == null && playback.current == clip.id) playback.rest() }
        val running = active && playback.going && !playback.failed
        DisposableEffect(running) { view.keepScreenOn = running; onDispose { view.keepScreenOn = false } }
        val sideways = wide && top
        if (sideways) DisposableEffect(Unit) { app.turning.side(); onDispose { app.turning.back() } }
        val stream = media(live).stream
        val words by produceState(emptyList<Cue>(), stream) { value = if (stream.isEmpty()) emptyList() else captions(stream) }
        // Somebody who hears the screen needs the buttons to stay.
        val spoken = remember { app.context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
        var touched by remember { mutableIntStateOf(0) }
        LaunchedEffect(controls, running, playback.drawn, touched, app.sheet == null) {
            if (controls && running && playback.drawn && !spoken && app.sheet == null) { delay(3_500); controls = false }
        }
        fun turn() {
            touched++
            if (running) playback.pause() else if (active && !playback.failed) app.resume() else playback.want(clip.id, loops(app, live))
        }
        var drag by remember { mutableFloatStateOf(0f) }
        BoxWithConstraints(Modifier.fillMaxSize().drawBehind { drawRect(Night, alpha = (1f - abs(drag) / this.size.height * 1.4f).coerceIn(0f, 1f) * grown.value) }
            .draggable(rememberDraggableState { drag += it }, Orientation.Vertical, onDragStopped = { speed ->
                if (app.touches.holds && top && (abs(drag) > view.height * .12f || abs(speed) > 2_000f)) { wide = false; app.back() }
                else scope.launch { animate(drag, 0f, speed, Motion.settle()) { it, _ -> drag = it } }
            })
            .combinedClickable(remember { MutableInteractionSource() }, null, onClickLabel = if (controls) "Hide controls" else "Show controls",
                onLongClickLabel = "Video settings", onLongClick = { app.show { Settings(app, live, words.isNotEmpty()) } }) { controls = !controls }) {
            val flat = maxWidth > maxHeight
            if (flat && top) DisposableEffect(Unit) {
                val bars = WindowCompat.getInsetsController(app.context.window, view)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                bars.hide(WindowInsetsCompat.Type.systemBars())
                onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
            }
            // Turned on its side, the page below looks different and the video has no place to go back to.
            if (across != 0f && across != constraints.maxWidth.toFloat()) start = null
            across = constraints.maxWidth.toFloat()
            val middle = Offset(across / 2, constraints.maxHeight / 2f)
            val fit = Modifier.align(Alignment.Center).graphicsLayer {
                translationY = drag
                val place = start ?: return@graphicsLayer
                val away = 1f - grown.value
                val scale = maxOf(place.width / this.size.width, place.height / this.size.height)
                scaleX = 1f + (scale - 1f) * away
                scaleY = scaleX
                translationX = (place.center.x - middle.x) * away
                translationY = drag * grown.value + (place.center.y - middle.y) * away
            }.then(if (clip.ratio > maxWidth / maxHeight) Modifier.fillMaxWidth().aspectRatio(clip.ratio) else Modifier.fillMaxHeight().aspectRatio(clip.ratio, true))
            Picture(media.image, constraints.maxWidth, fit, label = media.alt.ifEmpty { if (gif) "GIF" else "Video" }, back = Color.Transparent, again = false)
            if (active) key(playback.turn) { Film(playback, clip.id, url(live), fit.graphicsLayer { alpha = if (playback.drawn) 1f else 0f }) }
            fun shown() = (1f - abs(drag) / view.height * 6f).coerceIn(0f, 1f) * grown.value
            val faint = Modifier.graphicsLayer { alpha = shown() }
            // Too faint to see, the controls aren't there at all. A second finger or a key could still press them otherwise.
            val faded by remember { derivedStateOf { shown() < .1f } }
            when {
                active && playback.failed -> if (!faded) Column(Modifier.align(Alignment.Center).then(faint).background(Shade.copy(.88f), corner(16.dp)).padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    var trying by remember { mutableStateOf(false) }
                    Label("This video can’t be played now", size = 16, color = OnShade, weight = FontWeight.Bold)
                    if (trying) Ring() else Pill("Try again") { trying = true; scope.launch { renew(app, live); trying = false } }
                }
                active && playback.waitingForSlot && playback.going -> Column(
                    Modifier.align(Alignment.Center).then(faint).background(Shade.copy(.88f), corner(16.dp)).padding(18.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally
                ) {
                    Ring()
                    Label("Waiting for earlier videos to close", size = 15, color = OnShade)
                    Pill("Pause") { turn() }
                }
                active && playback.waiting && playback.going -> Ring(Modifier.align(Alignment.Center), 40.dp)
                // On its side the button is in the row at the foot.
                !flat -> if (!faded) Coming(controls || !running, Modifier.align(Alignment.Center), enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
                    val shape = corner(32.dp)
                    Box(faint.size(64.dp).clip(shape).background(Shade.copy(.6f)).border(1.dp, OnShade.copy(.5f), shape).clickable(role = Role.Button) { turn() }, Alignment.Center) {
                        Icon(if (running) Icons.Pause else Icons.Play, OnShade, size = 30.dp, label = if (running) "Pause" else "Play")
                    }
                }
            }
            if (playback.captions && active && words.isNotEmpty())
                Spoken(playback, words, Modifier.align(Alignment.BottomCenter).then(faint).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = if (!controls) 24.dp else if (flat) 64.dp else 150.dp))
            // What can be heard can be silenced, so this button stays when the others go and the sound goes with it.
            val heard = active && !playback.muted
            LaunchedEffect(heard && faded) { if (heard && faded && app.small == null) playback.stop() }
            if (heard && !controls && !faded) Speaker(app, Modifier.align(Alignment.BottomEnd).then(faint).navigationBarsPadding().displayCutoutPadding().padding(4.dp).kept(app)) {}
            if (!faded) Coming(controls, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
                Box(Modifier.fillMaxSize().then(faint)) {
                    if (flat) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().shade().navigationBarsPadding().displayCutoutPadding().padding(horizontal = 12.dp, vertical = 6.dp).kept(app), verticalAlignment = Alignment.CenterVertically) {
                        Tap(if (running) Icons.Pause else Icons.Play, if (running) "Pause" else "Play", tint = OnShade) { turn() }
                        if (gif) Spacer(Modifier.weight(1f)) else {
                            Line(playback, clip.id, media.ms.toInt(), Modifier.weight(1f)) { touched++ }
                            Clock(playback, clip.id, media.ms.toInt(), Modifier.padding(start = 12.dp))
                            Speaker(app) { touched++ }
                        }
                        Tap(Icons.Close, "Leave full screen", tint = OnShade) { if (wide) wide = false else app.back() }
                    } else {
                        Row(Modifier.fillMaxWidth().shade(up = true).statusBarsPadding().displayCutoutPadding().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Tap(Icons.Close, "Close", tint = OnShade) { app.back() }
                            Spacer(Modifier.weight(1f))
                            if (words.isNotEmpty()) Tap(Icons.Captions, if (playback.captions) "Turn captions off" else "Turn captions on", tint = if (playback.captions) Gold else OnShade) { touched++; playback.captions = !playback.captions }
                            Tap(Icons.Settings, "Video settings", tint = OnShade) { app.show { Settings(app, live, words.isNotEmpty()) } }
                        }
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().shade().navigationBarsPadding().padding(top = 24.dp, bottom = 8.dp).kept(app)) {
                            Label(post.text.ifBlank { post.author.name }, Modifier.fillMaxWidth().clickable(onClickLabel = "Open post") { app.post(post) }.padding(horizontal = 16.dp, vertical = 4.dp), 14.5, OnShade, lines = 2)
                            if (!gif) Line(playback, clip.id, media.ms.toInt(), Modifier.padding(horizontal = 16.dp)) { touched++ }
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (!gif) Clock(playback, clip.id, media.ms.toInt())
                                Spacer(Modifier.weight(1f))
                                if (!gif) Speaker(app) { touched++ }
                                Tap(Icons.Minus, "Keep playing in a small window", tint = OnShade) { shrink(app, live) }
                                if (clip.ratio > 1f) Tap(Icons.Full, "Full screen", tint = OnShade) { touched++; wide = true }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Settings(app: App, live: Live, spoken: Boolean) {
        val playback = app.playback
        val films = media(live).films
        var part by remember { mutableStateOf("") }
        fun enter(name: String) { part = name; app.inner = { part = "" } }
        fun leave() { part = ""; app.inner = null }
        Swap(part) { shown ->
            Column {
                when (shown) {
                    "speed" -> {
                        SheetTitle("Speed")
                        for (it in PACES) Option(pace(it), it == playback.speed) { playback.quicken(it); leave() }
                    }
                    "quality" -> {
                        SheetTitle("Quality")
                        for (choice in listOf(0) + films.map { it.size }.reversed()) Option(quality(choice), choice == size) {
                            val before = url(live)
                            size = choice
                            if (url(live) != before) playback.swap(url(live))
                            leave()
                        }
                    }
                    "captions" -> {
                        SheetTitle("Captions")
                        for (on in listOf(false, true)) Option(if (on) "On" else "Off", on == playback.captions) { playback.captions = on; leave() }
                    }
                    else -> {
                        SheetTitle("Video")
                        if (!clip.gif) {
                            Choice("Speed", pace(playback.speed)) { enter("speed") }
                            if (films.size > 1) Choice("Quality", quality(size)) { enter("quality") }
                            if (spoken) Choice("Captions", if (playback.captions) "On" else "Off") { enter("captions") }
                            Switched("Play the next video", "", app.appearance.follows) { app.appearance.follow(it); playback.repeat(loops(app, live)) }
                        }
                        // Older phones let an app write to the shared videos only with a permission this app does not ask for.
                        if (Build.VERSION.SDK_INT >= 29 && clip.offers(live.feeds)) SheetRow("Save video", Icons.Download, detail = "When the author allows it") {
                            app.hide()
                            val file = clip.file(live.feeds) ?: return@SheetRow app.tell("Video not saved. X changed this post, so open it again.")
                            app.tell("Saving the video…")
                            val may = app.lends { clip.saves(it, file) }
                            app.scope.launch {
                                var sure = true
                                // The finished file stays hidden from other apps until the same person is proven once more.
                                val kept = keepVideo(app.context, file) { app.proven(may).also { sure = it } }
                                app.tell(if (kept) "Saved to Movies" else if (sure) "Couldn’t save the video" else "Video not saved. X couldn’t confirm that it’s allowed.")
                            }
                        }
                        val report = if (post.ad) "Report ad" else "Report post"
                        SheetRow("Report", Icons.Flag, colors.danger) { app.website(post, report, report) }
                    }
                }
            }
        }
    }

    @Composable
    private fun Choice(name: String, value: String, open: () -> Unit) = SheetRow(name, end = {
        Row(verticalAlignment = Alignment.CenterVertically) { Label(value, Modifier.padding(end = 6.dp), 13.5, colors.quiet); Icon(Icons.Right, colors.quiet, size = 16.dp) }
    }, action = open)
}

@Composable
private fun Speaker(app: App, modifier: Modifier = Modifier, press: () -> Unit) {
    val muted = !app.playback.sounds
    Tap(if (muted) Icons.SoundOff else Icons.SoundOn, if (muted) "Turn sound on" else "Turn sound off", modifier, OnShade) { press(); app.speaker() }
}

private val Gold = Color(0xffecc6a0)
private val PACES = listOf(.5f, 1f, 1.25f, 1.5f, 2f)
private fun pace(speed: Float) = if (speed == 1f) "Normal" else "${if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()}×"
private fun quality(size: Int) = if (size == 0) "Automatic" else "${size}p"

/** What is being said now. */
@Composable
private fun Spoken(playback: Playback, words: List<Cue>, modifier: Modifier) {
    val at by moment(playback)
    val now by remember(words) { derivedStateOf { words.lastOrNull { at in it.from..it.to }?.text.orEmpty() } }
    if (now.isNotEmpty()) Label(now, modifier.background(Shade.copy(.88f), corner(6.dp)).padding(horizontal = 10.dp, vertical = 5.dp), 16, OnShade, FontWeight.Medium, align = TextAlign.Center)
}

/** Asks where the video is a few times a second, only while its line or its time is on screen. */
@Composable
private fun moment(playback: Playback): State<Int> {
    LaunchedEffect(playback.going, playback.current) { while (true) { playback.look(); delay(if (playback.going) 200 else 400) } }
    return remember(playback) { derivedStateOf { playback.at } }
}

@Composable
private fun Clock(playback: Playback, id: String, ms: Int, modifier: Modifier = Modifier) {
    val at by moment(playback)
    val whole = if (playback.current == id && playback.length > 0) playback.length else ms
    val seconds by remember { derivedStateOf { at / 1000 } }
    Label("${length(seconds * 1000L)} / ${length(whole.toLong())}", modifier.semantics { contentDescription = "$seconds of ${whole / 1000} seconds" }, 13.5, OnShade, lines = 1)
}

/** How far the video is. A drag along it moves the video when the finger lifts. */
@Composable
private fun Line(playback: Playback, id: String, ms: Int, modifier: Modifier = Modifier, touch: () -> Unit) {
    val at by moment(playback)
    var held by remember { mutableFloatStateOf(-1f) }
    var width by remember { mutableIntStateOf(1) }
    val whole = (if (playback.current == id && playback.length > 0) playback.length else ms).coerceAtLeast(1)
    val grip = animateFloatAsState(if (held >= 0f) 1f else 0f, Motion.press(), label = "grip")
    fun go(part: Float) { playback.seek((part * whole).toInt()); touch() }
    Box(modifier.fillMaxWidth().height(36.dp).onSizeChanged { width = it.width }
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
            val grow = size.height * .06f * grip.value
            val high = 4.dp.toPx() + grow
            val round = CornerRadius(2.dp.toPx())
            val top = (size.height - high) / 2
            drawRoundRect(OnShade.copy(.25f), Offset(0f, top), Size(size.width, high), round)
            drawRoundRect(Gold, Offset(0f, top), Size(size.width * part, high), round)
            val knob = Size(12.dp.toPx() + grow, 14.dp.toPx() + grow * 2)
            drawRoundRect(OnShade, Offset((size.width - knob.width) * part, (size.height - knob.height) / 2), knob, round)
        }) {
        if (held >= 0f) Label(length((held * whole).toLong()), Modifier.align(Alignment.TopCenter).offset(y = (-22).dp), 15, OnShade, FontWeight.Bold, align = TextAlign.Center)
    }
}
