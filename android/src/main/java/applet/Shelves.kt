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

/** What one chip lists: a folder, every note, or what a search found. It is read from this phone, so it works without X. */
@Stable
class Shelved(private val library: Library, private val folder: String, private val notes: Boolean, private val words: String, val scroll: LazyListState = LazyListState()) {
    var items by mutableStateOf<List<Saved>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    private var next = ""

    /** Reads again after a change, as far down as the reader had come. */
    suspend fun load() = read { fill(emptyList(), "", items.size.coerceAtLeast(PAGE)) }

    suspend fun more() { if (next.isNotEmpty() && !loading) read { fill(items, next, items.size + PAGE) } }

    private suspend fun fill(start: List<Saved>, from: String, size: Int) {
        val found = start.toMutableList()
        var after = from
        do {
            val page = library.page(folder, words, after)
            // The service cannot list only the items with a note.
            page.items.filterTo(found) { !notes || it.note.isNotEmpty() }
            after = page.next
        } while (after.isNotEmpty() && found.size < size)
        items = found.distinctBy { it.post.id }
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
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
    when {
        list.items.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), list.scroll, PaddingValues(top = top, bottom = bottom)) {
            items(list.items, { it.post.id }) { SavedRow(app, live, it) }
            if (list.failed) item { Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.Center) { Pill("Try again", quiet = true) { scope.launch { list.load() } } } }
        }
        list.failed -> Message("Couldn’t read this folder", "", "Try again", PaddingValues(top = top)) { scope.launch { list.load() } }
        list.loading -> Bones(Modifier.padding(top = top))
        else -> Message(empty, detail, padding = PaddingValues(top = top))
    }
}

/** The whole post when it has been read since the applet started, or else the excerpt kept here. Then the note and anything left to do. */
@Composable
private fun SavedRow(app: App, live: Live, item: Saved) {
    val post = live.feeds.post(item.post.id)
    Column {
        if (post != null) PostRow(app, live, Entry(post.id, "post", post, false, false, ""), Site.bookmarks, edge = false) else Excerpt(app, item)
        val shown = post ?: item.post
        if (item.note.isNotEmpty()) Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit note") { app.file(shown, Site.bookmarks) }.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
            Icon(Icons.Note, colors.quiet, Modifier.padding(top = 1.dp), 18.dp, "Note")
            Label(item.note, Modifier.padding(start = 12.dp), 15, colors.text)
        }
        val left = live.bookmarks.left(item.post.id)
        val mark = remember(item.post.id, live) { live.feeds.mark(item.post) }
        if (left != null) Left(live, left)
        else if (mark.known && !mark.saved && mark.busy.isEmpty() && !live.bookmarks.busy(item.post.id)) Step("No longer bookmarked on X.") {
            Pill("Save on X", quiet = true) { app.save(shown, Site.bookmarks) }
            Pill("Remove local copy", Modifier.padding(start = 8.dp), quiet = true) { live.bookmarks.removeCopy(item) }
        }
        Divider()
    }
}

/** What X has done and this phone has not, or what X never confirmed. */
@Composable
fun Left(live: Live, choice: Choice) = Step(when {
    choice.remove -> if (choice.onX) "Removed on X, still in your folders." else "Removal not confirmed by X."
    else -> if (choice.onX) "Saved on X. Folder not confirmed." else "Not confirmed by X. Your folder choice is kept."
}) {
    Pill(if (!choice.onX) "Check again" else if (choice.remove) "Finish removal" else "Finish filing", quiet = true) { if (choice.remove) live.bookmarks.finishRemoval(choice) else live.bookmarks.finish(choice, Site.bookmarks) }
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
