package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Check one page only after Home has loaded. Never import or navigate the reader without a tap. */
internal suspend fun checkForBookmarks(app: App, live: Live) {
    val prefs = live.bookmarks.preferences
    fun allowed() = prefs.check && app.live === live && live.account.shown && !app.away &&
        app.drawer.value == 0f && app.sheet == null && app.question == null && app.visits.top === app.visits.home
    if (!prefs.check) return
    delay(15_000)
    if (!allowed() || live.library.shelf != Shelf.READY) return
    if (!live.feeds.follow(app.visits.home.place.list).known) return
    val list = live.feeds.follow(Site.bookmarks.list)
    if (list.known) return
    val unread = live.web.at(Site.bookmarks) {
        withTimeoutOrNull(6_000) {
            snapshotFlow { list.known || list.problem.isNotEmpty() }.first { it }
            list.rows.any { row -> row.post?.let { !it.ad && !live.library.contains(it.id) } == true }
        }
    }
    if (unread == true && allowed()) app.tell("X has bookmarks you haven’t saved here", "Review") {
        app.open(HistoryScreen(onX = true))
    }
}

/** A run only reads X and never replaces an existing copy or note. */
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
        Label("Copy bookmarks to this phone. Keep this tab open while older posts load. Existing copies and notes stay unchanged.", Modifier.padding(20.dp))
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
            run(app, live)
        }
        SheetRow("No folder", Icons.Bookmark) { start(null) }
        for (each in live.library.folders) SheetRow(each.name, Icons.Folder) { start(each.id) }
    }

    @Composable
    fun Progress(app: App, live: Live) {
        if (message.isEmpty()) return
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("$message · $added new · $duplicates already saved", Modifier.weight(1f), 14)
            if (active) Pill("Stop") { stop() }
            else if (message != "Finished") Pill("Resume") { run(app, live) }
        }
    }

    fun stop() { task?.cancel() }

    private fun run(app: App, live: Live) {
        if (active) return
        val list = live.feeds.follow(Site.bookmarks.list)
        val screen = app.visits.top
        fun here() = app.visits.top === screen && screen.place == Site.bookmarks && live.account.shown && !app.away
        active = true
        message = "Importing"
        task = live.account.scope.launch {
            try {
                var offset = 0
                while (true) {
                    if (!here()) { message = "Paused"; return@launch }
                    val rows = list.rows
                    for (row in rows.drop(offset)) {
                        val post = row.post ?: continue
                        if (post.ad) continue
                        ensureActive()
                        if (post.id in processed) continue
                        if (!here() || live.bookmarks.unfinished.containsKey(post.id)) {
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
                    if (!list.more && list.rows === rows && list.known) break
                    offset = rows.size
                    if (list.rows === rows) {
                        live.actions.more(list, Site.bookmarks)
                        val ended = withTimeoutOrNull(20_000) { snapshotFlow { list.loading }.first { !it } }
                        if (ended == null || list.problem.isNotEmpty() || list.rows === rows && list.more) {
                            message = "Paused while loading older bookmarks"
                            return@launch
                        }
                    }
                    // A refresh can replace the list. In that case start from the beginning and skip known ids.
                    if (rows.lastOrNull()?.key != list.rows.getOrNull(offset - 1)?.key) offset = 0
                }
                message = "Finished"
            } catch (cancelled: CancellationException) {
                message = "Stopped"
                throw cancelled
            } finally { active = false }
        }
    }
}
