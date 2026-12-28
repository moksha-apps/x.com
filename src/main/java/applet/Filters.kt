package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.format.TextStyle
import java.time.LocalDate
import java.time.YearMonth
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
    /** Every filter in use by name, with the search as it would be without it. */
    val each: List<Pair<String, Wanted>> get() = listOfNotNull(
        named(who, WHO) { copy(who = "") }, named(holds, HOLDS) { copy(holds = "") },
        named(replies, listOf("No replies" to "-filter:replies", "Only replies" to "filter:replies")) { copy(replies = "") },
        filter(near, if (near == "me") "Near you" else "Near $near") { copy(near = "") },
        filter(posted, posted) { copy(within = "", since = "", until = "") }, named(language, LANGUAGES) { copy(language = "") },
        filter(exact, "“$exact”") { copy(exact = "") }, filter(any, "Any of: $any") { copy(any = "") }, filter(none, "Without $none") { copy(none = "") },
        filter(tags, "Any of: $tags") { copy(tags = "") }, filter(from, "From ${at(from)}") { copy(from = "") }, filter(to, "To ${at(to)}") { copy(to = "") }, filter(about, "Mentions ${at(about)}") { copy(about = "") },
        filter(minReplies, "$minReplies+ replies") { copy(minReplies = "") }, filter(minReposts, "$minReposts+ reposts") { copy(minReposts = "") }, filter(minLikes, "$minLikes+ likes") { copy(minLikes = "") },
    )
    /** When, in words. X leaves out the day a search runs until, and the reader names the last one that counts. */
    val posted: String get() {
        val (first, last) = date(since) to date(until)?.minusDays(1)
        return when {
            within.isNotEmpty() -> WITHIN.firstOrNull { it.second == within }?.first ?: within
            first != null && last != null -> range(first, last)
            first != null -> "Since ${day(first, true)}"
            last != null -> "Until ${day(last, true)}"
            else -> ""
        }
    }
    private fun at(names: String) = names.split(' ', ',').filter { it.isNotBlank() }.joinToString(", ") { "@" + it.removePrefix("@") }
    private fun filter(value: String, name: String, without: () -> Wanted) = if (value.isBlank()) null else name to without()
    private fun named(value: String, names: List<Pair<String, String>>, without: () -> Wanted) = filter(value, names.firstOrNull { it.second == value }?.first ?: value, without)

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
private val REPLIES = listOf("" to "", "" to "-filter:replies", "" to "filter:replies")
private val HOLDS = listOf("Photos" to "filter:images", "Videos" to "filter:videos", "Links" to "filter:links", "Spaces" to "filter:spaces", "No links" to "-filter:links")

/** The languages X's search knows, by name. */
private val LANGUAGES by lazy {
    listOf("Any" to "") + "ar bn eu bg ca hr cs da nl en fi fr de el gu he hi hu id it ja kn ko mr no fa pl pt ro ru sr sk es sv ta th tr uk ur vi zh"
        .split(' ').map { Locale(it).getDisplayLanguage(Locale.ENGLISH) to it }.sortedBy { it.first }
}

private fun date(text: String) = runCatching { LocalDate.parse(text) }.getOrNull()

private fun day(day: LocalDate, year: Boolean) = "${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}" + if (year && day.year != LocalDate.now().year) " ${day.year}" else ""

/** As in "1 to 5 March". */
private fun range(first: LocalDate, last: LocalDate) = when {
    first == last -> day(last, true)
    YearMonth.from(first) == YearMonth.from(last) -> "${first.dayOfMonth} to ${day(last, true)}"
    else -> "${day(first, first.year != last.year)} to ${day(last, true)}"
}

/** Everything a search can ask for. It starts from the [words] as they are and hands the new ones to [done]. */
@Stable
class FiltersScreen(words: String, private val done: (String) -> Unit) : Screen {
    override val key = "filters"
    override val rises = true
    override val bare = true
    private val before = Wanted.read(words)
    private var wanted by mutableStateOf(before)
    /** The fields few searches need stay folded away until one of them is asked for or in use. */
    private var wide by mutableStateOf(listOf(before.any, before.tags, before.to, before.about, before.near.takeUnless { it == "me" }.orEmpty()).any { it.isNotEmpty() })

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val now = wanted
        val text = now.text
        val long = text.length > WORDS_MAX
        TopBar(app, "Filters", close = true) {
            Pill("Apply", Modifier.padding(end = 12.dp), enabled = text.isNotEmpty() && !long, fill = colors.action, ink = colors.onAction, height = 40.dp) { app.back(); done(text) }
        }
        if (long) Wrong("This search is too long for X. Take something out.", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Eyebrow("From")
            Chips {
                Chip("Anyone", now.who.isEmpty()) { wanted = wanted.copy(who = "") }
                for ((name, value) in WHO.drop(1)) Chip(name, now.who == value) { wanted = wanted.copy(who = value) }
            }
            Chips(Modifier.padding(top = 2.dp)) {
                Chip("Anywhere", now.near.isEmpty()) { wanted = wanted.copy(near = "") }
                Chip("Near you", now.near == "me") { wanted = wanted.copy(near = "me") }
            }
            Eyebrow("Contains")
            Chips { for ((name, value) in HOLDS) Chip(name, now.holds == value) { wanted = wanted.copy(holds = if (now.holds == value) "" else value) } }
            Spacer(Modifier.height(14.dp))
            Typed("All of these words", now.all) { wanted = wanted.copy(all = it) }
            Typed("Exact phrase", now.exact) { wanted = wanted.copy(exact = it.replace("\"", "")) }
            Typed("None of these words", now.none) { wanted = wanted.copy(none = it) }
            Typed("From these accounts", now.from, "@name") { wanted = wanted.copy(from = it) }
            AnimatedVisibility(wide, enter = Motion.unfold, exit = Motion.fold) {
                Column {
                    Typed("Any of these words", now.any) { wanted = wanted.copy(any = it) }
                    Typed("Any of these hashtags", now.tags, "#topic") { wanted = wanted.copy(tags = it) }
                    Typed("To these accounts", now.to, "@name") { wanted = wanted.copy(to = it) }
                    Typed("Mentioning these accounts", now.about, "@name") { wanted = wanted.copy(about = it) }
                    Typed("Near a place", now.near.takeUnless { it == "me" }.orEmpty(), "City or region") { wanted = wanted.copy(near = it.replace("\"", "")) }
                }
            }
            if (!wide) Say("More fields", Modifier.padding(start = 8.dp, bottom = 6.dp)) { wide = true }
            Divider()
            Leading(app, "Posted", now.posted.ifEmpty { "Any time" }) { Posted(app) }
            Leading(app, "Language", LANGUAGES.firstOrNull { it.second == now.language }?.first ?: now.language) { Languages(app) }
            Switched("Leave out replies", "", now.replies == "-filter:replies") { wanted = wanted.copy(replies = if (it) "-filter:replies" else "") }
            Divider()
            Switched("Only replies", "", now.replies == "filter:replies") { wanted = wanted.copy(replies = if (it) "filter:replies" else "") }
            Divider()
            Eyebrow("At least")
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
                Least("Replies", now.minReplies) { wanted = wanted.copy(minReplies = it) }
                Least("Reposts", now.minReposts) { wanted = wanted.copy(minReposts = it) }
                Least("Likes", now.minLikes, true) { wanted = wanted.copy(minLikes = it) }
            }
            if (now.activeFilters > 0) Say("Clear all filters", Modifier.padding(start = 8.dp, top = 12.dp)) { wanted = Wanted(all = wanted.all) }
        }
    }

    @Composable
    private fun Typed(name: String, value: String, hint: String = "", change: (String) -> Unit) =
        Field(value, hint, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), WORDS_MAX, keys = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Text, ImeAction.Next), name = name, change = change)

    @Composable
    private fun RowScope.Least(name: String, value: String, last: Boolean = false, change: (String) -> Unit) =
        Field(value, "0", Modifier.weight(1f), 9, keys = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Number, if (last) ImeAction.Done else ImeAction.Next), name = name) { change(it.filter(Char::isDigit).trimStart('0')) }

    /** One line that opens its choices. */
    @Composable
    private fun Leading(app: App, name: String, value: String, sheet: @Composable () -> Unit) {
        val focus = LocalFocusManager.current
        Line(name, value = value) { focus.clearFocus(); app.show { sheet() } }
        Divider()
    }

    @Composable
    private fun Languages(app: App) {
        SheetTitle("Language")
        for ((name, value) in LANGUAGES) Option(name, value == wanted.language) { wanted = wanted.copy(language = value); app.hide() }
    }

    /** How far back in one tap, or the days themselves. */
    @Composable
    private fun Posted(app: App) {
        var days by remember { mutableStateOf(wanted.since.isNotEmpty() || wanted.until.isNotEmpty()) }
        AnimatedContent(days, transitionSpec = { Motion.swap using SizeTransform { _, _ -> Motion.quick() } }, label = "posted") { exact ->
            Column {
                if (exact) {
                    SheetTitle("Posted between")
                    Calendar(date(wanted.since), date(wanted.until)?.minusDays(1)) { first, last -> wanted = wanted.copy(since = first.toString(), until = last.plusDays(1).toString(), within = ""); app.hide() }
                } else {
                    SheetTitle("Posted")
                    for ((name, value) in WITHIN) Option(if (value.isEmpty()) "Any time" else name, value == wanted.within && wanted.since.isEmpty() && wanted.until.isEmpty()) { wanted = wanted.copy(within = value, since = "", until = ""); app.hide() }
                    SheetRow("Choose the days", Icons.Calendar, end = { Icon(Icons.Right, colors.quiet, size = 18.dp) }) { days = true }
                }
            }
        }
    }
}

/** A first and a last day. A tap on the month's name goes to its year, since a search may look back a long way. */
@Composable
private fun Calendar(from: LocalDate?, to: LocalDate?, done: (LocalDate, LocalDate) -> Unit) = Column(Modifier.padding(horizontal = 16.dp)) {
    val today = remember { LocalDate.now() }
    var first by remember { mutableStateOf(from ?: to) }
    var last by remember { mutableStateOf(to ?: from) }
    var month by remember { mutableStateOf(YearMonth.from(last ?: today)) }
    var years by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Tap(Icons.Left, "Previous month", enabled = !years) { month = month.minusMonths(1) }
        Box(Modifier.heightIn(min = 44.dp).clip(corner(12.dp)).clickable(onClickLabel = "Choose a year", role = Role.Button) { years = !years }.padding(horizontal = 12.dp), Alignment.Center) {
            Label("${month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${month.year}", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 16, colors.strong, FontWeight.Bold)
        }
        Tap(Icons.Right, "Next month", enabled = !years && month < YearMonth.from(today)) { month = month.plusMonths(1) }
    }
    if (years) FlowRow(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        for (year in today.year downTo 2006) Chip(year.toString(), year == month.year) { month = minOf(month.withYear(year), YearMonth.from(today)); years = false }
    } else {
        // Weeks start on Monday. The empty places before the first day keep every day under its name.
        val days = List(month.atDay(1).dayOfWeek.value - 1) { null } + List(month.lengthOfMonth()) { month.atDay(it + 1) }
        Row(Modifier.clearAndSetSemantics { }) { for (name in "MTWTFSS") Label(name.toString(), Modifier.weight(1f).padding(vertical = 8.dp), 12, colors.quiet, align = TextAlign.Center, family = Mono) }
        for (week in days.chunked(7).let { weeks -> List(6) { weeks.getOrNull(it).orEmpty() } }) Row(Modifier.height(44.dp)) {
            for (place in 0 until 7) {
                val day = week.getOrNull(place)
                val (start, end) = first to last
                val chosen = day != null && start != null && end != null && day >= start && day <= end
                if (day == null) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 2.dp).background(if (chosen) colors.action else Color.Transparent)
                    .clickable(day <= today, role = Role.Button) {
                        // The first tap starts over, and the second ends what it began.
                        if (start == null || start != end || day == start) { first = day; last = day } else { first = minOf(start, day); last = maxOf(start, day) }
                    }.semantics { selected = chosen; contentDescription = day(day, true) }, Alignment.Center) {
                    Label(day.dayOfMonth.toString(), Modifier.clearAndSetSemantics { }, 14.5, if (chosen) colors.onAction else if (day > today) colors.divider else if (day == today) colors.accent else colors.text, if (chosen || day == today) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
    val (start, end) = first to last
    Wide(if (start == null || end == null) "Choose a day" else "Use ${range(start, end)}", Modifier.padding(top = 10.dp, bottom = 8.dp), enabled = start != null) { if (start != null && end != null) done(start, end) }
}
