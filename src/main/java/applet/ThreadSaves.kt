package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal enum class CopyResult { NEW, FILED, EXISTING }

internal fun copyResult(folders: List<String>?, folder: String) = when {
    folders == null -> CopyResult.NEW
    folder.isEmpty() || folder in folders -> CopyResult.EXISTING
    else -> CopyResult.FILED
}

internal class ThreadBatch(val posts: List<Post>, val folder: String) {
    /** Of a post that is not among the [open] ones only the address goes in. */
    fun document(open: Set<String>): JSONObject {
        val rows = JSONArray()
        posts.forEach { rows.put(Library.snapshot(it, it.id in open)) }
        return JSONObject().put("posts", rows).put("folder", folder)
    }
}

/** A confirmed prefix is never replayed. An interrupted current item is checked against the library on review. */
internal suspend fun <T> saveInOrder(
    rows: List<T>, check: (T) -> Unit, save: suspend (T) -> CopyResult,
    checkpoint: suspend (List<T>) -> Unit, confirmed: (CopyResult) -> Unit
) {
    for ((at, row) in rows.withIndex()) {
        currentCoroutineContext().ensureActive()
        check(row)
        val result = save(row)
        check(row)
        checkpoint(rows.drop(at + 1))
        confirmed(result)
    }
}

/** One owner-scoped, revision-checked record. Recovery always starts at the review screen. */
internal class ThreadSaves(
    private val session: Session, private val account: Account, private val owner: String, private val library: Library,
    private val restoreFilings: suspend () -> Unit
) {
    private val scope = account.scope
    private val key = ownerKey("thread:$owner")
    /** The documents as they were last read or written here, oldest first. The last one says what is left to save. */
    private var stored = emptyList<Page>()
    /** How much in them can't be read. Such a document is never written again. What follows goes into a further one. */
    var damaged by mutableIntStateOf(0)
        private set
    var pending by mutableStateOf<ThreadBatch?>(null)
        private set
    var ready by mutableStateOf(false)
        private set
    var active by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var ids = emptySet<String>()
    val idle get() = ready && !active && pending == null
    fun running(id: String) = active && id in ids

    fun visible() = scope === account.scope && account.self?.id == owner && account.open

    suspend fun restore() {
        if (active) return
        active = true
        try {
            account.proof.first { it != 0L }
            restoreFilings()
            read()
        } catch (_: ClientFailure) { failed = true }
        finally { active = false }
    }

    /** The same person is still the one these saves belong to. */
    private val mine get() = scope === account.scope && account.self?.id == owner

    private suspend fun read() {
        ready = false
        failed = false
        try {
            val found = session.pages("filings", key)
            // A hundred posts take a while to go through, which no frame waits for.
            val (left, lost) = withContext(Dispatchers.Default) { found.map(::opened).let { all -> all.lastOrNull()?.left to all.sumOf { it.lost } } }
            if (!mine) return
            stored = found
            damaged = lost
            pending = left
            ready = true
        } catch (_: ClientFailure) { failed = true }
    }

    private suspend fun write(batch: ThreadBatch?, open: Set<String> = emptySet()) {
        if (batch != null && batch.posts.size > 100) throw LibraryError("TOO_MUCH_TEXT")
        val value = withContext(Dispatchers.Default) {
            (batch?.document(open) ?: JSONObject()).also { if (it.toString().toByteArray().size > 32_768) throw LibraryError("TOO_MUCH_TEXT") }
        }
        if (!mine) throw LibraryError("PAUSED")
        val last = stored.lastOrNull()
        val whole = last != null && withContext(Dispatchers.Default) { opened(last).lost == 0 }
        val at = if (whole) last!!.key else if (stored.isEmpty()) key else "$key-${stored.size}"
        val revision = session.put("filings", at, value, if (whole) last!!.revision else null, Json)
        stored = (if (whole) stored.dropLast(1) else stored) + Page(at, revision, value.toString())
        pending = batch
    }

    /** Passing null explicitly discards the remainder. It never deletes a copy. */
    fun submit(app: App, screen: ThreadReview, expected: ThreadBatch?, batch: ThreadBatch?) {
        if (active || !ready || pending !== expected || !visible() || app.visits.top !== screen) return
        fun guard() {
            if (!visible() || app.visits.top !== screen || app.away ||
                library.shelf != Shelf.READY || library.restoring || screen.stopped) throw LibraryError("PAUSED")
        }
        val posts = batch?.posts.orEmpty()
        val bookmarks = app.live?.bookmarks ?: return
        if (posts.any { bookmarks.busy(it.id) || it.id in bookmarks.unfinished }) {
            screen.problem = "Finish the pending save in Saved first."
            return
        }
        screen.problem = ""
        screen.stopped = false
        ids = posts.mapTo(hashSetOf()) { it.id }
        active = true
        fun open() = posts.filter { app.live?.feeds?.keeps(it) == true }.mapTo(hashSetOf()) { it.id }
        scope.launch {
            try {
                guard()
                if (batch != null && batch.folder.isNotEmpty() && library.name(batch.folder) == null) throw LibraryError("FOLDER_NOT_FOUND")
                write(batch, open())
                if (batch != null) {
                    saveInOrder(posts, { guard() }, { post ->
                        library.collect(Library.snapshot(post, post.id in open()), batch.folder, ::guard)
                    }, { rest ->
                        write(if (rest.isEmpty()) null else ThreadBatch(rest, batch.folder), open())
                    }, screen::confirmed)
                }
                if (visible() && app.visits.top === screen) {
                    app.back()
                    if (batch == null) app.tell("Pending selection discarded")
                    else app.tell(screen.summary(), "Saved") { app.open(SavedScreen()) }
                }
            } catch (error: LibraryError) {
                screen.problem = when (error.code) {
                    "TOO_MUCH_TEXT" -> "Too much text for one save. Choose fewer posts."
                    "FOLDER_NOT_FOUND" -> "That category is gone. Choose another."
                    "MEMBERSHIP_LIMIT" -> "A post can be in up to 20 categories. Choose another, or none."
                    "PAUSED" -> "Paused. Review the remaining posts before continuing."
                    else -> "Saving stopped. Check the category and the posts that are left before retrying."
                }
            } catch (_: JSONException) {
                screen.problem = "Couldn’t read this save. Check the copies in Saved."
            } catch (_: ClientFailure) {
                // A lost write response is ambiguous. Re-read the durable selection before offering another attempt.
                read()
                screen.problem = "Couldn’t confirm the save. Check Saved before trying again."
            } finally {
                ids = emptySet()
                active = false
            }
        }
    }

    /** What one document leaves to be saved, and how much in it can't be read. */
    private class Opened(val left: ThreadBatch?, val lost: Int)

    private fun opened(page: Page): Opened {
        val value = page.value ?: return Opened(null, 1)
        val rows = value.opt("posts")
        val folder = value.opt("folder")
        // An earlier version moved what it couldn't read into a list of its own.
        var lost = if ("unreadable" in value) (value.opt("unreadable") as? JSONArray)?.length() ?: 1 else 0
        if (rows != null && rows !is JSONArray) lost++
        if (folder != null && folder !is String) lost++
        val posts = rows.let { it as? JSONArray }.all().mapNotNull { row -> runCatching { require(Read.sound(row as JSONObject)); Read.post(Library.open(row)) }.getOrNull().also { if (it == null) lost++ } }
        return Opened(if (posts.isEmpty()) null else ThreadBatch(posts, folder as? String ?: ""), lost)
    }

    private operator fun JSONObject.contains(name: String) = has(name)
}

private fun JSONArray?.all(): List<Any> = if (this == null) emptyList() else List(length()) { get(it) }
