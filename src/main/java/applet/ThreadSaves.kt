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
    fun document(): JSONObject {
        val rows = JSONArray()
        posts.forEach { rows.put(Library.snapshot(it)) }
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

/** One owner-scoped, revision-checked document. Recovery always starts at the review screen. */
internal class ThreadSaves(
    private val session: Session, private val account: Account, private val owner: String, private val library: Library,
    private val restoreFilings: suspend () -> Unit
) {
    private val scope = account.scope
    private val key = ownerKey("thread:$owner")
    private var revision: String? = null
    /** Posts of a stored save that can't be read. They go along unchanged, and the others can be finished without them. */
    private var strays by mutableStateOf(emptyList<Any>())
    val damaged get() = strays.size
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

    fun visible() = scope === account.scope && account.self?.id == owner && account.shown && account.proof.value != 0L

    suspend fun restore() {
        if (active) return
        active = true
        try {
            account.proof.first { it != 0L }
            restoreFilings()
            read()
        } catch (_: ClientFailure) { failed = true }
        catch (_: JSONException) { failed = true }
        finally { active = false }
    }

    private suspend fun read() {
        ready = false
        failed = false
        try {
            val record = session.get("filings", key, Json)
            val value = record?.value
            val rows = value?.optJSONArray("posts")
            val bad = value?.optJSONArray(STRAYS).all().toMutableList()
            val posts = rows.all().mapNotNull { row ->
                runCatching { Read.post(Library.open(row as JSONObject)) }.getOrNull().also { if (it == null) bad += row }
            }
            if (rows == null && value?.has("posts") == true) bad += value.get("posts")
            strays = bad
            pending = if (posts.isEmpty()) null else ThreadBatch(posts, value!!.optString("folder"))
            revision = record?.revision
            ready = true
        } catch (_: ClientFailure) { failed = true }
        catch (_: JSONException) { failed = true }
    }

    private suspend fun write(batch: ThreadBatch?) {
        if (batch != null && batch.posts.size > 100) throw LibraryError("TOO_MUCH_TEXT")
        val value = batch?.document() ?: JSONObject()
        if (value.toString().toByteArray().size > 32_768) throw LibraryError("TOO_MUCH_TEXT")
        if (strays.isNotEmpty()) value.put(STRAYS, JSONArray(strays))
        revision = session.put("filings", key, value, revision, Json)
        pending = batch
    }

    /** Passing null explicitly discards the remainder. It never deletes a copy. */
    fun submit(app: App, screen: ThreadReview, expected: ThreadBatch?, batch: ThreadBatch?) {
        if (active || !ready || pending !== expected || !visible() || app.visits.top !== screen) return
        val proof = account.proof.value
        fun guard() {
            if (!visible() || account.proof.value != proof || app.visits.top !== screen || app.away ||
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
        scope.launch {
            try {
                guard()
                if (batch != null && batch.folder.isNotEmpty() && library.name(batch.folder) == null) throw LibraryError("FOLDER_NOT_FOUND")
                write(batch)
                if (batch != null) {
                    saveInOrder(posts, { guard() }, { post ->
                        library.collect(Library.snapshot(post), batch.folder, ::guard)
                    }, { rest ->
                        write(if (rest.isEmpty()) null else ThreadBatch(rest, batch.folder))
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

    private companion object { const val STRAYS = "unreadable" }
}

private fun JSONArray?.all(): List<Any> = if (this == null) emptyList() else List(length()) { get(it) }
