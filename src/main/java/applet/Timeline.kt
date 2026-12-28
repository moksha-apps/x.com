package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The website answers about 35 posts at a time and takes a few seconds, so more are asked for well before the end. */
private const val AHEAD = 20

/** A list of posts that asks the website for more as the reader nears the end. */
@Composable
fun Timeline(app: App, live: Live, listing: Listing, scroll: LazyListState, place: Place, padding: PaddingValues, modifier: Modifier = Modifier, rows: List<Entry> = listing.rows, newest: () -> Unit = {}, head: (@Composable () -> Unit)? = null) {
    Ahead(app, live, listing, place) { listing.rows.size - scroll.firstVisibleItemIndex < AHEAD }
    val paused = if (place == Site.forYou) app.pins.paused else emptyMap()
    AutoPlay(app, scroll) { key ->
        rows.find { it.key == key }?.post?.takeUnless { post -> paused.keys.any { matchesTopic(post.text, it) } }
    }
    LazyColumn(modifier.fillMaxSize(), scroll, padding) {
        if (head != null) item("head", "head") { head() }
        posts(app, live, listing, rows, place)
        foot(app, live, listing, place, newest)
    }
}

/** Asks for the next rows while [near] says the reader gets close to the end. */
@Composable
fun Ahead(app: App, live: Live, listing: Listing, place: Place, near: () -> Boolean) {
    val page = LocalPage.current
    // The page below stays drawn, but the website belongs to the one on top.
    val close by remember(listing, page) { derivedStateOf { app.visits.top === page && near() } }
    LaunchedEffect(listing, close, listing.known, listing.rows.size, listing.loading, listing.problem, live.account.covered) {
        if (close && listing.known && listing.rows.isNotEmpty() && listing.more && !listing.apart && !listing.loading && listing.problem.isEmpty()) live.actions.more(listing, place)
    }
}

fun LazyListScope.posts(app: App, live: Live, listing: Listing, rows: List<Entry>, place: Place) =
    items(rows, { it.key }, { it.post?.let { post -> if (post.media.isEmpty()) "text" else post.media[0].type } ?: it.kind }) { row ->
        if (place.list.startsWith("notifications:")) Unread(live, row.key, place) { OneRow(app, live, listing, row, place) } else OneRow(app, live, listing, row, place)
    }

/** Every kind of row a list can hold. A new kind gets its line here and its drawing in the file of its part. */
@Composable
private fun OneRow(app: App, live: Live, listing: Listing, row: Entry, place: Place) = when (row.kind) {
    "post", "gone" -> {
        val post = row.post
        val paused = if (place == Site.forYou) app.pins.paused else emptyMap()
        val hidden = post != null && paused.isNotEmpty() && remember(post, paused) { paused.keys.any { matchesTopic(post.text, it) } }
        if (hidden) {
            LaunchedEffect(post) { if (app.playback.current == post?.id) app.playback.stop() }
            SheetRow("Topic snoozed · Manage", Icons.Clock) { app.show { SnoozeOptions(app) } }
        } else PostRow(app, live, row, place)
    }
    "more" -> ShowReplies(row, listing.opening == row.key) { live.actions.replies(listing, row, place) }
    "title" -> Label(row.data?.optString("text").orEmpty(), Modifier.padding(horizontal = 16.dp, vertical = 12.dp).semantics { heading() }, 20, colors.strong, FontWeight.ExtraBold)
    "link" -> Label(row.data?.optString("text").orEmpty(), Modifier.fillMaxWidth().clickable(role = Role.Button) { app.more(row.data?.optString("to").orEmpty()) }
        .padding(horizontal = 16.dp, vertical = 14.dp), 15, colors.link)
    "note" -> Label(row.data?.optString("text").orEmpty(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 15, colors.quiet)
    "list" -> row.data?.let { ListRow(app, live, it) } ?: Unit
    "community" -> row.data?.let { CommunityRow(app, it) } ?: Unit
    "trend" -> row.data?.let { TrendRow(app, it, place) } ?: Unit
    "story" -> row.data?.let { StoryRow(app, it) } ?: Unit
    "event" -> row.data?.let { EventRow(app, it) } ?: Unit
    "notice" -> row.data?.let { NoticeRow(app, it, place) } ?: Unit
    "person" -> row.person?.let { PersonRow(app, live, it, place) } ?: Unit
    else -> Unit
}

/** Stands for replies the website holds back. Three dashes continue the line of the conversation above it. */
@Composable
private fun ShowReplies(row: Entry, busy: Boolean, open: () -> Unit) {
    val line = colors.line
    Column(Modifier.fillMaxWidth().clickable(!busy, role = Role.Button, onClick = open)) {
        Row(Modifier.heightIn(min = 48.dp).fillMaxWidth().drawBehind {
            if (row.above) repeat(3) { drawRect(line, Offset(31.dp.toPx(), (4 + it * 9).dp.toPx()), Size(2.dp.toPx(), 5.dp.toPx())) }
        }.padding(start = 64.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(row.data?.optString("text").orEmpty(), Modifier.weight(1f), 16, colors.link)
            if (busy) Ring(size = 20.dp)
        }
        Divider()
    }
}

/** The end of a list: more is coming, it stopped, or there is nothing left. */
fun LazyListScope.foot(app: App, live: Live, listing: Listing, place: Place, newest: () -> Unit = {}) = item("foot", "foot") {
    Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), Alignment.Center) {
        when {
            listing.problem.isNotEmpty() -> Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Label(if (listing.problem == "limit") "X is limiting how much you can read for now" else "Something went wrong. Try loading again.", size = 15, color = colors.quiet)
                Pill("Retry", fill = colors.action, ink = colors.onAction) { live.retry(listing, place) }
            }
            listing.apart -> Pill("Show newest posts", fill = colors.action, ink = colors.onAction, action = newest)
            listing.more -> Ring()
            listing.caughtUp -> Label("You’re caught up", Modifier.padding(16.dp), 16, colors.strong, FontWeight.Bold)
            else -> Spacer(Modifier.size(5.dp).background(colors.divider, androidx.compose.foundation.shape.CircleShape))
        }
    }
}

/** Asks for the next rows, or for the whole list when it has not even begun. */
private fun Live.retry(listing: Listing, place: Place) {
    if (listing.known && listing.rows.isNotEmpty() && listing.more) return actions.more(listing, place)
    listing.problem = ""
    account.scope.launch { reload(place); if ((listing.rows.isEmpty() || !listing.known) && listing.problem.isEmpty()) listing.problem = "failed" }
}

/** Plays the video nearest the middle of the screen once the list is at rest. */
@Composable
fun AutoPlay(app: App, scroll: LazyListState, post: (Any) -> Post?) {
    val find by rememberUpdatedState(post)
    val page = LocalPage.current
    LaunchedEffect(scroll) {
        var mine = ""
        snapshotFlow { listOf(scroll.isScrollInProgress, scroll.firstVisibleItemIndex, app.visits.top === page, app.live?.account?.shown) }.collectLatest { (moving, _, top) ->
            // Under another page nothing plays, unless that page plays something itself.
            if (top == false) { if (mine.isNotEmpty() && app.playback.current == mine) app.playback.stop(); return@collectLatest }
            if (moving == true || !app.autoplays()) return@collectLatest
            delay(180)
            val layout = scroll.layoutInfo
            val middle = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            val film = layout.visibleItemsInfo.mapNotNull { item ->
                val found = find(item.key)?.takeIf { it.media.size == 1 && !it.sensitive && it.media[0].video.isNotEmpty() } ?: return@mapNotNull null
                found to kotlin.math.abs(item.offset + item.size / 2 - middle)
            }.filter { it.second < layout.viewportSize.height / 2 }.minByOrNull { it.second }?.first
            mine = film?.id.orEmpty()
            if (film != null) app.playback.want(film.id) else app.playback.stop()
        }
    }
}
