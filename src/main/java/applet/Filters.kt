package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** A search taken apart into the fields of X's advanced search. [text] writes it the way X's own form does. */
@Immutable
data class Wanted(
    val all: String = "", val exact: String = "", val any: String = "", val none: String = "", val tags: String = "",
    val from: String = "", val to: String = "", val about: String = "",
    val who: String = "", val near: String = "", val within: String = "", val since: String = "", val until: String = "", val language: String = "",
    val replies: String = "", val holds: String = "", val minReplies: String = "", val minLikes: String = "", val minReposts: String = "",
) {
    val activeFilters get() = listOf(exact, any, none, tags, from, to, about, who, near, within, since, until,
        language, replies, holds, minReplies, minLikes, minReposts).count { it.isNotBlank() }
    val text: String get() = listOf(
        all.trim(), exact.trim().let { if (it.isEmpty()) "" else "\"$it\"" }, group(any, ""), split(none).joinToString(" ") { "-$it" }, group(tags, "#"),
        group(from, "from:"), group(to, "to:"), group(about, "@"), who, near.trim().let { if (it.isEmpty()) "" else "near:\"$it\"" }, tail("within_time:", within), tail("since:", since), tail("until:", until), tail("lang:", language),
        tail("min_replies:", minReplies), tail("min_faves:", minLikes), tail("min_retweets:", minReposts), holds, replies,
    ).filter { it.isNotEmpty() }.joinToString(" ")

    companion object {
        private val token = Regex("""near:"[^"]*"|\([^()]*\)|-?"[^"]*"|\S+""")

        /** Takes [text] apart again. What no field stands for stays among the words. A loose OR ties its neighbours together, so such a search stays whole. */
        fun read(text: String): Wanted {
            val parts = token.findAll(text).map { it.value }.toList()
            return if (parts.any { it == "OR" || it.startsWith("-(") }) Wanted(all = text) else parts.fold(Wanted()) { found, part -> found.with(part) }
        }

        private fun Wanted.with(part: String): Wanted {
            val names = part.removeSurrounding("(", ")").split(" OR ")
            fun all(mark: String) = names.all { it.startsWith(mark) }
            fun rest(mark: String) = names.joinToString(" ") { it.removePrefix(mark) }
            val value = part.substringAfter(':')
            return when {
                from.isEmpty() && all("from:") -> copy(from = rest("from:"))
                to.isEmpty() && all("to:") -> copy(to = rest("to:"))
                part.startsWith("(") && about.isEmpty() && all("@") -> copy(about = rest("@"))
                part.startsWith("(") && tags.isEmpty() && all("#") -> copy(tags = rest("#"))
                part.startsWith("(") && any.isEmpty() && names.none { ' ' in it } -> copy(any = names.joinToString(" "))
                part.length > 2 && part.startsWith("\"") && exact.isEmpty() -> copy(exact = part.trim('"'))
                part.startsWith("near:\"") && part.endsWith('"') -> copy(near = value.trim('"'))
                WHO.any { it.second == part } -> copy(who = part)
                REPLIES.any { it.second == part } -> copy(replies = part)
                HOLDS.any { it.second == part } -> copy(holds = part)
                part.startsWith("within_time:") && WITHIN.any { it.second == value } -> copy(within = value)
                part.startsWith("since:") && date(value) != null -> copy(since = value)
                part.startsWith("until:") && date(value) != null -> copy(until = value)
                part.startsWith("lang:") -> copy(language = value)
                part.startsWith("min_replies:") -> copy(minReplies = value)
                part.startsWith("min_faves:") -> copy(minLikes = value)
                part.startsWith("min_retweets:") -> copy(minReposts = value)
                part.length > 1 && part.startsWith("-") && ':' !in part && '"' !in part -> copy(none = "$none ${part.drop(1)}".trim())
                else -> copy(all = "$all $part".trim())
            }
        }

        private fun split(text: String) = text.split(' ', ',').filter { it.isNotEmpty() }
        private fun tail(mark: String, value: String) = if (value.isEmpty()) "" else mark + value
        private fun group(text: String, mark: String): String {
            val each = split(text).map { mark + it.removePrefix("@").removePrefix(mark) }
            return if (each.size > 1) each.joinToString(" OR ", "(", ")") else each.joinToString()
        }
    }
}

private val WHO = listOf("Anyone" to "", "People you follow" to "filter:follows", "Verified accounts" to "filter:verified")
private val WITHIN = listOf("All time" to "", "Past hour" to "1h", "Past 24 hours" to "24h", "Past week" to "7d", "Past month" to "30d", "Past year" to "365d")
private val REPLIES = listOf("Included" to "", "Left out" to "-filter:replies", "Only replies" to "filter:replies")
private val HOLDS = listOf("Any" to "", "Videos" to "filter:videos", "Images" to "filter:images", "Links" to "filter:links", "Spaces" to "filter:spaces", "No links" to "-filter:links")

/** The languages X's search knows, by name. */
private val LANGUAGES by lazy {
    listOf("Any" to "") + "ar bn eu bg ca hr cs da nl en fi fr de el gu he hi hu id it ja kn ko mr no fa pl pt ro ru sr sk es sv ta th tr uk ur vi zh"
        .split(' ').map { Locale(it).getDisplayLanguage(Locale.ENGLISH) to it }.sortedBy { it.first }
}

private fun date(text: String) = runCatching { LocalDate.parse(text) }.getOrNull()

/** Everything a search can ask for. It starts from the [words] as they are and hands the new ones to [done]. */
@Stable
class FiltersScreen(words: String, private val done: (String) -> Unit) : Screen {
    override val key = "filters"
    override val rises = true
    override val bare = true
    private var wanted by mutableStateOf(Wanted.read(words))

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val now = wanted
        val text = now.text
        val long = text.length > WORDS_MAX
        val reversed = now.since.isNotEmpty() && now.until.isNotEmpty() && now.since >= now.until
        TopBar(app, "Filters · ${now.activeFilters}") { Pill("Reset", Modifier.padding(end = 8.dp), quiet = true, enabled = text.isNotEmpty()) { wanted = Wanted() } }
        Divider()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Pick(app, "From", WHO, now.who) { wanted = wanted.copy(who = it) }
            Typed("Near a place", now.near) { wanted = wanted.copy(near = it.replace("\"", "")) }
            Pick(app, "Date posted", WITHIN, now.within) { wanted = wanted.copy(within = it, since = "", until = "") }
            Day(app, "Posted on or after", now.since) { wanted = wanted.copy(since = it, within = "") }
            Day(app, "Posted before", now.until) { wanted = wanted.copy(until = it, within = "") }
            Pick(app, "Language", LANGUAGES, now.language) { wanted = wanted.copy(language = it) }
            Pick(app, "Contains", HOLDS, now.holds) { wanted = wanted.copy(holds = it) }
            Pick(app, "Replies", REPLIES, now.replies) { wanted = wanted.copy(replies = it) }
            Title("Words")
            Typed("All of these words", now.all) { wanted = wanted.copy(all = it) }
            Typed("This exact phrase", now.exact) { wanted = wanted.copy(exact = it.replace("\"", "")) }
            Typed("Any of these words", now.any) { wanted = wanted.copy(any = it) }
            Typed("None of these words", now.none) { wanted = wanted.copy(none = it) }
            Typed("Any of these hashtags", now.tags) { wanted = wanted.copy(tags = it) }
            Title("Accounts")
            Typed("From these accounts", now.from) { wanted = wanted.copy(from = it) }
            Typed("To these accounts", now.to) { wanted = wanted.copy(to = it) }
            Typed("Mentioning these accounts", now.about) { wanted = wanted.copy(about = it) }
            Title("Post activity")
            Typed("Minimum replies", now.minReplies, true) { wanted = wanted.copy(minReplies = it) }
            Typed("Minimum likes", now.minLikes, true) { wanted = wanted.copy(minLikes = it) }
            Typed("Minimum reposts", now.minReposts, true, last = true) { wanted = wanted.copy(minReposts = it) }
        }
        Divider()
        if (reversed) Problem("Choose an end date after the start date.")
        if (long) Label("This search is too long for X. Take something out.", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.danger, align = TextAlign.Center)
        Pill("Search", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), enabled = text.isNotEmpty() && !long && !reversed, height = 46.dp, wide = true) { app.back(); done(text) }
    }

    @Composable
    private fun Title(text: String) = Label(text, Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() }, 20, colors.strong, FontWeight.ExtraBold)

    @Composable
    private fun Typed(name: String, value: String, number: Boolean = false, last: Boolean = false, change: (String) -> Unit) = Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Label(name, Modifier.padding(bottom = 4.dp).clearAndSetSemantics { }, 14, colors.quiet)
        Field(value, name, max = if (number) 9 else WORDS_MAX, shown = "", keys = KeyboardOptions(KeyboardCapitalization.None, false, if (number) KeyboardType.Number else KeyboardType.Text, if (last) ImeAction.Done else ImeAction.Next)) {
            change(if (number) it.filter(Char::isDigit).trimStart('0') else it)
        }
    }

    /** One line that opens its choices. */
    @Composable
    private fun Pick(app: App, name: String, choices: List<Pair<String, String>>, value: String, choose: (String) -> Unit) {
        val focus = LocalFocusManager.current
        Line(name, choices.find { it.second == value }?.first ?: value, value.isNotEmpty()) {
            focus.clearFocus()
            app.show {
                SheetTitle(name)
                for ((label, each) in choices) Option(label, each == value) { choose(each); app.hide() }
            }
        }
    }

    @Composable
    private fun Day(app: App, name: String, value: String, choose: (String) -> Unit) {
        val focus = LocalFocusManager.current
        Line(name, value.ifEmpty { "Any day" }, value.isNotEmpty(), if (value.isEmpty()) null else ({ choose("") })) {
            focus.clearFocus()
            app.show { SheetTitle(name); Calendar(date(value)) { choose(it.toString()); app.hide() } }
        }
    }

    @Composable
    private fun Line(name: String, value: String, set: Boolean, clear: (() -> Unit)? = null, open: () -> Unit) =
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = open).padding(start = 16.dp, end = if (clear == null) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(name, Modifier.weight(1f).padding(vertical = 8.dp), 16, colors.strong, FontWeight.Medium)
            Label(value, Modifier.padding(horizontal = 8.dp).widthIn(max = 180.dp), 15, if (set) colors.accent else colors.quiet, lines = 1)
            if (clear == null) Icon(Icons.Right, colors.quiet, size = 16.dp) else Tap(Icons.Close, "Clear $name", tint = colors.quiet, size = 16.dp, action = clear)
        }
}

/** One month at a time. The year has its own arrows, since a search may go back a long way. */
@Composable
private fun Calendar(chosen: LocalDate?, choose: (LocalDate) -> Unit) = Column(Modifier.padding(horizontal = 16.dp)) {
    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.from(chosen ?: today)) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Turn(month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH), "month") { month = month.plusMonths(it) }
        Turn(month.year.toString(), "year") { month = month.plusYears(it) }
    }
    // Weeks start on Sunday. The empty places before the first day keep every day under its name.
    val days = List(month.atDay(1).dayOfWeek.value % 7) { null } + List(month.lengthOfMonth()) { month.atDay(it + 1) }
    Row(Modifier.clearAndSetSemantics { }) { for (name in "SMTWTFS") Label(name.toString(), Modifier.weight(1f).padding(vertical = 8.dp), 13, colors.quiet, align = TextAlign.Center) }
    for (week in days.chunked(7).let { weeks -> List(6) { weeks.getOrNull(it).orEmpty() } }) Row(Modifier.height(44.dp)) {
        for (place in 0 until 7) {
            val day = week.getOrNull(place)
            if (day == null) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (day == chosen) colors.action else colors.card)
                .clickable(role = Role.Button) { choose(day) }.semantics { selected = day == chosen; contentDescription = day.toString() }, Alignment.Center) {
                Label(day.dayOfMonth.toString(), Modifier.clearAndSetSemantics { }, 16, if (day == chosen) colors.onAction else if (day == today) colors.accent else colors.text, if (day == today) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun Turn(text: String, what: String, turn: (Long) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Tap(Icons.Left, "Previous $what", size = 18.dp) { turn(-1) }
    Label(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 16, colors.strong, FontWeight.Bold)
    Tap(Icons.Right, "Next $what", size = 18.dp) { turn(1) }
}
