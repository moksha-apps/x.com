package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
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
import org.json.JSONObject

/** What others did that concerns the reader, and the posts that mention them. */
@Stable
class NotificationsScreen : Screen {
    override val key = "notifications"
    private val sections = listOf(Section("All", Site.notifications, "Nothing to see here — yet", "From likes to reposts and a whole lot more, this is where all the action happens."),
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
                Tap(Icons.Settings, "Notification settings") { app.reveal(Place("/settings/notifications"), "Notification settings") }
            }
        }
    }

    /** A reader at the first row stays there when newer ones join above it. */
    @Composable
    private fun Stay(live: Live, section: Section) {
        val first = remember(live, live.account.self?.id) { live.feeds.follow(section.place.list) }.rows.firstOrNull()?.key
        DisposableEffect(first) {
            if (!section.scroll.canScrollBackward) section.scroll.requestScrollToItem(0)
            onDispose {}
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
            Tap(Icons.More, "Notification options", tint = palette.quiet, size = 18.dp) { app.reveal(place, "Notifications") }
        }
        Divider()
    }
}
