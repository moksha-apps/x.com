package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.SizeTransform
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SavedOrder(val label: String) {
    NEWEST("Newest saved"), OLDEST("Oldest saved"), POSTED("Newest post"), LIKES("Most liked"), AUTHOR("Author"), WORDS("A to Z")
}

/** What a saved post is made of, as far as its copy says. */
enum class SavedKind(val label: String) {
    ANY("Any type"), WORDS("Text only"), PHOTOS("Photos"), VIDEOS("Videos and GIFs"), LINKS("Links");

    fun fits(post: Post) = when (this) {
        ANY -> true
        WORDS -> post.media.isEmpty() && post.card == null
        PHOTOS -> post.media.any { it.type == "photo" }
        VIDEOS -> post.media.any { it.type != "photo" }
        LINKS -> post.card != null
    }
}

/** What one page of saved posts lists: a category, everything, or what a search found. It is read from this phone, so it works without X. */
@Stable
class Shelved(private val library: Library, private val folder: String, private val notes: Boolean, private val words: String, val scroll: LazyListState = LazyListState(),
              private val order: SavedOrder = SavedOrder.NEWEST, private val kind: SavedKind = SavedKind.ANY) {
    var items by mutableStateOf<List<Saved>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    private var next by mutableStateOf("")
    /** Nothing more is to come, so the number of [items] is all there is. */
    val whole get() = next.isEmpty() && !loading && !failed
    var loadedAt by mutableLongStateOf(-1L)
        private set
    var selection by mutableStateOf(emptySet<String>())
        private set
    var selecting by mutableStateOf(false)
        private set
    val selected get() = items.filter { it.post.id in selection }
    private val reads = Mutex()

    fun asks(order: SavedOrder, kind: SavedKind, notes: Boolean) = this.order == order && this.kind == kind && this.notes == notes
    fun finds(words: String, folder: String) = this.words == words && this.folder == folder

    fun toggle(id: String) {
        selecting = true
        selection = if (id in selection) selection - id else selection + id
    }
    fun select() { selecting = true }
    fun cancel() { selection = emptySet(); selecting = false }

    /** Reads again after a change, as far down as the reader had come. */
    suspend fun load() = reads.withLock { read { fill(emptyList(), "", items.size.coerceAtLeast(PAGE)) } }

    suspend fun more() = reads.withLock { if (next.isNotEmpty() && !loading) read { fill(items, next, items.size + PAGE) } }

    private suspend fun fill(start: List<Saved>, from: String, size: Int) {
        val revision = library.revision
        if (start.isNotEmpty() && loadedAt != revision) return
        val found = start.toMutableList()
        var after = from
        do {
            val page = library.page(folder, words, after)
            // The library itself can only list a category or find words. Another order needs every post before the first is known.
            page.items.filterTo(found) { (!notes || it.note.isNotEmpty()) && kind.fits(it.post) }
            after = page.next
        } while (after.isNotEmpty() && (found.size < size || order != SavedOrder.NEWEST))
        if (library.revision != revision) return
        loadedAt = revision
        items = when (order) {
            SavedOrder.NEWEST -> found
            SavedOrder.OLDEST -> found.sortedBy { it.at }
            SavedOrder.POSTED -> found.sortedByDescending { it.post.at }
            SavedOrder.LIKES -> found.sortedByDescending { it.post.counts.like }
            SavedOrder.AUTHOR -> found.sortedBy { it.post.author.run { name.ifEmpty { handle } }.lowercase() }
            SavedOrder.WORDS -> found.sortedBy { it.post.text.trimStart().lowercase() }
        }.distinctBy { it.post.id }
        if (selecting) selection = selection.intersect(items.mapTo(mutableSetOf()) { it.post.id })
        next = after
    }

    private suspend fun read(step: suspend () -> Unit) {
        loading = true
        failed = false
        try { step() } catch (_: LibraryError) { failed = true } catch (_: ClientFailure) { failed = true } finally { loading = false }
    }

    private companion object { const val PAGE = 12 }
}

/** The posts of [list]. [folder] is the category that is open, and [blank] stands there when nothing is in it. */
@Composable
fun ShelfList(app: App, live: Live, list: Shelved, folder: Folder? = null, top: Dp = 0.dp, head: (@Composable () -> Unit)? = null, blank: @Composable () -> Unit) {
    val library = live.library
    val scope = rememberCoroutineScope()
    LaunchedEffect(list, library.version, library.shelf) { if (library.shelf == Shelf.READY) list.load() }
    LaunchedEffect(list) {
        snapshotFlow { (list.scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.items.size - 6 && !list.loading && !list.failed }
            .collect { if (it) list.more() }
    }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + 20.dp
    val stage = if (library.shelf == Shelf.FOREIGN) 4 else if (list.items.isNotEmpty()) 0 else if (list.failed || library.shelf == Shelf.FAILED) 1 else if (list.loading) 2 else 3
    Swap(stage, Modifier.fillMaxSize()) { shown ->
        when (shown) {
            0 -> LazyColumn(Modifier.fillMaxSize(), list.scroll, PaddingValues(top = top, bottom = bottom)) {
                if (head != null) item("head") { head() }
                items(list.items, { it.post.id }, { "post" }) { SavedRow(app, live, it, list, folder, settling()) }
                if (list.failed) item("failed") { Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.Center) { Pill("Try again", quiet = true) { scope.launch { list.load() } } } }
            }
            1 -> Message("Your saved posts couldn’t be opened", "They are still on this phone. Try once more.", "Try again", PaddingValues(top = top), art = Art.HILLS, glyph = Icons.Reload) { scope.launch { library.open(); if (library.shelf == Shelf.READY) list.load() } }
            2 -> Bones(Modifier.padding(top = top), 8, pictures = false)
            3 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = top, bottom = bottom)) { head?.invoke(); blank() }
            else -> Message("This library belongs to someone else", FOREIGN, padding = PaddingValues(top = top), art = Art.SHUT)
        }
    }
}

/** The post as it was read last, or else the copy kept here. */
private fun Live.copy(item: Saved) = feeds.post(item.post.id)?.takeIf { !it.bare } ?: item.post

/** Opens the post itself, or the copy when X no longer has it. */
fun App.openSaved(live: Live, item: Saved) = open(PostScreen(item.post.id, item.post.author.handle, null))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedRow(app: App, live: Live, item: Saved, list: Shelved, folder: Folder?, modifier: Modifier) {
    val post = live.copy(item)
    val chosen = item.post.id in list.selection
    fun pick() { list.toggle(item.post.id) }
    val back by androidx.compose.animation.animateColorAsState(if (chosen) colors.soft else colors.page, Motion.quick(), label = "chosen")
    Column(modifier.fillMaxWidth().background(back)) {
        Swap(list.selecting, Modifier.fillMaxWidth(), { Motion.swap using SizeTransform { _, _ -> Motion.quick() } }) { selecting ->
            if (selecting) Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { list.toggle(item.post.id) }.semantics { selected = chosen }.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                Tick(chosen)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(post.author.name.ifEmpty { "@${post.author.handle}" }, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Bold, 1)
                        Seals(post.author)
                    }
                    Label(excerpt(post), size = 15, lines = 2, height = 21f)
                }
            } else Column(Modifier.combinedClickable(onLongClickLabel = "Select", onLongClick = ::pick) { app.openSaved(live, item) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SavedBody(app, live, item, post, 3, { app.show { SavedMenu(app, live, item, list, folder) } }) { app.openSaved(live, item) }
                live.bookmarks.left(item.post.id)?.let { Left(live, it) }
            }
        }
        Divider()
    }
}

private fun excerpt(post: Post) = post.text.ifEmpty { if ((post.author.word.shut == true)) "Protected post. Open it to read it on X." else if (post.media.isNotEmpty()) "No text" else "Open the post to see it." }

/** Who wrote it, its text and pictures, the categories it is in, and the note. */
@Composable
private fun SavedBody(app: App, live: Live, item: Saved, post: Post, lines: Int, menu: (() -> Unit)?, open: (() -> Unit)?) {
    Byline(app, post, menu = menu)
    if (post.text.isNotEmpty() || post.media.isEmpty()) Label(excerpt(post) + if (post.more && lines > 3) "…" else "", Modifier.padding(top = 7.dp), 15.5, if (post.text.isEmpty()) colors.quiet else colors.text, lines = lines, height = 23f)
    if (post.media.isNotEmpty()) Gallery(app, post, Modifier.padding(top = 10.dp), open)
    val names = item.folders.mapNotNull(live.library::name)
    if (names.isNotEmpty()) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Icon(Icons.Folder, colors.accent, size = 15.dp)
        Label(names.joinToString(", "), size = 13, color = colors.accent, weight = FontWeight.Bold, lines = 2)
    }
    if (item.note.isNotEmpty()) Label(item.note, Modifier.padding(top = 8.dp).fillMaxWidth().boxed().then(if (menu == null) Modifier else Modifier.clickable(onClickLabel = "Edit note") { app.show { NoteSheet(app, live.bookmarks, item) } })
        .padding(horizontal = 12.dp, vertical = 9.dp), 14, lines = if (menu == null) Int.MAX_VALUE else 6, height = 20.3f)
}

@Composable
private fun SavedMenu(app: App, live: Live, item: Saved, list: Shelved, folder: Folder?) {
    val place = Site.post(item.post.author.handle, item.post.id)
    SheetTitle("Saved post")
    SheetRow("Change categories", Icons.Folder, end = { if (item.folders.isNotEmpty()) Label("${item.folders.size}", size = 13, color = colors.quiet, family = Mono) }) { live.bookmarks.choose(item.post, Site.bookmarks, true) }
    SheetRow(if (item.note.isEmpty()) "Add a note" else "Edit note", Icons.Edit) { app.show { NoteSheet(app, live.bookmarks, item) } }
    SheetRow("Open the post", Icons.Expand) { app.hide(); app.openSaved(live, item) }
    SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(place)) }
    SheetRow("Share", Icons.Share) { app.hide(); app.share(place) }
    SheetRow("Select more", Icons.Check) { app.hide(); list.toggle(item.post.id) }
    if (folder != null) SheetRow("Take out of ${folder.name}", Icons.Minus) { app.sure { app.hide(); app.takeOut(live.library, item, folder, list.loadedAt) } }
    SheetRow("Remove from saved", Icons.Trash, colors.danger) { app.sure { app.hide(); live.bookmarks.removeCopy(item) } }
}

private fun App.takeOut(library: Library, item: Saved, folder: Folder, expected: Long) {
    val ids = setOf(item.post.id)
    scope.launch {
        val groups = listOf(Filing(ids, Memberships(emptySet(), setOf(folder.id))))
        var result: FilingResult? = null
        val problem = said { result = library.file(groups, expected) }
        val filed = result ?: return@launch tell(problem)
        if (!filed.complete) interruptedFiling(library, filed)
        else tell("Taken out of ${folder.name}. Still in saved.", "Undo") {
            undoFiling(library, filed, "Restored to ${folder.name}")
        }
    }
}

/** The bar while posts are being picked. */
@Composable
fun SelectionBar(app: App, live: Live, list: Shelved) {
    val picked = list.selected
    val expected = list.loadedAt
    val some = picked.isNotEmpty() && expected == live.library.revision
    TopBar(app, if (some) "${picked.size} selected" else "Select posts", close = true, leave = list::cancel) {
        Tap(Icons.Folder, "Change categories", enabled = some) { app.show { SortSheet(app, live.library, live.bookmarks, picked, expected, list::cancel) } }
        Tap(Icons.Share, "Share links", enabled = some) {
            app.sure {
                if (live.library.revision == expected && picked == list.selected)
                    app.shareWords(picked.joinToString("\n") { Site.address(Site.post(it.post.author.handle, it.post.id)) })
            }
        }
        Tap(Icons.Trash, "Remove from saved", tint = colors.danger, enabled = some) {
            val one = picked.size == 1
            app.ask("Remove ${posts(picked.size)}?", if (one) "It leaves your saved list and every category. Its note goes too." else "They leave your saved list and every category. Notes go too.", "Remove") {
                app.scope.launch {
                    val problem = said {
                        val ids = picked.mapTo(linkedSetOf()) { it.post.id }
                        if (live.library.change(ids, erase = true, expected = expected) != ids.size) throw LibraryError("REVISION_CONFLICT")
                    }
                    if (problem.isEmpty()) list.cancel()
                    app.tell(problem.ifEmpty { "Removed ${posts(picked.size)} from saved" })
                }
            }
        }
    }
}

/** What is left to do for one post that did not come all the way. */
@Composable
fun Left(live: Live, choice: Choice) = Column(Modifier.padding(top = 8.dp)) {
    Label(when {
        choice.local -> "This save was interrupted. Look at its categories and note again."
        choice.remove -> if (choice.onX) "Removed on X, still saved here." else "X hasn’t confirmed that this was removed."
        else -> if (choice.onX) "Saved on X. Its categories aren’t confirmed." else "X hasn’t confirmed this. Your categories are kept."
    }, size = 14, color = colors.quiet)
    Row(Modifier, Arrangement.spacedBy(8.dp)) {
        Pill(if (choice.local) "Look again" else if (!choice.onX) "Check again" else "Finish", quiet = true) {
            if (choice.local) live.bookmarks.choose(choice.post, Site.bookmarks) else if (choice.remove) live.bookmarks.finishRemoval(choice) else live.bookmarks.finish(choice, Site.bookmarks)
        }
        if (!choice.onX) Pill(if (choice.remove) "Keep it" else "Discard", quiet = true) { live.bookmarks.drop(choice) }
    }
}

/** The text that was kept of a post that X no longer has. */
class SavedCopyScreen(private val id: String) : Screen {
    override val key = "copy:$id"
    private val scroll = ScrollState(0)
    private var item by mutableStateOf<Saved?>(null)
    private var read by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val library = live.library
        TopBar(app, "Saved copy")
        LaunchedEffect(library.version, library.shelf) {
            if (library.shelf != Shelf.READY) return@LaunchedEffect
            if (said { item = library.item(id) }.isEmpty()) read = true
        }
        // It was removed, here or from another page.
        LaunchedEffect(read, item) { if (read && item == null && app.visits.top === this@SavedCopyScreen) app.back() }
        val item = item ?: return@Column Bones(count = 1)
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + 20.dp)) {
            Banner("The original is gone from X. This is the text you saved.", Icons.Info)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SavedBody(app, live, item, item.post, Int.MAX_VALUE, null, null)
                Wide("Keep the copy", Modifier.padding(top = 20.dp), quiet = true) { app.back() }
                Harm("Remove", Modifier.padding(top = 10.dp)) { live.bookmarks.removeCopy(item) }
            }
        }
    }
}
