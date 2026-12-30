package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** What others did that concerns the reader, and the posts that mention them. */
@Stable
class NotificationsScreen : Screen {
    override val key = "notifications"
    private val verifiedScroll = LazyListState()
    private var write: () -> Unit = {}
    private val sections: List<Section> = listOf(
        Section("All", Site.notifications, "Quiet so far", "When someone likes, replies or follows, it shows here.", action = "Write a post", art = Art.STILL) { write() },
        Section("Mentions", Site.mentions, "No mentions yet", "When someone writes your name in a post or reply, it shows here.", art = Art.STILL),
        Section("Verified", Site.notifications, "", scroll = verifiedScroll, draw = { app, live, padding -> VerifiedActivity(app, live, padding, verifiedScroll, front()) }))
    private val pager: PagerState = PagerState { sections.size }
    private fun front(): Boolean = pager.settledPage == sections.lastIndex
    override val place get() = sections[pager.settledPage].place
    /** Its frame may stay. The rows are the reader's, so they wait for the proof. */
    override fun personal(feeds: Feeds?) = false

    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize().nestedScroll(remember(app) { DrawerSwipe(app) })) {
        write = { app.compose() }
        for (section in sections) Stay(live, section)
        FoldingSections(app, live, pager, sections, picked = true) {
            MainBar("Notifications", start = { MenuButton(app, live) }) { Tap(Icons.Settings, "Notification settings") { app.open(alertSettings()) } }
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
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("$type · collapsed", Modifier.weight(1f), 13.5, colors.quiet)
            Say("Show") { app.reduceAlerts(icon, false) }
        }
        Divider()
        return
    }
    val palette = colors
    val (glyph, tint) = when (icon) {
        "heart_icon" -> Icons.HeartFill to palette.like
        "retweet_icon" -> Icons.Repost to palette.repost
        "person_icon" -> Icons.Person to palette.strong
        "reply_icon" -> Icons.Reply to palette.strong
        "recommendation_icon" -> Icons.Spark to palette.strong
        "list_icon" -> Icons.Lists to palette.strong
        "milestone_icon" -> Icons.Balloon to palette.strong
        "security_alert_icon" -> Icons.Lock to palette.strong
        else -> Icons.Bell to palette.strong
    }
    val to = data.optString("to")
    Column(Modifier.fillMaxWidth().clickable {
        val self = app.live?.account?.self
        when {
            icon == "person_icon" && people.size > 1 && self != null -> app.named(self.author) { app.open(NewFollowersScreen(it)) }
            icon == "person_icon" && people.size == 1 -> app.person(people[0])
            to.isEmpty() -> app.reveal(place, "Notifications")
            else -> app.link(to)
        }
    }) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(12.dp)) {
            Icon(glyph, tint, Modifier.padding(top = 18.dp), 20.dp)
            Column(Modifier.padding(vertical = 13.dp).weight(1f)) {
                if (people.isNotEmpty()) Row(Modifier.padding(bottom = 7.dp), Arrangement.spacedBy(5.dp)) {
                    for (person in people.take(FACES)) Avatar(person.avatar, 30.dp, Modifier.clip(if (person.square) corner(4.dp) else CircleShape).clickable(onClickLabel = "Open profile") { app.person(person) }.semantics { contentDescription = person.name }, person.square)
                }
                val text = remember(data, palette) {
                    buildAnnotatedString {
                        // X marks the names in its sentence. They stand out by weight, and the whole row opens the same thing.
                        val words = Read.words(data)
                        append(Words(words.text, words.spans.map { Span(it.start, it.end, "bold", "") }).styled(palette.strong))
                        val at = data.optLong("at")
                        if (at > 0) withStyle(SpanStyle(palette.quiet)) { append(" ·\u00a0${ago(at)}") }
                    }
                }
                BasicText(text, style = style(15, palette.text, height = 21f))
                val detail = data.optString("detail")
                if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 3.dp), 13.5, palette.quiet, lines = 2, height = 19f)
            }
            Tap(Icons.More, "Notification options", Modifier.padding(top = 5.dp), palette.quiet, 18.dp) {
                app.show {
                    SheetTitle("This notification")
                    if (type != null) SheetRow("See fewer like this", Icons.BellOff, detail = "Folds ${type.lowercase()} into one line on this phone") { app.hide(); app.reduceAlerts(icon, true) }
                    said(to)?.let { post ->
                        val mark = remember { app.live?.feeds?.mark(post) }
                        val quiet = mark?.quieted == true
                        SheetRow(if (quiet) "Unmute this conversation" else "Mute this conversation", if (quiet) Icons.SoundOn else Icons.SoundOff) { app.quietConversation(post, !quiet) }
                    }
                    SheetRow("Notification settings", Icons.Settings) { app.hide(); app.open(alertSettings()) }
                }
            }
        }
        Divider()
    }
}

private const val FACES = 6

/** The post a notification leads to, of which only the address is known. */
private fun said(to: String): Post? = Regex("/([A-Za-z0-9_]{1,15})/status/(\\d+)").find(to)?.let { found ->
    val (handle, id) = found.destructured
    Read.post(JSONObject().put("id", id).put("author", JSONObject().put("handle", handle)))
}

internal val optionalAlerts = mapOf(
    "heart_icon" to "Likes",
    "retweet_icon" to "Reposts",
    "person_icon" to "New followers",
    "recommendation_icon" to "Recommendations",
    "milestone_icon" to "Milestones"
)

internal fun App.reduceAlerts(icon: String, reduce: Boolean) {
    if (icon !in optionalAlerts) return
    reading.set(reduced = if (reduce) reading.quiet + icon else reading.quiet - icon)
    tell(if (reduce) "You’ll see fewer of these" else "These show in full again", "Undo") {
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

/** How many times it asks for older activity before the reader is asked. */
private const val LOOKS = 4

/** Filter the authors X includes with each group. A group can also contain other people. */
@Composable
private fun VerifiedActivity(app: App, live: Live, padding: PaddingValues, scroll: LazyListState, front: Boolean) {
    val scope = rememberCoroutineScope()
    val page = LocalPage.current
    val listing = live.feeds.follow(Site.notifications.list)
    val rows = remember(listing.rows) { listing.rows.filter(::verifiedActivity) }
    // While the end is in sight it goes on by itself. Each one found starts the count again.
    var left by remember(rows.size) { mutableIntStateOf(LOOKS) }
    var late by remember(live) { mutableStateOf(false) }
    var trying by remember(live) { mutableStateOf(false) }
    LaunchedEffect(listing.known) { if (listing.known) late = false }
    // The same wait as in All. A watch that ends and begins again is no answer, so it does not start this over.
    Overdue(app, front && !listing.known && !late && !trying, 20_000, listing) { late = true }
    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
        posts(app, live, listing, rows, Site.notifications, scroll)
        item("more-verified") {
            val goes = front && listing.known && listing.more && !listing.loading && listing.problem.isEmpty() && left > 0
            LaunchedEffect(goes) { if (goes) { left--; live.actions.more(listing, Site.notifications) { app.faces(page) } } }
            when {
                (listing.problem.isNotEmpty() || late) && !trying -> Failed(app, Site.notifications, listing.problem) {
                    late = false
                    trying = true
                    scope.launch { try { live.reload(Site.notifications) } finally { trying = false } }
                }
                trying || listing.loading || !listing.known || goes -> Bones(count = if (rows.isEmpty()) 8 else 2, pictures = false)
                listing.more -> Pill("Check older activity", Modifier.padding(16.dp), quiet = true) { left = LOOKS }
                rows.isEmpty() -> Blank("Nothing here yet", "Likes, mentions and replies from verified accounts show here.", art = Art.FLOWER)
            }
        }
    }
}
