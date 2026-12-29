package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * What one account searched for lately, newest first. X's website keeps no such list, so it stays on this phone and
 * leaves it only when the reader searches for it again.
 */
@Stable
class Recents(private val session: Session, private val account: Account) {
    var words by mutableStateOf<List<String>>(emptyList())
        private set
    var people by mutableStateOf<List<Author>>(emptyList())
        private set
    var saved by mutableStateOf<List<String>>(emptyList())
        private set
    /** What the saved posts were searched for. */
    var shelf by mutableStateOf<List<String>>(emptyList())
        private set
    private val gate = Mutex()
    private var owner = ""
    /** Entries that can't be read, by the list they stand in. They are stored again as they are, unless that list is cleared. */
    private val strays = HashMap<String, List<Any>>()

    private fun <T> JSONObject?.each(name: String, read: (Any) -> T?): List<T> {
        val value = this?.opt(name)
        val rows = when (value) { null, JSONObject.NULL -> emptyList(); is JSONArray -> List(value.length()) { value.get(it) }; else -> listOf(JSONObject().put("unreadable", value)) }
        val bad = mutableListOf<Any>()
        val good = rows.mapNotNull { row -> runCatching { read(row) }.getOrNull().also { if (it == null) bad += row } }
        strays[name] = bad
        return good
    }
    private fun all(name: String, rows: List<Any>) = JSONArray(rows + strays[name].orEmpty())

    suspend fun open() = gate.withLock { load() }

    private suspend fun load() {
        val id = account.self?.id ?: return
        if (owner == id) return
        val stored = try { session.get(COLLECTION, ownerKey(id), Json)?.value } catch (_: ClientFailure) { return }
        if (id != account.self?.id) return
        saved = stored.each("saved") { it as? String }
        shelf = stored.each("shelf") { it as? String }
        words = stored.each("words") { it as? String }
        people = stored.each("people") { Read.author(it as JSONObject) }
        owner = id
    }

    fun pin(text: String, want: Boolean, report: (String) -> Unit) {
        account.scope.launch {
            gate.withLock {
                load()
                if (owner.isEmpty()) return@withLock report("Couldn’t read your searches")
                if (want && text !in saved && saved.size >= MAX) return@withLock report("Remove a saved search before adding another")
                val next = if (want) listOf(text) + (saved - text) else saved - text
                if (!write(next)) return@withLock report("Couldn’t update saved searches")
                saved = next
                report(if (want) "Search saved on this phone" else "Saved search removed")
            }
        }
    }

    fun add(text: String) = keep { words = (listOf(text) + words.filter { !it.equals(text, true) }).take(MAX) }
    fun add(author: Author) = keep { people = (listOf(author) + people.filter { it.id != author.id }).take(MAX) }
    fun remove(text: String) = keep { words = words - text }
    fun remove(author: Author) = keep { people = people.filter { it.id != author.id } }
    fun clear() = keep { words = emptyList(); people = emptyList(); strays -= setOf("words", "people") }

    fun shelve(text: String) = keep { shelf = (listOf(text) + shelf.filter { !it.equals(text, true) }).take(MAX) }
    fun clearShelf() = keep { shelf = emptyList(); strays -= "shelf" }

    /** Removes everything here for the account that is signed in. True once that is stored. */
    suspend fun erase(): Boolean = gate.withLock {
        load()
        if (owner.isEmpty()) return@withLock false
        words = emptyList(); people = emptyList(); saved = emptyList(); shelf = emptyList(); strays.clear()
        write(saved)
    }

    /** Another account is signed in. */
    fun forget() { owner = ""; strays.clear(); words = emptyList(); people = emptyList(); saved = emptyList(); shelf = emptyList() }

    private fun keep(change: () -> Unit) {
        account.scope.launch {
            gate.withLock {
                load()
                if (owner.isEmpty()) return@withLock
                change()
                write(saved)
            }
        }
    }

    private suspend fun write(pinned: List<String>): Boolean {
        val key = ownerKey(owner)
        val value = JSONObject().put("words", all("words", words)).put("people", all("people", people.map(::record)))
            .put("saved", all("saved", pinned)).put("shelf", all("shelf", shelf))
        return try {
            session.put(COLLECTION, key, value, session.get(COLLECTION, key, Json)?.revision, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    private companion object { const val COLLECTION = "searches"; const val MAX = 20 }
}

/** A person as [Read.author] reads them back. */
fun record(author: Author): JSONObject = JSONObject().put("id", author.id).put("name", author.name).put("handle", author.handle)
    .put("avatar", author.avatar).put("verified", author.verified).put("square", author.square).put("badge", author.badge)
    .put("locked", author.locked).put("following", author.following).put("open", author.open)
