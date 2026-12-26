package applet

import computer.nirvana.moksha.runtime.DebugControls
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// The applet's own settings. They are kept on this phone.

class AppearanceScreen : Screen {
    override val key = "settings:appearance"
    override val address = Place("/settings/display")
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Appearance", scroll) {
        val chosen = app.appearance.look
        Label("Choose how this app looks. The theme is for every X account on this phone, and does not change x.com.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet)
        for (pair in Look.entries.drop(1).chunked(2)) Row(Modifier.padding(horizontal = 10.dp).selectableGroup()) {
            for (look in pair) Preview(look, chosen == look, live.account.self, Modifier.weight(1f)) { app.appearance.choose(look) }
        }
        Spacer(Modifier.height(8.dp))
        Option(Look.SYSTEM.label, chosen == Look.SYSTEM) { app.appearance.choose(Look.SYSTEM) }
        Label("White by day and Black when this phone is in dark mode.", Modifier.padding(horizontal = 24.dp), 14, colors.quiet)
    }
}

/** A small piece of the timeline in one theme. */
@Composable
private fun Preview(look: Look, chosen: Boolean, self: Self?, modifier: Modifier, choose: () -> Unit) {
    val edge = if (chosen) colors.accent else colors.line
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.padding(6.dp).clip(shape).selectable(chosen, role = Role.RadioButton, onClick = choose).semantics { contentDescription = look.label }, horizontalAlignment = Alignment.CenterHorizontally) {
        Themed(look.palette(false)) {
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
                    Box(Modifier.background(colors.action, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp)) { Label("Post", size = 12, color = colors.onAction, weight = FontWeight.Bold, lines = 1) }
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
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Accessibility", scroll) {
        val appearance = app.appearance
        Heading("Font size")
        Sample(live.account.self)
        Sizes(appearance.text, appearance::size)
        Divider()
        Switched("Reduce motion", "Pages, tabs and buttons change without moving.", Motion.calm, appearance::calm)
        SettingRow("Video autoplay", value = appearance.autoplay.label) { app.show { AutoplaySheet(app) } }
        Divider()
        SettingRow("App shortcuts") { DebugControls.showSettings(app.context) }
        SettingRow("More accessibility settings", detail = "Contrast and image description reminders, on X") { app.reveal(address, "Accessibility") }
    }
}

@Composable
private fun Heading(text: String) = Label(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp).semantics { heading() }, 20, colors.strong, FontWeight.Bold)

@Composable
private fun AutoplaySheet(app: App) {
    SheetTitle("Video autoplay")
    Label("When videos in your timeline start by themselves. A tap always plays one.", Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp), 14, colors.quiet)
    for (each in Autoplay.entries) Option(each.label, app.appearance.autoplay == each) { app.appearance.play(each); app.hide() }
}

/** A post as the timeline would draw it, to judge the size of its text by. */
@Composable
private fun Sample(self: Self?) = Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().border(1.dp, colors.line, RoundedCornerShape(14.dp)).padding(12.dp)) {
    Avatar(self?.avatar.orEmpty(), 40.dp)
    Column(Modifier.padding(start = 8.dp)) {
        Row {
            Label(self?.name.orEmpty(), Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
            Label(" @${self?.handle.orEmpty()} · 1m", size = 16, color = colors.quiet, lines = 1)
        }
        Label("This is how large the words of a post will be. It works together with the text size of your phone.", Modifier.padding(top = 2.dp), 16, height = 21f)
    }
}

/** Five stops from small to large. */
@Composable
private fun Sizes(at: Int, choose: (Int) -> Unit) = Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val pick by rememberUpdatedState(choose)
    val now by rememberUpdatedState(at)
    val (full, rest) = colors.accent to colors.line
    val last = TEXT.lastIndex
    Label("Aa", size = 13, color = colors.quiet)
    Spacer(Modifier.padding(horizontal = 8.dp).weight(1f).height(48.dp).semantics {
        contentDescription = "Font size"
        stateDescription = "${at + 1} of ${last + 1}"
        progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..last.toFloat(), last - 1)
        setProgress { to -> pick(to.roundToInt().coerceIn(0, last)); true }
    }.pointerInput(Unit) {
        fun set(x: Float) { val next = ((x - 12.dp.toPx()) / (size.width - 24.dp.toPx()) * last).roundToInt().coerceIn(0, last); if (next != now) pick(next) }
        awaitEachGesture {
            val down = awaitFirstDown()
            set(down.position.x)
            horizontalDrag(down.id) { set(it.position.x); it.consume() }
        }
    }.drawBehind {
        val edge = 12.dp.toPx()
        val step = (size.width - 2 * edge) / last
        fun spot(index: Int) = Offset(edge + step * index, size.height / 2)
        drawLine(rest, spot(0), spot(last), 4.dp.toPx())
        drawLine(full, spot(0), spot(at), 4.dp.toPx())
        for (index in 0..last) drawCircle(if (index <= at) full else rest, 6.dp.toPx(), spot(index))
        drawCircle(full, 10.dp.toPx(), spot(at))
    })
    Label("Aa", size = 20, color = colors.quiet)
}

/** A choice that is on or off, and what it does. */
@Composable
fun Switched(label: String, detail: String, on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(on, role = Role.Switch, onValueChange = change).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Label(label, size = 16, color = colors.strong, weight = FontWeight.SemiBold)
            Label(detail, Modifier.padding(top = 1.dp), 14, colors.quiet)
        }
        Knob(on)
    }
