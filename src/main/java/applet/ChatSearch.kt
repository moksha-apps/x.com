package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ChatFilter(val label: String) {
    ALL("All"), MEDIA("Media"), LINKS("Links and posts"), OTHER("Other attachments");

    fun accepts(part: Attachment) = when (this) {
        ALL -> true
        MEDIA -> part.kind == "picture"
        LINKS -> part.kind == "link" || part.kind == "post"
        OTHER -> part.kind !in setOf("picture", "link", "post")
    }
}

internal fun Talk.matching(filter: ChatFilter, words: String) = items.asReversed().filter { item ->
    item.kind == "message" && item.key !in gone && parcels.none { it.token == item.token } &&
        (filter == ChatFilter.ALL || item.parts.any(filter::accepts)) &&
        ((edited[item.key] ?: item.words.text).contains(words, true) || item.from.contains(words, true) ||
            item.parts.any { filter.accepts(it) && (it.name.contains(words, true) || it.text.contains(words, true) || it.to.contains(words, true)) })
}

/** Search only this conversation's in-memory rows. Never add chat queries to X search history. */
internal class ChatSearch(private val talk: Talk, initial: ChatFilter = ChatFilter.ALL) : Screen {
    override val key = "chat-search:${talk.path}"
    override val place = talk.place
    private val scroll = LazyListState()
    private var query by mutableStateOf("")
    private var filter by mutableStateOf(initial)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(app, "Search this chat")
        if (!live.account.shown) return@Column
        if (live.chats.lock.isNotEmpty()) {
            Locked(app, live.chats.lock)
            return@Column
        }
        Field(query, "Search loaded messages", Modifier.padding(horizontal = 16.dp), max = 100) {
            query = it
            scroll.requestScrollToItem(0)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            for (choice in ChatFilter.entries) Chip(choice.label, choice == filter) {
                filter = choice
                scroll.requestScrollToItem(0)
            }
        }
        val rows by remember(talk) { derivedStateOf { talk.matching(filter, query.trim()) } }
        val front = app.visits.top === this@ChatSearch
        var loading by remember(front) { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(loading, front) {
            if (!loading || !front) return@LaunchedEffect
            val before = talk.items.firstOrNull()?.key
            val changed = withTimeoutOrNull(10_000) {
                if (!live.chats.view(place, "older")) return@withTimeoutOrNull false
                snapshotFlow { talk.whole || talk.items.firstOrNull()?.key != before }.first { it }
            }
            failed = changed != true && !talk.whole && talk.items.firstOrNull()?.key == before
            loading = false
        }
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(start = 16.dp, end = 16.dp, bottom = BarHeight + 32.dp)) {
            if (rows.isEmpty()) item {
                Blank(if (talk.known) "No matches" else "Waiting for messages", "Only messages loaded in this chat are included.")
            }
            items(rows, { it.key }) { item ->
                Label(listOf(if (item.mine) "You" else item.from, item.at).filter(String::isNotBlank).joinToString(" · "),
                    Modifier.padding(top = 12.dp), 13, colors.quiet)
                val shown = talk.edited[item.key] ?: item.words.text
                if (shown.isNotEmpty()) Label(shown, Modifier.padding(vertical = 8.dp))
                for (part in item.parts.filter(filter::accepts)) Attached(app, live.chats, talk, item, part)
                Pill("Show in chat", Modifier.padding(vertical = 8.dp), quiet = true) {
                    if (front && live.account.shown && live.chats.lock.isEmpty()) app.open(TalkScreen(place, item.key))
                }
                Divider()
            }
            item {
                when {
                    loading -> Ring()
                    talk.whole -> Label("Beginning of chat", Modifier.padding(vertical = 12.dp), 14, colors.quiet)
                    talk.known -> Pill(if (failed) "Retry older messages" else "Load older messages", Modifier.padding(vertical = 12.dp)) {
                        if (front && !loading) loading = true
                    }
                }
                Pill("Open chat on X", quiet = true) { app.reveal(place, "Chat") }
            }
        }
    }
}
