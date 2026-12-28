package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** What others did that concerns the reader, and the posts that mention them. */
@Stable
class NotificationsScreen : Screen {
    override val key = "notifications"
    private val verifiedScroll = LazyListState()
    private val sections = listOf(Section("All", Site.notifications, "Nothing to see here — yet", "From likes to reposts and a whole lot more, this is where all the action happens."),
        Section("Verified", Site.notifications, "No verified activity", scroll = verifiedScroll,
            draw = { app, live, padding -> VerifiedActivity(app, live, padding, verifiedScroll) }),
        Section("Mentions", Site.mentions, "Join the conversation", "When someone on X mentions you in a post or reply, you’ll find it here."))
    private val pager = PagerState { sections.size }
    override val place get() = sections[pager.settledPage].place

    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize().nestedScroll(remember(app) { DrawerSwipe(app) })) {
        for (section in sections) Stay(live, section)
        FoldingSections(app, live, pager, sections) {
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MenuButton(app, live)
                Box(Modifier.weight(1f), Alignment.Center) { Label("Notifications", Modifier.semantics { heading() }, 18, colors.strong, FontWeight.Bold, 1) }
                Tap(Icons.Settings, "Notification settings") { app.show {
                    SheetTitle("Notification settings")
                    SheetRow("Manage notifications on X", Icons.BellFill) { app.hide(); app.reveal(Place("/settings/notifications"), "Notification settings") }
                    for ((icon, name) in optionalAlerts) {
                        Switched(name, "Show full alerts on this phone", icon !in app.reading.quiet) { show ->
                            app.reduceAlerts(icon, !show)
                        }
                    }
                } }
            }
        }
    }
}

/** Shades a row the reader has not seen before. */
@Composable
fun Unread(live: Live, key: String, place: Place, row: @Composable () -> Unit) {
    val value = remember(live, live.account.self?.id, place) { live.feeds.info(place.list) }.value
    val fresh = remember(value, key) { value?.optJSONArray("unread")?.let { keys -> (0 until keys.length()).any { keys.optString(it) == key } } == true }
    Box(if (fresh) Modifier.background(colors.unread) else Modifier) { row() }
}

/** One thing that happened. A kind this app does not know has X's own words and a bell. */
@Composable
fun NoticeRow(app: App, data: JSONObject, place: Place) {
    val people = remember(data) { data.optJSONArray("people")?.let { list -> List(list.length()) { Read.author(list.getJSONObject(it)) } }.orEmpty() }
    val icon = data.optString("icon")
    val type = optionalAlerts[icon]
    if (type != null && icon in app.reading.quiet) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("$type · collapsed", Modifier.weight(1f), 14, colors.quiet)
            Pill("Show again", quiet = true) { app.reduceAlerts(icon, false) }
        }
        Divider()
        return
    }
    val palette = colors
    val (glyph, tint) = when (data.optString("icon")) {
        "heart_icon" -> Icons.HeartFill to palette.like
        "retweet_icon" -> Icons.Repost to palette.repost
        "person_icon" -> Icons.Person to palette.accent
        "reply_icon" -> Icons.Reply to palette.accent
        "recommendation_icon" -> Icons.Spark to palette.accent
        "list_icon" -> Icons.Lists to palette.accent
        "milestone_icon" -> Icons.Balloon to palette.accent
        "security_alert_icon" -> Icons.Lock to palette.danger
        else -> Icons.BellFill to palette.accent
    }
    Column(Modifier.fillMaxWidth().clickable { data.optString("to").let { if (it.isEmpty()) app.reveal(place, "Notifications") else app.link(it) } }) {
        Row(Modifier.padding(start = 16.dp)) {
            Icon(glyph, tint, Modifier.padding(top = 16.dp), 28.dp)
            Column(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp).weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (person in people) Avatar(person.avatar, 32.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Open profile") { app.person(person.handle) }.semantics { contentDescription = person.name }, person.square)
                }
                val text = remember(data, palette) {
                    buildAnnotatedString {
                        append(Read.words(data).styled(palette.link))
                        val at = data.optLong("at")
                        if (at > 0) withStyle(SpanStyle(palette.quiet)) { append(" · ${ago(at)}") }
                    }
                }
                BasicText(text, Modifier.padding(top = if (people.isEmpty()) 6.dp else 8.dp), style = style(16, palette.text, height = 21f))
                val detail = data.optString("detail")
                if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 4.dp), 15, palette.quiet, lines = 4)
            }
            Tap(Icons.More, "Notification options", tint = palette.quiet, size = 18.dp) {
                app.show {
                    SheetTitle("Notification options")
                    if (type != null) SheetRow("Collapse " + type.lowercase() + " on this phone", Icons.BellFill) {
                        app.hide()
                        app.reduceAlerts(icon, true)
                    }
                    SheetRow("Manage on X", Icons.Globe) { app.hide(); app.reveal(place, "Notifications") }
                }
            }
        }
        Divider()
    }
}

private val optionalAlerts = mapOf(
    "heart_icon" to "Likes",
    "retweet_icon" to "Reposts",
    "person_icon" to "New followers",
    "recommendation_icon" to "Recommendations",
    "milestone_icon" to "Milestones"
)

private fun App.reduceAlerts(icon: String, reduce: Boolean) {
    if (icon !in optionalAlerts) return
    reading.set(reduced = if (reduce) reading.quiet + icon else reading.quiet - icon)
    tell(if (reduce) "Alerts collapsed on this phone" else "Full alerts restored", "Undo") {
        reading.set(reduced = if (reduce) reading.quiet - icon else reading.quiet + icon)
    }
}

internal fun verifiedBadge(value: String) = value == "blue" || value == "business" || value == "government"

private fun verifiedActivity(row: Entry): Boolean {
    if (verifiedBadge(row.post?.author?.verified.orEmpty())) return true
    if (row.data?.optBoolean("hasVerifiedActor") == true) return true
    val people = row.data?.optJSONArray("people") ?: return false
    return (0 until people.length()).any { verifiedBadge(people.optJSONObject(it)?.optString("verified").orEmpty()) }
}

/** Filter the authors X includes with each group. A group can also contain other people. */
@Composable
private fun VerifiedActivity(app: App, live: Live, padding: PaddingValues, scroll: LazyListState) {
    val scope = rememberCoroutineScope()
    val listing = live.feeds.follow(Site.notifications.list)
    val rows = remember(listing.rows) { listing.rows.filter(::verifiedActivity) }
    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
        item("about") { Label("Loaded activity with at least one verified account", Modifier.padding(16.dp), 14, colors.quiet) }
        posts(app, live, listing, rows, Site.notifications)
        item("more-verified") {
            when {
                listing.problem.isNotEmpty() -> Blank("Couldn’t load activity", "Check your connection.", action = "Try again") {
                    scope.launch { live.reload(Site.notifications) }
                }
                listing.loading || !listing.known -> Bones(count = 2)
                listing.more -> Pill("Check older activity", Modifier.padding(16.dp)) { live.actions.more(listing, Site.notifications) }
                rows.isEmpty() -> Blank("No verified activity", "No matching authors in these notifications.")
            }
        }
    }
}
