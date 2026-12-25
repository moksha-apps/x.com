package applet

import android.net.Uri
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

@Immutable
class Folder(val id: String, val name: String, val color: String, val count: Int, val revision: Long)

/** What this phone keeps about a saved post. [post] is only a short excerpt, enough to find the post again. */
@Immutable
class Saved(val post: Post, val snapshot: JSONObject, val note: String, val folders: List<String>, val revision: Long, val at: Long)

class Found(val items: List<Saved>, val next: String)

/** [code] is the service's own word for what went wrong. */
class LibraryError(val code: String) : Exception(code)

enum class Shelf { LOADING, READY, FAILED, FOREIGN }

/**
 * Folders and notes, kept in the bookmarks service on this phone. X knows nothing about them.
 *
 * Each account has its own namespace. Which one is written down before it is first used, under the account's own
 * id, so a person who later takes over a handle never sees the folders of the last one.
 */
@Stable
class Library(private val session: Session, private val account: Account) {
    var shelf by mutableStateOf(Shelf.LOADING)
        private set
    var folders by mutableStateOf<List<Folder>>(emptyList())
        private set
    /** Grows with every change, so whatever shows local data reads it again. */
    var version by mutableIntStateOf(0)
        private set
    /** Whose namespace is open, and where it is. Both are set only once it is known to belong to this account. */
    private var owner = ""
    private var base = ""
    private var railSize = 0
    private val gate = Mutex()

    suspend fun open() = gate.withLock {
        val self = account.self ?: return@withLock
        if (owner == self.id && shelf == Shelf.READY) return@withLock
        shelf = Shelf.LOADING
        shelf = try {
            val stored = session.get(SPACES, ownerKey(self.id), Json)
            val space = stored?.value?.getString("space") ?: "x:${self.handle.lowercase()}"
            // Until the namespace is seen to carry this mark, another account may have made it in the meantime.
            val mark = if (stored == null) "X ${UUID.randomUUID()}" else stored.value.optString("mark")
            val at = "/v1/namespaces/$space"
            var there = ask(self.id, "GET", at, missing = "NAMESPACE_NOT_FOUND")
            if (stored == null && there != null) Shelf.FOREIGN
            else {
                if (stored == null) session.put(SPACES, ownerKey(self.id), JSONObject().put("space", space).put("mark", mark), null, Json)
                if (there == null) {
                    ask(self.id, "PUT", at, JSONObject().put("label", mark.ifEmpty { "X" }))
                    there = ask(self.id, "GET", at)!!
                }
                if (mark.isNotEmpty()) {
                    if (there.getJSONObject("namespace").getString("label") != mark) return@withLock run { shelf = Shelf.FOREIGN }
                    session.put(SPACES, ownerKey(self.id), JSONObject().put("space", space), session.get(SPACES, ownerKey(self.id), Json)?.revision, Json)
                }
                show(there)
                owner = self.id
                base = at
                Shelf.READY
            }
        } catch (_: LibraryError) { Shelf.FAILED } catch (_: ClientFailure) { Shelf.FAILED }
    }

    fun clear() {
        owner = ""
        base = ""
        folders = emptyList()
        shelf = Shelf.LOADING
    }

    fun name(id: String) = folders.find { it.id == id }?.name

    suspend fun item(id: String): Saved? = request("GET", "/bookmarks/$id", missing = "BOOKMARK_NOT_FOUND")?.let(::saved)

    /** One page of a folder, or of everything here, newest first. */
    suspend fun page(folder: String, words: String, after: String): Found {
        val query = Uri.Builder().appendQueryParameter("limit", "$PAGE")
        if (folder.isNotEmpty()) query.appendQueryParameter("folder", folder)
        if (words.isNotBlank()) query.appendQueryParameter("q", words.trim().take(100))
        if (after.isNotEmpty()) query.appendQueryParameter("after", after)
        val body = request("GET", "/bookmarks?" + query.build().encodedQuery)!!
        return Found(body.getJSONArray("bookmarks").objects().map(::saved), if (body.isNull("next")) "" else body.getString("next"))
    }

    /**
     * Makes the folders and the note of a post exactly these. [seen] is the revision the choice was made on, or null
     * when there was nothing here: if the item has changed since, nothing is written and the reader chooses again.
     */
    suspend fun keep(snapshot: JSONObject, folders: List<String>, note: String, seen: Long?, savedAt: Long? = null): Unit = gate.withLock {
        val id = snapshot.getString("id")
        var now = item(id)
        val done = { item: Saved? -> item?.folders.orEmpty().toSet() == folders.toSet() && item?.note.orEmpty() == note }
        if (!done(now)) {
            if (now?.revision != seen) throw LibraryError("REVISION_CONFLICT")
            if (now == null) now = saved(request("PUT", "/bookmarks/$id", JSONObject().put("url", Site.address(Site.post(snapshot.getJSONObject("author").getString("handle"), id)))
                .put("snapshot", snapshot).put("searchText", words(snapshot)).put("note", note).put("folderIds", JSONArray(folders)).put("savedAtMs", savedAt)
                .put("revision", JSONObject.NULL))!!)
            if (now.folders.toSet() != folders.toSet()) now = saved(request("PUT", "/bookmarks/$id/folders", JSONObject().put("folderIds", JSONArray(folders)).put("revision", now.revision))!!)
            if (now.note != note) now = saved(request("PUT", "/bookmarks/$id/note", JSONObject().put("note", note).put("revision", now.revision))!!)
            if (!done(now)) throw LibraryError("NOT_KEPT")
        }
        // An item with neither a folder nor a note is of no use to anyone.
        if (now != null && folders.isEmpty() && note.isEmpty()) request("DELETE", "/bookmarks/$id?revision=${now.revision}", missing = "BOOKMARK_NOT_FOUND")
        changed()
    }

    suspend fun remove(id: String, revision: Long): Unit = gate.withLock {
        request("DELETE", "/bookmarks/$id?revision=$revision", missing = "BOOKMARK_NOT_FOUND")
        changed()
    }

    suspend fun create(name: String): Folder = gate.withLock {
        // The whole folder list has to fit in one answer.
        if (railSize > RAIL_MAX) throw LibraryError("FOLDER_LIMIT")
        val made = folder(request("POST", "/folders", JSONObject().put("id", UUID.randomUUID().toString()).put("name", clean(name)).put("color", ""))!!)
        changed()
        folders.find { it.id == made.id } ?: throw LibraryError("NOT_KEPT")
    }

    suspend fun edit(folder: Folder, name: String = folder.name, color: String = folder.color): Unit = gate.withLock {
        try { request("PUT", "/folders/${folder.id}", JSONObject().put("name", clean(name)).put("color", color).put("revision", folder.revision)) }
        // Whoever looks again sees what the folder is now.
        catch (error: LibraryError) { if (error.code == "REVISION_CONFLICT") changed(); throw error }
        changed()
    }

    /** Moves a folder [by] places among the others. */
    suspend fun move(folder: Folder, by: Int): Unit = gate.withLock {
        val ids = folders.map { it.id }.toMutableList()
        val at = ids.indexOf(folder.id)
        if (at < 0 || at + by !in ids.indices) return@withLock
        ids.add(at + by, ids.removeAt(at))
        request("POST", "/folder-order", JSONObject().put("folderIds", JSONArray(ids)))
        changed()
    }

    /** Deletes a folder and then whatever it leaves with neither a folder nor a note. Returns how many of those remain. */
    suspend fun delete(folder: Folder): Int = gate.withLock {
        val inside = mutableListOf<String>()
        var after = ""
        do {
            val page = page(folder.id, "", after)
            page.items.mapTo(inside) { it.post.id }
            after = page.next
        } while (after.isNotEmpty())
        request("DELETE", "/folders/${folder.id}?revision=${folder.revision}", missing = "FOLDER_NOT_FOUND")
        var left = 0
        for (id in inside) try {
            val item = item(id) ?: continue
            if (item.folders.isEmpty() && item.note.isEmpty()) request("DELETE", "/bookmarks/$id?revision=${item.revision}", missing = "BOOKMARK_NOT_FOUND")
        } catch (_: LibraryError) { left++ } catch (_: ClientFailure) { left++ }
        changed()
        left
    }

    private suspend fun changed() {
        show(request("GET", "")!!)
        version++
    }

    private fun show(body: JSONObject) {
        railSize = body.toString().toByteArray().size
        folders = body.getJSONArray("folders").objects().map(::folder)
    }

    /** Reaches only a namespace that [open] found to be this account's own. */
    private suspend fun request(method: String, path: String, body: JSONObject? = null, missing: String = ""): JSONObject? {
        if (shelf != Shelf.READY) throw LibraryError("NOT_OPEN")
        return ask(owner, method, base + path, body, missing)
    }

    /** Null only when the service says [missing]. Everything else that is not a success is thrown. */
    private suspend fun ask(asker: String, method: String, path: String, body: JSONObject? = null, missing: String = ""): JSONObject? {
        if (account.self?.id != asker) throw LibraryError("OWNER_CHANGED")
        val reply = session.call("library", "request", JSONObject().put("method", method).put("path", path).put("body", body), Json, Json, 30_000)
        if (account.self?.id != asker) throw LibraryError("OWNER_CHANGED")
        val status = reply.getInt("status")
        val answer = reply.optJSONObject("body")
        if (status in 200..299) return answer
        val code = answer?.optJSONObject("error")?.optString("code").orEmpty()
        if (missing.isNotEmpty() && code == missing) return null
        throw LibraryError(code)
    }

    private fun folder(json: JSONObject) = Folder(json.getString("id"), json.getString("name"), json.getString("color"), json.optInt("count"), json.getLong("revision"))

    private fun saved(json: JSONObject): Saved {
        val snapshot = open(json.getJSONObject("snapshot"))
        val folders = json.getJSONArray("folderIds")
        return Saved(Read.post(snapshot), snapshot, json.getString("note"), List(folders.length()) { folders.getString(it) }, json.getLong("revision"), json.getLong("savedAtMs"))
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ").points(NAME_MAX)

    private fun words(snapshot: JSONObject): String {
        val author = snapshot.getJSONObject("author")
        return listOf(author.optString("name"), author.optString("handle"), snapshot.optString("text")).joinToString(" ").bytes(1_024)
    }

    companion object {
        const val NAME_MAX = 80
        const val NOTE_MAX = 280
        private const val SPACES = "spaces"
        private const val PAGE = 6
        private const val RAIL_MAX = 53_000

        /** An older copy can hold the words of a post without saying that it is public. Only its address is kept then. */
        fun open(snapshot: JSONObject): JSONObject {
            val post = Read.post(snapshot)
            return if (post.author.open) snapshot else snapshot(Read.post(Draft.address(post.id, post.at, post.author.handle)))
        }

        /** The least that names a post: who wrote it, how it starts and where it is. Nothing but its address is kept of one that is not known to be public. */
        fun snapshot(post: Post): JSONObject {
            val text = if (post.author.open) post.text.bytes(1_000) else ""
            return JSONObject().put("kind", "post").put("id", post.id).put("at", post.at).put("capturedAt", System.currentTimeMillis())
                .put("author", JSONObject().put("handle", post.author.handle).put("name", if (post.author.open) post.author.name.points(60) else "").put("locked", post.author.locked).put("open", post.author.open))
                .put("text", text).put("more", text != post.text)
        }
    }
}

/** At most [count] characters as a person counts them, so no emoji is cut in half. */
fun String.points(count: Int) = if (codePointCount(0, length) <= count) this else substring(0, offsetByCodePoints(0, count))

/** The start of the text that fits in [size] bytes. */
fun String.bytes(size: Int): String {
    var used = 0
    var end = 0
    while (end < length) {
        val point = codePointAt(end)
        used += when { point < 0x80 -> 1; point < 0x800 -> 2; point < 0x10000 -> 3; else -> 4 }
        if (used > size) break
        end += Character.charCount(point)
    }
    return substring(0, end)
}
