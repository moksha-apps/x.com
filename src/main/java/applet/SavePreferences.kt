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
