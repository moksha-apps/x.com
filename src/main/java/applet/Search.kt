package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import org.json.JSONObject

/**
 * One search: what is typed, and the results in tabs. It starts at the keyboard when there are no [words] yet, with [start]
 * in the field. When [saved], it looks through the reader's bookmarks, folders and notes instead of all of X. [opened] is the tab that shows first.
 */
@Stable
class SearchScreen(words: String = "", start: String = "", private val saved: Boolean = false, private val opened: Int = 0) : Screen {
    override val key = "search:${++made}"
    private var asked by mutableStateOf(words.trim())
    private var typed by mutableStateOf(if (asked.isEmpty()) TextFieldValue(start, TextRange(start.length)) else TextFieldValue(asked, TextRange(0, asked.length)))
    private var typing by mutableStateOf(asked.isEmpty())
    private var sections by mutableStateOf(sections(asked))
    private val pager = PagerState(opened) { sections.size }
    override val place get() = if (asked.isEmpty()) (if (saved) Site.bookmarks else Site.explore) else sections[pager.settledPage].place

    private fun sections(words: String): List<Section> {
        val empty = "No results for “$words”"
        if (saved) return listOf(Section("Bookmarks", Site.saved(words), empty, "X found nothing in your bookmarks. Try other words."), shelf(words, empty))
        val detail = "Try searching for something else, or check your Search settings to see if they’re protecting you from potentially sensitive content."
        fun section(label: String, tab: String, list: String, grid: Boolean = false) =
            Section(label, Site.search(words, tab, list), empty, detail, grid, list == "top" || list == "latest", "Search settings") { settings() }
        return listOf(section("Top", "", "top"), section("Latest", "live", "latest"), section("People", "user", "people"),
            section("Media", "media", "media", true), section("Lists", "list", "lists"))
    }

    private fun shelf(words: String, empty: String): Section {
        val scroll = LazyListState()
        var found: Shelved? = null
        return Section("Folders and notes", Site.saved(words), empty, scroll = scroll, draw = { app, live, padding ->
            ShelfList(app, live, found ?: Shelved(live.library, "", false, words, scroll).also { found = it }, empty, HERE, padding.calculateTopPadding())
        })
    }

    private var settings: () -> Unit = {}

    private fun search(live: Live, words: String) {
        val next = words.trim()
        if (next.isEmpty()) return
        if (!saved) live.recents.add(next)
        typing = false
        if (next == asked) return
        forget(live)
        asked = next
        sections = sections(next)
        pager.requestScrollToPage(opened)
    }

    private fun edit() {
        typed = TextFieldValue(asked, TextRange(0, asked.length))
        typing = true
    }

    override fun back(): Boolean = (typing && asked.isNotEmpty()).also { if (it) typing = false }
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }
    override fun close(live: Live) = forget(live)
    private fun forget(live: Live) { for (section in sections) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) {
        settings = { app.reveal(Place("/settings/search"), "Search settings") }
        LaunchedEffect(live.account.self?.id) { live.recents.open() }
        if (typing) Typing(app, live) else FoldingSections(app, live, pager, sections) {
            Row(Modifier.fillMaxSize().padding(start = 4.dp, end = if (saved) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Back") { app.back() }
                SearchBox(asked, Modifier.padding(start = 4.dp).weight(1f)) { edit() }
                if (!saved) {
                    Filter(app, live, asked)
                    Tap(Icons.More, "Search options") {
                        val query = asked
                        app.show {
                            val pinned = query in live.recents.saved
                            SheetTitle("Search options")
                            SheetRow(if (pinned) "Remove saved search" else "Save search on this phone", Icons.Bookmark) {
                                app.hide()
                                live.recents.pin(query, !pinned) { app.tell(it) }
                            }
                            SheetRow("Share search", Icons.Share) { app.hide(); app.share(Site.search(query)) }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Filter(app: App, live: Live, words: String) {
        val focus = LocalFocusManager.current
        val count = remember(words) { Wanted.read(words).activeFilters }
        if (count > 0) Label(count.toString(), size = 14, color = colors.accent)
        Tap(Icons.Filters, "Filters, $count active", size = 22.dp) { focus.clearFocus(); app.open(FiltersScreen(words) { search(live, it) }) }
    }

    @Composable
    private fun Typing(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val go = { search(live, typed.text) }
        val hint = if (saved) "Search bookmarks on X" else "Search X"
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(typed, { if (it.text.length <= WORDS_MAX) typed = it }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
                textStyle = style(16, colors.text), singleLine = true, cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { go() }) { inner ->
                Row(Modifier.background(colors.field, CircleShape).heightIn(min = 44.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Search, colors.quiet, size = 20.dp)
                    Box(Modifier.padding(horizontal = 10.dp).weight(1f)) {
                        if (typed.text.isEmpty()) Label(hint, size = 16, color = colors.quiet, lines = 1)
                        inner()
                    }
                    if (typed.text.isNotEmpty()) Tap(Icons.Close, "Clear", Modifier.size(44.dp), colors.quiet, 18.dp) { typed = TextFieldValue() }
                }
            }
            if (!saved) Filter(app, live, typed.text)
            Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { if (!back()) app.back() }.padding(start = if (saved) 14.dp else 4.dp, end = 14.dp), Alignment.Center) { Label("Cancel", size = 16, color = colors.strong) }
        }
        Divider()
        val words = typed.text.trim()
        if (saved) Here(app, live, words) else if (words.isEmpty() || words == asked) Recent(app, live) else Offers(app, live, words)
    }

    /** The folders and notes on this phone answer while the words are typed. */
    @Composable
    private fun Here(app: App, live: Live, words: String) {
        var settled by remember { mutableStateOf(words) }
        LaunchedEffect(words) { delay(200); settled = words }
        if (settled.isEmpty()) Label("Search the posts you saved, your folders and your notes", Modifier.fillMaxWidth().padding(32.dp), 15, colors.quiet, align = TextAlign.Center)
        else ShelfList(app, live, remember(live, settled) { Shelved(live.library, "", false, settled) }, "Nothing in your folders and notes", "Press Search to look through your bookmarks on X.")
    }

    /** What X offers for the typed words. The last answer stays until the next one is here. */
    @Composable
    private fun Offers(app: App, live: Live, words: String) {
        val open = opener(app, live)
        var shown by remember { mutableStateOf<JSONObject?>(null) }
        val offer = remember(words) { live.feeds.info("suggest:$words") }
        DisposableEffect(words) { onDispose { live.feeds.drop("suggest:$words") } }
        LaunchedEffect(offer.value) { offer.value?.let { shown = it } }
        LaunchedEffect(live) {
            // One question at a time, always about the newest words.
            snapshotFlow { typed.text.trim() }.conflate().collect { now ->
                delay(150)
                if (now.isNotEmpty() && now == typed.text.trim()) live.web.at(place) { live.actions.view("suggest", "suggest $now", JSONObject().put("words", now)) }
            }
        }
        val searches = remember(shown) { shown?.optJSONArray("words")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty() }
        val people = remember(shown) { shown?.optJSONArray("people").items(Read::author) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavHeight)) {
            val handle = words.removePrefix("@")
            if (words.startsWith("@") && handle.matches(Regex("[A-Za-z0-9_]{1,15}")))
                item("handle") { Words("Open @$handle", { app.person(handle) }) }
            if (searches.none { it.equals(words, true) }) item("typed") { Words("Search for “$words”", { search(live, words) }) }
            items(searches, { "words $it" }) { offered -> Words(offered, { search(live, offered) }, fill = { typed = TextFieldValue(offered, TextRange(offered.length)) }) }
            item("line") { Divider() }
            items(people, { "person ${it.id}" }) { author ->
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open profile") { open(author) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(author.avatar, 40.dp, square = author.square)
                    Column(Modifier.padding(start = 10.dp).weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Label(author.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1); Seals(author) }
                        Label("@${author.handle}", size = 15, color = colors.quiet, lines = 1)
                    }
                }
            }
        }
    }

    @Composable
    private fun Recent(app: App, live: Live) {
        val recents = live.recents
        val open = opener(app, live)
        val focus = LocalFocusManager.current
        val forgetting = { name: String, run: () -> Unit -> focus.clearFocus(); app.ask("Clear “$name” from your history?", "", "Clear", run = run) }
        if (recents.saved.isEmpty() && recents.words.isEmpty() && recents.people.isEmpty())
            return Label("Try searching for people, lists, or keywords", Modifier.fillMaxWidth().padding(32.dp), 15, colors.quiet, align = TextAlign.Center)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavHeight)) {
            if (recents.saved.isNotEmpty()) {
                item("saved") { Label("Saved searches", Modifier.padding(16.dp).semantics { heading() }, 18, colors.strong, FontWeight.Bold) }
                items(recents.saved, { "saved $it" }) { query ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Label(query, Modifier.weight(1f).clickable { search(live, query) }.padding(16.dp))
                        Tap(Icons.Close, "Remove saved search") { recents.pin(query, false) { app.tell(it) } }
                    }
                }
            }
            if (recents.words.isNotEmpty() || recents.people.isNotEmpty()) item("title") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("Recent", Modifier.weight(1f).semantics { heading() }, 20, colors.strong, FontWeight.ExtraBold)
                    Tap(Icons.Close, "Clear all recent searches", tint = colors.quiet, size = 18.dp) { focus.clearFocus(); app.ask("Clear all recent searches?", "This can’t be undone and you’ll remove all your recent searches.", "Clear") { recents.clear() } }
                }
            }
            if (recents.people.isNotEmpty()) item("people") {
                LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                    items(recents.people, { it.id }) { author ->
                        Column(Modifier.width(88.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onClickLabel = "Open profile", onLongClickLabel = "Clear from history",
                            onLongClick = { forgetting(author.name) { recents.remove(author) } }) { open(author) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Avatar(author.avatar, 56.dp, square = author.square)
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Label(author.name, Modifier.weight(1f, false), 13, colors.strong, FontWeight.Bold, 1); Seals(author, 13.dp) }
                            Label("@${author.handle}", size = 12, color = colors.quiet, lines = 1)
                        }
                    }
                }
            }
            items(recents.words, { "words $it" }) { words ->
                Words(words, { search(live, words) }, { forgetting(words) { recents.remove(words) } }) { typed = TextFieldValue(words, TextRange(words.length)) }
            }
        }
    }

    /** Opens a profile. The field lets go of the keyboard first, or its cursor handle stays on top of the profile. */
    @Composable
    private fun opener(app: App, live: Live): (Author) -> Unit {
        val focus = LocalFocusManager.current
        return { author -> focus.clearFocus(); live.recents.add(author); app.person(author.handle) }
    }

    /** A search to run. The arrow only puts it into the field. */
    @Composable
    private fun Words(text: String, search: () -> Unit, hold: (() -> Unit)? = null, fill: (() -> Unit)? = null) =
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickable(onLongClickLabel = hold?.let { "Clear from history" }, onLongClick = hold, onClick = search).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(text, Modifier.weight(1f).padding(vertical = 10.dp), 16, colors.strong, FontWeight.Bold, 2)
            if (fill != null) Tap(Icons.Fill, "Edit “$text”", tint = colors.accent, size = 20.dp, action = fill)
        }

    private companion object { const val HERE = "This looks through the posts in your folders and your notes on this phone."; var made = 0 }
}

/** Looks like the field and opens it. */
@Composable
fun SearchBox(words: String, modifier: Modifier = Modifier, hint: String = "Search", open: () -> Unit) =
    Row(modifier.clip(CircleShape).background(colors.field).clickable(onClickLabel = "Search", role = Role.Button, onClick = open).heightIn(min = 40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Search, colors.quiet, size = 18.dp)
        Label(words.ifEmpty { hint }, Modifier.padding(start = 10.dp), 16, if (words.isEmpty()) colors.quiet else colors.text, lines = 1)
    }

/** Small faces, each a little over the one before. */
@Composable
fun Faces(faces: List<String>, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    if (faces.isNotEmpty()) Row(modifier, Arrangement.spacedBy(-size / 4)) { for (face in faces) Avatar(face, size, Modifier.border(1.dp, colors.page, CircleShape)) }
}
