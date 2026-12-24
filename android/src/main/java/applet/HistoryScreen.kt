package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ALL = ""
private const val NOTES = "notes"

/** What the reader saved and liked. X keeps the first list and the likes. The other chips are folders and notes on this phone. */
@Stable
class HistoryScreen : Screen {
    override val key = "history"
    private var likes by mutableStateOf(false)
    private var chip by mutableStateOf(ALL)
    /** Null while the reader is not searching. */
    private var words by mutableStateOf<String?>(null)
    override val place get() = if (likes) Site.likes else Site.bookmarks
    private val saved = LazyListState()
    private val liked = LazyListState()
    private val shelves = HashMap<String, Shelved>()

    override suspend fun top(app: App) = (if (likes) liked else shelves[chip]?.scroll ?: saved).animateScrollToItem(0)

    override fun back(): Boolean = (words != null).also { words = null }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        val library = live.library
        val folder = library.folders.find { it.id == chip }
        // A folder that was deleted leaves its chip.
        LaunchedEffect(library.folders) { if (chip != ALL && chip != NOTES && folder == null) chip = ALL }
        val asked = words
        if (asked != null) return@Column Search(app, live, asked)
        TopBar(app, "History") {
            if (!likes && folder != null) Tap(Icons.More, "Folder options") { app.show { FolderMenu(app, library, folder) } }
            if (!likes) Tap(Icons.Search, "Search folders and notes") { words = "" }
        }
        Row(Modifier.fillMaxWidth().height(TabsHeight).selectableGroup()) {
            Part("Bookmarks", Icons.Bookmark, !likes) { likes = false }
            Part("Likes", Icons.Heart, likes) { likes = true }
        }
        Divider()
        if (likes) return@Column Posts(app, live, Site.likes, liked, "No likes yet", "Tap the heart on any post to show it some love. When you do, it’ll show up here.")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).selectableGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Chip("All", chip == ALL) { chip = ALL }
            for (each in library.folders) Chip(each.name, chip == each.id, { app.show { FolderMenu(app, library, each) } }) { chip = each.id }
            if (library.shelf == Shelf.READY) Chip("Notes", chip == NOTES) { chip = NOTES }
            Tap(Icons.Plus, "New folder", size = 20.dp) { app.show { NewFolderSheet(app, library) { chip = it.id } } }
        }
        Divider()
        Trouble(live)
        if (chip == ALL) Posts(app, live, Site.bookmarks, saved, "Save posts for later", "Bookmark posts to easily find them again in the future.")
        else ShelfList(app, live, shelves.getOrPut(chip) { Shelved(library, if (chip == NOTES) "" else chip, chip == NOTES, "") },
            if (chip == NOTES) "No notes yet" else "Nothing here yet",
            if (chip == NOTES) "Hold the bookmark on any post to add a note." else "Hold the bookmark on any post to add it to this folder.")
    }

    @Composable
    private fun Search(app: App, live: Live, asked: String) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { words = null }
            Field(asked, "Search folders and notes", Modifier.weight(1f).focusRequester(focus), 100, action = ImeAction.Search) { words = it }
        }
        Divider()
        var settled by remember { mutableStateOf(asked) }
        LaunchedEffect(asked) { delay(200); settled = asked.trim() }
        if (settled.isNotEmpty()) ShelfList(app, live, remember(live, settled) { Shelved(live.library, "", false, settled) }, "No results", "This searches the posts in your folders and your notes, not all of X.")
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

/** One of the website's own lists, with what to say when it is empty or did not load. */
@Composable
private fun Posts(app: App, live: Live, place: Place, scroll: LazyListState, empty: String, detail: String) {
    val listing = remember(live, live.account.self?.id, place) { live.feeds.follow(place.list) }
    val scope = rememberCoroutineScope()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
    when {
        listing.rows.isNotEmpty() -> Timeline(app, live, listing, scroll, place, PaddingValues(bottom = bottom))
        !listing.known -> Bones()
        listing.problem.isNotEmpty() -> Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { scope.launch { live.web.again(place) } }
        else -> Blank(empty, detail)
    }
}
