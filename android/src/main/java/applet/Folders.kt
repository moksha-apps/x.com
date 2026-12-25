package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.launch

// The sheets that choose, name and remove folders. What they decide is carried out in BookmarkActions.kt and Library.kt.

/** One line, or a few, of the reader's own words. */
@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, max: Int = Int.MAX_VALUE, lines: Int = 1, action: ImeAction = ImeAction.Done,
          shown: String = hint, keys: KeyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (lines == 1) action else ImeAction.Default),
          done: () -> Unit = {}, change: (String) -> Unit) =
    BasicTextField(value, { change(it.points(max)) }, modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = style(16, colors.text),
        singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(colors.accent),
        keyboardOptions = keys, keyboardActions = if (keys.imeAction == ImeAction.Next) KeyboardActions.Default else KeyboardActions { done() }) { inner ->
        Box(Modifier.background(colors.field, RoundedCornerShape(12.dp)).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 13.dp), Alignment.CenterStart) {
            if (value.isEmpty()) Label(shown, size = 16, color = colors.quiet, lines = 1)
            inner()
        }
    }

/** Makes a folder, then hands it over. It stays as typed when that did not work. */
@Composable
private fun NewFolder(library: Library, focus: FocusRequester? = null, hint: String = "New folder", made: (Folder) -> Unit) {
    var name by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val make = {
        if (name.isNotBlank() && !busy) {
            busy = true
            scope.launch {
                problem = said { made(library.create(name)) }
                busy = false
                if (problem.isEmpty()) name = ""
            }
        }
    }
    Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(name, hint, Modifier.weight(1f).then(if (focus != null) Modifier.focusRequester(focus) else Modifier), Library.NAME_MAX, done = make) { name = it; problem = "" }
        if (name.isNotBlank()) Pill("Create", Modifier.padding(start = 10.dp), enabled = !busy, action = make)
    }
    Problem(problem)
}

@Composable
fun Problem(text: String) {
    if (text.isNotEmpty()) Label(text, Modifier.padding(horizontal = 24.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.danger)
}

/** Runs a change and returns what went wrong, in words, or nothing. */
suspend fun said(change: suspend () -> Unit): String = try { change(); "" }
catch (error: LibraryError) {
    when (error.code) {
        "FOLDER_NAME_TAKEN" -> "You already have a folder with this name."
        "FOLDER_LIMIT", "FOLDER_QUOTA_EXCEEDED" -> "You have as many folders as this app can keep."
        "REVISION_CONFLICT", "FOLDER_NOT_FOUND", "INVALID_ORDER" -> "This folder has changed. Close this and look again."
        else -> "That didn’t work. Try again."
    }
} catch (_: ClientFailure) { "That didn’t work. Try again." }

/** Which folders a post is in, and the reader's note about it. */
@Composable
fun FolderSheet(app: App, library: Library, bookmarks: Bookmarks, post: Post, from: Place) {
    var tries by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Saved?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(tries) {
        failed = false
        library.open()
        if (library.shelf != Shelf.READY) { failed = true; return@LaunchedEffect }
        failed = said {
            held = library.item(post.id)
            // A choice that did not get through comes back as it was made.
            val kept = bookmarks.unfinished[post.id]?.takeIf { !it.remove }
            chosen = (kept?.folders ?: held?.folders).orEmpty().toSet()
            note = kept?.note ?: held?.note.orEmpty()
        }.isNotEmpty()
        ready = !failed
    }
    val done = {
        app.hide()
        // Folders that are gone by now are left out.
        val folders = library.folders.map { it.id }.filter { it in chosen }
        bookmarks.file(Choice(held?.snapshot ?: Library.snapshot(post), folders, note.trim(), held?.revision), held, from)
    }
    Row(Modifier.padding(end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        SheetTitle("Add to folder", Modifier.weight(1f))
        if (ready) Pill("Done", action = done)
    }
    Label(listOf("@${post.author.handle}", post.text.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString("  "), Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp), 14, colors.quiet, lines = 1)
    when {
        library.shelf == Shelf.FOREIGN -> Label(FOREIGN, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 15, colors.quiet)
        failed -> {
            Label("Couldn’t open your folders.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 15, colors.quiet)
            SheetRow("Try again") { tries++ }
        }
        !ready -> Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { Ring() }
        else -> {
            for (folder in library.folders) Check(folder, folder.id in chosen) { chosen = if (it) chosen + folder.id else chosen - folder.id }
            NewFolder(library) { chosen = chosen + it.id }
            Field(note, "Add a note", Modifier.padding(horizontal = 24.dp, vertical = 6.dp), Library.NOTE_MAX, lines = 5) { note = it }
            Label("Folders and notes are kept on this phone. They are not on X or your other devices.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 13, colors.quiet)
        }
    }
}

const val FOREIGN = "This phone has folders made for this username by another account or an earlier install. They are left alone, so folders can’t be used here."

@Composable
private fun Check(folder: Folder, on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Checkbox, onValueChange = change).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Folder, tint(folder.color) ?: colors.strong)
        Label(folder.name, Modifier.padding(horizontal = 16.dp).weight(1f), 16, colors.strong, FontWeight.Medium, 2)
        Tick(on)
    }

/** Asked only when a note would be lost with the bookmark. */
@Composable
fun RemoveSheet(app: App, remove: () -> Unit) {
    SheetTitle("Remove bookmark and note?")
    Label("Your note about this post is only on this phone and goes with the bookmark.", Modifier.padding(horizontal = 24.dp, vertical = 4.dp), 15, colors.quiet)
    SheetRow("Remove", Icons.Trash, colors.danger) { app.hide(); remove() }
    SheetRow("Keep", Icons.Close) { app.hide() }
}

@Composable
fun NewFolderSheet(app: App, library: Library, made: (Folder) -> Unit) {
    val focus = remember { FocusRequester() }
    SheetTitle("New folder")
    if (library.shelf == Shelf.FOREIGN) Label(FOREIGN, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 15, colors.quiet)
    else {
        NewFolder(library, focus, "Folder name") { app.hide(); made(it) }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

@Composable
fun FolderMenu(app: App, library: Library, folder: Folder, managed: Boolean = false) {
    SheetTitle(folder.name)
    SheetRow("Rename folder", Icons.Edit) { app.show { RenameSheet(app, library, folder) } }
    SheetRow("Change color", Icons.Folder, tint(folder.color) ?: colors.strong) { app.show { ColorSheet(app, library, folder) } }
    if (!managed) SheetRow("Manage folders", Icons.Settings) { app.hide(); app.open(FoldersScreen()) }
    SheetRow("Delete folder", Icons.Trash, colors.danger) { app.show { DeleteSheet(app, library, folder) } }
}

@Composable
private fun RenameSheet(app: App, library: Library, folder: Folder) {
    var name by remember { mutableStateOf(folder.name) }
    var problem by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val rename = {
        if (name.isNotBlank()) scope.launch {
            problem = said { library.edit(folder, name = name) }
            if (problem.isEmpty()) app.hide()
        }
        Unit
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SheetTitle("Rename folder")
    Field(name, "Folder name", Modifier.focusRequester(focus).padding(horizontal = 24.dp, vertical = 6.dp), Library.NAME_MAX, done = rename) { name = it; problem = "" }
    Problem(problem)
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.End) { Pill("Save", enabled = name.isNotBlank(), action = rename) }
}

@Composable
private fun DeleteSheet(app: App, library: Library, folder: Folder) {
    SheetTitle("Delete “${folder.name}”?")
    Label("Its posts stay bookmarked on X, and your notes stay here.", Modifier.padding(horizontal = 24.dp, vertical = 4.dp), 15, colors.quiet)
    SheetRow("Delete", Icons.Trash, colors.danger) {
        app.hide()
        app.scope.launch {
            // Its posts are looked at one by one.
            if (folder.count > 20) app.tell("Deleting folder…")
            var left = 0
            val problem = said { left = library.delete(folder) }
            app.tell(when { problem.isNotEmpty() -> problem; left > 0 -> "Folder deleted. $left empty items could not be cleared."; else -> "Folder deleted" })
        }
    }
    SheetRow("Keep", Icons.Close) { app.hide() }
}
