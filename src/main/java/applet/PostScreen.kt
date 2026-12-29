package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** One post with the posts above it and its replies. [seed] is the row it was opened from, so it is drawn at once. */
@Stable
class PostScreen(private val id: String, handle: String, private val seed: Post?) : Screen {
    override val key = "post:$id"
    /** The post as X last gave it. Only one that anybody can read keeps its page in sight. */
    private var shown by mutableStateOf(seed)
    override fun personal(feeds: Feeds?) = shown?.let { feeds?.open(it) } != true
    private val places = Order.entries.associateWith { Site.post(handle, id, it) }
    private var order by mutableStateOf(Order.RELEVANT)
    override val place get() = places.getValue(order)
    private val scroll = LazyListState()

    /** The field at the foot takes the place of the tabs. */
    override val bare = true

    private var answer: Answer? = null

    /** How many of the replies are made. The first ones come a frame apart, since a screen full of them takes too long for one. */
    private var made by mutableIntStateOf(0)

    override fun hold(live: Live) { answer?.hold(live) }
    override fun close(live: Live) { for (place in places.values) live.feeds.forget(place.list); answer?.close(live) }

    /** X keeps the place of a post that is gone, under the same key. */
    private fun reads(row: Entry) = row.post?.id == id || row.kind == "gone" && row.key.endsWith("tweet-$id")

    @Composable
    override fun Draw(app: App, live: Live) {
        val place = place
        val listing = remember(live, live.account.self?.id, place) { live.feeds.follow(place.list) }
        val first = remember(live, live.account.self?.id) { live.feeds.follow(places.getValue(Order.RELEVANT).list) }
        val choose = remember(live) { { next: Order -> order = next } }
        // What X answers while the page is on its way in waits until it stands, so neither takes frames from the other.
        // The field for a reply is made in the frame before that. Until then a plain picture of it stands there.
        var writes by remember { mutableStateOf(false) }
        var ready by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { snapshotFlow { app.visits.still }.first { it }; writes = true; withFrameNanos { }; ready = true }
        val early = remember(listing) { Triple(listing.rows, listing.known, first.rows) }
        val given = if (ready) listing.rows else early.first
        val known = if (ready) listing.known else early.second
        // The post itself stays while its replies are read in another order.
        val rows = given.ifEmpty { val other = if (ready) first.rows else early.third; other.take(other.indexOfFirst(::reads) + 1) }
        val middle = remember(rows) { rows.indexOfFirst(::reads) }
        // Once X has answered, its word counts and not the row this was opened from.
        val main = if (middle >= 0) rows[middle].post else seed
        SideEffect { shown = main }
        val above = if (middle > 0) rows.subList(0, middle) else emptyList()
        val below = if (middle >= 0) rows.subList(middle + 1, rows.size) else emptyList()
        // The text that was kept of it is asked for by its number, since the list of what is saved may not be complete yet.
        val gone = main == null && middle >= 0
        val kept = remember(live) { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(gone, live.library.shelf, live.library.version) {
            if (!gone || live.library.shelf != Shelf.READY) return@LaunchedEffect
            if (said { kept.value = live.library.item(id) != null }.isNotEmpty()) kept.value = null
        }
        // Without posts above it there is nothing else to read here. The page may still be on its way in.
        LaunchedEffect(kept.value, app.visits.still) { if (gone && kept.value == true && above.isEmpty()) app.swap(this@PostScreen, SavedCopyScreen(id)) }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val rest = (LocalConfiguration.current.screenHeightDp * .7f).dp
        // They wait until the page stands, since each one takes the better part of a frame.
        LaunchedEffect(below.isEmpty(), ready) {
            if (below.isEmpty()) made = 0 else if (ready) { while (made < SCREENFUL) { withFrameNanos { }; made++ }; made = Int.MAX_VALUE }
        }
        val growing = below.isNotEmpty() && made < SCREENFUL
        // The words of the post answer the tap. What stands below them is made in the next frame, which is the last one before the page moves.
        // An effect alone may still run within the first one, and what follows the wait only counts from the frame after.
        var settled by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { withFrameNanos { settled = true } }
        Box(Modifier.fillMaxSize()) {
            // Reading on follows the rows that stand here. Live ones that came during the move count from the moment they show.
            val onward = ready && middle >= 0 && listing.more
            LaunchedEffect(listing, onward) {
                if (onward) snapshotFlow {
                    val near = listing.rows.size - scroll.firstVisibleItemIndex < 15
                    listing.rows.size to (near && app.faces(this@PostScreen) && live.account.open && listing.rows.isNotEmpty() && !listing.loading && listing.problem.isEmpty())
                }.collect { (_, wanted) -> if (wanted) live.actions.more(listing, place) { app.faces(this@PostScreen) } }
            }
            // Without a connection the website never answers at all.
            Overdue(app, !listing.known && listing.problem.isEmpty(), 20_000, listing) { listing.problem = "failed" }
            AutoPlay(app, scroll) { key -> if (key == "main") main else rows.find { it.key == key }?.post }
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(top = top, bottom = bottom + 76.dp)) {
                posts(app, live, listing, above, place, scroll)
                // Its key never changes, so the posts above it arrive without moving what is being read.
                item("main", "main") {
                    if (main != null) Seated(scroll, "main", main) { Focal(app, live, main, above.isNotEmpty(), place, order, settled, choose) }
                    else if (middle < 0 && (!ready || listing.problem.isEmpty())) Bones(count = 3)
                    else if (middle < 0) Failed(app, null) { listing.problem = ""; live.web.reload() }
                    else Blank("This post is gone", "It was deleted, or the account is closed. " + when (kept.value) { true -> "The text you saved is still here."; false -> "You didn’t save it here."; null -> "If you saved it, the text is in Saved." },
                        action = if (kept.value == true) "Open the saved copy" else "Look in Saved", art = Art.DUSK, more = { Pill("Back", quiet = true, height = 46.dp) { app.back() } }) {
                        app.open(if (kept.value == true) SavedCopyScreen(id) else SavedScreen())
                    }
                }
                // The post may stand alone. Which replies X puts under it, and in what order, is for the reader.
                posts(app, live, listing, if (made < below.size) below.take(made) else below, place, scroll, picked = true)
                if (main != null && (!known && below.isEmpty() || growing)) item("bones") { if (settled) Bones(count = 3, pictures = false) }
                else if (main != null && below.isEmpty() && known && !listing.more && listing.problem.isEmpty()) item("quiet") {
                    Label("No replies yet.", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 22.dp), 14.5, colors.quiet)
                } else if (main != null) foot(app, live, listing, place)
                // Room below keeps the post where it is while the posts above it, or another order, arrive.
                if (above.isNotEmpty() || given.isEmpty() || growing) item("rest", "rest") { Spacer(Modifier.height(rest)) }
            }
            Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { TopBar(app, if (main != null && above.isNotEmpty() && rows.take(middle + 1).all { it.post?.author?.id == main.author.id }) "Thread" else "Post") }
            if (main != null && settled) ReplyBox(app, live, main, answer ?: Answer(main).also { answer = it }, bottom, writes)
        }
    }
}

@Composable
private fun Focal(app: App, live: Live, post: Post, joined: Boolean, place: Place, order: Order, whole: Boolean, choose: (Order) -> Unit) {
    val line = colors.line
    val mark = remember(post.id, live) { live.feeds.mark(post) }
    // Someone who was followed already gets no button, and one that was just pressed stays.
    val offered = remember(post.author.id, live) { post.author.id != live.account.self?.id && live.feeds.bond(post.author).follows != true }
    Column(Modifier.fillMaxWidth().drawBehind {
        if (joined) drawRect(line, Offset((Edge + Face / 2 - 1.dp).toPx(), 0f), Size(2.dp.toPx(), 8.dp.toPx()))
    }.padding(top = 10.dp)) {
        Column(Modifier.padding(horizontal = Edge)) {
            val below = stacked
            Byline(app, post, end = if (offered && !below) ({ FollowButton(app, live, post.author, place) }) else null) { app.options(post, place) }
            if (offered && below) FollowButton(app, live, post.author, place)
            if (post.replyTo.isNotEmpty() && !joined) Row(Modifier.padding(top = 4.dp).clickable(null, null, onClickLabel = "Open profile") { app.person(post.replyTo) }) {
                Label("Replying to ", size = 13.5, color = colors.quiet)
                Label("@${post.replyTo}", size = 13.5, color = colors.link, weight = FontWeight.Medium, lines = 1)
            }
            val words = spoken(mark, post)
            if (words.text.isNotEmpty()) Linked(words, 18, 27f, Modifier.fillMaxWidth().padding(top = 10.dp), open = app::link)
            if (post.translation != null) Translated(mark, post.translation)
            Extras(app, live, post, place, whole = true)
            if (whole) FlowRow(Modifier.padding(top = 12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Label(moment(post.at), size = 13.5, color = colors.quiet)
                if (post.counts.view > 0) {
                    Label(" · ", size = 13.5, color = colors.quiet)
                    Label(short(post.counts.view), size = 13.5, color = colors.strong, weight = FontWeight.Bold)
                    Label(if (post.counts.view == 1L) " view" else " views", size = 13.5, color = colors.quiet)
                }
                if (post.edited) Label(" · Edited", Modifier.clickable(onClickLabel = "See edit history", role = Role.Button) { app.history(post) }, 13.5, colors.link, FontWeight.Bold)
            }
            if (whole && mark.reposts + post.counts.quote + mark.likes > 0) FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp)) {
                Tally(mark.reposts, "repost", "setReposted" in mark.busy) { app.engagements(post) }
                Tally(post.counts.quote, "quote", false) { app.engagements(post, reposts = false) }
                Tally(mark.likes, "like", "setLiked" in mark.busy, null)
            }
            if (whole) Divider(Modifier.padding(top = if (mark.reposts + post.counts.quote + mark.likes > 0) 0.dp else 12.dp))
            if (whole) ActionBar(app, live, post, place)
        }
        if (!whole) return@Column
        Divider()
        Row(Modifier.fillMaxWidth().padding(start = Edge, end = Edge).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Replies", Modifier.weight(1f).semantics { heading() }, 15, colors.strong, FontWeight.Bold)
            Chip(order.short, false, opens = true) { app.show { SortSheet(app, order, choose) } }
        }
        Divider()
    }
}

/** More replies than fit on a screen below the shortest post. */
private const val SCREENFUL = 7

/** How many did something with the post. With [open] it leads to who they are. */
@Composable
private fun Tally(count: Long, word: String, touched: Boolean, open: (() -> Unit)?) {
    if (count > 0) Row(Modifier.heightIn(min = 44.dp).then(if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Count(count, colors.strong, touched, size = 14, weight = FontWeight.Bold)
        Label(if (count == 1L) word else "${word}s", size = 14, color = colors.quiet)
    }
}

@Composable
private fun SortSheet(app: App, order: Order, choose: (Order) -> Unit) {
    SheetTitle("Sort replies by")
    for (one in Order.entries) Option(one.label, one == order) { app.hide(); choose(one) }
}
