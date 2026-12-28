package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.format.TextStyle
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

internal val YearMonth.words get() = "${month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} $year"

internal fun day(day: LocalDate, year: Boolean) = "${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}" + if (year && day.year != LocalDate.now().year) " ${day.year}" else ""

/** The days of one month. Weeks start on Monday, and there are always six of them, so the page below stays where it is from month to month. */
@Composable
internal fun MonthDays(month: YearMonth, chosen: (LocalDate) -> Boolean, open: (LocalDate) -> Boolean, choose: (LocalDate) -> Unit) = Column {
    val today = remember { LocalDate.now() }
    // The empty places before the first day keep every day under its name.
    val days = List(month.atDay(1).dayOfWeek.value - 1) { null } + List(month.lengthOfMonth()) { month.atDay(it + 1) }
    Row(Modifier.clearAndSetSemantics { }) { for (name in "MTWTFSS") Label(name.toString(), Modifier.weight(1f).padding(vertical = 8.dp), 12, colors.quiet, align = TextAlign.Center, family = Mono) }
    for (week in days.chunked(7).let { weeks -> List(6) { weeks.getOrNull(it).orEmpty() } }) Row(Modifier.height(44.dp)) {
        for (place in 0 until 7) {
            val day = week.getOrNull(place)
            if (day == null) { Spacer(Modifier.weight(1f)); continue }
            val (on, free) = chosen(day) to open(day)
            Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 2.dp).clip(corner(20.dp)).background(if (on) colors.action else Color.Transparent)
                .clickable(free, role = Role.Button) { choose(day) }.semantics { selected = on; contentDescription = day(day, true) }, Alignment.Center) {
                Label(day.dayOfMonth.toString(), Modifier.clearAndSetSemantics { }, 14.5, if (on) colors.onAction else if (!free) colors.divider else if (day == today) colors.accent else colors.text, if (on || day == today) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
