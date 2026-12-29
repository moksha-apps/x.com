package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val UNFILED = "unfiled"

/** Everything kept on this phone, by category. X's own bookmarks and likes are one step further, because they are X's. */
@Stable
class SavedScreen : Screen {
    override val key = "saved"
    override val address = Site.bookmarks
    private val scroll = LazyListState()

    override suspend fun top(app: App) = scroll.glide()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val library = live.library
        val empty = library.shelf == Shelf.READY && library.count == 0 && library.folders.isEmpty()
        TopBar(app, "Saved") {
            if (!empty) Tap(Icons.Search, "Search saved") { app.open(SavedSearchScreen()) }
            Tap(Icons.Settings, "Saved settings") { app.open(SavedSettingsScreen()) }
        }
        val stage = when { library.shelf == Shelf.LOADING -> 0; library.shelf == Shelf.READY -> if (empty) 2 else 1; else -> 3 }
        AnimatedContent(stage, Modifier.weight(1f), { Motion.swap }, label = "saved") { shown ->
            when (shown) {
                0 -> Bones(pictures = false, people = 44.dp, square = true)
                1 -> Shelves(app, live)
                2 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavHeight)) {
                    Unfinished(app, live)
                    Blank("Nothing saved yet", "Tap the bookmark on any post. Or bring over what you already keep on X.", action = "Bring them over", art = Art.STILL, more = {
                        Pill("New category", quiet = true, height = 46.dp) { app.show { NewCategorySheet(app, library) {} } }
                    }) { app.open(BringScreen()) }
                    Divider()
                    OnX(app, live, false)
                }
                else -> if (library.shelf == Shelf.FOREIGN) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Blank("This library belongs to someone else", FOREIGN, art = Art.SHUT)
                    OnX(app, live, false)
                } else Message("Your saved posts couldn’t be opened", "They are still on this phone. Try once more.", "Try again", art = Art.HILLS, glyph = Icons.Reload,
                    more = { Pill("Bookmarks on X", quiet = true, height = 46.dp) { app.open(OnXScreen(false)) } }) { app.scope.launch { library.open() } }
            }
        }
    }

    @Composable
    private fun Shelves(app: App, live: Live) {
        val library = live.library
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + 20.dp)) {
            item("left") { Unfinished(app, live) }
            item("all") {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                    Box("All", Icons.Bookmark, library.count, Modifier.weight(1f)) { app.open(ShelfScreen("")) }
                    Box("No category", Icons.Tray, library.unfiled, Modifier.weight(1f)) { app.open(ShelfScreen(UNFILED)) }
                }
            }
            item("categories") {
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Categories", Modifier.weight(1f))
                    if (library.folders.size > 1) Say("Reorder", Modifier.padding(top = 9.dp)) { app.open(ReorderScreen()) }
                }
            }
            items(library.folders, { it.id }, { "folder" }) { folder ->
                Column(settling()) {
                    Row(Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onLongClickLabel = "Category options", onLongClick = { app.show { CategoryMenu(app, live, folder) } }) { app.open(ShelfScreen(folder.id)) }
                        .heightIn(min = 66.dp).padding(start = 16.dp, end = 4.dp, top = 11.dp, bottom = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Tile(folder.color, 44.dp)
                        Column(Modifier.weight(1f)) {
                            Label(folder.name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
                            Label(posts(folder.count), size = 13.5, color = colors.quiet)
                        }
                        Tap(Icons.More, "Options for ${folder.name}", tint = colors.quiet) { app.show { CategoryMenu(app, live, folder) } }
                    }
                    Divider()
                }
            }
            item("new") {
                Column(settling()) {
                    Line("New category", glyph = Icons.Plus, leads = false) { app.show { NewCategorySheet(app, library) {} } }
                    Divider()
                }
            }
            item("x") { Column(settling()) { OnX(app, live, true) } }
        }
    }

    @Composable
    private fun Box(label: String, glyph: Glyph, count: Int, modifier: Modifier, open: () -> Unit) =
        Column(modifier.fillMaxHeight().heightIn(min = 76.dp).boxed().clickable(role = Role.Button, onClick = open).semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Icon(glyph, colors.accent, size = 20.dp)
                Label(grouped(count), size = 20, color = colors.strong, weight = FontWeight.Bold)
            }
            Label(label, Modifier.padding(top = 6.dp), 14, colors.strong, FontWeight.Bold)
        }

    @Composable
    private fun OnX(app: App, live: Live, named: Boolean) {
        val transfer = live.transfer
        if (named || transfer.running) Eyebrow("From X")
        Line(if (transfer.running) "Bringing over your bookmarks" else "Bring over X bookmarks",
            detail = if (transfer.running) "${grouped(transfer.seen)} so far" + if (transfer.waiting) " · waiting" else "" else "Copies them here. Nothing changes on X.", glyph = Icons.Download) { app.open(BringScreen()) }
        Divider()
        Line("Bookmarks on X", glyph = Icons.Globe) { app.open(OnXScreen(false)) }
        Divider()
        Line("Likes", glyph = Icons.Heart) { app.open(OnXScreen(true)) }
        Divider()
    }

    /** A post that never came all the way is in no category, so what is left to do is offered here. */
    @Composable
    private fun Unfinished(app: App, live: Live) = Column {
        val library = live.library
        if (library.restoring) Banner("Bringing in your file · ${posts(library.restored)} so far", Icons.Download)
        ThreadReminder(app, live)
        val left = live.bookmarks.left ?: return@Column
        Column(Modifier.clickable { app.open(PostScreen(left.post.id, left.post.author.handle, null)) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Label(listOf("@${left.post.author.handle}", left.post.text.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString("  "), size = 14, color = colors.text, lines = 1)
            Left(live, left)
        }
        Divider()
    }
}

/** Everything saved, what is in no category, or one category. */
@Stable
class ShelfScreen(private val shelf: String) : Screen {
    override val key = key(shelf)
    companion object { fun key(shelf: String) = "shelf:$shelf" }
    override val address = Site.bookmarks
    private var order by mutableStateOf(SavedOrder.NEWEST)
    private var kind by mutableStateOf(SavedKind.ANY)
    private var notes by mutableStateOf(false)
    private var list by mutableStateOf<Shelved?>(null)
    private var picking by mutableStateOf(false)

    fun select() { picking = true }
    override fun back() = list?.takeIf { it.selecting }?.let { it.cancel(); true } ?: false
    override suspend fun top(app: App) { list?.scroll?.glide() }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val library = live.library
        val now = library.folders.find { it.id == shelf }
        var folder by remember { mutableStateOf(now) }
        if (now != null) folder = now
        // A category that was deleted closes its page. The name stays until the page has left.
        val gone = shelf.isNotEmpty() && shelf != UNFILED && now == null && library.shelf == Shelf.READY
        LaunchedEffect(gone) { if (gone && app.visits.top === this@ShelfScreen) app.back() }
        val list = remember(live, order, kind, notes) { list?.takeIf { it.asks(order, kind, notes) } ?: Shelved(library, shelf, notes, "", order = order, kind = kind).also { list = it } }
        LaunchedEffect(list, picking) { if (picking) { picking = false; list.select() } }
        val title = when (shelf) { "" -> "All saved"; UNFILED -> "No category"; else -> folder?.name.orEmpty() }
        val count = when (shelf) { "" -> library.count; UNFILED -> library.unfiled; else -> folder?.count ?: 0 }
        AnimatedContent(list.selecting, transitionSpec = { Motion.swap }, label = "bar") { selecting ->
            if (selecting) SelectionBar(app, live, list) else TopBar(app, title, posts(count)) {
                if (count > 0) Tap(Icons.Search, "Search $title") { app.open(SavedSearchScreen(shelf)) }
                if (count > 0 || folder != null) Tap(Icons.More, "Options") { app.show { if (count == 0) CategoryMenu(app, live, folder!!) else Options(app, live, title, folder, list) } }
            }
        }
        if (count > 0 && shelf != UNFILED) {
            Chips(Modifier.padding(vertical = 6.dp)) {
                Chip(order.label, order != SavedOrder.NEWEST, glyph = Icons.Sort, opens = true) { app.show { Sorting(app) } }
                if (shelf.isEmpty()) Chip(kind.label, kind != SavedKind.ANY, opens = true) {
                    app.show {
                        SheetTitle("Show")
                        Column(Modifier.selectableGroup()) { for (each in SavedKind.entries) Option(each.label, kind == each) { kind = each; app.hide() } }
                    }
                }
                Chip("With notes", notes) { notes = !notes }
            }
            Divider()
        }
        ShelfList(app, live, list, folder, head = if (shelf == UNFILED && !list.selecting) ({ Banner("Sort these when you have a minute.", Icons.Folder, action = "Select") { list.select() } }) else null) {
            when {
                kind != SavedKind.ANY || notes -> Blank("Nothing like that here", "None of these posts match what you chose above.", action = "Show everything", art = Art.RINGS) { kind = SavedKind.ANY; notes = false }
                shelf == UNFILED -> Blank("Everything has a place", "Posts you save without a category wait here.", art = Art.STILL)
                shelf.isEmpty() -> Blank("Nothing saved yet", "Tap the bookmark on any post. Or bring over what you already keep on X.", action = "Bring them over", art = Art.STILL) { app.open(BringScreen()) }
                else -> Blank("Nothing in here yet", "Choose this category when you save, or move something in.", action = if (library.count > 0) "Choose from saved" else "", art = Art.ARCHES) { app.open(ShelfScreen("").apply { select() }) }
            }
        }
    }

    @Composable
    private fun Sorting(app: App) {
        SheetTitle("Sort by")
        Column(Modifier.selectableGroup()) { for (each in SavedOrder.entries) Option(each.label, order == each) { order = each; app.hide() } }
        Label("Likes are counted as they were when you saved.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), 13, colors.quiet)
    }

    @Composable
    private fun Options(app: App, live: Live, title: String, folder: Folder?, list: Shelved) {
        SheetTitle(title)
        SheetRow("Sort", Icons.Sort, end = { Label(order.label, size = 13, color = colors.quiet) }) { app.show { Sorting(app) } }
        SheetRow("Select", Icons.Check) { app.hide(); list.select() }
        if (folder != null) SheetRow("Edit category", Icons.Folder, detail = "Name, colour, order, or delete it") { app.show { CategoryMenu(app, live, folder) } }
        else {
            if (shelf.isEmpty()) SheetRow("Save a copy as a file", Icons.Upload) { app.show { ExportSheet(app, live) } }
            SheetRow("Saved settings", Icons.Settings) { app.hide(); app.open(SavedSettingsScreen()) }
        }
    }
}

/** Looks through the text, people and notes on this phone, in everything or in one category. */
@Stable
class SavedSearchScreen(within: String = "") : Screen {
    override val key = "shelf-search"
    override val address = Site.bookmarks
    override val bare get() = true
    private var words by mutableStateOf("")
    private var shelf by mutableStateOf(within)
    private var list by mutableStateOf<Shelved?>(null)
    private var focused = false

    override fun back() = when {
        list?.selecting == true -> { list?.cancel(); true }
        words.isNotEmpty() -> { words = ""; true }
        else -> false
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val library = live.library
        val focus = remember { FocusRequester() }
        val keyboard = LocalFocusManager.current
        LaunchedEffect(Unit) { live.recents.open(); if (!focused) { focused = true; focus.requestFocus() } }
        LaunchedEffect(library.folders) { if (shelf.isNotEmpty() && shelf != UNFILED && library.name(shelf) == null && library.shelf == Shelf.READY) shelf = "" }
        val asked = words.trim()
        var settled by remember { mutableStateOf(asked) }
        LaunchedEffect(asked) { if (asked.isNotEmpty()) delay(200); settled = asked }
        val found = remember(live, settled, shelf) { list?.takeIf { settled.isNotEmpty() && it.finds(settled, shelf) } ?: settled.takeIf { it.isNotEmpty() }?.let { Shelved(library, shelf, false, it) }.also { list = it } }
        if (found?.selecting == true) SelectionBar(app, live, found)
        else Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { app.back() }
            val source = remember { MutableInteractionSource() }
            BasicTextField(words, { words = it.points(100) }, Modifier.padding(start = 4.dp).weight(1f).focusRequester(focus).semantics { contentDescription = "Search saved" }, textStyle = style(15, colors.text), singleLine = true,
                cursorBrush = SolidColor(colors.accent), interactionSource = source, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions { keyboard.clearFocus(); if (asked.isNotEmpty()) live.recents.shelve(asked) }) { inner ->
                SearchBox(words.isEmpty(), "Search text, people and notes", source = source, clear = { words = "" }, inner = inner)
            }
        }
        if (found == null) return@Column Start(app, live)
        Chips(Modifier.padding(vertical = 6.dp)) {
            Chip("Everywhere", shelf.isEmpty()) { shelf = "" }
            for (each in library.folders) Chip(each.name, shelf == each.id) { shelf = each.id }
            if (library.unfiled > 0 && library.folders.isNotEmpty()) Chip("No category", shelf == UNFILED) { shelf = UNFILED }
        }
        Divider()
        ShelfList(app, live, found, head = { if (found.items.isNotEmpty()) Eyebrow(if (found.whole) "${grouped(found.items.size)} found" else "${grouped(found.items.size)} or more found") }) {
            val place = when (shelf) { "" -> "Nothing you saved"; UNFILED -> "Nothing without a category"; else -> "Nothing in ${library.name(shelf).orEmpty()}" }
            Blank("Nothing found", "$place mentions “$settled”.", action = if (shelf.isEmpty()) "Search X" else "Search everywhere", art = Art.RINGS,
                more = if (shelf.isEmpty()) null else ({ Pill("Search X", quiet = true, height = 46.dp) { app.search(settled) } })) { if (shelf.isEmpty()) app.search(settled) else shelf = "" }
        }
    }

    @Composable
    private fun Start(app: App, live: Live) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val recent = live.recents.shelf
        if (recent.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("Recent", Modifier.weight(1f))
                Say("Clear", Modifier.padding(top = 9.dp)) { live.recents.clearShelf { app.tell(it) } }
            }
            for (each in recent.take(8)) { Line(each, glyph = Icons.Clock, leads = false) { words = each; live.recents.shelve(each) }; Divider() }
        }
        if (live.library.folders.isNotEmpty()) {
            Eyebrow("Look in")
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(), Arrangement.spacedBy(8.dp)) {
                Chip("Everywhere", shelf.isEmpty()) { shelf = "" }
                for (each in live.library.folders) Chip(each.name, shelf == each.id) { shelf = if (shelf == each.id) "" else each.id }
            }
        }
    }
}

/** What X itself keeps: the bookmarks or the likes of whoever is signed in. */
@Stable
class OnXScreen(private val likes: Boolean) : Screen {
    override val key = if (likes) "likes" else "bookmarks"
    override val place = if (likes) Site.likes else Site.bookmarks
    private val list = if (likes) Section("Likes", Site.likes, "No likes yet", "Tap the heart on any post to show it some love. When you do, it’ll show up here.", art = Art.FLOWER)
        else Section("Bookmarks on X", Site.bookmarks, "No bookmarks on X", "What you bookmark on X’s website shows up here. What you save in this applet is under Saved.", art = Art.STILL)

    override suspend fun top(app: App) = list.scroll.glide()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, list.label) {
            if (!likes) {
                Tap(Icons.Search, "Search bookmarks on X") { app.open(SearchScreen(saved = true)) }
                Tap(Icons.Download, "Bring them over") { app.open(BringScreen()) }
            }
        }
        // It is read again when a post was added or taken away since, and stays on screen meanwhile.
        LaunchedEffect(live) { if (live.feeds.changed.remove(place.list) && live.feeds.follow(place.list).known) app.scope.launch { live.reload(place) } }
        if (likes) Label("Only you can see these.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 13.5, colors.quiet)
        Stay(live, list)
        list.Draw(app, live, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight))
    }
}
