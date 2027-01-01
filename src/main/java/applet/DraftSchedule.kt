package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/** A time in a draft is a plan. Only X can put it in the scheduled list. */
private const val LEAD = 120_000L
private const val MONTHS = 18L
private val formatTime = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm")

private fun draftZone(id: String): ZoneId = if (id.isEmpty()) ZoneId.systemDefault()
    else runCatching { ZoneId.of(id) }.getOrElse { ZoneId.systemDefault() }
private fun ZoneOffset.label() = if (totalSeconds == 0) "UTC" else "UTC$id"
internal fun plannedTime(at: Long, zoneId: String): String {
    val time = Instant.ofEpochMilli(at).atZone(draftZone(zoneId))
    return "${formatTime.format(time)} · ${time.zone.id} (${time.offset.label()})"
}

internal fun canSchedule(at: Long, zoneId: String, now: Long = System.currentTimeMillis()): Boolean {
    if (at < now + LEAD) return false
    val zone = draftZone(zoneId)
    return Instant.ofEpochMilli(at).atZone(zone).toLocalDate() <=
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusMonths(MONTHS)
}

/** Preserve the unfinished selection when the reader looks at Scheduled and comes back. */
@Stable
internal class DraftSchedule(draft: Draft) {
    val before = draft.at
    private val initial = Instant.ofEpochMilli(if (canSchedule(before, draft.zone)) before else System.currentTimeMillis() + 3_600_000)
        .atZone(draftZone(draft.zone))
    var zone by mutableStateOf(initial.zone)
    var day by mutableStateOf(initial.toLocalDate())
    var time by mutableStateOf(initial.toLocalTime().withSecond(0).withNano(0))
    var month by mutableStateOf(YearMonth.from(day))
    var overlap by mutableStateOf<ZoneOffset?>(initial.offset.takeIf { before == initial.toInstant().toEpochMilli() })

    fun select(day: LocalDate = this.day, time: LocalTime = this.time, zone: ZoneId = this.zone) {
        this.day = day
        this.time = time
        this.zone = zone
        overlap = null
    }
}

@Composable
internal fun SchedulePage(app: App, screen: ComposerScreen, plan: DraftSchedule) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000L); now = System.currentTimeMillis() } }
    val zone = plan.zone
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val last = today.plusMonths(MONTHS)
    val date = plan.day.atTime(plan.time)
    // Never move a skipped clock time forward or silently pick one of two matching instants.
    val offsets = zone.rules.getValidOffsets(date)
    val offset = offsets.singleOrNull() ?: plan.overlap?.takeIf { it in offsets }
    val at = offset?.let { date.toInstant(it).toEpochMilli() }
    val problem = when {
        plan.month != YearMonth.from(plan.day) -> "Choose a day in this month."
        offsets.isEmpty() -> "The clock skips this time. Choose another."
        at == null -> "This time occurs twice. Choose the UTC offset."
        plan.day > last -> "Choose a date within 18 months."
        at < now + LEAD -> "Choose a time at least two minutes ahead."
        else -> ""
    }
    fun applyTime(value: Long) {
        if (screen.timing !== plan || !screen.editable(app)) return
        now = System.currentTimeMillis()
        if (value > 0 && !canSchedule(value, zone.id, now)) return
        screen.draft.at = value
        screen.draft.zone = if (value == 0L) "" else zone.id
        screen.timing = null
    }
    TopBar(app, "Schedule", close = true, leave = { screen.timing = null }) {
        Pill("Set", enabled = problem.isEmpty(), height = 44.dp) { if (at != null && problem.isEmpty()) applyTime(at) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        val month = plan.month
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Tap(Icons.Left, "Previous month", enabled = month > YearMonth.from(today)) { plan.month = month.minusMonths(1) }
            Label(month.words, Modifier.semantics { liveRegion = LiveRegionMode.Polite; heading() }, 16, colors.strong, FontWeight.Bold)
            Tap(Icons.Right, "Next month", enabled = month < YearMonth.from(last)) { plan.month = month.plusMonths(1) }
        }
        MonthDays(month, { it == plan.day }, { it in today..last }) { plan.select(day = it) }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), Arrangement.spacedBy(12.dp)) {
            TimeField("Time", plan.time.toString(), Modifier.weight(1f)) {
                app.show { ClockChoice(app, plan.time) { plan.select(time = it) } }
            }
            TimeField("Time zone", zone.id.replace('_', ' '), Modifier.weight(1f)) {
                app.show { ZoneChoice(app, zone) { plan.select(zone = it) } }
            }
        }
        if (offsets.size > 1) for (one in offsets) Option(one.label(), offset == one) { plan.overlap = one }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) {
            Label(if (problem.isEmpty() && at != null) plannedTime(at, zone.id) else problem,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 15,
                if (problem.isEmpty()) colors.strong else colors.danger, FontWeight.Bold)
            Label("Set saves this time in your draft. Schedule it on X when you’re ready.", size = 14, color = colors.quiet)
        }
        Divider()
        Line("Scheduled posts", glyph = Icons.Clock) { app.open(UnsentScreen(1)) }
        if (plan.before > 0L) Line("Remove time from draft", glyph = Icons.Close, leads = false) { applyTime(0L) }
    }
}

@Composable
private fun TimeField(label: String, value: String, modifier: Modifier, open: () -> Unit) {
    val shape = corner(12.dp)
    Column(modifier.clip(shape).clickable(role = Role.Button, onClickLabel = "Change", onClick = open)) {
        Label(label, Modifier.padding(bottom = 6.dp), 13, colors.strong, FontWeight.Bold)
        Box(Modifier.fillMaxWidth().heightIn(min = 46.dp).border(1.dp, colors.line, shape).padding(horizontal = 13.dp, vertical = 10.dp),
            Alignment.CenterStart) { Label(value, size = 15.5, color = colors.text) }
    }
}

@Composable
private fun ClockChoice(app: App, before: LocalTime, set: (LocalTime) -> Unit) {
    val focus = LocalFocusManager.current
    var hours by remember { mutableStateOf(before.hour.toString().padStart(2, '0')) }
    var minutes by remember { mutableStateOf(before.minute.toString().padStart(2, '0')) }
    val hour = hours.toIntOrNull() ?: -1
    val minute = minutes.toIntOrNull() ?: -1
    val valid = hour in 0..23 && minute in 0..59
    SheetTitle("Time")
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
        Field(hours, "00", Modifier.weight(1f), 2, name = "Hour", wrong = hour !in 0..23,
            keys = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)) { hours = it.filter(Char::isDigit) }
        Field(minutes, "00", Modifier.weight(1f), 2, name = "Minute", wrong = minute !in 0..59,
            keys = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            done = { focus.clearFocus() }) { minutes = it.filter(Char::isDigit) }
    }
    Label("Use the 24-hour clock, 00:00 to 23:59.", Modifier.padding(horizontal = 16.dp), 13, if (valid) colors.quiet else colors.danger)
    SheetDone(app, enabled = valid) { if (valid) { focus.clearFocus(); set(LocalTime.of(hour, minute)); app.hide() } }
}

@Composable
private fun ZoneChoice(app: App, chosen: ZoneId, set: (ZoneId) -> Unit) {
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    val device = remember { ZoneId.systemDefault() }
    val names = remember { (listOf(device.id, "UTC", chosen.id) + ZoneId.getAvailableZoneIds().sorted()).distinct() }
    val matches = remember(query) {
        val text = query.trim().replace('_', ' ')
        names.filter { it.replace('_', ' ').contains(text, ignoreCase = true) }
    }
    SheetTitle("Time zone")
    Field(query, "Search by city or time zone", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 64,
        done = { focus.clearFocus() }) { query = it }
    for (name in matches.take(10)) Option(name.replace('_', ' '), name == chosen.id,
        detail = if (name == device.id) "Phone time zone" else "") {
        focus.clearFocus()
        set(ZoneId.of(name))
        app.hide()
    }
    val hint = when {
        matches.isEmpty() -> "No matching time zone"
        matches.size > 10 -> "Type more of the name to narrow the list."
        else -> ""
    }
    if (hint.isNotEmpty()) Label(hint, Modifier.padding(16.dp), 14, colors.quiet)
}
