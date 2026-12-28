package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal enum class ChatFilter(val label: String) {
    ALL("All"), MEDIA("Media"), LINKS("Links and posts"), OTHER("Other attachments");

    fun accepts(part: Attachment) = when (this) {
        ALL -> true
        MEDIA -> part.kind == "picture"
        LINKS -> part.kind == "link" || part.kind == "post"
        OTHER -> part.kind !in setOf("picture", "link", "post")
    }
}

/** Search only this conversation's in-memory rows. Never add chat queries to X search history. */
class ChatSearch(private val talk: Talk) : Screen {
    override val key = "chat-search:${talk.path}"
    override val place = talk.place
    private var query by mutableStateOf("")
    private var filter by mutableStateOf(ChatFilter.ALL)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(app, "Search this chat")
        Field(query, "Search loaded messages", Modifier.padding(horizontal = 16.dp), max = 100) { query = it }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            for (choice in ChatFilter.entries) Chip(choice.label, choice == filter) { filter = choice }
        }
        val words = query.trim()
        val edits = talk.edited.toMap()
        val rows = remember(talk.items, talk.gone.toMap(), edits, filter, words) {
            talk.items.asReversed().filter { item ->
                val attachments = item.parts.filter(filter::accepts)
                item.kind == "message" && item.key !in talk.gone && (filter == ChatFilter.ALL || attachments.isNotEmpty()) &&
                    ((edits[item.key] ?: item.words.text).contains(words, true) || item.from.contains(words, true) ||
                        attachments.any { it.name.contains(words, true) || it.text.contains(words, true) || it.to.contains(words, true) })
            }
        }
        if (rows.isEmpty()) Blank("No matches", "Only messages loaded in this chat are included.")
        else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = BarHeight + 32.dp)) {
            items(rows, { it.key }) { item ->
                Label(listOf(if (item.mine) "You" else item.from, item.at).filter(String::isNotBlank).joinToString(" · "),
                    Modifier.padding(top = 12.dp), 13, colors.quiet)
                val shown = edits[item.key] ?: item.words.text
                if (shown.isNotEmpty()) Label(shown, Modifier.padding(vertical = 8.dp))
                for (part in item.parts.filter(filter::accepts)) Attached(app, live.chats, talk, item, part)
                Divider()
            }
        }
    }
}
