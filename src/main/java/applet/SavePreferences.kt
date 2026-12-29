package applet

import android.content.Context
import androidx.compose.runtime.*

/** Only category ids and switches go in app preferences. Notes stay in the library. */
class SavePreferences(app: App) {
    private val store = app.context.getSharedPreferences("save-preferences", Context.MODE_PRIVATE)
    private var key = ""
    private var folder by mutableStateOf("")
    /** The categories used last, newest first. */
    private var recent by mutableStateOf(emptyList<String>())
    var ask by mutableStateOf(false)
        private set
    var check by mutableStateOf(false)
        private set
    /** A save goes to X bookmarks as well. The switch once only offered that, so its old answer does not count as this one. */
    var both by mutableStateOf(false)
        private set

    fun open(owner: String) {
        key = ownerKey(owner)
        folder = store.read<String>("$key.folder").orEmpty()
        recent = store.read<String>("$key.recent").orEmpty().split(',').filter(String::isNotEmpty)
        ask = store.read<Boolean>("$key.ask") ?: false
        check = store.read<Boolean>("$key.check") ?: false
        both = store.read<Boolean>("$key.both") ?: false
    }

    fun close() {
        key = ""
        folder = ""
        recent = emptyList()
        ask = false
        check = false
        both = false
    }

    fun initial(library: Library) = listOfNotNull(folder.takeIf { library.name(it) != null })

    /** The categories as someone who files a post wants them: the ones used last come first. */
    fun lately(folders: List<Folder>) = folders.sortedBy { folder -> recent.indexOf(folder.id).let { if (it < 0) Int.MAX_VALUE else it } }

    fun used(ids: Collection<String>) {
        if (key.isEmpty() || ids.isEmpty()) return
        recent = (ids + (recent - ids.toSet())).take(50)
        store.edit().putString("$key.recent", recent.joinToString(",")).apply()
    }

    fun update(id: String = folder, prompt: Boolean = ask, website: Boolean = both, launchCheck: Boolean = check) {
        if (key.isEmpty()) return
        // Only what the reader changed is stored, so a value beside it that can't be read stays as it is.
        store.edit().apply {
            if (id != folder) putString("$key.folder", id)
            if (prompt != ask) putBoolean("$key.ask", prompt)
            if (website != both) putBoolean("$key.both", website)
            if (launchCheck != check) putBoolean("$key.check", launchCheck)
        }.apply()
        folder = id
        ask = prompt
        check = launchCheck
        both = website
    }
}
