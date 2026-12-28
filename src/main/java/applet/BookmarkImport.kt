package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** A run copies the currently loaded X rows, never writing website state or replacing a local note. */
class BookmarkImport {
    private var task: Job? = null
    private var added by mutableIntStateOf(0)
    private var duplicates by mutableIntStateOf(0)
    private var active by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var folder by mutableStateOf<String?>(null)
    private val processed = mutableSetOf<String>()
    val busy get() = active

    @Composable
    fun Options(app: App, live: Live) {
        val listing = live.feeds.follow(Site.bookmarks.list)
        SheetTitle("Import X bookmarks")
        Label("Copy the posts loaded in On X. Scroll for more and import again. Existing copies and notes stay unchanged.", Modifier.padding(20.dp))
        if (live.library.shelf != Shelf.READY || active) return
        if (listing.rows.none { it.post != null }) {
            Label("Wait for your bookmarks to load, then open Import again.", Modifier.padding(20.dp))
            return
        }
        fun start(id: String?) {
            app.hide()
            added = 0
            duplicates = 0
            processed.clear()
            folder = id
            run(live)
        }
        SheetRow("No folder", Icons.Bookmark) { start(null) }
        for (each in live.library.folders) SheetRow(each.name, Icons.Folder) { start(each.id) }
    }

    @Composable
    fun Progress(live: Live) {
        if (message.isEmpty()) return
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("$message · $added new · $duplicates already saved", Modifier.weight(1f), 14)
            if (active) Pill("Stop") { stop() }
            else Pill(if (message == "Loaded posts copied") "Copy more" else "Resume") { run(live) }
        }
    }

    fun stop() { task?.cancel() }

    private fun run(live: Live) {
        if (active) return
        val posts = live.feeds.follow(Site.bookmarks.list).rows.mapNotNull { it.post }.filter { !it.ad }.distinctBy { it.id }
        active = true
        message = "Importing"
        task = live.account.scope.launch {
            try {
                for (post in posts) {
                    ensureActive()
                    if (post.id in processed) continue
                    if (!live.account.shown || live.bookmarks.unfinished.containsKey(post.id)) {
                        message = "Paused"
                        return@launch
                    }
                    val error = said {
                        if (live.library.item(post.id) != null) duplicates++
                        else {
                            live.library.keep(Library.snapshot(post), listOfNotNull(folder), "", null)
                            added++
                        }
                    }
                    if (error.isNotEmpty()) { message = "Paused. $error"; return@launch }
                    processed.add(post.id)
                }
                message = "Loaded posts copied"
            } catch (cancelled: CancellationException) {
                message = "Stopped"
                throw cancelled
            } finally { active = false }
        }
    }
}
