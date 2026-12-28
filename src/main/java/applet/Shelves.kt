package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

enum class SavedOrder(val label: String) {
    NEWEST("Newest saved"), OLDEST("Oldest saved"), POSTED("Post date"), LIKES("Most likes"), AUTHOR("Author")
}

/** What one chip lists: a folder, every note, or what a search found. It is read from this phone, so it works without X. */
@Stable
class Shelved(private val library: Library, private val folder: String, private val notes: Boolean, private val words: String, val scroll: LazyListState = LazyListState(), private val order: SavedOrder = SavedOrder.NEWEST) {
    var items by mutableStateOf<List<Saved>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    private var next = ""
    var loadedAt by mutableLongStateOf(-1L)
        private set
    var selection by mutableStateOf(emptySet<String>())
    var selecting by mutableStateOf(false)
    private val reads = kotlinx.coroutines.sync.Mutex()
    fun toggle(id: String) {
        selecting = true
        selection = if (id in selection) selection - id else if (selection.size < 100) selection + id else selection
    }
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
            // The service cannot list only the items with a note.
            page.items.filterTo(found) { !notes || it.note.isNotEmpty() }
            after = page.next
        } while (after.isNotEmpty() && found.size < size)
        if (library.revision != revision) return
        loadedAt = revision
        items = when (order) {
            SavedOrder.NEWEST -> found
            SavedOrder.OLDEST -> found.sortedBy { it.at }
            SavedOrder.POSTED -> found.sortedByDescending { it.post.at }
            SavedOrder.LIKES -> found.sortedByDescending { it.post.counts.like }
            SavedOrder.AUTHOR -> found.sortedBy { it.post.author.handle.lowercase() }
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

@Composable
fun ShelfList(app: App, live: Live, list: Shelved, empty: String, detail: String, top: Dp = 0.dp) {
    val library = live.library
    val scope = rememberCoroutineScope()
    LaunchedEffect(list, library.version, library.shelf) { if (library.shelf == Shelf.READY) list.load() }
    LaunchedEffect(list) {
        snapshotFlow { (list.scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.items.size - 6 && !list.loading && !list.failed }
            .collect { if (it) list.more() }
    }
    if (list.selecting) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("${list.selection.size} / 100", Modifier.weight(1f))
        Pill("Edit selected", enabled = list.selection.isNotEmpty() && list.loadedAt == library.revision) { app.show { SelectedMenu(app, library, list) } }
        Tap(Icons.Close, "Cancel selection") { list.cancel() }
    }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
    when {
        list.items.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), list.scroll, PaddingValues(top = top, bottom = bottom)) {
            items(list.items, { it.post.id }) { SavedRow(app, live, it, list) }
            if (list.failed) item { Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.Center) { Pill("Try again", quiet = true) { scope.launch { list.load() } } } }
        }
        list.failed -> Message("Couldn’t read this folder", "", "Try again", PaddingValues(top = top)) { scope.launch { list.load() } }
        list.loading -> Bones(Modifier.padding(top = top))
        else -> Message(empty, detail, padding = PaddingValues(top = top))
    }
}

/** The whole post when it has been read since the applet started, or else the excerpt kept here. Then the note and anything left to do. */
@Composable
private fun SavedRow(app: App, live: Live, item: Saved, list: Shelved) {
    if (list.selecting) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { list.toggle(item.post.id) }
            .semantics { selected = item.post.id in list.selection }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tick(item.post.id in list.selection)
            Label("@${item.post.author.handle}  ${item.post.text}", Modifier.padding(start = 12.dp), lines = 3)
        }
        return
    }
    val post = live.feeds.post(item.post.id)
    Column {
        if (post != null) PostRow(app, live, Entry(post.id, "post", post, false, false, ""), Site.bookmarks, edge = false) else Excerpt(app, item)
        val shown = post ?: item.post
        if (item.note.isNotEmpty()) Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit note") { app.file(shown, Site.bookmarks) }.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
            Icon(Icons.Note, colors.quiet, Modifier.padding(top = 1.dp), 18.dp, "Note")
            Label(item.note, Modifier.padding(start = 12.dp), 15, colors.text)
        }
        val left = live.bookmarks.left(item.post.id)
        if (left != null) Left(live, left)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(item.folders.mapNotNull(live.library::name).joinToString(", ").ifEmpty { "No folder" }, Modifier.weight(1f), 14, colors.quiet)
            Tap(Icons.More, "Saved post options") {
                app.show {
                    SheetTitle("Saved on this phone")
                    SheetRow("Folders and private note", Icons.Note) { app.file(shown, Site.bookmarks) }
                    SheetRow("Select several", Icons.Check) { app.hide(); list.toggle(item.post.id) }
                    SheetRow("Share post link", Icons.Share) { app.hide(); app.share(shown) }
                    SheetRow("Remove saved copy", Icons.Trash, colors.danger) { live.bookmarks.removeCopy(item) }
                }
            }
        }
        Divider()
    }
}

/** Only reverse memberships this action actually changed. Other selected posts stay as they were. */
internal fun folderChanges(ids: Set<String>, memberships: Map<String, List<String>>, folder: String, add: Boolean) =
    ids.filterTo(linkedSetOf()) { id -> memberships[id]?.let { (folder in it) != add } == true }

@Composable
private fun SelectedMenu(app: App, library: Library, list: Shelved) {
    val account = app.live?.account ?: return
    val scope = remember(account) { account.scope }
    val ids = list.selection
    val revision = list.loadedAt
    val memberships = remember(list.items, ids) {
        list.items.filter { it.post.id in ids }.associate { it.post.id to it.folders }
    }
    fun change(targets: Set<String>, add: String? = null, remove: String? = null, erase: Boolean = false, expected: Long = revision) {
        app.hide()
        if (scope !== account.scope || !account.shown || targets.isEmpty()) return
        scope.launch {
            var count = 0
            val problem = said { count = library.batch(targets, add, remove, erase, expected) }
            if (problem.isNotEmpty()) {
                app.tell(problem)
                return@launch
            }
            list.cancel()
            val after = library.revision
            val label = if (count == 1) "Updated 1 saved post" else "Updated $count saved posts"
            if (erase || count != targets.size) app.tell(label)
            else app.tell(label, "Undo") {
                if (scope === account.scope && account.shown) scope.launch {
                    val error = said { library.batch(targets, add = remove, remove = add, expected = after) }
                    app.tell(error.ifEmpty { "Folder change undone" })
                }
            }
        }
    }
    SheetTitle("${ids.size} selected")
    if (ids.isEmpty() || memberships.size != ids.size || revision != library.revision) {
        Label("This selection changed. Close the menu and review it again.", Modifier.padding(24.dp), color = colors.quiet)
        return
    }
    SheetRow("Add to a new folder", Icons.Plus) {
        app.show { NewFolderSheet(app, library) { folder -> change(ids, add = folder.id, expected = library.revision) } }
    }
    for (folder in library.folders) {
        val add = folderChanges(ids, memberships, folder.id, true)
        val remove = ids - add
        if (add.isNotEmpty()) SheetRow("Add ${add.size} to ${folder.name}", Icons.Folder) { change(add, add = folder.id) }
        if (remove.isNotEmpty()) SheetRow("Take ${remove.size} out of ${folder.name}", Icons.Close) { change(remove, remove = folder.id) }
    }
    SheetRow("Remove saved copies", Icons.Trash, colors.danger) {
        app.ask("Remove ${ids.size} saved posts?", "This permanently removes the selected copies, their notes and folder memberships from this phone. X bookmarks stay unchanged.", "Remove") { change(ids, erase = true) }
    }
}

/** What X has done and this phone has not, or what X never confirmed. */
@Composable
fun Left(live: Live, choice: Choice) = Step(when {
    choice.local -> "Local save interrupted. Review your folders and note."
    choice.remove -> if (choice.onX) "Removed on X, still in your folders." else "Removal not confirmed by X."
    else -> if (choice.onX) "Saved on X. Folder not confirmed." else "Not confirmed by X. Your folder choice is kept."
}) {
    Pill(if (choice.local) "Review" else if (!choice.onX) "Check again" else if (choice.remove) "Finish removal" else "Finish filing", quiet = true) { if (choice.local) live.bookmarks.choose(choice.post, Site.bookmarks) else if (choice.remove) live.bookmarks.finishRemoval(choice) else live.bookmarks.finish(choice, Site.bookmarks) }
    if (!choice.onX) Pill(if (choice.remove) "Keep it" else "Discard", Modifier.padding(start = 8.dp), quiet = true) { live.bookmarks.drop(choice) }
}

@Composable
private fun Step(text: String, end: @Composable RowScope.() -> Unit) = Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 8.dp)) {
    Label(text, size = 14, color = colors.quiet)
    Row(content = end)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Excerpt(app: App, item: Saved) {
    val post = item.post
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = { app.options(post, Site.bookmarks) }) { app.open(PostScreen(post.id, post.author.handle, null)) }
        .padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row {
            if (post.author.name.isNotEmpty()) Label(post.author.name + " ", Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
            Label("@${post.author.handle}" + if (post.at > 0) " · ${ago(post.at)}" else "", size = 16, color = colors.quiet, lines = 1)
        }
        if (post.text.isNotEmpty()) Label(post.text + if (post.more) "…" else "", Modifier.padding(top = 2.dp), 16, lines = 6, height = 21f)
        else Label(if (post.author.locked) "Protected post. Open it to read it on X." else "Open the post to see it.", Modifier.padding(top = 2.dp), 15, colors.quiet)
    }
}

/** One choice in the row under the tabs. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Chip(label: String, chosen: Boolean, hold: (() -> Unit)? = null, dot: Color? = null, choose: () -> Unit) =
    Box(Modifier.heightIn(min = 48.dp).semantics { selected = chosen }, Alignment.Center) {
        val shape = RoundedCornerShape(50)
        Box(Modifier.heightIn(min = 34.dp).clip(shape).then(if (chosen) Modifier.background(colors.chip) else Modifier.border(1.dp, colors.line, shape))
            .combinedClickable(role = Role.Tab, onLongClickLabel = if (hold != null) "Folder options" else null, onLongClick = hold, onClick = choose).padding(horizontal = 14.dp, vertical = 6.dp), Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dot != null) Spacer(Modifier.padding(end = 7.dp).size(10.dp).background(dot, CircleShape))
                Label(label, Modifier.widthIn(max = 200.dp), 14, if (chosen) colors.onChip else colors.strong, FontWeight.Bold, 1)
            }
        }
    }
