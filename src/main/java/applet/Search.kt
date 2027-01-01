package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import computer.nirvana.moksha.sdk.reconcileLatest
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * One search: what is typed, and the results in tabs. It starts at the keyboard when there are no [words] yet, with [start]
 * in the field. When [saved], it looks through the reader's bookmarks, categories and notes instead of all of X. [opened] is the tab that shows first.
 */
@Stable
class SearchScreen(words: String = "", start: String = "", private val saved: Boolean = false, private val opened: Int = 0) : Screen {
    override val key = "search:${++made}"
    private var asked by mutableStateOf(words.trim())
    private var typed by mutableStateOf(if (asked.isEmpty()) TextFieldValue(start, TextRange(start.length)) else TextFieldValue(asked, TextRange(0, asked.length)))
    private var typing by mutableStateOf(asked.isEmpty())
    /** Grows as the field begins and ends to be typed in, so that nothing the keyboard sends late counts for the next time. */
    private var edition by mutableIntStateOf(0)
    private var sections by mutableStateOf(sections(asked))
    private val pager = PagerState(opened) { sections.size }
    override val place get() = if (asked.isEmpty()) (if (saved) Site.bookmarks else Site.explore) else sections[pager.settledPage].place

    // The results frame is public. Hide the query, filter count and rows as soon as proof ends.
    // The editor, history and bookmark search stay behind the full account guard.
    override fun personal(feeds: Feeds?) = saved || typing

    private fun sections(words: String): List<Section> {
        val empty = "Nothing for “$words”"
        if (saved) return listOf(Section("Bookmarks", Site.saved(words), empty, "X found nothing in your bookmarks. Try other words."), shelf(words, empty))
        val filtered = Wanted.read(words).activeFilters > 0
        fun section(label: String, tab: String, list: String, grid: Boolean = false) =
            Section(label, Site.search(words, tab, list), empty, if (filtered) "Check the spelling, or take off a filter." else "Check the spelling, or try fewer words.", grid, list == "top" || list == "latest",
                if (filtered) "Change filters" else "Search settings", art = Art.STILL, people = list == "people", head = if (filtered) ({ Active(words) }) else null,
                instead = { live -> spelling(live, words) }, take = ::search) { if (filtered) filters() else settings() }
        return listOf(section("Top", "", "top"), section("Latest", "live", "latest"), section("People", "user", "people"),
            section("Media", "media", "media", true), section("Lists", "list", "lists"))
    }

    private fun shelf(words: String, empty: String): Section {
        val scroll = LazyListState()
        var found: Shelved? = null
        return Section("On this phone", Site.saved(words), empty, scroll = scroll, draw = { app, live, padding ->
            ShelfList(app, live, found ?: Shelved(live.library, "", false, words, scroll).also { found = it }, top = padding.calculateTopPadding()) { Blank(empty, HERE, art = Art.RINGS) }
        })
    }

    private var settings: () -> Unit = {}
    private var filters: () -> Unit = {}
    private var narrow: (Wanted) -> Unit = {}

    /** What narrows the search now. A tap takes that one away. */
    @Composable
    private fun Active(words: String) {
        val wanted = remember(words) { Wanted.read(words) }
        Chips(Modifier.padding(vertical = 8.dp)) {
            for ((name, without) in wanted.each) Row(Modifier.heightIn(min = 44.dp).clip(corner(18.dp)).clickable(role = Role.Button) { narrow(without) }.semantics { contentDescription = "Remove filter $name" }, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.heightIn(min = 36.dp).background(colors.action, corner(18.dp)).padding(start = 12.dp, end = 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Label(name, Modifier.widthIn(max = 220.dp), 14, colors.onAction, FontWeight.Bold, 1)
                    Icon(Icons.Close, colors.onAction, size = 15.dp)
                }
            }
        }
    }

    /** How X would spell [words], or nothing when it has no remark. */
    @Composable
    private fun spelling(live: Live, words: String): String {
        val key = "spelling:$words"
        val info = remember(live, live.account.self?.id, words) { live.feeds.info(key) }
        return info.value?.optString("words").orEmpty()
    }

    private fun search(live: Live, words: String) {
        val next = words.trim()
        if (next.isEmpty()) return
        if (!saved) live.recents.add(next)
        write(false)
        if (next == asked) return
        forget(live)
        asked = next
        sections = sections(next)
        pager.requestScrollToPage(opened)
    }

    private fun edit() {
        typed = TextFieldValue(asked, TextRange(0, asked.length))
        write(true)
    }

    private fun write(on: Boolean) { edition++; typing = on }

    override fun back(): Boolean = (typing && asked.isNotEmpty()).also { if (it) write(false) }
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }
    override fun close(live: Live) = forget(live)
    private fun forget(live: Live) { for (section in sections) live.feeds.forget(section.place.list); live.feeds.drop("spelling:$asked") }

    @Composable
    override fun Draw(app: App, live: Live) {
        settings = { app.reveal(Place("/settings/search"), "Search settings") }
        filters = { app.open(FiltersScreen(asked) { search(live, it) }) }
        narrow = { rest -> if (rest.text.isEmpty()) { typed = TextFieldValue(); write(true) } else search(live, rest.text) }
        LaunchedEffect(live.account.self?.id) { live.recents.open() }
        Swap(typing, Modifier.fillMaxSize()) { now ->
            if (now) {
                // During the exit animation the results frame is already visible.
                Box(Modifier.fillMaxSize().mine()) { Typing(app, live) }
            } else FoldingSections(app, live, pager, sections, picked = true, instant = true) {
                val query = if (live.account.open) asked else ""
                Row(Modifier.fillMaxSize().padding(start = 4.dp, end = if (saved) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tap(Icons.Back, "Back") { app.back() }
                    SearchBox(remember(query) { Wanted.read(query).all.ifEmpty { query } }, Modifier.padding(start = 4.dp).weight(1f),
                        clear = { app.sure { typed = TextFieldValue(); write(true) } }) { app.sure { edit() } }
                    if (!saved) {
                        Filter(app, query)
                        Tap(Icons.More, "Search options") { app.sure { app.show { Options(app, live, asked) } } }
                    }
                }
            }
        }
    }

    @Composable
    private fun Options(app: App, live: Live, query: String) {
        val pinned = query in live.recents.saved
        SheetTitle(query)
        SheetRow(if (pinned) "Remove this saved search" else "Save this search", if (pinned) Icons.BookmarkFill else Icons.BookmarkAdd) {
            app.sure { app.hide(); live.recents.pin(query, !pinned) { app.tell(it) } }
        }
        SheetRow("Share search", Icons.Share) { app.hide(); app.share(Site.search(query)) }
        SheetRow("Search settings", Icons.Settings) { app.hide(); settings() }
    }

    @Composable
    private fun Filter(app: App, words: String) {
        val count = remember(words) { Wanted.read(words).each.size }
        Box {
            Tap(Icons.Filters, if (count == 0) "Filters" else "Filters, $count on") { app.sure { filters() } }
            if (count > 0) Badge(count, Modifier.align(Alignment.TopEnd).offset((-4).dp, 5.dp))
        }
    }

    @Composable
    private fun Typing(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val source = remember { MutableInteractionSource() }
        val hint = if (saved) "Search bookmarks on X" else "Search X"
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { if (!back()) app.back() }
            Box(Modifier.padding(start = 4.dp).weight(1f)) { Typing(app.touches, { if (typing && app.visits.top === this@SearchScreen) edition else null }) {
                BasicTextField(typed, { if (it.text.length <= WORDS_MAX) typed = it }, Modifier.fillMaxWidth().eager(app).semantics { contentDescription = hint },
                    textStyle = style(15, colors.text), singleLine = true, cursorBrush = SolidColor(colors.accent), interactionSource = source,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { if (typing) search(live, typed.text) }) { inner ->
                    SearchBox(typed.text.isEmpty(), hint, source = source, clear = { typed = TextFieldValue() }, inner = inner)
                }
            } }
        }
        val words = typed.text.trim()
        if (saved) Here(app, live, words) else if (words.isEmpty() || words == asked) Recent(app, live) else Offers(app, live, words)
    }

    /** The categories and notes on this phone answer while the words are typed. */
    @Composable
    private fun Here(app: App, live: Live, words: String) {
        var settled by remember { mutableStateOf(words) }
        LaunchedEffect(words) { delay(200); settled = words }
        if (settled.isEmpty()) Blank("Search what you saved", "This looks through your saved posts, categories and notes on this phone.", art = Art.STILL)
        else ShelfList(app, live, remember(live, settled) { Shelved(live.library, "", false, settled) }) { Blank("Nothing on this phone", "Press Search to look through your bookmarks on X.", art = Art.RINGS) }
    }

    /** Subscribe only to settled words. Never offer an earlier query as a tap target. */
    @Composable
    private fun Offers(app: App, live: Live, words: String) {
        val open = opener(app, live)
        val page = LocalPage.current
        val owner = live.account.self?.id
        val active = app.faces(page) && typing && owner != null
        var lookup by remember(live, owner, page) { mutableStateOf<String?>(null) }
        val offer = lookup?.takeIf { active && it == words }?.let { key ->
            remember(live, key) { live.feeds.info("suggest:$key") }
        }
        DisposableEffect(live, offer) {
            onDispose { if (offer != null) live.feeds.drop(offer.key) }
        }
        val shown = if (live.account.open) offer?.value else null
        LaunchedEffect(live, page, active, owner) {
            lookup = null
            if (!active) return@LaunchedEffect
            snapshotFlow { typed.text.trim() }.reconcileLatest(
                quietMs = 150,
                wanted = { now -> now.isNotEmpty() && now == typed.text.trim() && typing &&
                    app.faces(page) && live.account.self?.id == owner },
                read = { now, current ->
                    lookup = now
                    live.web.at(place, current) {
                        // Once submitted, finish journal cleanup even if the editor changed.
                        withContext(NonCancellable) {
                            current() && live.actions.view("suggest", "suggest $now", JSONObject().put("words", now))
                        }
                    } == true
                },
                failed = { _, _ -> lookup = null },
                publish = { _, accepted -> if (!accepted) lookup = null }
            )
        }
        val searches = remember(shown) { shown?.optJSONArray("words")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty() }
        val people = remember(shown) { shown?.optJSONArray("people").items(Read::author) }
        val handle = words.removePrefix("@")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavHeight)) {
            if (searches.none { it.equals(words, true) }) item("typed") { Words(words, Icons.Search, { fill(words) }) { search(live, words) } }
            items(searches, { "words $it" }, { "words" }) { offered -> Words(offered, Icons.Search, { fill(offered) }, settling()) { search(live, offered) } }
            items(people, { "person ${it.id}" }, { "person" }) { author -> Someone(live, author, settling()) { open(author) } }
            if (handle.matches(Regex("[A-Za-z0-9_]{1,15}"))) item("handle") { Line("Go to @$handle", settling(), glyph = Icons.Person) { app.person(handle) }; Divider() }
        }
    }

    private fun fill(words: String) { typed = TextFieldValue(words, TextRange(words.length)) }

    @Composable
    private fun Recent(app: App, live: Live) {
        val recents = live.recents
        val open = opener(app, live)
        val focus = LocalFocusManager.current
        if (recents.saved.isEmpty() && recents.words.isEmpty() && recents.people.isEmpty())
            return Blank("Search for people, topics or words", "Try “from:name” to look inside one account.", art = null)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavHeight)) {
            if (recents.words.isNotEmpty() || recents.people.isNotEmpty()) item("title") {
                Row(settling().fillMaxWidth().padding(end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Recent", Modifier.weight(1f))
                    Say("Clear all") { focus.clearFocus(); app.ask("Clear recent searches?", "Saved searches stay.", "Clear") { recents.clear { app.tell(it) } } }
                }
            }
            items(recents.people, { "person ${it.id}" }, { "person" }) { author -> Someone(live, author, settling(), 36, { recents.remove(author) { app.tell(it) } }) { open(author) } }
            items(recents.words, { "words $it" }, { "words" }) { words -> Gone(words, Icons.Clock, "Remove “$words”", settling(), { recents.remove(words) { app.tell(it) } }) { search(live, words) } }
            if (recents.saved.isNotEmpty()) {
                item("saved") { Eyebrow("Saved searches", settling().padding(top = 6.dp)) }
                items(recents.saved, { "saved $it" }, { "words" }) { query -> Gone(query, Icons.Search, "Remove saved search “$query”", settling(), { recents.pin(query, false) { app.tell(it) } }) { search(live, query) } }
            }
        }
    }

    /** Opens a profile. The field lets go of the keyboard first, or its cursor handle stays on top of the profile. */
    @Composable
    private fun opener(app: App, live: Live): (Author) -> Unit {
        val focus = LocalFocusManager.current
        return { author -> focus.clearFocus(); live.recents.add(author); app.person(author) }
    }

    /** A search to run. The arrow only puts it into the field. */
    @Composable
    private fun Words(text: String, glyph: Glyph, fill: () -> Unit, modifier: Modifier = Modifier, search: () -> Unit) = Found(text, glyph, modifier, search) {
        Tap(Icons.Fill, "Edit “$text”", tint = colors.quiet, size = 18.dp, action = fill)
    }

    /** An earlier search, which can be taken off the list. */
    @Composable
    private fun Gone(text: String, glyph: Glyph, name: String, modifier: Modifier, remove: () -> Unit, search: () -> Unit) = Found(text, glyph, modifier, search) {
        Tap(Icons.Close, name, tint = colors.quiet, size = 18.dp, action = remove)
    }

    @Composable
    private fun Found(text: String, glyph: Glyph, modifier: Modifier, search: () -> Unit, end: @Composable () -> Unit) = Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = search).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(glyph, colors.quiet, size = 20.dp)
            Label(text, Modifier.weight(1f).padding(vertical = 10.dp), 15, colors.strong, FontWeight.Medium, 2)
            end()
        }
        Divider()
    }

    @Composable
    private fun Someone(live: Live, author: Author, modifier: Modifier, size: Int = 40, remove: (() -> Unit)? = null, open: () -> Unit) = Column(modifier) {
        val follows = remember(author.id, live) { live.feeds.bond(author) }.follows == true
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClickLabel = "Open profile", onClick = open).padding(start = 16.dp, end = if (remove == null) 16.dp else 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Avatar(author.avatar, size.dp, square = author.square)
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Label(author.name, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Medium, 1); Seals(author) }
                Label("@${author.handle}" + if (follows) " · Following" else "", size = 13, color = colors.quiet, lines = 1)
            }
            if (remove != null) Tap(Icons.Close, "Remove ${author.name}", tint = colors.quiet, size = 18.dp, action = remove)
        }
        Divider()
    }

    private companion object { const val HERE = "This looks through what you saved on this phone, with your notes."; var made = 0 }
}

/** Small faces, each a little over the one before. */
@Composable
fun Faces(faces: List<String>, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    if (faces.isNotEmpty()) Row(modifier, Arrangement.spacedBy(-size / 4)) { for (face in faces) Avatar(face, size, Modifier.border(1.dp, colors.page, CircleShape)) }
}
