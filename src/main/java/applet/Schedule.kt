package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** X takes a post up to eighteen months ahead. */
private const val MONTHS = 18L
/** The least time between now and the time a post goes out. */
private const val SOONEST = 120_000L

/**
 * The day and the time a post goes out. A post X already holds for later can only be moved or deleted, so [clear] is
 * false for it. [queue] leads to the posts that wait, of which there are [waiting] when X has said so.
 */
@Composable
internal fun TimePanel(app: App, before: Long, clear: Boolean, waiting: Int?, queue: () -> Unit, close: () -> Unit, set: (Long) -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    // An hour from now, unless something else was chosen.
    val start = remember { Instant.ofEpochMilli(if (before > 0) before else System.currentTimeMillis() + 3_600_000).atZone(zone) }
    var day by remember { mutableStateOf(start.toLocalDate()) }
    var time by remember { mutableStateOf(LocalTime.of(start.hour, start.minute)) }
    var month by remember { mutableStateOf(YearMonth.from(day)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
    val at = day.atTime(time).atZone(zone).toInstant().toEpochMilli()
    val today = LocalDate.now(zone)
    val end = remember(today) { today.plusMonths(MONTHS) }
    val fits = at >= now + SOONEST && day <= end
    TopBar(app, "Schedule", close = true, leave = close) { SaveButton("Set", false, fits) { if (at >= System.currentTimeMillis() + SOONEST) set(at) else now = System.currentTimeMillis() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Tap(Icons.Left, "Previous month", enabled = month > YearMonth.from(today)) { month = month.minusMonths(1) }
            Label(month.words, Modifier.semantics { liveRegion = LiveRegionMode.Polite; heading() }, 16, colors.strong, FontWeight.Bold)
            Tap(Icons.Right, "Next month", enabled = month < YearMonth.from(end)) { month = month.plusMonths(1) }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            MonthDays(month, { it == day }, { it in today..end }) { day = it }
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp)) {
                Stated("Time", date("jmm", at), Modifier.weight(1f)) { app.show { ClockSheet(app, time) { time = it } } }
                Stated("Time zone", "Your phone’s", Modifier.weight(1f))
            }
            Label(if (fits) "${date("EEEEdMMMM", at)} at ${date("jmm", at)}" else "Choose a time that is still to come.", Modifier.padding(top = 18.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                15, if (fits) colors.strong else colors.danger, FontWeight.Bold)
        }
        Divider()
        Line("Scheduled posts", glyph = Icons.Clock, value = waiting?.toString().orEmpty(), open = queue)
        if (before > 0 && clear) Line("Post now instead", glyph = Icons.Send) { set(0) }
    }
}

/** A value with its name above it, in the outline of a field. One without a [change] only says what holds. */
@Composable
private fun Stated(name: String, value: String, modifier: Modifier, change: (() -> Unit)? = null) = Column(modifier.semantics(mergeDescendants = true) { }) {
    Label(name, Modifier.padding(bottom = 6.dp), 13, colors.strong, FontWeight.Bold)
    val shape = corner(12.dp)
    Box(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(shape).then(if (change == null) Modifier.background(colors.field) else Modifier.background(colors.page).border(1.dp, colors.line, shape)
        .clickable(role = Role.Button, onClickLabel = "Change", onClick = change)).padding(horizontal = 13.dp, vertical = 10.dp), Alignment.CenterStart) { Label(value, size = 15.5, color = if (change == null) colors.quiet else colors.text) }
}

@Composable
private fun ClockSheet(app: App, before: LocalTime, set: (LocalTime) -> Unit) {
    var hour by remember { mutableIntStateOf(before.hour) }
    var minute by remember { mutableIntStateOf(before.minute) }
    SheetTitle("Time")
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { Wheel("Hour", HOURS, hour) { hour = it } }
        Box(Modifier.weight(1f)) { Wheel("Minute", MINUTES, minute) { minute = it } }
    }
    SheetDone(app) { app.hide(); set(LocalTime.of(hour, minute)) }
}

private val HOURS = List(24) { "%02d".format(it) }
private val MINUTES = List(60) { "%02d".format(it) }

/** A short list that turns under a finger and stops at one choice, which is the one in the middle. */
@Composable
private fun Wheel(name: String, choices: List<String>, chosen: Int, choose: (Int) -> Unit) {
    val list = rememberLazyListState(chosen)
    val middle by remember { derivedStateOf { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > (list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1) / 2) 1 else 0 } }
    val now by rememberUpdatedState(choose)
    LaunchedEffect(middle) { now(middle.coerceIn(choices.indices)) }
    val scope = rememberCoroutineScope()
    val row = 44.dp
    Box(Modifier.fillMaxWidth().height(row * 3).semantics(mergeDescendants = true) {
        contentDescription = name
        stateDescription = choices[middle.coerceIn(choices.indices)]
        setProgress { to -> scope.launch { list.scrollToItem(to.toInt().coerceIn(choices.indices)) }; true }
        progressBarRangeInfo = ProgressBarRangeInfo(middle.toFloat(), 0f..choices.lastIndex.toFloat().coerceAtLeast(1f), choices.size)
    }, Alignment.Center) {
        Spacer(Modifier.fillMaxWidth().height(row).background(colors.field, corner(12.dp)))
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(vertical = row), flingBehavior = rememberSnapFlingBehavior(list)) {
            items(choices.size) { at ->
                Box(Modifier.fillMaxWidth().height(row).clickable(remember { MutableInteractionSource() }, null) { scope.launch { if (Motion.calm) list.scrollToItem(at) else list.animateScrollToItem(at) } }, Alignment.Center) {
                    Label(choices[at], Modifier.clearAndSetSemantics { }, 19, if (at == middle) colors.strong else colors.quiet, if (at == middle) FontWeight.Bold else FontWeight.Normal, 1, family = Mono)
                }
            }
        }
    }
}
