package applet

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ChatFilter(val label: String) {
    ALL("All"), MEDIA("Media"), LINKS("Links"), OTHER("Files");

    fun accepts(part: Attachment) = when (this) {
        ALL -> true
        MEDIA -> part.kind == "picture"
        LINKS -> part.kind == "link" || part.kind == "post"
        OTHER -> part.kind !in setOf("picture", "link", "post")
    }
}

/** One attachment in a list. Two in one message can be alike in everything but their place, so the place is in the key. */
internal class Shared(val item: Item, val part: Attachment, at: Int) { val key = "${item.key} $at" }

/** The same message can be replaced, hidden or removed while its search result is still drawn. */
internal fun Live.hasMessage(talk: Talk, item: Item) = canRead(talk) && talk.visible(item) &&
    talk.items.singleOrNull { it.key == item.key } === item

/**
 * The messages of a chat that fit, newest first. X hands a chat over again with every change, and a message that stayed
 * the same stays the same object. So what was found out about it is kept, and only new or changed ones are looked through.
 */
internal class Sieve(private val talk: Talk) {
    private class Seen(val item: Item, val text: String, val fits: Boolean, val parts: List<Shared>)

    private var filter = ChatFilter.ALL
    private var words = ""
    private var seen = HashMap<String, Seen>()

    fun messages(filter: ChatFilter, words: String): List<Item> = sift(filter, words).map { it.item }
    fun parts(filter: ChatFilter): List<Shared> = sift(filter, "").flatMap { it.parts }

    private fun sift(filter: ChatFilter, words: String): List<Seen> {
        val old = if (filter == this.filter && words == this.words) seen else HashMap()
        val now = HashMap<String, Seen>(talk.items.size * 2)
        val fits = ArrayList<Seen>()
        for (item in talk.items.asReversed()) {
            if (!talk.visible(item)) continue
            val text = talk.edited[item.key] ?: item.words.text
            val each = old[item.key]?.takeIf { it.item === item && it.text == text } ?: look(item, text, filter, words)
            now[item.key] = each
            if (each.fits) fits += each
        }
        this.filter = filter
        this.words = words
        seen = now
        return fits
    }

    private fun look(item: Item, text: String, filter: ChatFilter, words: String): Seen {
        val parts = item.parts.mapIndexedNotNull { at, part -> if (filter.accepts(part)) Shared(item, part, at) else null }
        val fits = (filter == ChatFilter.ALL || parts.isNotEmpty()) && (text.contains(words, true) || item.from.contains(words, true) ||
            parts.any { it.part.name.contains(words, true) || it.part.text.contains(words, true) || it.part.to.contains(words, true) })
        return Seen(item, text, fits, parts)
    }
}

/** The same for one look, with nothing kept for the next. */
internal fun Talk.matching(filter: ChatFilter, words: String) = Sieve(this).messages(filter, words)

/** How far back a page about one chat has looked. X hands over older messages a few at a time. */
@Stable
internal class Past {
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
    /** How often it goes on by itself before the reader is asked. */
    var left by mutableIntStateOf(AT_ONCE)

    suspend fun load(chats: Chats, talk: Talk) {
        val before = talk.items.firstOrNull()?.key
        loading = true
        try {
            val changed = withTimeoutOrNull(10_000) {
                if (!chats.view(talk.place, "older")) return@withTimeoutOrNull false
                snapshotFlow { talk.whole || talk.items.firstOrNull()?.key != before }.first { it }
            }
            failed = changed != true && !talk.whole && talk.items.firstOrNull()?.key == before
            left--
        } finally { loading = false }
    }

    companion object { const val AT_ONCE = 4 }
}

/** The end of a list from one chat. While it is in sight it looks further back a few times, and then asks. */
@Composable
internal fun Older(live: Live, talk: Talk, past: Past, front: Boolean) {
    val goes = front && talk.known && !talk.whole && !past.failed && past.left > 0
    LaunchedEffect(goes, talk) { while (goes && past.left > 0 && !past.failed && !talk.whole) past.load(live.chats, talk) }
    Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), Alignment.Center) {
        when {
            talk.whole -> Label("That’s the beginning of this chat", size = 13, color = colors.quiet)
            past.loading || goes || !talk.known -> Ring(size = 22.dp)
            else -> Pill(if (past.failed) "Try again" else "Look further back", quiet = true) { past.failed = false; past.left = Past.AT_ONCE }
        }
    }
}

/** Search only this conversation's in-memory rows. Never add chat queries to X search history. */
internal class ChatSearch(private val talk: Talk) : Screen {
    override val key = "chat-search:${talk.path}"
    override val place = talk.place
    override val bare get() = true
    private val scroll = LazyListState()
    private val past = Past()
    private var query by mutableStateOf("")
    private var filter by mutableStateOf(ChatFilter.ALL)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val open = opener(app)
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { open { app.back() } }
            SearchField(query, "Search this chat", Modifier.weight(1f).eager(app, query.isEmpty())) { query = it; past.left = Past.AT_ONCE; scroll.requestScrollToItem(0) }
        }
        Chips(Modifier.padding(vertical = 4.dp)) { for (choice in ChatFilter.entries) Chip(choice.label, choice == filter) { filter = choice; scroll.requestScrollToItem(0) } }
        Divider()
        if (!live.account.here) return@Column
        if (live.chats.lock.isNotEmpty()) return@Column Locked(app, live.chats.lock, Modifier.weight(1f))
        val asked = query.trim()
        val idle = asked.isEmpty() && filter == ChatFilter.ALL
        val sieve = remember(talk) { Sieve(talk) }
        val rows by remember(talk) { derivedStateOf { sieve.messages(filter, query.trim()) } }
        val front = app.visits.top === this@ChatSearch
        if (idle) return@Column Label("Search looks through this chat on your phone, newest first.", Modifier.padding(16.dp), 13.5, colors.quiet)
        LazyColumn(Modifier.fillMaxSize(), scroll) {
            items(rows, { it.key }, { "message" }) { item ->
                Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Show in the chat", role = Role.Button) {
                    open {
                        if (app.visits.top === this@ChatSearch && app.live === live && live.hasMessage(talk, item))
                            app.open(TalkScreen(place, item.key))
                    }
                }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(if (item.mine) "You" else item.from, Modifier.weight(1f), 13.5, colors.strong, FontWeight.Bold, 1)
                        Label(item.at, Modifier.padding(start = 8.dp), 12.5, colors.quiet, lines = 1)
                    }
                    val shown = talk.edited[item.key] ?: item.words.text
                    if (shown.isNotEmpty()) Label(shown, Modifier.padding(top = 3.dp), 15, lines = 4)
                    for (part in item.parts.filter(filter::accepts)) Attached(app, live.chats, talk, item, part, result = true)
                }
                Divider()
            }
            if (rows.isEmpty() && (talk.whole || past.left <= 0 || past.failed)) item("none") { Label(if (asked.isEmpty()) "Nothing of this kind so far" else "No messages with “$asked” so far", Modifier.padding(horizontal = 16.dp, vertical = 20.dp), 15, colors.quiet) }
            item("older") { Older(live, talk, past, front) }
        }
    }
}

/** The photos, links and files of one chat, newest first. */
internal class SharedScreen(private val talk: Talk) : Screen {
    override val heading get() = "Shared here"
    override val key = "chat-shared:${talk.path}"
    override val place = talk.place
    private val kinds = listOf(ChatFilter.MEDIA, ChatFilter.LINKS, ChatFilter.OTHER)
    private val pager = PagerState { kinds.size }
    private val past = Past()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Shared here", edge = false)
        val scope = rememberCoroutineScope()
        WordTabs(kinds.map { it.label }, pager, even = true) { index -> scope.launch { pager.turn(index) } }
        Divider()
        if (!live.account.here) return@Column
        if (live.chats.lock.isNotEmpty()) return@Column Locked(app, live.chats.lock, Modifier.weight(1f).padding(bottom = NavHeight))
        val front = app.visits.top === this@SharedScreen
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + 16.dp
        HorizontalPager(pager, Modifier.weight(1f)) { at ->
            val kind = kinds[at]
            val sieve = remember(talk) { Sieve(talk) }
            val all by remember(talk) { derivedStateOf { sieve.parts(kind) } }
            val here = front && pager.settledPage == at
            val foot = @Composable { Column {
                if (all.isEmpty() && (talk.whole || past.left <= 0 || past.failed)) Label(when (kind) { ChatFilter.MEDIA -> "No photos so far"; ChatFilter.LINKS -> "No links so far"; else -> "No files so far" }, Modifier.padding(horizontal = 16.dp, vertical = 20.dp), 15, colors.quiet)
                Older(live, talk, past, here)
            } }
            if (kind == ChatFilter.MEDIA) LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 3.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                gridItems(all, { it.key }) {
                    Shot(app, live.chats, talk, it.item, it.part, Modifier.fillMaxWidth().aspectRatio(1f),
                        result = true, ready = { app.visits.top === this@SharedScreen && pager.settledPage == at && !pager.isScrollInProgress })
                }
                item("older", { GridItemSpan(maxLineSpan) }) { foot() }
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
                items(all, { it.key }, { "part" }) { shared ->
                    val (item, part) = shared.item to shared.part
                    val site = part.to.substringAfter("://").removePrefix("www.").substringBefore('/')
                    val link = kind == ChatFilter.LINKS
                    Line(part.name.ifEmpty { site.ifEmpty { "Attachment" } },
                        detail = joined(if (link) site else "Show in chat", if (item.mine) "You" else item.from, item.at),
                        glyph = if (link) Icons.Link else Icons.File) {
                        if (app.visits.top === this@SharedScreen && app.live === live && !pager.isScrollInProgress &&
                            pager.settledPage == at && live.hasMessage(talk, item)) {
                            if (link) app.link(part.to) else app.open(TalkScreen(talk.place, item.key))
                        }
                    }
                    Divider()
                }
                item("older") { foot() }
            }
        }
    }
}
