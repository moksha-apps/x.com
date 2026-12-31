package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// The applet's own settings. They are kept on this phone.

class AppearanceScreen : Screen {
    override val heading get() = "Theme"
    override val key = "settings:appearance"
    override val address = Place("/settings/display")
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Theme", scroll) {
        val chosen = app.appearance.look
        Label("The theme is for every X account on this phone. It doesn’t change x.com.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), 14, colors.quiet)
        Column(Modifier.selectableGroup().padding(horizontal = 10.dp)) {
            for (look in Look.entries) Preview(look, app.appearance.palette(look), chosen == look, live.account.self, Modifier.fillMaxWidth()) { app.appearance.choose(look) }
        }
    }
}

/** A small piece of the timeline in one theme. */
@Composable
private fun Preview(look: Look, palette: Palette, chosen: Boolean, self: Self?, modifier: Modifier, choose: () -> Unit) {
    val edge = if (chosen) colors.accent else colors.line
    val shape = corner(14.dp)
    Column(modifier.padding(6.dp).clip(shape).selectable(chosen, role = Role.RadioButton, onClick = choose).semantics { contentDescription = look.label }, horizontalAlignment = Alignment.CenterHorizontally) {
        Themed(palette) {
            Column(Modifier.fillMaxWidth().border(if (chosen) 2.dp else 1.dp, edge, shape).background(colors.page, shape).padding(12.dp).clearAndSetSemantics { }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(self?.avatar.orEmpty(), 28.dp)
                    Column(Modifier.padding(start = 8.dp)) {
                        Label(self?.name.orEmpty(), size = 13, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                        Label("@${self?.handle.orEmpty()}", size = 12, color = colors.quiet, lines = 1)
                    }
                }
                Label("What a post looks like.", Modifier.padding(top = 8.dp), 13, lines = 2)
                Label("#moksha", size = 13, color = colors.link, lines = 1)
                Row(Modifier.padding(top = 10.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Icon(Icons.Reply, colors.quiet, size = 15.dp)
                    Icon(Icons.Repost, colors.repost, size = 15.dp)
                    Icon(Icons.HeartFill, colors.like, size = 15.dp)
                    Box(Modifier.background(colors.action, corner(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) { Label("Post", size = 12, color = colors.onAction, weight = FontWeight.Bold, lines = 1) }
                }
            }
        }
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (chosen) Icon(Icons.Check, colors.accent, Modifier.padding(end = 6.dp), 16.dp)
            Label(look.label, size = 14, color = colors.strong, weight = if (chosen) FontWeight.Bold else FontWeight.Medium, lines = 1)
        }
    }
}

class AccessibilityScreen : Screen {
    override val key = "settings:accessibility"
    override val address = Place("/settings/accessibility")
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Accessibility and display", scroll) {
        val appearance = app.appearance
        Sample(live.account.self)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Label("Text size", size = 15, color = colors.strong, weight = FontWeight.Medium)
            Label(TEXT_NAMES[appearance.text], size = 13.5, color = colors.quiet)
        }
        Sizes(appearance.text, appearance::size)
        Divider()
        Line("Theme", value = appearance.look.label) { app.open(AppearanceScreen()) }
        Divider()
        Switched("Reduce motion", "Pages, tabs and buttons change without moving", Motion.reduced, change = appearance::calm)
        Line("Play videos by themselves", value = appearance.autoplay.label) { app.show { AutoplaySheet(app) } }
        Divider()
        Switched("Stronger contrast", "Small text and lines stand out more", appearance.clear, change = appearance::clear)
        Switched("Remind me to describe pictures", "When you go to add photos to a post", appearance.describes, change = appearance::describe)
        Line("Contrast on x.com", detail = "Changes X’s own pages", out = true) { app.reveal(address, "Accessibility") }
        Divider()
        Line("Data saver", detail = "Kept by X for your account", out = true) { app.reveal(Place("/settings/data"), "Data usage") }
        Divider()
    }
}

@Composable
private fun AutoplaySheet(app: App) {
    SheetTitle("Play videos by themselves")
    Column(Modifier.selectableGroup()) { for (each in Autoplay.entries) Option(each.label, app.appearance.autoplay == each) { app.appearance.play(each); app.hide() } }
}

/** A post as the timeline would draw it, to judge the size of its text by. */
@Composable
private fun Sample(self: Self?) = Row(Modifier.padding(16.dp).fillMaxWidth().border(1.dp, colors.line, corner(14.dp)).padding(14.dp), Arrangement.spacedBy(10.dp)) {
    Avatar(self?.avatar.orEmpty(), 40.dp)
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(self?.name.orEmpty(), Modifier.weight(1f, false), 15, colors.strong, FontWeight.Bold, 1)
            Label("  @${self?.handle.orEmpty()} · 4h", Modifier.weight(1f, false), 13.5, colors.quiet, lines = 1)
        }
        Label("This is how posts will look. Pick a size you can read without trying.", Modifier.padding(top = 2.dp), 15.5, height = 23.25f)
    }
}

/** Stops from small to large. The mark follows the finger and rests on the nearest one. */
@Composable
private fun Sizes(at: Int, choose: (Int) -> Unit) {
    val pick by rememberUpdatedState(choose)
    val now by rememberUpdatedState(at)
    val (full, rest) = colors.accent to colors.soft
    val round = !colors.sharp
    val last = TEXT.lastIndex
    val scope = rememberCoroutineScope()
    val feel = LocalHapticFeedback.current
    val spot = remember { Animatable(at.toFloat()) }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(at, held) { if (!held) spot.animateTo(at.toFloat(), Motion.settle()) }
    Spacer(Modifier.padding(horizontal = 32.dp).fillMaxWidth().height(56.dp).semantics {
        contentDescription = "Text size"
        stateDescription = TEXT_NAMES[at]
        progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..last.toFloat(), last - 1)
        setProgress { to -> pick(to.roundToInt().coerceIn(0, last)); true }
    }.pointerInput(Unit) {
        fun set(x: Float) {
            val to = (x / size.width * last).coerceIn(0f, last.toFloat())
            scope.launch { spot.snapTo(to) }
            val next = to.roundToInt()
            if (next != now) { feel.performHapticFeedback(HapticFeedbackType.SegmentTick); pick(next) }
        }
        awaitEachGesture {
            val down = awaitFirstDown()
            held = true
            set(down.position.x)
            horizontalDrag(down.id) { set(it.position.x); it.consume() }
            held = false
        }
    }.drawBehind {
        val middle = size.height / 2
        val x = size.width * spot.value / last
        drawLine(rest, Offset(0f, middle), Offset(size.width, middle), 4.dp.toPx())
        drawLine(full, Offset(0f, middle), Offset(x, middle), 4.dp.toPx())
        for (index in 0..last) { val stop = size.width * index / last; drawCircle(if (stop <= x) full else rest, 3.5.dp.toPx(), Offset(stop, middle)) }
        val thumb = Size(16.dp.toPx(), 20.dp.toPx())
        drawRoundRect(full, Offset(x - thumb.width / 2, middle - thumb.height / 2), thumb, CornerRadius(if (round) 8.dp.toPx() else 3.dp.toPx()))
    })
}
