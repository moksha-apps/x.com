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
internal fun PollBox(app: App, poll: Poll, screen: ComposerScreen, remove: () -> Unit) {
    val focus = LocalFocusManager.current
    val shape = corner(14.dp)
    fun current() = screen.editable(app) && screen.draft.poll === poll
    val size = poll.choices.size
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(shape).background(colors.card).border(1.dp, colors.line, shape).animateContentSize(Motion.quick()).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 4.dp)) {
        // A keyboard callback from before a removal must not edit the choice that moved into its place.
        key(size) {
            poll.choices.forEachIndexed { index, choice ->
                val gone: (@Composable () -> Unit)? = if (index < 2) null else { {
                    Tap(Icons.Close, "Remove choice ${index + 1}", tint = colors.quiet, size = 18.dp) {
                        focus.clearFocus()
                        if (current() && size == poll.choices.size) poll.choices.removeAt(index)
                    }
                } }
                Field(choice, "Write a choice", Modifier.padding(bottom = 12.dp), CHOICE,
                    action = if (index == poll.choices.lastIndex) ImeAction.Done else ImeAction.Next,
                    name = "Choice ${index + 1}", count = CHOICE, end = gone, done = { focus.clearFocus() }) {
                    if (current() && size == poll.choices.size) poll.choices[index] = it.replace('\n', ' ').replace('\r', ' ')
                }
            }
        }
        if (size < 4) Say("+ Add a choice", Modifier.offset(x = (-8).dp)) {
            if (current() && size == poll.choices.size) {
                focus.clearFocus()
                poll.choices += ""
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) {
            focus.clearFocus()
            app.show { LengthSheet(poll) { minutes -> if (current()) poll.minutes = minutes; app.hide() } }
        }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Label("Poll length", Modifier.weight(1f), 15, colors.strong, FontWeight.Medium)
            Label(span(poll.minutes), size = 13.5, color = colors.quiet)
            Icon(Icons.Right, colors.quiet, size = 18.dp)
        }
        Divider()
        Label(if (screen.draft.replyTo == null) "Add these choices and the length on X before posting." else "X may not offer polls for replies. Check before posting.",
            Modifier.padding(top = 10.dp), 13, colors.quiet)
        Say("Remove poll", Modifier.offset(x = (-8).dp), colors.danger, action = remove)
    }
}

internal fun span(minutes: Int): String {
    fun part(count: Int, name: String) = if (count == 0) null else if (count == 1) "1 $name" else "$count ${name}s"
    return listOfNotNull(part(minutes / 1_440, "day"), part(minutes / 60 % 24, "hour"), part(minutes % 60, "minute")).joinToString(" ")
}

/** The length that was asked for stays in the draft. It is set again on X. */
@Composable
internal fun LengthSheet(poll: Poll, set: (Int) -> Unit) {
    var days by remember { mutableStateOf("${poll.minutes / 1_440}") }
    var hours by remember { mutableStateOf("${poll.minutes / 60 % 24}") }
    var rest by remember { mutableStateOf("${poll.minutes % 60}") }
    val focus = LocalFocusManager.current
    val h = hours.toIntOrNull() ?: 0
    val m = rest.toIntOrNull() ?: 0
    val minutes = (days.toIntOrNull() ?: 0) * 1_440 + h * 60 + m
    val fits = h in 0..23 && m in 0..59 && minutes in 5..10_080
    SheetTitle("How long should it run?")
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), Arrangement.spacedBy(10.dp)) {
        @Composable fun RowScope.number(name: String, value: String, last: Boolean, change: (String) -> Unit) =
            Field(value, "0", Modifier.weight(1f), 3, name = name, keys = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Number, if (last) ImeAction.Done else ImeAction.Next), wrong = !fits, done = { focus.clearFocus() }) { change(it.filter(Char::isDigit)) }
        number("Days", days, false) { days = it }
        number("Hours", hours, false) { hours = it }
        number("Minutes", rest, true) { rest = it }
    }
    val hint = if (h > 23 || m > 59) "Use 0 to 23 hours and 0 to 59 minutes." else "Between 5 minutes and 7 days."
    Label(hint, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 13, if (fits) colors.quiet else colors.danger)
    Wide("Set", Modifier.padding(horizontal = 16.dp), enabled = fits) { focus.clearFocus(); set(minutes) }
}
