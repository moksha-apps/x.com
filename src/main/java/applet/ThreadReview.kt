package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal fun App.reviewThread(live: Live, from: Place, post: Post) {
    val copies = live.bookmarks.threads ?: return
    if (!copies.visible() || visits.top.key != "post:${post.id}" || visits.top.place != from) return
    if (!copies.idle) {
        tell("Check pending saves first", "Saved") { open(SavedScreen()) }
        return
    }
    val listing = live.feeds.follow(from.list)
    val thread = authorThread(post.id, listing.rows, live.feeds::closed)
    if (thread.posts.none { it.id == post.id && it.author.id == post.author.id }) {
        tell("No eligible thread loaded. Check the post and try again.")
        return
    }
    open(ThreadReview(copies, thread, post.id, listing))
}

@Composable
internal fun ThreadReminder(app: App, live: Live) {
    val copies = live.bookmarks.threads ?: return
    if (!copies.visible()) return
    when {
        copies.failed -> Line("Retry loading pending thread saves") { live.account.scope.launch { copies.restore() } }
        copies.pending != null -> Line(if (copies.active) "Saving thread posts…" else "Review unfinished thread save",
            glyph = Icons.Bookmark, detail = "${copies.pending?.posts?.size} left on this phone") {
            if (!copies.active) app.open(ThreadReview(copies))
        }
    }
    val lost = copies.damaged + live.bookmarks.damaged.size
    if (lost > 0) Line(if (lost == 1) "1 unfinished save can’t be read" else "$lost unfinished saves can’t be read", glyph = Icons.Warning, detail = "Kept as stored. Your other saves work as usual.", open = null)
}

/** The selection is fixed at review time. No navigation, automatic paging or website actions on this screen. */
internal class ThreadReview(
    private val copies: ThreadSaves, private val thread: AuthorThread? = null, private val focus: String = "",
    private val source: Listing? = null
) : Screen {
    override val key = "thread-save"
    var stopped by mutableStateOf(false)
    var problem by mutableStateOf("")
    private var added by mutableIntStateOf(0)
    private var filed by mutableIntStateOf(0)
    private var existing by mutableIntStateOf(0)

    fun confirmed(result: CopyResult) {
        when (result) {
            CopyResult.NEW -> added++
            CopyResult.FILED -> filed++
            CopyResult.EXISTING -> existing++
        }
    }

    fun summary() = "$added new · $filed filed · $existing already saved"

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().padding(bottom = NavHeight)) {
        TopBar(app, "Save thread posts")
        if (live.bookmarks.threads !== copies || !copies.visible()) return@Column
        val library = live.library
        val pending = copies.pending
        val posts = pending?.posts ?: thread?.posts.orEmpty()
        if (!copies.ready || posts.isEmpty() || library.shelf != Shelf.READY) {
            Blank("Check Saved", if (library.shelf == Shelf.FOREIGN) FOREIGN else "Look at your categories and any unfinished saves.",
                action = "Open Saved") { app.open(SavedScreen()) }
            return@Column
        }
        val all = remember(posts) { posts.mapTo(linkedSetOf()) { it.id } }
        var selected by remember(posts) { mutableStateOf<Set<String>>(if (pending == null) setOf(focus) else all) }
        var folder by remember(posts) {
            mutableStateOf(pending?.folder ?: live.bookmarks.preferences.initial(library).firstOrNull().orEmpty())
        }
        val name = library.name(folder)
        val busy = copies.active
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Label("@${posts.first().author.handle} · ${posts.size} available", size = 18, weight = FontWeight.Bold)
                    Label(if (pending != null) "Review the remaining copies. An interrupted save may have succeeded. Unchecked posts leave this selection when you save."
                        else "Only loaded public posts linked by this author’s replies are shown. Other posts may be missing.", size = 15)
                    if (thread?.gap == true) Label("An earlier post is missing or outside this selection.", size = 14, color = colors.quiet)
                    if (thread?.fork == true) Label("The thread branches here. Open the reply you want to follow.", size = 14, color = colors.quiet)
                    Label("Saves text excerpts and links on this phone. Existing copies and notes stay intact. The chosen category applies to all selected posts. X bookmarks stay unchanged.",
                        size = 14, color = colors.quiet)
                }
                if (!busy) {
                    Line("Category", glyph = Icons.Folder, value = if (folder.isEmpty()) "No category" else name ?: "Choose again") {
                        app.show {
                            SheetTitle("Put them in")
                            Option("No category", folder.isEmpty()) { folder = ""; app.hide() }
                            for (each in library.folders) Option(each.name, folder == each.id) { folder = each.id; app.hide() }
                            SheetRow("New category", Icons.Plus) { app.show { NewCategorySheet(app, library) { folder = it.id } } }
                        }
                    }
                    Say(if (selected == all) "Clear selection" else "Select all", Modifier.padding(horizontal = 8.dp)) {
                        selected = if (selected == all) emptySet() else all
                    }
                }
            }
            items(posts, { it.id }, { "post" }) { post ->
                val chosen = post.id in selected
                Divider()
                Row(Modifier.fillMaxWidth().toggleable(chosen, enabled = !busy, role = Role.Checkbox, onValueChange = {
                    selected = if (it) selected + post.id else selected - post.id
                }).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        val excerpt = remember(post) { post.text.bytes(3_200) }
                        val detail = listOfNotNull(if (post.at > 0) moment(post.at) else null, "Opened post".takeIf { post.id == focus },
                            "Saved".takeIf { library.contains(post.id) })
                        Label(detail.joinToString(" · "), size = 13, color = colors.quiet)
                        Label(excerpt.ifEmpty { "Link only" }, Modifier.padding(top = 4.dp), 16)
                        if (post.more || excerpt != post.text) Label("Excerpt", size = 13, color = colors.quiet)
                    }
                    Tick(chosen)
                }
            }
            if (pending != null && !busy) item {
                SheetRow("Discard pending selection", Icons.Close) {
                    app.ask("Discard this selection?", "Saved copies and notes will stay on this phone.", "Discard") {
                        copies.submit(app, this@ThreadReview, pending, null)
                    }
                }
            }
        }
        Divider()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (selected.size > 100) Label("Choose up to 100 posts at a time.", size = 14, color = colors.quiet)
            if (problem.isNotEmpty()) Label(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.danger)
            if (busy || added + filed + existing > 0) Label(summary(), size = 14, color = colors.quiet)
            if (busy) Wide(if (stopped) "Stopping…" else "Stop", quiet = true, enabled = !stopped) { stopped = true }
            else Wide("Save ${posts(selected.size)}", enabled = selected.size in 1..100 && (folder.isEmpty() || name != null)) {
                val chosen = posts.filter { it.id in selected }
                if (pending == null && source != null) {
                    val latest = authorThread(focus, source.rows) { false }.posts.associateBy { it.id }
                    if (chosen.any { old -> latest[old.id]?.let { now -> now.author.id == old.author.id && now.text == old.text } != true }) {
                        problem = "The thread changed. Go back and review it again."
                        return@Wide
                    }
                }
                app.sure { copies.submit(app, this@ThreadReview, pending, ThreadBatch(chosen, folder)) }
            }
        }
    }
}
