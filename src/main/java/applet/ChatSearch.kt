package applet

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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

internal fun Talk.matching(filter: ChatFilter, words: String) = items.asReversed().filter { item ->
    visible(item) &&
        (filter == ChatFilter.ALL || item.parts.any(filter::accepts)) &&
        ((edited[item.key] ?: item.words.text).contains(words, true) || item.from.contains(words, true) ||
            item.parts.any { filter.accepts(it) && (it.name.contains(words, true) || it.text.contains(words, true) || it.to.contains(words, true)) })
}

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
    override val personal get() = true
    override val place = talk.place
    override val bare get() = true
    private val scroll = LazyListState()
    private val past = Past()
    private var query by mutableStateOf("")
    private var filter by mutableStateOf(ChatFilter.ALL)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        val focus = remember { FocusRequester() }
        val open = opener(app)
        LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { open { app.back() } }
            SearchField(query, "Search this chat", Modifier.weight(1f).focusRequester(focus)) { query = it; past.left = Past.AT_ONCE; scroll.requestScrollToItem(0) }
        }
        Chips(Modifier.padding(vertical = 4.dp)) { for (choice in ChatFilter.entries) Chip(choice.label, choice == filter) { filter = choice; scroll.requestScrollToItem(0) } }
        Divider()
        if (!live.account.shown) return@Column
        if (live.chats.lock.isNotEmpty()) return@Column Locked(app, live.chats.lock, Modifier.weight(1f))
        val asked = query.trim()
        val idle = asked.isEmpty() && filter == ChatFilter.ALL
        val rows by remember(talk) { derivedStateOf { talk.matching(filter, query.trim()) } }
        val front = app.visits.top === this@ChatSearch
        if (idle) return@Column Label("Search looks through this chat on your phone, newest first.", Modifier.padding(16.dp), 13.5, colors.quiet)
        LazyColumn(Modifier.fillMaxSize(), scroll) {
            items(rows, { it.key }) { item ->
                Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Show in the chat", role = Role.Button) { open { if (front && live.account.shown && live.chats.lock.isEmpty()) app.open(TalkScreen(place, item.key)) } }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(if (item.mine) "You" else item.from, Modifier.weight(1f), 13.5, colors.strong, FontWeight.Bold, 1)
                        Label(item.at, Modifier.padding(start = 8.dp), 12.5, colors.quiet, lines = 1)
                    }
                    val shown = talk.edited[item.key] ?: item.words.text
                    if (shown.isNotEmpty()) Label(shown, Modifier.padding(top = 3.dp), 15, lines = 4)
                    for (part in item.parts.filter(filter::accepts)) Attached(app, live.chats, talk, item, part)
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
    override val key = "chat-shared:${talk.path}"
    override val personal get() = true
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
        if (!live.account.shown) return@Column
        if (live.chats.lock.isNotEmpty()) return@Column Locked(app, live.chats.lock, Modifier.weight(1f).padding(bottom = NavHeight))
        val front = app.visits.top === this@SharedScreen
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + 16.dp
        HorizontalPager(pager, Modifier.weight(1f)) { at ->
            val kind = kinds[at]
            val all by remember(talk) { derivedStateOf { talk.matching(kind, "").flatMap { item -> item.parts.filter(kind::accepts).map { item to it } } } }
            val here = front && pager.settledPage == at
            val foot = @Composable { Column {
                if (all.isEmpty() && (talk.whole || past.left <= 0 || past.failed)) Label(when (kind) { ChatFilter.MEDIA -> "No photos so far"; ChatFilter.LINKS -> "No links so far"; else -> "No files so far" }, Modifier.padding(horizontal = 16.dp, vertical = 20.dp), 15, colors.quiet)
                Older(live, talk, past, here)
            } }
            if (kind == ChatFilter.MEDIA) LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 3.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                gridItems(all, { (item, part) -> "${item.key} ${part.id}" }) { (item, part) -> Shot(app, live.chats, talk, item, part, Modifier.fillMaxWidth().aspectRatio(1f)) }
                item("older", { GridItemSpan(maxLineSpan) }) { foot() }
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
                itemsIndexed(all, { index, (item, _) -> "${item.key} $index" }) { _, (item, part) ->
                    val site = part.to.substringAfter("://").removePrefix("www.").substringBefore('/')
                    Line(part.name.ifEmpty { site.ifEmpty { "Attachment" } }, detail = joined(if (kind == ChatFilter.LINKS) site else "", if (item.mine) "You" else item.from, item.at), glyph = if (kind == ChatFilter.LINKS) Icons.Link else Icons.File, out = kind == ChatFilter.OTHER) {
                        if (kind == ChatFilter.LINKS) app.link(part.to) else app.reveal(talk.place, talk.name)
                    }
                    Divider()
                }
                item("older") { foot() }
            }
        }
    }
}
