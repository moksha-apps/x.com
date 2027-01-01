package applet

import android.net.Uri
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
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
    /** Goes up whenever the library is closed, so nothing that was asked for before that is shown after it. */
    private var era = 0L
    var revision by mutableLongStateOf(0L)
        private set
    var count by mutableIntStateOf(0)
        private set
    /** Those in no category. */
    var unfiled by mutableIntStateOf(0)
        private set
    var restoring by mutableStateOf(false)
    var restored by mutableIntStateOf(0)
    private val gate = Mutex()
    private val savedIds = mutableStateMapOf<String, Boolean>()
    fun contains(id: String) = savedIds[id] == true

    /** Read only identifiers for timeline icons. Never fetch the full library on startup. */
    suspend fun index() = gate.withLock {
        if (shelf != Shelf.READY) return@withLock
        var after = ""
        do {
            val page = request("GET", "/bookmark-ids?limit=2000&after=" + Uri.encode(after))!!
            savedIds.putAll(aside(owner) { page.getJSONArray("itemIds").let { ids -> (0 until ids.length()).associate { ids.getString(it) to true } } })
            after = if (page.isNull("next")) "" else page.getString("next")
        } while (after.isNotEmpty())
    }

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
                show(self.id, there)
                owner = self.id
                base = at
                Shelf.READY
            }
        } catch (_: LibraryError) { Shelf.FAILED } catch (_: ClientFailure) { Shelf.FAILED } catch (_: JSONException) { Shelf.FAILED }
    }

    fun clear() {
        era++
        owner = ""
        base = ""
        folders = emptyList()
        savedIds.clear()
        count = 0
        unfiled = 0
        restoring = false
        restored = 0
        revision = 0L
        shelf = Shelf.LOADING
    }

    fun name(id: String) = folders.find { it.id == id }?.name

    suspend fun item(id: String): Saved? = request("GET", "/bookmarks/$id", missing = "BOOKMARK_NOT_FOUND")?.let { found -> aside(owner) { saved(found) } }

    /** One page of a folder, or of everything here, newest first. */
    suspend fun page(folder: String, words: String, after: String): Found {
        val query = Uri.Builder().appendQueryParameter("limit", "$PAGE")
        if (folder.isNotEmpty()) query.appendQueryParameter("folder", folder)
        if (words.isNotBlank()) query.appendQueryParameter("q", words.trim().points(100))
        if (after.isNotEmpty()) query.appendQueryParameter("after", after)
        val body = request("GET", "/bookmarks?" + query.build().encodedQuery)!!
        return aside(owner) { Found(body.getJSONArray("bookmarks").objects().map(::saved), if (body.isNull("next")) "" else body.getString("next")) }
    }

    /** Every post in a folder. */
    suspend fun members(folder: String): Set<String> {
        val ids = linkedSetOf<String>()
        var after = ""
        do { val page = page(folder, "", after); page.items.mapTo(ids) { it.post.id }; after = page.next } while (after.isNotEmpty())
        return ids
    }

    /** Check the selection once under the same lock used for each service write. */
    suspend fun change(ids: Set<String>, add: String? = null, remove: String? = null, erase: Boolean = false,
                       expected: Long = revision): Int = gate.withLock {
        if (revision != expected) throw LibraryError("REVISION_CONFLICT")
        val changes = Memberships(listOfNotNull(add).toSet(), listOfNotNull(remove).toSet())
        ids.chunked(100).sumOf { batch(it, changes, erase) }
    }

    /** Hold the account's library lock across the edit, including any read-only reconciliation. */
    internal suspend fun file(groups: List<Filing>, expected: Long, undo: Boolean = false): FilingResult = gate.withLock {
        val began = era
        val asker = owner
        fun checkOwner() {
            if (began != era || asker.isEmpty() || account.self?.id != asker) throw LibraryError("OWNER_CHANGED")
        }
        suspend fun read(): Long? {
            checkOwner()
            return try {
                val latest = request("GET", "") ?: return null
                if (revision != latest.getJSONObject("namespace").getLong("revision")) {
                    show(asker, latest)
                    version++
                }
                revision
            } catch (_: ClientFailure) { null }
              catch (_: JSONException) { null }
              catch (error: LibraryError) { if (error.code == "OWNER_CHANGED") throw error else null }
        }
        checkOwner()
        val result = fileInOrder(groups, expected, undo, ::read, write = { part ->
            checkOwner()
            if (restoring) throw LibraryError("REVISION_CONFLICT")
            try { writeBatch(part.ids.toList(), part.changes, false) }
            catch (_: ClientFailure) { null }
            catch (_: JSONException) { null }
        }, matches = { part, latest ->
            withTimeoutOrNull(3_000) {
                try {
                    part.ids.all { id ->
                        checkOwner()
                        val row = request("GET", "/bookmarks/$id") ?: return@all false
                        val folders = row.getJSONArray("folderIds")
                        val current = List(folders.length()) { folders.getString(it) }.toSet()
                        current.containsAll(part.changes.add) && current.none { it in part.changes.remove }
                    } && read() == latest
                } catch (_: ClientFailure) { false }
                  catch (_: JSONException) { false }
                  catch (error: LibraryError) { if (error.code == "OWNER_CHANGED") throw error else false }
            } == true
        })
        checkOwner()
        if (!result.refreshed) version++
        result
    }

    /**
     * Makes the folders and the note of a post exactly these. [seen] is the revision the choice was made on, or null
     * when there was nothing here: if the item has changed since, nothing is written and the reader chooses again.
     */
    suspend fun keep(snapshot: JSONObject, folders: List<String>, note: String, seen: Long?, savedAt: Long? = null): Unit = gate.withLock {
        val id = snapshot.getString("id")
        val now = item(id)
        if (now != null && now.folders.toSet() == folders.toSet() && now.note == note) {
            savedIds[id] = true
            return@withLock
        }
        if (now?.revision != seen) throw LibraryError("REVISION_CONFLICT")
        write(snapshot, folders, note, seen, savedAt)
    }

    /** A thread can only create a new copy or add membership to the latest existing one. */
    internal suspend fun collect(snapshot: JSONObject, folder: String, guard: () -> Unit): CopyResult = gate.withLock {
        guard()
        val id = snapshot.getString("id")
        val held = item(id)
        guard()
        val result = copyResult(held?.folders, folder)
        when (result) {
            CopyResult.NEW -> write(snapshot, listOf(folder).filter(String::isNotEmpty), "", null, null)
            CopyResult.FILED -> {
                val item = requireNotNull(held)
                val folders = item.folders + folder
                val body = JSONObject().put("folderIds", JSONArray(folders)).put("revision", item.revision)
                val answer = request("PUT", "/bookmarks/$id/folders", body)!!
                val updated = aside(owner) { saved(answer) }
                if (updated.folders.toSet() != folders.toSet() || updated.note != item.note) throw LibraryError("REVISION_CONFLICT")
                savedIds[id] = true
                changed()
            }
            CopyResult.EXISTING -> savedIds[id] = true
        }
        result
    }

    private suspend fun write(snapshot: JSONObject, folders: List<String>, note: String, seen: Long?, savedAt: Long?) {
        val id = snapshot.getString("id")
        // The service note field is limited to 280 code points. Store longer notes in
        // the private snapshot and index them in the same revision-checked write.
        val copy = JSONObject(snapshot.toString())
        val short = note.points(280)
        copy.put("privateNote", note.takeIf { it != short })
        val body = JSONObject().put("url", Site.address(Site.post(copy.getJSONObject("author").getString("handle"), id)))
            .put("snapshot", copy).put("searchText", (note + " " + words(copy)).bytes(4096))
            .put("note", short).put("folderIds", JSONArray(folders)).put("savedAtMs", savedAt)
            .put("revision", seen ?: JSONObject.NULL)
        val answer = request("PUT", "/bookmarks/$id", body)!!
        val stored = aside(owner) { saved(answer) }
        if (stored.folders.toSet() != folders.toSet() || stored.note != note) throw LibraryError("REVISION_CONFLICT")
        savedIds[id] = true
        changed()
    }

    suspend fun remove(id: String, revision: Long): Unit = gate.withLock {
        request("DELETE", "/bookmarks/$id?revision=$revision", missing = "BOOKMARK_NOT_FOUND")
        savedIds.remove(id)
        changed()
    }

    suspend fun create(name: String, color: String = "", expected: Long? = null): Folder = gate.withLock {
        if (expected != null && expected != revision) throw LibraryError("REVISION_CONFLICT")
        // The whole folder list has to fit in one answer.
        if (railSize > RAIL_MAX) throw LibraryError("FOLDER_LIMIT")
        val made = folder(request("POST", "/folders", JSONObject().put("id", UUID.randomUUID().toString()).put("name", clean(name)).put("color", color))!!)
        changed()
        folders.find { it.id == made.id } ?: throw LibraryError("NOT_KEPT")
    }

    suspend fun edit(folder: Folder, name: String = folder.name, color: String = folder.color): Unit = gate.withLock {
        try { request("PUT", "/folders/${folder.id}", JSONObject().put("name", clean(name)).put("color", color).put("revision", folder.revision)) }
        // Whoever looks again sees what the folder is now.
        catch (error: LibraryError) { if (error.code == "REVISION_CONFLICT") changed(); throw error }
        changed()
    }

    /** Puts the folders in this order. Any that [ids] does not name follow after them. */
    suspend fun order(ids: List<String>): Unit = gate.withLock {
        val known = folders.map { it.id }
        val next = ids.filter { it in known }.let { it + (known - it.toSet()) }
        if (next == known) return@withLock
        request("POST", "/folder-order", JSONObject().put("folderIds", JSONArray(next)))
        changed()
    }

    /** Deleting a folder removes memberships only, even for posts without a note. */
    suspend fun delete(folder: Folder): Unit = gate.withLock {
        request("DELETE", "/folders/${folder.id}?revision=${folder.revision}", missing = "FOLDER_NOT_FOUND")
        changed()
    }

    /** Called with [gate] held across every chunk of this edit. */
    private suspend fun batch(ids: List<String>, changes: Memberships, erase: Boolean): Int {
        val expected = revision
        if (ids.isEmpty() || ids.size > 100) throw LibraryError("INVALID_BODY")
        if (restoring) throw LibraryError("REVISION_CONFLICT")
        // An earlier response may have been lost after storage committed the change.
        val latest = request("GET", "")!!
        if (latest.getJSONObject("namespace").getLong("revision") != expected) {
            show(owner, latest)
            version++
            throw LibraryError("REVISION_CONFLICT")
        }
        val count = writeBatch(ids, changes, erase) ?: throw LibraryError("NOT_KEPT")
        if (erase) ids.forEach { savedIds.remove(it) }
        changed()
        return count
    }

    /** The service replies only after commit. A missing count leaves the entire batch uncertain. */
    private suspend fun writeBatch(ids: List<String>, changes: Memberships, erase: Boolean): Int? {
        val body = JSONObject().put("itemIds", JSONArray(ids))
        if (erase) body.put("remove", true)
        else {
            if (changes.add.isNotEmpty()) body.put("addFolderIds", JSONArray(changes.add))
            if (changes.remove.isNotEmpty()) body.put("removeFolderIds", JSONArray(changes.remove))
        }
        return request("POST", "/bookmarks/batch", body)?.opt("changed") as? Int
    }

    /** Reads the counts and the revision again, as they stand now. False when that fails. */
    suspend fun recount(): Boolean = gate.withLock {
        try { if (shelf == Shelf.READY) show(owner, request("GET", "")!!); shelf == Shelf.READY } catch (_: LibraryError) { false } catch (_: ClientFailure) { false }
    }

    suspend fun erase(expected: Long): Unit = gate.withLock {
        if (restoring || expected != revision) throw LibraryError("REVISION_CONFLICT")
        request("DELETE", "?revision=$expected")
        clear()
        version++
    }

    private suspend fun changed() {
        show(owner, request("GET", "")!!)
        version++
    }

    /** Works something out away from the screen, and gives it back only while the same person's library is still the one that is open. */
    private suspend fun <T> aside(asker: String, work: () -> T): T {
        val began = era
        val made = withContext(Dispatchers.Default) { work() }
        if (era != began || account.self?.id != asker) throw LibraryError("OWNER_CHANGED")
        return made
    }

    private suspend fun show(asker: String, body: JSONObject) {
        val (size, rail) = aside(asker) { body.toString().toByteArray().size to body.getJSONArray("folders").objects().map(::folder) }
        revision = body.getJSONObject("namespace").getLong("revision")
        val counts = body.getJSONObject("counts")
        count = counts.getInt("all")
        unfiled = counts.optInt("unfiled")
        railSize = size
        folders = rail
    }

    /** Reaches only a namespace that [open] found to be this account's own. */
    private suspend fun request(method: String, path: String, body: JSONObject? = null, missing: String = ""): JSONObject? {
        if (shelf != Shelf.READY) throw LibraryError("NOT_OPEN")
        // Reading is for whoever this belongs to. A change waits until that is proven to be the one who is signed in now.
        if (method != "GET" && !account.still(owner)) throw LibraryError("OWNER_CHANGED")
        return ask(owner, method, base + path, body, missing)
    }

    /** Null only when the service says [missing]. Everything else that is not a success is thrown. */
    private suspend fun ask(asker: String, method: String, path: String, body: JSONObject? = null, missing: String = ""): JSONObject? {
        if (account.self?.id != asker) throw LibraryError("OWNER_CHANGED")
        val began = era
        val reply = session.call("library", "request", JSONObject().put("method", method).put("path", path).put("body", body), Json, Json, 30_000)
        if (era != began || account.self?.id != asker) throw LibraryError("OWNER_CHANGED")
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
        return Saved(Read.post(snapshot), snapshot, json.getJSONObject("snapshot").optString("privateNote", json.getString("note")), List(folders.length()) { folders.getString(it) }, json.getLong("revision"), json.getLong("savedAtMs"))
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ").points(NAME_MAX)

    private fun words(snapshot: JSONObject): String {
        val author = snapshot.getJSONObject("author")
        return listOf(author.optString("name"), author.optString("handle"), snapshot.optString("text")).joinToString(" ").bytes(4096)
    }

    companion object {
        const val NAME_MAX = 80
        const val NOTE_MAX = 1_000
        private const val SPACES = "spaces"
        private const val PAGE = 6
        private const val RAIL_MAX = 53_000

        /** An older copy can hold the words of a post without saying that it is public. Only its address is kept then. */
        fun open(snapshot: JSONObject): JSONObject {
            val post = Read.post(snapshot)
            return if (post.author.word.shut == false) snapshot else snapshot(Read.post(Draft.address(post.id, post.at, post.author.handle)))
        }

        /**
         * What is kept of a post: who wrote it, how it starts and where it is, with the addresses of its pictures and never the
         * pictures or a video themselves. Nothing but its address is kept of one that is not known to be public.
         */
        fun snapshot(post: Post, open: Boolean = post.author.word.shut == false): JSONObject {
            val text = if (open) post.text.bytes(3_200) else ""
            val author = JSONObject().put("handle", post.author.handle).put("name", if (open) post.author.name.points(60) else "").put("locked", (post.author.word.shut == true)).put("open", open)
            if (open) author.put("avatar", address(post.author.avatar)).put("verified", post.author.verified).put("square", post.author.square)
            return JSONObject().put("kind", "post").put("id", post.id).put("at", post.at).put("capturedAt", System.currentTimeMillis())
                .put("author", author).put("text", text).put("more", post.more || text != post.text)
                .put("counts", if (open) JSONObject().put("like", post.counts.like) else null)
                .put("sensitive", post.sensitive.takeIf { it && open })
                .put("media", if (open && post.media.isNotEmpty()) JSONArray(post.media.take(4).map { JSONObject().put("type", it.type).put("image", address(it.image))
                    .put("width", it.width).put("height", it.height).put("alt", it.alt.points(300)).put("ms", it.ms) }) else null)
                .put("card", post.card?.takeIf { open && post.media.isEmpty() }?.let { JSONObject().put("title", it.title.points(200)).put("site", it.site.points(80)).put("url", address(it.url)) })
        }

        private fun address(url: String) = url.takeIf { it.length <= 1_000 && it.startsWith("https://") }.orEmpty()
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
