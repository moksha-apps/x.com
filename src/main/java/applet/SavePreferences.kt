package applet

import android.content.Context
import androidx.compose.runtime.*

/** Only the folder id and switches go in app preferences. Notes stay in the library. */
class SavePreferences(app: App) {
    private val store = app.context.getSharedPreferences("save-preferences", Context.MODE_PRIVATE)
    private var key = ""
    private var folder by mutableStateOf("")
    var ask by mutableStateOf(false)
        private set
    var check by mutableStateOf(false)
        private set
    var offer by mutableStateOf(false)
        private set

    fun open(owner: String) {
        key = ownerKey(owner)
        folder = store.getString("$key.folder", "").orEmpty()
        ask = store.getBoolean("$key.ask", false)
        check = store.getBoolean("$key.check", false)
        offer = store.getBoolean("$key.offer", false)
    }

    fun close() {
        key = ""
        folder = ""
        ask = false
        check = false
        offer = false
    }

    fun initial(library: Library) = listOfNotNull(folder.takeIf { library.name(it) != null })

    fun update(id: String = folder, prompt: Boolean = ask, website: Boolean = offer, launchCheck: Boolean = check) {
        if (key.isEmpty()) return
        folder = id
        ask = prompt
        check = launchCheck
        offer = website
        store.edit().putString("$key.folder", id).putBoolean("$key.ask", prompt)
            .putBoolean("$key.offer", website).putBoolean("$key.check", launchCheck).apply()
    }
}

@Composable
fun SaveOptions(app: App, live: Live) {
    val settings = live.bookmarks.preferences
    val library = live.library
    SheetTitle("Save preferences")
    Switched("Ask where to save", "Choose folders and add a private note before saving.", settings.ask) { settings.update(prompt = it) }
    Switched("Offer to bookmark on X", "Show a separate action after saving. Notes stay on this phone.", settings.offer) { settings.update(website = it) }
    Switched("Check X bookmarks at launch", "Check the first page after Home loads. Review before importing anything.", settings.check) { settings.update(launchCheck = it) }
    if (library.shelf == Shelf.READY) {
        val current = settings.initial(library).firstOrNull()
        SheetTitle("Default folder")
        Option("No folder", current == null) { settings.update(id = "") }
        for (folder in library.folders) Option(folder.name, current == folder.id) { settings.update(id = folder.id) }
        SheetRow("New folder", Icons.Plus) { app.show { NewFolderSheet(app, library) { settings.update(id = it.id) } } }
    }
}
