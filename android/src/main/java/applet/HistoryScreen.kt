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

/** What the reader saved and liked. X keeps the first list and the likes. The other chips are folders and notes on this phone. */
@Stable
class HistoryScreen : Screen {
    override val key = "history"
    private var likes by mutableStateOf(false)
    private var chip by mutableStateOf(ALL)
    override val place get() = if (likes) Site.likes else Site.bookmarks
    private val saved = Section("Bookmarks", Site.bookmarks, "Save posts for later", "Bookmark posts to easily find them again in the future.")
    private val liked = Section("Likes", Site.likes, "No likes yet", "Tap the heart on any post to show it some love. When you do, it’ll show up here.")
    private val shelves = HashMap<String, Shelved>()

    override suspend fun top(app: App) = (if (likes) liked.scroll else shelves[chip]?.scroll ?: saved.scroll).animateScrollToItem(0)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        val library = live.library
        val folder = library.folders.find { it.id == chip }
        // A folder that was deleted leaves its chip.
        LaunchedEffect(library.folders) { if (chip != ALL && chip != NOTES && folder == null) chip = ALL }
        TopBar(app, "History") {
            if (!likes && folder != null) Tap(Icons.More, "Folder options") { app.show { FolderMenu(app, library, folder) } }
            else if (!likes && library.folders.isNotEmpty()) Tap(Icons.Folder, "Manage folders") { app.open(FoldersScreen()) }
            if (!likes) Tap(Icons.Search, "Search bookmarks") { app.open(SearchScreen(saved = true)) }
        }
        Row(Modifier.fillMaxWidth().height(TabsHeight).selectableGroup()) {
            Part("Bookmarks", Icons.Bookmark, !likes) { likes = false }
            Part("Likes", Icons.Heart, likes) { likes = true }
        }
        Divider()
        if (likes) return@Column Posts(app, live, liked)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).selectableGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Chip("All", chip == ALL) { chip = ALL }
            for (each in library.folders) Chip(each.name, chip == each.id, { app.show { FolderMenu(app, library, each) } }, tint(each.color)) { chip = each.id }
            if (library.shelf == Shelf.READY) Chip("Notes", chip == NOTES) { chip = NOTES }
            Tap(Icons.Plus, "New folder", size = 20.dp) { app.show { NewFolderSheet(app, library) { chip = it.id } } }
        }
        Divider()
        Trouble(live)
        if (chip == ALL) { Unfinished(app, live); Posts(app, live, saved) }
        else ShelfList(app, live, shelves.getOrPut(chip) { Shelved(library, if (chip == NOTES) "" else chip, chip == NOTES, "") },
            if (chip == NOTES) "No notes yet" else "Nothing here yet",
            if (chip == NOTES) "Hold the bookmark on any post to add a note." else "Hold the bookmark on any post to add it to this folder.")
    }

    /** One of X's own lists. It is read again when a post was added or taken away since, and stays on screen meanwhile. */
    @Composable
    private fun Posts(app: App, live: Live, list: Section) {
        LaunchedEffect(list, live) { if (live.feeds.changed.remove(list.place.list) && live.feeds.follow(list.place.list).known) app.scope.launch { live.reload(list.place) } }
        Stay(live, list)
        list.Draw(app, live, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight))
    }

    /** A post that never reached its folder is in none of them, so it is offered here. */
    @Composable
    private fun Unfinished(app: App, live: Live) {
        val left = live.bookmarks.unfinished.values.firstOrNull { it.onX } ?: return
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
