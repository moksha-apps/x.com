package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val ALL = ""
private const val NOTES = "notes"
private const val UNFILED = "unfiled"

/** Saved copies and searches stay on this phone. Only On X and Likes subscribe to website lists. */
@Stable
class HistoryScreen(onX: Boolean = false, onLikes: Boolean = false) : Screen {
    override val key = "history"
    private var likes by mutableStateOf(onLikes)
    private var website by mutableStateOf(onX)
    private val transfer = BookmarkImport()
    private var words by mutableStateOf("")
    private var search by mutableStateOf(false)
    private var order by mutableStateOf(SavedOrder.NEWEST)
    private var settled by mutableStateOf("")
    override fun close(live: Live) { transfer.stop() }

    override fun back(): Boolean {
        activeList?.takeIf { it.selecting }?.let { it.cancel(); return true }
        if (!search) return false
        search = false
        words = ""
        settled = ""
        return true
    }

    private var chip by mutableStateOf(ALL)
    override val place get() = if (likes) Site.likes else if (website) Site.bookmarks else null
    private val saved = Section("Bookmarks", Site.bookmarks, "Save posts for later", "Bookmark posts to easily find them again in the future.")
    private val liked = Section("Likes", Site.likes, "No likes yet", "Tap the heart on any post to show it some love. When you do, it’ll show up here.")
    private val shelves = HashMap<String, Shelved>()
    private var activeList: Shelved? = null

    override suspend fun top(app: App) {
        val target = if (likes) liked.scroll else if (website) saved.scroll else activeList?.scroll
        target?.animateScrollToItem(0)
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val library = live.library
        val folder = library.folders.find { it.id == chip }
        // A folder that was deleted leaves its chip.
        LaunchedEffect(library.folders) { if (chip != ALL && chip != NOTES && chip != UNFILED && folder == null) chip = ALL }
        TopBar(app, "Saved") {
            if (website) {
                Tap(Icons.Search, "Search bookmarks on X") { app.open(SearchScreen(saved = true)) }
                Tap(Icons.Folder, "Import X bookmarks") { app.show { transfer.Options(app, live) } }
            }
            if (!likes && !website) {
                Tap(Icons.Search, "Search saved posts on this phone") { if (search) back() else search = true }
                if (folder != null) Tap(Icons.Folder, "Folder options") { app.show { FolderMenu(app, library, folder) } }
                else if (library.folders.isNotEmpty()) Tap(Icons.Folder, "Manage folders") { app.open(FoldersScreen()) }
                if (library.shelf == Shelf.READY) Tap(Icons.More, "Saved library options") { app.show { Options(app, live) } }
            }
        }
        Row(Modifier.fillMaxWidth().height(TabsHeight).selectableGroup()) {
            Part("Saved", Icons.Folder, !likes && !website) { likes = false; website = false }
            Part("On X", Icons.Bookmark, website) { back(); likes = false; website = true }
            Part("Likes", Icons.Heart, likes) { back(); likes = true; website = false }
        }
        Divider()
        if (likes) return@Column Posts(app, live, liked)
        if (website) {
            transfer.Progress(app, live)
            return@Column Posts(app, live, saved)
        }
        if (search) Field(words, "Search saved posts and private notes", Modifier.padding(horizontal = 12.dp), max = 100) { words = it }
        LaunchedEffect(words) {
            if (words.isNotBlank()) kotlinx.coroutines.delay(200)
            settled = words.trim()
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).selectableGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Chip(order.label, false) {
                app.show {
                    SheetTitle("Sort loaded posts")
                    Label("More posts join the order as you scroll. Like counts reflect the time of saving.", Modifier.padding(horizontal = 24.dp), 14, colors.quiet)
                    for (option in SavedOrder.entries) Option(option.label, order == option) { order = option; app.hide() }
                }
            }
            Chip("All", chip == ALL) { chip = ALL }
            Chip("No folder", chip == UNFILED) { chip = UNFILED }
            for (each in library.folders) Chip(each.name, chip == each.id, { app.show { FolderMenu(app, library, each) } }, tint(each.color)) { chip = each.id }
            if (library.shelf == Shelf.READY) Chip("Notes", chip == NOTES) { chip = NOTES }
            Tap(Icons.Plus, "New folder", size = 20.dp) { app.show { NewFolderSheet(app, library) { chip = it.id } } }
        }
        Divider()
        if (library.restoring) Label("Restored ${library.restored} posts…", Modifier.padding(16.dp))
        Trouble(live)
        if (library.shelf == Shelf.FAILED || library.shelf == Shelf.FOREIGN) return@Column
        if (chip == ALL) {
            Unfinished(app, live)
            ThreadReminder(app, live)
        }
        val list = remember(chip, settled, order, library.shelf) {
            val key = if (chip == NOTES) "" else chip
            if (settled.isEmpty() && order == SavedOrder.NEWEST) shelves.getOrPut(chip) { Shelved(library, key, chip == NOTES, "") }
            else Shelved(library, key, chip == NOTES, settled, order = order)
        }
        DisposableEffect(list) {
            activeList = list
            onDispose { list.cancel(); activeList = null }
        }
        ShelfList(app, live, list, if (settled.isNotEmpty()) "No matches" else "Nothing saved here",
            if (settled.isNotEmpty()) "Try another word or folder." else "Tap Save on a post. Hold Save to choose folders and add a private note.")
    }

    @Composable
    private fun Options(app: App, live: Live) {
        val library = live.library
        SheetTitle("${library.count} saved posts")
        SheetRow("Save preferences", Icons.Settings) { app.show { SaveOptions(app, live) } }
        SheetRow("Import X bookmarks", Icons.Bookmark) { app.hide(); website = true; back(); app.show { transfer.Options(app, live) } }
        SheetRow("Save a copy", Icons.Share) { app.show { ExportSheet(app, live) } }
        SheetRow("Restore a JSON backup", Icons.Folder) {
            app.ask("Restore to this account?", "Choose a JSON backup you trust. Add missing copies, notes and folders to this phone. Existing posts stay unchanged. Nothing is sent to X.", "Choose file") {
                (app.context as MainActivity).chooseBackup(live)
            }
        }
        SheetRow("Clear saved library", Icons.Trash, colors.danger) {
            val version = library.revision
            app.ask("Clear the library on this phone?", "Permanently delete all ${library.count} saved posts, private notes and folders for this account. This cannot be undone. Bookmarks on X stay unchanged.", "Delete everything") {
                app.scope.launch {
                    if (library.restoring || live.bookmarks.busy || live.bookmarks.unfinished.isNotEmpty() || transfer.busy) app.tell("Finish pending saves and imports first")
                    else {
                        val error = said { library.erase(version); library.open() }
                        if (error.isEmpty()) { shelves.clear(); chip = ALL; back() }
                        app.tell(error.ifEmpty { "Saved library cleared" })
                    }
                }
            }
        }
    }

    /** One of X's own lists. It is read again when a post was added or taken away since, and stays on screen meanwhile. */
    @Composable
    private fun Posts(app: App, live: Live, list: Section) {
        LaunchedEffect(list, live) { if (live.feeds.changed.remove(list.place.list) && live.feeds.follow(list.place.list).known) app.scope.launch { live.reload(list.place) } }
        Stay(live, list)
        list.Draw(app, live, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight))
    }

    /** A post that never reached its folder is in none of them, so what is left to do is offered here. */
    @Composable
    private fun Unfinished(app: App, live: Live) {
        val left = live.bookmarks.left ?: return
        Column(Modifier.clickable { app.open(PostScreen(left.post.id, left.post.author.handle, null)) }.padding(bottom = 4.dp)) {
            Label(listOf("@${left.post.author.handle}", left.post.text.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString("  "), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), 14, colors.text, lines = 1)
            Left(live, left)
        }
        Divider()
    }

    /** The folders can fail while the website works, and the other way round. */
    @Composable
    private fun Trouble(live: Live) {
        val scope = rememberCoroutineScope()
        when (live.library.shelf) {
            Shelf.FOREIGN -> Label(FOREIGN, Modifier.padding(16.dp), 14, colors.quiet)
            Shelf.FAILED -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Couldn’t open your folders.", Modifier.weight(1f), 14, colors.quiet)
                Pill("Try again", quiet = true) { scope.launch { live.library.open() } }
            }
            else -> Unit
        }
    }
}

/** Only the open tab shows its name. */
@Composable
private fun RowScope.Part(label: String, glyph: Glyph, chosen: Boolean, choose: () -> Unit) =
    Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = choose)
        .semantics { selected = chosen; contentDescription = label }, Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(glyph, if (chosen) colors.strong else colors.quiet, size = 21.dp)
            if (chosen) Label(label, Modifier.padding(start = 8.dp).clearAndSetSemantics { }, 16, colors.strong, FontWeight.Bold)
        }
        if (chosen) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(colors.strong))
    }
