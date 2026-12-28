package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The poll of a post while it is written. */
@Composable
fun PollBox(app: App, poll: Poll, remove: () -> Unit) {
    val focus = LocalFocusManager.current
    val shape = corner(14.dp)
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(shape).background(colors.card).border(1.dp, colors.line, shape).animateContentSize(Motion.quick()).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 4.dp)) {
        poll.choices.forEachIndexed { index, choice ->
            val gone: (@Composable () -> Unit)? = if (index < 2) null else { { Tap(Icons.Close, "Remove choice ${index + 1}", tint = colors.quiet, size = 18.dp) { poll.choices.removeAt(index) } } }
            Field(choice, if (index < 2) "Write a choice" else "Optional", Modifier.padding(bottom = 12.dp), CHOICE, action = if (index == poll.choices.lastIndex) ImeAction.Done else ImeAction.Next,
                name = "Choice ${index + 1}", count = CHOICE, end = gone, done = { focus.clearFocus() }) { poll.choices[index] = it }
        }
        if (poll.choices.size < 4) Say("+ Add a choice", Modifier.offset(x = (-8).dp)) { poll.choices += "" }
        Divider()
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { focus.clearFocus(); app.show { LengthSheet(poll) { app.hide() } } }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Label("Poll length", Modifier.weight(1f), 15, colors.strong, FontWeight.Medium)
            Label(span(poll.minutes), size = 13.5, color = colors.quiet)
            Icon(Icons.Right, colors.quiet, size = 18.dp)
        }
        Divider()
        Say("Remove poll", Modifier.offset(x = (-8).dp), colors.danger, action = remove)
    }
}

internal fun span(minutes: Int): String {
    fun part(count: Int, name: String) = if (count == 0) null else if (count == 1) "1 $name" else "$count ${name}s"
    return listOfNotNull(part(minutes / 1_440, "day"), part(minutes / 60 % 24, "hour"), part(minutes % 60, "minute")).joinToString(" ")
}

/** The length that was asked for stays in the draft. The end X can offer is confirmed before posting. */
@Composable
internal fun LengthSheet(poll: Poll, close: () -> Unit) {
    var days by remember { mutableStateOf("${poll.minutes / 1_440}") }
    var hours by remember { mutableStateOf("${poll.minutes / 60 % 24}") }
    var rest by remember { mutableStateOf("${poll.minutes % 60}") }
    val focus = LocalFocusManager.current
    val minutes = (days.toIntOrNull() ?: 0) * 1_440 + (hours.toIntOrNull() ?: 0) * 60 + (rest.toIntOrNull() ?: 0)
    val fits = minutes in 5..10_080
    SheetTitle("How long should it run?")
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), Arrangement.spacedBy(10.dp)) {
        @Composable fun RowScope.number(name: String, value: String, last: Boolean, change: (String) -> Unit) =
            Field(value, "0", Modifier.weight(1f), 3, name = name, keys = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Number, if (last) ImeAction.Done else ImeAction.Next), wrong = !fits, done = { focus.clearFocus() }) { change(it.filter(Char::isDigit)) }
        number("Days", days, false) { days = it }
        number("Hours", hours, false) { hours = it }
        number("Minutes", rest, true) { rest = it }
    }
    Label("Between 5 minutes and 7 days. X ends polls on a quarter of an hour, and you see the exact time before posting.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 13, if (fits) colors.quiet else colors.danger)
    Wide("Set", Modifier.padding(horizontal = 16.dp), enabled = fits) { poll.minutes = minutes; close() }
}
