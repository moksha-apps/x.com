package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The website answers about 35 posts at a time and takes a few seconds, so more are asked for well before the end. */
private const val AHEAD = 20

/**
 * Whether the page and the tab that something is drawn in are the ones the reader has settled on. The page below and the tabs
 * beside are drawn as well, but they ask for nothing and play nothing.
 */
val LocalSettled = staticCompositionLocalOf { { true } }

/** Where a video stands: the row [key] of one list. The same post may be in two lists at once, and only one of them shows its video. */
data class Seat(val list: LazyListState, val key: Any)

/** The seat of the video that is being drawn. */
val LocalSeat = staticCompositionLocalOf<Seat?> { null }

/** What stands in [key] of the list [scroll], with a seat if it has a video of its own. */
@Composable
fun Seated(scroll: LazyListState?, key: Any, post: Post?, content: @Composable () -> Unit) {
    if (scroll == null || post?.film != true) content() else CompositionLocalProvider(LocalSeat provides remember(scroll, key) { Seat(scroll, key) }, content = content)
}

/** A video that may play in the list by itself. */
private val Post.film get() = media.size == 1 && media[0].video.isNotEmpty()

/** A list of posts that asks the website for more as the reader nears the end. */
@Composable
fun Timeline(app: App, live: Live, listing: Listing, scroll: LazyListState, place: Place, padding: PaddingValues, modifier: Modifier = Modifier, rows: List<Entry> = listing.rows, newest: () -> Unit = {}, head: (@Composable () -> Unit)? = null, over: (@Composable (Entry, Boolean) -> Unit)? = null) {
    Ahead(app, live, listing, place) { listing.rows.size - scroll.firstVisibleItemIndex < AHEAD }
    val paused = if (place == Site.forYou) app.pins.paused else emptyMap()
    AutoPlay(app, scroll) { key ->
        rows.find { it.key == key }?.post?.takeUnless { post -> paused.keys.any { matchesTopic(post.text, it) } }
    }
    LazyColumn(modifier.fillMaxSize(), scroll, padding) {
        if (head != null) item("head", "head") { head() }
        posts(app, live, listing, rows, place, scroll, over = over)
        foot(app, live, listing, place, newest)
    }
}

/** Asks for the next rows while [near] says the reader gets close to the end. */
@Composable
fun Ahead(app: App, live: Live, listing: Listing, place: Place, near: () -> Boolean) {
    val page = LocalPage.current
    val settled = LocalSettled.current
    // The page below stays drawn, and so does the tab beside this one, but the website belongs to the one that is read.
    val close by remember(listing, page, settled) { derivedStateOf { app.faces(page) && settled() && live.account.open && near() } }
    LaunchedEffect(listing, close, listing.known, listing.rows.size, listing.loading, listing.problem) {
        if (close && listing.known && listing.rows.isNotEmpty() && listing.more && !listing.apart && !listing.loading && listing.problem.isEmpty()) live.actions.more(listing, place) { app.faces(page) && settled() }
    }
}

/** [over] draws what stands above a row, as a part of it, so a row's number is also its place among the posts. */
fun LazyListScope.posts(app: App, live: Live, listing: Listing, rows: List<Entry>, place: Place, scroll: LazyListState, picked: Boolean = false, over: (@Composable (Entry, Boolean) -> Unit)? = null) =
    items(rows, { it.key }, { it.post?.let { post -> if (post.media.isEmpty()) "text" else post.media[0].type } ?: it.kind }) { row ->
        if (picked) Veil(stand = { Bones(count = 1, pictures = false) }) { OneRow(app, live, listing, row, place, scroll) }
        else if (over != null) Column { over(row, row === rows[0]); OneRow(app, live, listing, row, place, scroll) }
        else if (place.list.startsWith("notifications:")) Unread(live, row.key, place) { OneRow(app, live, listing, row, place, scroll) } else OneRow(app, live, listing, row, place, scroll)
    }

/** Every kind of row a list can hold. A new kind gets its line here and its drawing in the file of its part. */
@Composable
private fun OneRow(app: App, live: Live, listing: Listing, row: Entry, place: Place, scroll: LazyListState, page: Screen? = LocalPage.current) = when (row.kind) {
    "post", "gone" -> {
        val post = row.post
        val paused = if (place == Site.forYou) app.pins.paused else emptyMap()
        val hidden = post != null && paused.isNotEmpty() && remember(post, paused) { paused.keys.any { matchesTopic(post.text, it) } }
        if (hidden) {
            LaunchedEffect(post) { if (app.playback.seat == Seat(scroll, row.key)) app.playback.stop() }
            SheetRow("Topic snoozed · Manage", Icons.Clock) { app.show { SnoozeOptions(app) } }
        } else Seated(scroll, row.key, post) { PostRow(app, live, row, place) }
    }
    "more" -> ShowReplies(row, listing.opening == row.key) { live.actions.replies(listing, row, place, { app.faces(page) }) {
        app.onSite(place, "Replies", "Scroll down to “${row.data?.optString("text")?.points(60).orEmpty().ifEmpty { "Show more replies" }}” and press it.")
    } }
    "title" -> Titled(row.data?.optString("text").orEmpty(), row.data?.optString("to").orEmpty()) { app.more(it) }
    "link" -> Label(row.data?.optString("text").orEmpty(), Modifier.fillMaxWidth().clickable(role = Role.Button) { app.more(row.data?.optString("to").orEmpty()) }
        .padding(horizontal = 16.dp, vertical = 14.dp), 14, colors.link, FontWeight.Bold)
    "note" -> Label(row.data?.optString("text").orEmpty(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 15, colors.quiet)
    "list" -> row.data?.let { ListRow(app, live, it, plain = place.list.startsWith("search:")) } ?: Unit
    "community" -> row.data?.let { CommunityRow(app, it, joining = true) } ?: Unit
    "trend" -> row.data?.let { TrendRow(app, it, place) } ?: Unit
    "story" -> row.data?.let { StoryRow(app, it, place == Site.explore && listing.rows.firstOrNull { each -> each.kind == "story" } === row) } ?: Unit
    "event" -> row.data?.let { EventRow(app, it) } ?: Unit
    "notice" -> row.data?.let { NoticeRow(app, it, place) } ?: Unit
    "person" -> row.person?.let { PersonRow(app, live, it, place) } ?: Unit
    else -> Unit
}

/** The name of a block inside a list, and the way to the rest of it when X gives one. */
@Composable
private fun Titled(text: String, to: String, open: (String) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(text, Modifier.weight(1f).padding(vertical = 12.dp).semantics { heading() }, 18, colors.strong, FontWeight.Bold)
        if (to.isNotEmpty()) Say("Show more") { open(to) }
    }

/** Stands for replies the website holds back. Three dashes continue the line of the conversation above it. */
@Composable
private fun ShowReplies(row: Entry, busy: Boolean, open: () -> Unit) {
    val line = colors.line
    val words = row.data?.optString("text").orEmpty()
    // X words this one as a warning, so it stays quieter than the others.
    val poor = words.contains("spam", true) || words.contains("offensive", true) || words.contains("probable", true)
    Column(Modifier.fillMaxWidth().clickable(!busy, role = Role.Button, onClick = open)) {
        Row(Modifier.heightIn(min = 48.dp).fillMaxWidth().drawBehind {
            if (row.above) repeat(3) { drawRect(line, Offset(35.dp.toPx(), (4 + it * 9).dp.toPx()), Size(2.dp.toPx(), 5.dp.toPx())) }
        }.padding(start = if (row.above) 67.dp else 16.dp, end = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (poor) Icon(Icons.Hidden, colors.quiet, size = 18.dp)
            Label(words, Modifier.weight(1f, false), 14, if (poor) colors.quiet else colors.link, if (poor) FontWeight.Medium else FontWeight.Bold)
            if (busy) Ring(size = 18.dp) else if (!poor) Icon(Icons.Down, colors.link, size = 16.dp)
        }
        Divider()
    }
}

/** The end of a list: more is coming, it stopped, or there is nothing left. */
fun LazyListScope.foot(app: App, live: Live, listing: Listing, place: Place, newest: () -> Unit = {}) = item("foot", "foot") {
    val page = LocalPage.current
    Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), Alignment.Center) {
        when {
            listing.problem.isNotEmpty() -> Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Label(when (listing.problem) {
                    "limit" -> "X is limiting how much you can load. It clears by itself."
                    "changed" -> "X changed this page, so the rest can’t be read yet."
                    else -> "X didn’t answer."
                }, size = 15, color = colors.quiet)
                Pill("Try again", quiet = true) { live.retry(listing, place) { app.faces(page) } }
            }
            listing.apart -> Pill("Show newest posts", fill = colors.action, ink = colors.onAction, action = newest)
            listing.more -> Ring()
            listing.caughtUp -> Label("That’s everything", Modifier.padding(16.dp), 14, colors.quiet, FontWeight.Medium)
        }
    }
}

/** Asks for the next rows, or for the whole list when it has not even begun. */
private fun Live.retry(listing: Listing, place: Place, still: () -> Boolean) {
    if (listing.known && listing.rows.isNotEmpty() && listing.more) return actions.more(listing, place, still)
    listing.problem = ""
    account.scope.launch { reload(place); if (still() && (listing.rows.isEmpty() || !listing.known) && listing.problem.isEmpty()) listing.problem = "failed" }
}

/** Plays the video nearest the middle of the screen once the list is at rest. */
@Composable
fun AutoPlay(app: App, scroll: LazyListState, post: (Any) -> Post?) {
    val find by rememberUpdatedState(post)
    val page = LocalPage.current
    val settled = LocalSettled.current
    LaunchedEffect(scroll, settled) {
        fun playable(key: Any) = find(key)?.takeIf { it.film && !it.sensitive }
        var mine: Seat? = null
        // Which rows are there says nothing while the list moves, and asking would begin all of this anew with every row. At
        // rest others can take their place without the list moving at all, and a row can get another film or lose the one it had.
        try { snapshotFlow { scroll.isScrollInProgress.let { moving -> listOf(moving, if (moving) null else scroll.layoutInfo.visibleItemsInfo.map { item -> item.key to playable(item.key)?.let { it.id + " " + it.media[0].video } }, app.visits.top === page && settled(), app.live?.account?.open, app.covered, app.small) } }.collectLatest { (moving, _, top) ->
            // Under another page or beside the tab that is read nothing plays. What plays there is not this list's to stop.
            if (top == false) { if (mine != null && app.playback.seat == mine) app.playback.stop(); mine = null; return@collectLatest }
            // Nothing begins behind a sheet or on a page that hides. It does once that is over, also in place of a video that was heard.
            if (app.covered || app.live?.account?.open != true && page?.personal(app.live?.feeds) != false) return@collectLatest
            // The small window keeps what it plays.
            if (app.small != null || moving == true || !app.autoplays()) return@collectLatest
            delay(180)
            val layout = scroll.layoutInfo
            val middle = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            val film = layout.visibleItemsInfo.mapNotNull { item ->
                val found = playable(item.key) ?: return@mapNotNull null
                Seat(scroll, item.key) to found.id to kotlin.math.abs(item.offset + item.size / 2 - middle)
            }.filter { it.second < layout.viewportSize.height / 2 }.minByOrNull { it.second }?.first
            mine = film?.first
            if (film != null) app.playback.want(film.second, seat = film.first) else app.playback.stop()
        } } finally {
            // The list is gone, and so is the place that this played in. The small window has none.
            if (mine != null && app.small == null && app.playback.seat == mine) app.playback.stop()
        }
    }
}
