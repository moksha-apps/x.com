package applet

import androidx.compose.animation.SizeTransform
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.launch

// The categories of saved posts: choosing, making, changing and deleting them. The library keeps them as folders.

/** The colours of a category, each under the name that the library knows it by. */
private enum class Hue(val label: String, val stored: String, val color: Color) {
    WINE("Wine", "red", Color(0xff5e1a14)), EMBER("Ember", "orange", Color(0xffb4491f)), GOLD("Gold", "yellow", Color(0xffd9a443)),
    PLUM("Plum", "pink", Color(0xff6e1b3f)), SLATE("Slate", "purple", Color(0xff4e4a78)), SAND("Sand", "gray", Color(0xffa47f70));

    /** What can be read on it. */
    val ink get() = if (this == GOLD) Color(0xff22100c) else Color(0xfff7f1e6)
}

/** Older categories can have a colour that is no longer offered, or none. */
private fun tint(stored: String) = Hue.entries.find { it.stored == stored } ?: when (stored) { "blue" -> Hue.SLATE; "green" -> Hue.SAND; else -> Hue.WINE }

/** The square in front of a category's name. */
@Composable
fun Tile(color: String, size: Dp) = tint(color).let { tint -> Box(Modifier.size(size).clip(corner(10.dp)).background(tint.color), Alignment.Center) { Icon(Icons.Folder, tint.ink, size = size * .48f) } }

fun posts(count: Int) = if (count == 1) "1 post" else "${grouped(count)} posts"
fun grouped(count: Int): String = java.text.NumberFormat.getIntegerInstance().format(count)

/** Names as they stand in a sentence. */
fun joined(names: List<String>) = if (names.size < 2) names.firstOrNull().orEmpty() else names.dropLast(1).joinToString(", ") + " and " + names.last()

const val FOREIGN = "This phone has categories made for this username by another account or an earlier install. They are left alone, so nothing can be saved here."

@Composable
fun Problem(text: String, modifier: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) { if (text.isNotEmpty()) Wrong(text, modifier) }

/** Runs a change and returns what went wrong, in words, or nothing. */
suspend fun said(change: suspend () -> Unit): String = try { change(); "" }
catch (error: LibraryError) {
    when (error.code) {
        "MEMBERSHIP_LIMIT" -> "A post can be in up to 20 categories."
        "FOLDER_NAME_TAKEN" -> "You already have a category with this name."
        "FOLDER_LIMIT", "FOLDER_QUOTA_EXCEEDED" -> "You have as many categories as this applet can keep."
        "REVISION_CONFLICT", "FOLDER_NOT_FOUND", "INVALID_ORDER" -> "This changed in the meantime. Close this and look again."
        "OWNER_CHANGED" -> "X couldn’t confirm your account. Try again."
        else -> "That didn’t work. Try again."
    }
} catch (_: ClientFailure) { "That didn’t work. Try again." }

/** One category in a sheet, with [end] at its right. */
@Composable
private fun CategoryRow(folder: Folder, modifier: Modifier, detail: String = "${grouped(folder.count)} saved", end: @Composable () -> Unit) =
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 20.dp, end = 34.dp, top = 11.dp, bottom = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Tile(folder.color, 38.dp)
        Column(Modifier.weight(1f)) {
            Label(folder.name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
            Label(detail, size = 13, color = colors.quiet)
        }
        end()
    }

/** The categories to tick, with a field that finds one or makes it. */
@Composable
private fun Picker(folders: List<Folder>, state: (Folder) -> ToggleableState, detail: (Folder) -> String, make: (String) -> Unit, change: (Folder, Boolean) -> Unit) {
    var words by remember { mutableStateOf("") }
    val typed = words.trim()
    SearchField(words, "Find or make a category", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), Library.NAME_MAX) { words = it }
    for (folder in folders) key(folder.id) {
        if (typed.isEmpty() || folder.name.contains(typed, true)) {
            val now = state(folder)
            CategoryRow(folder, Modifier.triStateToggleable(now, role = Role.Checkbox) { change(folder, now != ToggleableState.On) }, detail(folder)) {
                Tick(now != ToggleableState.Off, if (now == ToggleableState.Indeterminate) Icons.Minus else Icons.Check)
            }
        }
    }
    if (typed.isEmpty()) SheetRow("New category", Icons.Plus) { make("") }
    else if (folders.none { it.name.equals(typed, true) }) SheetRow("Make “$typed”", Icons.Plus) { make(typed) }
}

private enum class Step { LIST, NOTE, NEW }

/** Which categories a post goes in, and the reader's note about it. One that was [filed] before only changes its categories. */
@Composable
fun CategorySheet(app: App, library: Library, bookmarks: Bookmarks, post: Post, from: Place, filed: Boolean = false) {
    var tries by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Saved?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var note by remember { mutableStateOf("") }
    var named by remember { mutableStateOf("") }
    var step by remember { mutableStateOf(Step.LIST) }
    // The order stays as it was when the sheet opened, with what is made here in front.
    var order by remember { mutableStateOf(emptyList<String>()) }
    fun go(next: Step) { step = next; app.inner = if (next == Step.LIST) null else ({ step = Step.LIST }) }
    LaunchedEffect(tries) {
        failed = false
        library.open()
        if (library.shelf != Shelf.READY) { failed = true; return@LaunchedEffect }
        failed = said {
            held = library.item(post.id)
            // A choice that did not get through comes back as it was made.
            val kept = bookmarks.unfinished[post.id]?.takeIf { !it.remove }
            chosen = (kept?.folders ?: held?.folders ?: bookmarks.preferences.initial(library)).filter { library.name(it) != null }.toSet()
            note = kept?.note ?: held?.note.orEmpty()
            order = bookmarks.preferences.lately(library.folders).map { it.id }
        }.isNotEmpty()
        ready = !failed
    }
    val close = closer(app)
    val done = {
        // Categories that are gone by now are left out.
        val folders = library.folders.map { it.id }.filter { it in chosen }
        bookmarks.file(Choice(held?.snapshot ?: Library.snapshot(post, bookmarks.keeps(post)), folders, note.trim(), held?.revision, local = true), from, stored = close)
    }
    Swap(step, Modifier.fillMaxWidth(), { Motion.swap using SizeTransform { _, _ -> Motion.quick() } }) { shown ->
        Column(Modifier.fillMaxWidth()) {
            when (shown) {
                Step.NOTE -> {
                    SheetTitle("Note")
                    var text by remember { mutableStateOf(note) }
                    NoteField(app, text) { text = it }
                    Wide("Save note", Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { note = text.trim(); go(Step.LIST) }
                }
                Step.NEW -> {
                    SheetTitle("New category")
                    CategoryForm(app, library, null, named) { chosen = chosen + it.id; order = listOf(it.id) + order; go(Step.LIST) }
                }
                Step.LIST -> {
                    SheetTitle(if (filed) "Categories" else "Save to categories")
                    when {
                        library.shelf == Shelf.FOREIGN -> Label(FOREIGN, Modifier.padding(20.dp), 15, colors.quiet)
                        failed -> {
                            Label("Your saved posts couldn’t be opened.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), 15, colors.quiet)
                            SheetRow("Try again", Icons.Reload) { tries++ }
                        }
                        !ready -> Bones(Modifier.heightIn(max = 220.dp), count = 3, pictures = false, people = 38.dp, square = true)
                        else -> {
                            val rows = library.folders.sortedBy { folder -> order.indexOf(folder.id).let { if (it < 0) Int.MAX_VALUE else it } }
                            // The number is what it will be with this choice.
                            fun count(folder: Folder) = (folder.count + (if (folder.id in chosen) 1 else 0) - (if (held?.folders?.contains(folder.id) == true) 1 else 0)).coerceAtLeast(0)
                            Picker(rows, { ToggleableState(it.id in chosen) }, { "${grouped(count(it))} saved" }, { named = it; go(Step.NEW) }) { folder, on -> chosen = if (on) chosen + folder.id else chosen - folder.id }
                            if (!filed) {
                                Divider()
                                SheetRow(if (note.isEmpty()) "Add a note" else "Note", Icons.Edit, end = if (note.isEmpty()) ({ Label("Optional", size = 13, color = colors.quiet) }) else null, detail = note.replace('\n', ' ').points(80)) { go(Step.NOTE) }
                                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                    Icon(Icons.Storage, colors.quiet, size = 15.dp)
                                    Label("Saved on this phone, in the X applet’s own library.", size = 12.5, color = colors.quiet)
                                }
                            }
                            if (chosen.size > CATEGORY_LIMIT) Problem("A post can be in up to 20 categories.")
                            Wide(when { filed -> "Done"; chosen.isEmpty() -> "Save without a category"; chosen.size == 1 -> "Save to 1 category"; else -> "Save to ${chosen.size} categories" },
                                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), enabled = chosen.size <= CATEGORY_LIMIT, action = done)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteField(app: App, text: String, change: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.SpaceBetween) {
        Label("Only you can see this", Modifier.weight(1f).padding(end = 8.dp), 13, colors.quiet)
        Label("${text.codePointCount(0, text.length)}/${grouped(Library.NOTE_MAX)}", size = 12.5, color = colors.quiet, lines = 1, family = Mono)
    }
    Field(text, "Note", Modifier.padding(horizontal = 20.dp).eager(app), Library.NOTE_MAX, lines = 8, shown = "Why you kept it, or what to do with it", tall = true, change = change)
}

/** Closes this sheet, unless it is gone by then and another one stands there. */
@Composable
private fun closer(app: App): () -> Unit {
    val here = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { onDispose { here[0] = false } }
    return { if (here[0]) app.hide() }
}

/** Changes the note of a post that is saved already. */
@Composable
fun NoteSheet(app: App, bookmarks: Bookmarks, item: Saved) {
    var text by remember { mutableStateOf(item.note) }
    val close = closer(app)
    fun keep(note: String, label: String) { if (note == item.note) app.hide() else bookmarks.file(Choice(item.snapshot, item.folders, note, item.revision, local = true), Site.bookmarks, label, close) }
    SheetTitle("Note")
    NoteField(app, text) { text = it }
    if (item.note.isEmpty()) Wide("Save note", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), enabled = text.isNotBlank()) { keep(text.trim(), "Note saved") }
    else if (stacked) Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
        Wide("Save", enabled = text.isNotBlank()) { keep(text.trim(), "Note saved") }
        Harm("Delete note", Modifier.fillMaxWidth()) { keep("", "Note deleted") }
    } else Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
        Harm("Delete note", Modifier.weight(1f)) { keep("", "Note deleted") }
        Wide("Save", Modifier.weight(1f), enabled = text.isNotBlank()) { keep(text.trim(), "Note saved") }
    }
}

/** A name and a colour, for a new category or for the one that is [edited]. */
@Composable
private fun CategoryForm(app: App, library: Library, edited: Folder?, start: String, expected: Long? = null, done: (Folder) -> Unit) {
    var name by remember { mutableStateOf(edited?.name ?: start) }
    var tint by remember { mutableStateOf(edited?.let { tint(it.color) } ?: Hue.EMBER) }
    var problem by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val wanted = name.trim().replace(Regex("\\s+"), " ")
    val taken = library.folders.find { it.id != edited?.id && it.name.equals(wanted, true) }?.takeIf { !busy }
    fun save() {
        if (wanted.isEmpty() || taken != null || busy) return
        app.sure {
        busy = true
        app.scope.launch {
            if (edited == null) problem = said { done(library.create(wanted, tint.stored, expected)) }
            else problem = rename(app, library, edited, wanted, tint.stored)
            busy = false
            if (edited != null && problem.isEmpty()) done(edited)
        }
        }
    }
    Label("Name", Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 6.dp), 13, colors.strong, FontWeight.Bold)
    Field(name, "Name", Modifier.padding(horizontal = 20.dp).eager(app, edited == null), Library.NAME_MAX, shown = "For example, Weekend reading", wrong = taken != null, done = ::save) { name = it; problem = "" }
    Problem(if (taken != null) "You already have “${taken.name}”. Pick another name." else problem)
    Label("Colour", Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp), 13, colors.strong, FontWeight.Bold)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).selectableGroup(), Arrangement.SpaceBetween) {
        for (each in Hue.entries) {
            val on = each == tint
            Box(Modifier.size(48.dp).clip(corner(10.dp)).border(if (on) 2.dp else 1.dp, if (on) colors.strong else colors.line, corner(10.dp))
                .selectable(on, role = Role.RadioButton) { tint = each }.semantics { contentDescription = each.label }, Alignment.Center) {
                Box(Modifier.size(34.dp).clip(corner(8.dp)).background(each.color), Alignment.Center) { if (on) Icon(Icons.Check, each.ink, size = 18.dp) }
            }
        }
    }
    Wide(if (edited == null) "Make category" else "Save", Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp), enabled = wanted.isNotEmpty() && taken == null && !busy, action = ::save)
}

/** Another window can have renamed the category since. Then the reader says which name stays, and a new colour is kept either way. */
private suspend fun rename(app: App, library: Library, folder: Folder, name: String, color: String): String {
    if (name == folder.name && color == folder.color) return ""
    var clash: Folder? = null
    val problem = said {
        try { library.edit(folder, name, color) }
        catch (error: LibraryError) {
            val now = library.folders.find { it.id == folder.id }
            if (error.code != "REVISION_CONFLICT" || now == null) throw error
            if (now.name == name || now.name == folder.name) library.edit(now, name, color) else clash = now
        }
    }
    val now = clash ?: return problem
    fun keep(wanted: String) { app.scope.launch { said { library.edit(library.folders.find { it.id == folder.id } ?: throw LibraryError("FOLDER_NOT_FOUND"), wanted, color) }.let { if (it.isNotEmpty()) app.tell(it) } } }
    app.decide("This category changed", "It was renamed in another window while you were editing. Which name should it keep?", name, now.name, { keep(now.name) }) { keep(name) }
    return ""
}

/** Makes a category, then hands it over. */
@Composable
fun NewCategorySheet(app: App, library: Library, name: String = "", made: (Folder) -> Unit) {
    SheetTitle("New category")
    if (library.shelf == Shelf.FOREIGN) Label(FOREIGN, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), 15, colors.quiet)
    else CategoryForm(app, library, null, name) { app.hide(); made(it) }
}

@Composable
private fun EditSheet(app: App, library: Library, folder: Folder) {
    SheetTitle("Edit category")
    // Which name stays can be a question of its own, and that has closed this sheet already.
    CategoryForm(app, library, folder, "") { if (app.question == null) app.hide() }
}

/** Everything that can be done with a category as a whole. */
@Composable
fun CategoryMenu(app: App, live: Live, folder: Folder) {
    val library = live.library
    SheetTitle(folder.name)
    SheetRow("Rename", Icons.Edit) { app.show { EditSheet(app, library, folder) } }
    SheetRow("Change colour", Icons.Colour) { app.show { EditSheet(app, library, folder) } }
    if (library.folders.size > 1) {
        SheetRow("Reorder categories", Icons.Rows) { app.hide(); app.open(ReorderScreen()) }
        if (folder.count > 0) SheetRow("Move everything to another category", Icons.Merge) { app.show { MoveSheet(app, library, folder) } }
    }
    if (folder.count > 0) SheetRow("Save a copy as a file", Icons.Upload) { app.show { ExportSheet(app, live, folder) } }
    SheetRow("Delete category", Icons.Trash, colors.danger) { app.deleteCategory(library, folder) }
}

@Composable
private fun MoveSheet(app: App, library: Library, folder: Folder) {
    var target by remember { mutableStateOf<Folder?>(null) }
    val expected = remember { library.revision }
    val screen = remember { app.visits.top }
    SheetTitle("Move all to")
    Column(Modifier.selectableGroup()) {
        for (each in library.folders) if (each.id != folder.id) CategoryRow(each, Modifier.selectable(target?.id == each.id, role = Role.RadioButton) { target = each }) { Dot(target?.id == each.id) }
    }
    Wide(target?.let { "Move ${posts(folder.count)} to ${it.name}" } ?: "Move ${posts(folder.count)}", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), enabled = target != null) {
        val to = target ?: return@Wide
        app.sure { app.hide(); app.scope.launch {
            var result: FilingResult? = null
            val error = said {
                val ids = library.members(folder.id)
                if (ids.size != folder.count || library.revision != expected) throw LibraryError("REVISION_CONFLICT")
                val groups = moveFilings(ids, library.members(to.id), folder.id, to.id)
                result = library.file(groups, expected)
            }
            val filed = result ?: return@launch app.tell(error)
            if (!filed.complete) return@launch app.interruptedFiling(library, filed)
            if (app.visits.top === screen && screen.key == ShelfScreen.key(folder.id) && !app.covered) app.back()
            app.tell("Moved ${posts(folder.count)} to ${to.name}", "Undo") {
                app.undoFiling(library, filed, "Moved back to ${folder.name}")
            }
        } }
    }
}

/** Do not describe a partial edit as a failed save or repeat a batch whose result is unknown. */
internal fun App.interruptedFiling(library: Library, result: FilingResult, undo: Boolean = false) {
    val verb = if (undo) "Restored" else "Changed"
    val title = "$verb ${grouped(result.confirmed)} of ${posts(result.total)}"
    val remaining = result.reversible
    val detail = buildList {
        if (result.uncertain > 0) add("Unconfirmed changes to ${posts(result.uncertain)} won’t be repeated.")
        if (result.conflict) add("Saved changed in the meantime. Check your categories before making another change.")
        else if (!result.refreshed) add("Saved couldn’t refresh. Check your categories.")
        else if (result.confirmed + result.uncertain < result.total) add("The other posts stayed as they were.")
        if (remaining > 0) add(if (undo) "Undo can continue for the untouched posts." else "Undo covers only the confirmed changes.")
    }.joinToString(" ")
    fun review() {
        if (remaining == 0) notice(title, detail)
        else decide(title, detail, "Undo ${posts(remaining)}", "Close", {}) {
            undoFiling(library, result, "Restored ${posts(remaining)}")
        }
    }
    if (!covered && !away && live?.account?.open == true) review() else tell(title, "Details") { review() }
}

internal fun App.undoFiling(library: Library, previous: FilingResult, message: String) = sure {
    scope.launch {
        var result: FilingResult? = null
        val error = said { result = library.file(previous.undo, previous.revision, undo = true) }
        val restored = result ?: return@launch tell(error)
        if (restored.complete) tell(message) else interruptedFiling(library, restored, undo = true)
    }
}

/** Its posts stay saved. Undo makes it again, in its place and with the same posts. */
fun App.deleteCategory(library: Library, folder: Folder) =
    ask("Delete “${folder.name}”?", if (folder.count == 0) "Nothing is in it." else "The ${posts(folder.count)} stay${if (folder.count == 1) "s" else ""} in your saved list.", "Delete") {
        scope.launch {
            var ids = emptySet<String>()
            val order = library.folders.map { it.id }
            val now = library.folders.find { it.id == folder.id } ?: return@launch
            val problem = said { ids = library.members(now.id); library.delete(now) }
            if (problem.isNotEmpty()) return@launch tell(problem)
            tell("“${now.name}” deleted", "Undo") {
                scope.launch {
                    val error = said {
                        val made = library.create(now.name, now.color)
                        library.order(order.map { if (it == now.id) made.id else it })
                        library.change(ids.filterTo(linkedSetOf()) { library.contains(it) }, add = made.id)
                    }
                    if (error.isNotEmpty()) tell(error)
                }
            }
        }
    }

/** Puts several saved posts in categories, or takes them out. Nothing changes before Done. */
@Composable
fun SortSheet(app: App, library: Library, bookmarks: Bookmarks, picked: List<Saved>, expected: Long, done: () -> Unit) {
    val ids = remember { picked.mapTo(linkedSetOf()) { it.post.id } }
    val memberships = remember { picked.associate { it.post.id to it.folders } }
    var wanted by remember { mutableStateOf(emptyMap<String, Boolean>()) }
    var making by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableLongStateOf(expected) }
    var made by remember { mutableStateOf(emptySet<String>()) }
    fun inside(folder: String) = memberships.values.count { folder in it }
    Swap(making, Modifier.fillMaxWidth(), { Motion.swap using SizeTransform { _, _ -> Motion.quick() } }) { name ->
        Column(Modifier.fillMaxWidth()) {
            if (name != null) {
                SheetTitle("New category")
                CategoryForm(app, library, null, name, revision) {
                    revision = library.revision
                    wanted = wanted + (it.id to true)
                    made = made + it.id
                    making = null
                    app.inner = null
                }
                return@Column
            }
            SheetTitle("Add ${ids.size} to")
            Picker(remember(library.folders) { bookmarks.preferences.lately(library.folders).sortedBy { it.id !in made } }, { folder ->
                val count = inside(folder.id)
                when (wanted[folder.id] ?: (count == ids.size)) { true -> ToggleableState.On; else -> if (folder.id !in wanted && count > 0) ToggleableState.Indeterminate else ToggleableState.Off }
            }, { folder -> inside(folder.id).let { if (it == 0) "${grouped(folder.count)} saved" else "$it of ${ids.size} already here" } },
                make = { making = it; app.inner = { making = null } }) { folder, on -> wanted = wanted + (folder.id to on) }
            val changes = remember(wanted, memberships) { filings(memberships, wanted) }
            val stale = revision != library.revision
            if (stale) Problem("Your saved posts changed. Close this and check your selection.")
            else if (changes == null) Problem("A post can be in up to 20 categories. Remove one before adding another.")
            Wide("Done", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), enabled = changes != null && !stale) {
                val groups = changes ?: return@Wide
                if (groups.isEmpty()) { app.hide(); return@Wide done() }
                app.sure { app.hide(); app.scope.launch {
                    var result: FilingResult? = null
                    val error = said { result = library.file(groups, revision) }
                    val filed = result ?: return@launch app.tell(error)
                    if (!filed.complete) {
                        if (filed.confirmed > 0 || filed.uncertain > 0) done()
                        return@launch app.interruptedFiling(library, filed)
                    }
                    val added = groups.flatMapTo(linkedSetOf()) { it.changes.add }
                    bookmarks.preferences.used(added)
                    done()
                    val names = added.mapNotNull(library::name)
                    app.tell(if (names.isEmpty()) "Categories changed" else "Added to ${joined(names)}", "Undo") {
                        app.undoFiling(library, filed, "Categories are as they were")
                    }
                } }
            }
        }
    }
}

/** Only the posts whose place this really changes, so that undoing it leaves the others as they were. */
internal fun folderChanges(ids: Set<String>, memberships: Map<String, List<String>>, folder: String, add: Boolean) =
    ids.filterTo(linkedSetOf()) { id -> memberships[id]?.let { (folder in it) != add } == true }

/** The order of the categories on the Saved page. */
class ReorderScreen : Screen {
    override val key = "saved:order"
    override val rises get() = true
    private val scroll = LazyListState()
    private var moves: Reorder? = null

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding()) {
        val library = live.library
        // The order is kept with Done, and Close leaves it as it was.
        val moves = remember { moves ?: Reorder(scroll) {}.also { moves = it } }
        LaunchedEffect(library.folders) {
            val ids = library.folders.map { it.id }
            moves.order = moves.order.filter { it in ids }.let { it + (ids - it.toSet()) }
        }
        TopBar(app, "Reorder categories", close = true) {
            Pill("Done", Modifier.padding(end = 12.dp), fill = colors.action, ink = colors.onAction) {
                app.sure { app.scope.launch { val problem = said { library.order(moves.order) }; if (problem.isEmpty()) { if (app.visits.top === this@ReorderScreen) app.back() } else app.tell(problem) } }
            }
        }
        val folders = library.folders.associateBy { it.id }
        LazyColumn(Modifier.weight(1f), scroll) {
            items(moves.order.filter { it in folders }, { it }) { id ->
                val folder = folders.getValue(id)
                Column(Modifier.then(if (moves.held == id) Modifier else settling()).lifted(moves, id).background(colors.page)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Handle(moves, id, folder.name)
                        Box(Modifier.padding(start = 4.dp, end = 12.dp)) { Tile(folder.color, 40.dp) }
                        Column(Modifier.weight(1f)) {
                            Label(folder.name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
                            Label(posts(folder.count), size = 13, color = colors.quiet)
                        }
                        Tap(Icons.Trash, "Delete ${folder.name}", tint = colors.danger) { app.deleteCategory(library, folder) }
                    }
                    Divider()
                }
            }
        }
    }
}
