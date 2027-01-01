package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Search the rows already read. Only an explicit search on X sends the words to the website. */
class TimelineSearch(private val title: String, private val source: Place) : Screen {
    // Keep a reference for deliberate post actions without demanding a browser visit.
    override val address get() = source
    override val key = "find:${source.list}"
    private var query by mutableStateOf("")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(app, title)
        SearchField(query, "Search loaded posts", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), WORDS_MAX) { query = it }
        val list = live.feeds.follow(source.list)
        val words = query.trim()
        val matches = remember(list.rows, words) {
            list.rows.filter { row ->
                val post = row.post ?: return@filter false
                words.isNotBlank() && (post.text.contains(words, true) || post.author.name.contains(words, true) ||
                    post.author.handle.contains(words.removePrefix("@"), true) && words != "@")
            }
        }
        if (words.isNotEmpty()) {
            Pill("Search all of X", Modifier.padding(horizontal = 16.dp), quiet = true) { app.search(words) }
            if (matches.isEmpty()) Blank("No matches", "Only posts already loaded in $title were searched.", art = Art.STILL)
            else LazyColumn(contentPadding = PaddingValues(bottom = NavHeight + 32.dp)) {
                items(matches, { it.key }, { "post" }) { row -> PostRow(app, live, row, source) }
            }
        }
    }
}
