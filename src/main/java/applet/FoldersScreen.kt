package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The colors the bookmarks service knows, by its own names. */
private val tints = linkedMapOf("" to null, "blue" to Color(0xff1d9bf0), "green" to Color(0xff00ba7c), "yellow" to Color(0xffe0a800), "orange" to Color(0xffff7a00),
    "red" to Color(0xfff4212e), "pink" to Color(0xfff91880), "purple" to Color(0xff7856ff), "gray" to Color(0xff829aab))

/** Null for a folder without a color. */
fun tint(color: String): Color? = tints[color]

/** The bookmark folders on this phone: their order, colors and names. */
@Stable
class FoldersScreen : Screen {
    override val key = "folders"
    private val scroll = LazyListState()

    override suspend fun top(app: App) = scroll.animateScrollToItem(0)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val library = live.library
        val scope = rememberCoroutineScope()
        val create = { app.show { NewFolderSheet(app, library) { } } }
        TopBar(app, "Bookmark folders") { if (library.shelf == Shelf.READY) Tap(Icons.Plus, "New folder", action = create) }
        when {
            library.shelf == Shelf.FOREIGN -> Label(FOREIGN, Modifier.padding(16.dp), 15, colors.quiet)
            library.shelf == Shelf.FAILED -> Blank("Couldn’t open your folders", "", action = "Try again") { scope.launch { library.open() } }
            library.shelf == Shelf.LOADING -> Ring(Modifier.fillMaxWidth().padding(top = 32.dp))
            library.folders.isEmpty() -> Blank("No folders yet", "Folders are kept on this phone. They are not on X or your other devices.", action = "New folder", run = create)
            else -> LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight)) {
                itemsIndexed(library.folders, { _, it -> it.id }) { at, folder ->
                    val move = { by: Int -> app.scope.launch { said { library.move(folder, by) }.let { if (it.isNotEmpty()) app.tell(it) } }; Unit }
                    var offset by remember(folder.id) { mutableFloatStateOf(0f) }
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                        .zIndex(if (offset != 0f) 1f else 0f).graphicsLayer { translationY = offset }
                        .background(colors.page)
                        .pointerInput(folder.id, at) {
                            detectDragGesturesAfterLongPress(
                                onDragCancel = { offset = 0f },
                                onDragEnd = {
                                    val rows = scroll.layoutInfo.visibleItemsInfo
                                    val start = rows.firstOrNull { it.key == folder.id }
                                    if (start != null) {
                                        val drop = start.offset + start.size / 2 + offset
                                        val row = rows.minByOrNull { kotlin.math.abs(drop - it.offset - it.size / 2) }
                                        if (row != null && row.index != at) move(row.index - at)
                                    }
                                    offset = 0f
                                }
                            ) { change, amount -> change.consume(); offset += amount.y }
                        }.clickable(onClickLabel = "Folder options") { app.show { FolderMenu(app, library, folder, true) } }.padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Folder, tint(folder.color) ?: colors.strong)
                        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Label(folder.name, size = 16, color = colors.strong, weight = FontWeight.Bold, lines = 2)
                            Label(if (folder.count == 1) "1 post" else "${folder.count} posts", size = 14, color = colors.quiet)
                        }
                        if (at > 0) Tap(Icons.Down, "Move ${folder.name} up", Modifier.rotate(180f)) { move(-1) }
                        if (at < library.folders.lastIndex) Tap(Icons.Down, "Move ${folder.name} down") { move(1) } else Spacer(Modifier.width(48.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ColorSheet(app: App, library: Library, folder: Folder) {
    var problem by remember { mutableStateOf("") }
    SheetTitle("Folder color")
    for ((name, color) in tints.filterKeys { it in setOf("blue", "green", "yellow", "red", "pink", "purple") }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(folder.color == name, role = Role.RadioButton) {
            app.scope.launch { problem = said { library.edit(folder, color = name) }; if (problem.isEmpty()) app.hide() }
        }.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Folder, color ?: colors.strong)
            Label(name.ifEmpty { "none" }.replaceFirstChar { it.uppercase() }, Modifier.padding(start = 16.dp).weight(1f), 16, colors.text)
            if (folder.color == name) Icon(Icons.Check, colors.accent, size = 20.dp)
        }
    }
    Problem(problem)
}
