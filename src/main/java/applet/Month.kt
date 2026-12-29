package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.TextStyle
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** What one day takes, so that a finger finds it. */
private val Daily = 48.dp

internal val YearMonth.words get() = "${month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} $year"

internal fun day(day: LocalDate, year: Boolean) = "${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}" + if (year && day.year != LocalDate.now().year) " ${day.year}" else ""

/** The days of one month. Weeks start on Monday, and there are always six of them, so the page below stays where it is from month to month. */
@Composable
internal fun MonthDays(month: YearMonth, chosen: (LocalDate) -> Boolean, open: (LocalDate) -> Boolean, choose: (LocalDate) -> Unit) = Column(Modifier.layout { it, given ->
    // It keeps the sheet's margins only where seven places of 48 dp still fit between them.
    val wide = (given.maxWidth - 32.dp.roundToPx()).coerceAtLeast((Daily * 7).roundToPx()).coerceAtMost(given.maxWidth)
    val body = it.measure(given.copy(minWidth = wide, maxWidth = wide))
    layout(given.maxWidth, body.height) { body.place((given.maxWidth - wide) / 2, 0) }
}) {
    val today = remember { LocalDate.now() }
    // Large text makes the rows taller, so no day is cut.
    val tall = maxOf(Daily, with(LocalDensity.current) { 14.5.sp.toDp() } * 1.5f + 6.dp)
    // The empty places before the first day keep every day under its name.
    val days = List(month.atDay(1).dayOfWeek.value - 1) { null } + List(month.lengthOfMonth()) { month.atDay(it + 1) }
    Row(Modifier.clearAndSetSemantics { }) { for (name in "MTWTFSS") Label(name.toString(), Modifier.weight(1f).padding(vertical = 8.dp), 12, colors.quiet, align = TextAlign.Center, family = Mono) }
    for (week in days.chunked(7).let { weeks -> List(6) { weeks.getOrNull(it).orEmpty() } }) Row(Modifier.height(tall)) {
        for (place in 0 until 7) {
            val day = week.getOrNull(place)
            if (day == null) { Spacer(Modifier.weight(1f)); continue }
            val (on, free) = chosen(day) to open(day)
            val touch = remember { MutableInteractionSource() }
            // The whole place takes the touch, and the mark inside it is a little smaller.
            Box(Modifier.weight(1f).fillMaxHeight().clickable(touch, null, free, role = Role.Button) { choose(day) }.semantics { selected = on; contentDescription = day(day, true) }.padding(vertical = 3.dp)
                .clip(corner(20.dp)).background(if (on) colors.action else Color.Transparent).indication(touch, Press), Alignment.Center) {
                Label(day.dayOfMonth.toString(), Modifier.clearAndSetSemantics { }, 14.5, if (on) colors.onAction else if (!free) colors.divider else if (day == today) colors.accent else colors.text, if (on || day == today) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
