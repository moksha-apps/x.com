package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/** The bar of a panel over the composer. */
@Composable
private fun PanelBar(title: String, back: () -> Unit, action: String = "", enabled: Boolean = true, run: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Back, "Back", action = back)
        Label(title, Modifier.padding(start = 8.dp).weight(1f).semantics { heading() }, 19, colors.strong, FontWeight.Bold, 1)
        if (action.isNotEmpty()) Pill(action, enabled = enabled, action = run)
    }
    Divider()
}

@Composable
private fun Field(value: String, hint: String, modifier: Modifier = Modifier, lines: Int = 1, change: (String) -> Unit) =
    BasicTextField(value, change, modifier.semantics { contentDescription = hint }, textStyle = style(16, colors.text), singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (lines == 1) ImeAction.Next else ImeAction.Default)) { inner ->
        Box(Modifier.padding(vertical = 12.dp)) {
            if (value.isEmpty()) Label(hint, size = 16, color = colors.quiet, lines = 1)
            inner()
        }
    }

/** What X says about the words that were typed into one of its own searches. The last answer stays until the next is here. */
@Composable
private fun searched(live: Live, screen: ComposerScreen, what: String, key: String, words: String): JSONObject? {
    val info = remember(live) { live.feeds.info(key) }
    LaunchedEffect(words) {
        delay(250)
        live.web.at(screen.place) { live.actions.compose(what, JSONObject().put("index", screen.draft.parts.indexOf(screen.draft.part)).put("text", words)) }
    }
    return info.value
}

/** X's own search for GIFs and people is left, or it would lie over its composer. */
private fun leave(app: App, live: Live, screen: ComposerScreen) {
    screen.panel = ""
    app.scope.launch { live.web.at(screen.place) { live.actions.compose("leave") } }
}

@Composable
fun GifPanel(app: App, live: Live, screen: ComposerScreen) {
    var words by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    var late by remember { mutableStateOf(false) }
    val found = searched(live, screen, "gifs", "gifs", words)
    val gifs = remember(found) { found?.optJSONArray("gifs").items { it.optString("source") to it.optDouble("ratio", 1.0).toFloat() } }
    LaunchedEffect(gifs.isEmpty()) { late = false; if (gifs.isEmpty()) { delay(10_000); late = true } }
    var chosen by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (!chosen) leave(app, live, screen) } }
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Back, "Back") { screen.panel = "" }
        Row(Modifier.weight(1f).clip(CircleShape).background(colors.field).padding(horizontal = 14.dp)) { Field(words, "Search for GIFs", Modifier.fillMaxWidth().focusRequester(focus)) { words = it.take(60) } }
    }
    if (gifs.isEmpty()) return if (late) Blank("No GIFs", "X found none, or didn’t answer.") else Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
    GifGrid(gifs) { source, ratio ->
        chosen = true
        val part = screen.draft.part
        val shot = Upload("gif", null, source, ratio)
        part.shots += shot
        screen.panel = ""
        app.scope.launch { screen.place(app, live, part, shot, "gif", JSONObject().put("text", source)) }
    }
}

/** GIFs by their address and shape. */
@Composable
fun GifGrid(gifs: List<Pair<String, Float>>, choose: (String, Float) -> Unit) =
    LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp), verticalItemSpacing = 8.dp, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(gifs, { it.first }) { (source, ratio) ->
            Picture(source, 500, Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.4f, 3f)).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClickLabel = "Add this GIF") { choose(source, ratio) }, label = "GIF")
        }
    }

@Composable
fun TagPanel(app: App, live: Live, screen: ComposerScreen) {
    var words by remember { mutableStateOf("") }
    val part = screen.draft.part
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(Unit) { onDispose { leave(app, live, screen) } }
    PanelBar("Tag people", { screen.panel = "" }, "Done") { screen.panel = "" }
    val change = { what: String, args: JSONObject, done: () -> Unit ->
        app.scope.launch { if (live.web.at(screen.place) { live.actions.compose(what, args) } == true) done() else app.tell("X didn’t change who is tagged") }
    }
    if (part.tagged.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
        part.tagged.forEach { author ->
            Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Remove") { change("untag", JSONObject().put("index", part.tagged.indexOf(author))) { part.tagged -= author } }.padding(vertical = 8.dp)
                .background(colors.field, CircleShape).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Label("@${author.handle}", size = 15, color = colors.link, lines = 1)
                Icon(Icons.Close, colors.quiet, size = 14.dp)
            }
        }
    }
    Field(words, "Search people", Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus)) { words = it.take(50) }
    Divider()
    val found = searched(live, screen, "people", "tagging", words)
    val people = remember(found) { found?.takeIf { it.optString("words").isNotBlank() }?.optJSONArray("people").items(Read::author) }
    val none = words.isNotBlank() && people.isEmpty()
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(none, words) { late = false; if (none) { delay(5_000); late = true } }
    if (none) return if (late) Blank("No one found", "X offers only people who can be tagged.") else Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
    LazyColumn(Modifier.fillMaxSize()) {
        items(people.size, { people[it].handle }) { at ->
            val author = people[at]
            PersonLine(author) {
                if (part.tagged.none { it.handle == author.handle }) change("tag", JSONObject().put("text", author.handle)) { part.tagged += author; words = "" }
            }
        }
    }
}

@Composable
fun AltPanel(shot: Upload, close: () -> Unit) {
    var words by remember { mutableStateOf(shot.alt) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    PanelBar("Description", close, "Done") { shot.alt = words.trim(); close() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        val shape = RoundedCornerShape(12.dp)
        if (shot.picture != null) Image(photoPreview(shot), null, Modifier.heightIn(max = 220.dp).clip(shape))
        else Picture(shot.url, 700, Modifier.height(180.dp).aspectRatio(shot.ratio.coerceIn(.5f, 1.8f)), shape)
        Field(words, "Describe this for people who can’t see it", Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus), lines = 12) { words = it.points(1_000) }
        Label("${words.codePointCount(0, words.length)}/1,000", size = 13, color = colors.quiet)
    }
}

@Composable
fun PollBox(app: App, poll: Poll, remove: () -> Unit) {
    val focus = LocalFocusManager.current
    Column(Modifier.padding(top = 4.dp).fillMaxWidth().border(1.dp, colors.line, RoundedCornerShape(14.dp)).padding(12.dp)) {
        poll.choices.forEachIndexed { index, choice ->
            Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).border(1.dp, colors.line, RoundedCornerShape(6.dp)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field(choice, if (index < 2) "Choice ${index + 1}" else "Choice ${index + 1} (optional)", Modifier.weight(1f)) { poll.choices[index] = it.points(CHOICE) }
                    Label("${CHOICE - choice.codePointCount(0, choice.length)}", size = 13, color = colors.quiet)
                }
                if (index >= 2) Tap(Icons.Close, "Remove choice ${index + 1}", tint = colors.quiet, size = 18.dp) { poll.choices.removeAt(index) }
            }
        }
        if (poll.choices.size < 4) Row(Modifier.clickable(role = Role.Button) { poll.choices += "" }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Plus, colors.accent, size = 20.dp)
            Label("Add a choice", Modifier.padding(start = 8.dp), 15, colors.accent)
        }
        Divider()
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { focus.clearFocus(); app.show { LengthSheet(poll) { app.hide() } } }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Poll length", Modifier.weight(1f), 15, colors.text)
            Label(span(poll.minutes), size = 15, color = colors.accent)
        }
        Divider()
        Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = remove).heightIn(min = 48.dp), Alignment.Center) { Label("Remove poll", size = 15, color = colors.danger) }
    }
}

private fun span(minutes: Int): String {
    fun part(count: Int, name: String) = if (count == 0) null else if (count == 1) "1 $name" else "$count ${name}s"
    return listOfNotNull(part(minutes / 1_440, "day"), part(minutes / 60 % 24, "hour"), part(minutes % 60, "minute")).joinToString(" ")
}

/** The requested length stays in drafts. Confirm the available end time before posting. */
@Composable
private fun LengthSheet(poll: Poll, close: () -> Unit) {
    var days by remember { mutableIntStateOf(poll.minutes / 1_440) }
    var hours by remember { mutableIntStateOf(poll.minutes / 60 % 24) }
    var minute by remember { mutableIntStateOf(poll.minutes % 60) }
    SheetTitle("Set length")
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        for ((name, count) in listOf("Days" to 8, "Hours" to 24, "Min" to 60)) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(name, size = 14, color = colors.quiet)
            when (name) {
                "Days" -> Wheel(name, List(count) { "$it" }, days) { days = it }
                "Hours" -> Wheel(name, List(count) { "$it" }, hours) { hours = it }
                else -> Wheel(name, MINUTES, minute) { minute = it }
            }
        }
    }
    val minutes = days * 1_440 + hours * 60 + minute
    Label(if (minutes !in 5..10_080) "Choose between 5 minutes and 7 days."
        else "X uses quarter-hour end times. You can review the time before posting a custom length.",
        Modifier.padding(horizontal = 24.dp), 14, colors.quiet)
    Pill("Set", Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth(), enabled = minutes in 5..10_080, height = 48.dp, wide = true) { poll.minutes = minutes; close() }
}

/** A short list that turns under a finger and stops at one choice, which is the one in the middle. */
@Composable
fun Wheel(name: String, choices: List<String>, chosen: Int, choose: (Int) -> Unit) {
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
        Spacer(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(row).background(colors.field, RoundedCornerShape(10.dp)))
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(vertical = row), flingBehavior = rememberSnapFlingBehavior(list)) {
            items(choices.size) { at ->
                Box(Modifier.fillMaxWidth().height(row).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { scope.launch { list.animateScrollToItem(at) } }, Alignment.Center) {
                    Label(choices[at], Modifier.clearAndSetSemantics { }, 19, if (at == middle) colors.strong else colors.quiet, if (at == middle) FontWeight.Bold else FontWeight.Normal, 1)
                }
            }
        }
    }
}

/** First the day, then the time, as X's own app asks. A post X already holds for later can only be moved or deleted, so [clear] is false for it. */
@Composable
fun ColumnScope.TimePanel(before: Long, clear: Boolean, close: () -> Unit, set: (Long) -> Unit) {
    // X is asked for an hour from now unless something else is chosen.
    val start = remember { Calendar.getInstance().apply { timeInMillis = if (before > 0) before else System.currentTimeMillis() + 3_600_000; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) } }
    var day by remember { mutableLongStateOf(start.timeInMillis) }
    var hour by remember { mutableIntStateOf(start.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf(start.get(Calendar.MINUTE)) }
    var clock by remember { mutableStateOf(false) }
    val at = Calendar.getInstance().apply { timeInMillis = day; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    PanelBar(if (clock) "Pick a time" else "Schedule post", { if (clock) clock = false else close() })
    if (!clock) {
        Days(day, Modifier.weight(1f)) { day = it }
        if (before > 0 && clear) Pill("Clear the schedule", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), quiet = true, height = 48.dp, wide = true) { set(0) }
        return Pill("Next", Modifier.padding(16.dp).fillMaxWidth(), height = 48.dp, wide = true) { clock = true }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
        Label("Your post will be sent on ${date("EEEEdMMMMyyyyjmm", at)}", size = 16)
        Row(Modifier.padding(vertical = 24.dp)) {
            Box(Modifier.weight(1f)) { Wheel("Hour", HOURS, hour) { hour = it } }
            Box(Modifier.weight(1f)) { Wheel("Minute", MINUTES, minute) { minute = it } }
        }
        Label("Time zone", size = 14, color = colors.quiet)
        Label(TimeZone.getDefault().displayName, size = 16)
        if (at < System.currentTimeMillis() + 120_000) Label("Choose a time that is still to come.", Modifier.padding(top = 12.dp), 15, colors.danger)
    }
    Pill("Set schedule", Modifier.padding(16.dp).fillMaxWidth(), enabled = at >= System.currentTimeMillis() + 120_000, height = 48.dp, wide = true) { set(at) }
}

private val HOURS = List(24) { "%02d".format(it) }
private val MINUTES = List(60) { "%02d".format(it) }

/** A month at a time. X takes a post up to eighteen months ahead. */
@Composable
private fun Days(chosen: Long, modifier: Modifier, choose: (Long) -> Unit) = Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
    val today = remember { Calendar.getInstance() }
    val from = today.get(Calendar.YEAR) * 12 + today.get(Calendar.MONTH)
    val marked = remember(chosen) { Calendar.getInstance().apply { timeInMillis = chosen } }
    var month by remember { mutableIntStateOf(marked.get(Calendar.YEAR) * 12 + marked.get(Calendar.MONTH)) }
    val first = remember(month) { Calendar.getInstance().apply { clear(); set(month / 12, month % 12, 1) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(date("MMMMyyyy", first.timeInMillis), Modifier.padding(start = 8.dp).weight(1f).semantics { heading() }, 18, colors.strong, FontWeight.Bold)
        Tap(Icons.Left, "Previous month", tint = if (month > from) colors.strong else colors.line) { if (month > from) month-- }
        Tap(Icons.Right, "Next month", tint = if (month < from + 18) colors.strong else colors.line) { if (month < from + 18) month++ }
    }
    val lead = (first.get(Calendar.DAY_OF_WEEK) - first.firstDayOfWeek + 7) % 7
    Row { repeat(7) { at -> Label(date("EEEEE", first.timeInMillis + (at - lead + 0L) * 86_400_000 + 43_200_000), Modifier.weight(1f).padding(vertical = 8.dp).clearAndSetSemantics { }, 14, colors.quiet, align = TextAlign.Center) } }
    val count = first.getActualMaximum(Calendar.DAY_OF_MONTH)
    val now = month == from
    for (week in 0 until (lead + count + 6) / 7) Row {
        repeat(7) { column ->
            val number = week * 7 + column - lead + 1
            val held = number in 1..count
            val past = now && number < today.get(Calendar.DAY_OF_MONTH)
            val on = held && marked.get(Calendar.DAY_OF_MONTH) == number && marked.get(Calendar.YEAR) * 12 + marked.get(Calendar.MONTH) == month
            val noon = remember(month, number) { if (held) Calendar.getInstance().apply { clear(); set(month / 12, month % 12, number, 12, 0) }.timeInMillis else 0L }
            Box(Modifier.weight(1f).height(48.dp).padding(2.dp).clip(CircleShape).then(if (on) Modifier.background(colors.accent) else Modifier).then(if (!held) Modifier else Modifier.clickable(!past, role = Role.Button) { choose(noon) }
                .semantics { contentDescription = date("EEEEdMMMMyyyy", noon); selected = on }), Alignment.Center) {
                if (held) Label("$number", Modifier.clearAndSetSemantics { }, 16, if (on) colors.onAction else if (past) colors.line else colors.text, if (on) FontWeight.Bold else FontWeight.Normal, 1)
            }
        }
    }
}
