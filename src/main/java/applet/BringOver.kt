package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Looks at one page only, after Home has loaded. It copies nothing and never moves the reader without a tap. */
internal suspend fun checkForBookmarks(app: App, live: Live) {
    val prefs = live.bookmarks.preferences
    fun allowed() = prefs.check && app.live === live && live.account.shown && !app.away && !live.transfer.running &&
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
    if (unread == true && allowed()) app.tell("X has bookmarks you haven’t brought over", "Bring over") { app.open(BringScreen()) }
}

/**
 * Copies the account's bookmarks from X's own page into the library. It only reads there, and a post that is here already
 * keeps its categories and its note. It needs X's page for itself, so it waits while another page of the applet does.
 */
@Stable
class Transfer(private val app: App, private val live: Live) {
    private var task: Job? = null
    var running by mutableStateOf(false)
        private set
    /** Another page needs X, or X's page is covered. */
    var waiting by mutableStateOf(false)
        private set
    /** Why it ended early, in words, or nothing. */
    var stopped by mutableStateOf("")
        private set
    var added by mutableIntStateOf(0)
        private set
    private var known by mutableIntStateOf(0)
    /** Posts with an earlier save that is not finished yet. */
    private var skipped by mutableIntStateOf(0)
    val seen get() = added + known + skipped
    private var folder = ""
    private val done = mutableSetOf<String>()

    /** Starts from the top of the list. [into] is a category, or empty for none. */
    fun start(into: String) {
        if (running) return
        added = 0
        known = 0
        skipped = 0
        done.clear()
        folder = into
        resume()
    }

    fun stop() {
        task?.cancel()
        if (seen > 0) app.tell("Stopped. ${if (added == 0) "Nothing new was copied" else "${posts(added)} copied"}.")
    }

    fun leave() { stopped = "" }

    /** Someone else is signed in, or nobody. */
    fun forget() { task?.cancel(); running = false; waiting = false; stopped = ""; added = 0; known = 0; skipped = 0; done.clear() }

    private fun free() = live.account.open && !app.away && app.visits.top.place.let { it == null || it == Site.bookmarks }

    private suspend fun ready() {
        if (free()) return
        waiting = true
        snapshotFlow { free() }.first { it }
        waiting = false
    }

    fun resume() {
        if (running) return
        running = true
        stopped = ""
        task = live.account.scope.launch {
            var problem = ""
            try { problem = run() } finally { running = false; waiting = false }
            stopped = problem
            val open = app.visits.top is BringScreen
            if (problem.isEmpty()) {
                val category = folder
                if (open) app.back()
                val rest = if (known == 0) "" else if (known == 1) " 1 was already here." else " ${grouped(known)} were already here."
                val left = if (skipped == 0) "" else " ${if (skipped == 1) "1 was" else "${grouped(skipped)} were"} left out, because an earlier save isn’t finished."
                if (added == 0) app.tell(if (seen == 0) "X has no bookmarks for this account" else if (left.isEmpty()) "Nothing new. Everything was already here." else "Nothing new.$rest$left")
                else app.tell("Added ${grouped(added)}.$rest$left", "See them") { app.open(ShelfScreen(category.takeIf { live.library.name(it) != null }.orEmpty())) }
            } else if (!open) app.tell(problem, "Look") { app.open(BringScreen()) }
        }
    }

    /** Returns what stopped it, or nothing when it reached the end. */
    private suspend fun run(): String {
        val list = live.feeds.follow(Site.bookmarks.list)
        var offset = 0
        var tries = 0
        pages@ while (true) {
            ready()
            live.web.want(Site.bookmarks)
            if (!list.known) {
                val came = withTimeoutOrNull(20_000) { snapshotFlow { list.known || list.problem.isNotEmpty() || !free() }.first { it } }
                if (!free()) continue
                if (came == null || !list.known) return if (list.problem == "limit") LIMIT else SILENT
            }
            val rows = list.rows
            // X can have put another list in its place. Then it starts over, and what was done is passed quickly.
            if (offset > rows.size) offset = 0
            for (row in rows.drop(offset)) {
                val post = row.post ?: continue
                if (post.ad || post.id in done) continue
                currentCoroutineContext().ensureActive()
                // The reader or X can have moved on between two rows. What was done already is passed quickly afterwards.
                if (!free()) continue@pages
                if (post.id in live.bookmarks.unfinished) { done += post.id; skipped++; continue }
                val problem = said {
                    if (live.library.item(post.id) != null) known++
                    else { live.library.keep(Library.snapshot(post), listOf(folder).filter { live.library.name(it) != null }, "", null); added++ }
                }
                if (problem.isNotEmpty()) return "A post couldn’t be saved"
                done += post.id
            }
            val last = rows.lastOrNull()?.key
            if (list.rows !== rows) { offset = if (list.rows.getOrNull(rows.size - 1)?.key == last) rows.size else 0; continue }
            if (!list.more) return ""
            offset = rows.size
            live.actions.more(list, Site.bookmarks)
            val ended = withTimeoutOrNull(20_000) { snapshotFlow { !list.loading }.first { it } }
            if (!free()) continue
            if (list.problem == "limit") return LIMIT
            if (ended == null || list.problem.isNotEmpty() || list.rows === rows && list.more) {
                // One slow answer is no reason to stop.
                if (++tries > 2) return SILENT
                list.problem = ""
                delay(2_000L * tries)
            } else tries = 0
            if (rows.isNotEmpty() && list.rows.getOrNull(rows.size - 1)?.key != last) offset = 0
        }
    }

    private companion object { const val SILENT = "X stopped answering"; const val LIMIT = "X is limiting how much you can load" }
}

/** Where a copy of the X bookmarks is started, watched and stopped. */
class BringScreen : Screen {
    override val key = "saved:bring"
    override val place = Site.bookmarks
    override val rises get() = true
    override val bare get() = true
    private var fresh by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding()) {
        val (library, transfer) = live.library to live.transfer
        TopBar(app, "Bring over X bookmarks", close = true)
        if (library.shelf != Shelf.READY) return@Column if (library.shelf == Shelf.LOADING) Bones(count = 2, pictures = false)
            else Message("Your saved posts couldn’t be opened", if (library.shelf == Shelf.FOREIGN) FOREIGN else "They are still on this phone. Try once more.", if (library.shelf == Shelf.FOREIGN) "" else "Try again", art = Art.HILLS) { app.scope.launch { library.open() } }
        AnimatedContent(if (transfer.running) 1 else if (transfer.stopped.isNotEmpty()) 2 else 0, Modifier.weight(1f), { Motion.swap }, label = "bring") { stage ->
            when (stage) {
                0 -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Label("The applet reads your bookmarks page on X and copies each post here.", Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp), 15.5, height = 23f)
                        Eyebrow("Put them in")
                        Column(Modifier.selectableGroup()) {
                            Option("No category", !fresh) { fresh = false }
                            Option("A new category", fresh, detail = "Named “$FROM_X”") { fresh = true }
                        }
                        Eyebrow("And after that")
                        val prefs = live.bookmarks.preferences
                        Switched("Check for new ones when the applet opens", "It tells you, and copies nothing by itself", prefs.check) { prefs.update(launchCheck = it) }
                    }
                    Foot {
                        Wide("Start") {
                            if (!fresh) transfer.start("") else app.scope.launch {
                                val problem = said { transfer.start((library.folders.find { it.name.equals(FROM_X, true) } ?: library.create(FROM_X)).id) }
                                if (problem.isNotEmpty()) app.tell(problem)
                            }
                        }
                    }
                }
                1 -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 30.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                        AnimatedContent(transfer.seen, transitionSpec = { Motion.swap }, label = "count") { Label("${grouped(it)} so far", size = 28, color = colors.strong, weight = FontWeight.Bold) }
                        Working(Modifier.padding(top = 18.dp, bottom = 16.dp), !transfer.waiting)
                        Label(if (transfer.waiting) "Waiting for X’s page. It carries on by itself." else "You can leave this screen. It carries on while X isn’t needed for another page, and picks up where it stopped.", size = 15, color = colors.quiet, height = 22.5f)
                    }
                    Foot { Wide("Stop", quiet = true) { transfer.stop() } }
                }
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Blank(transfer.stopped, "${if (transfer.seen == 0) "Nothing was copied yet." else "${grouped(transfer.seen)} ${if (transfer.seen == 1) "is" else "are"} saved. The rest can wait:"} ${if (transfer.seen == 0) "Try again in a moment." else "try again and it carries on from there."}",
                        action = "Carry on", art = Art.HILLS, glyph = Icons.Reload, more = { Pill("Leave it", quiet = true, height = 46.dp) { transfer.leave(); app.back() } }) { transfer.resume() }
                }
            }
        }
    }

    @Composable
    private fun Foot(content: @Composable () -> Unit) {
        Divider()
        Box(Modifier.fillMaxWidth().background(colors.field).padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
    }

    private companion object { const val FROM_X = "From X" }
}
