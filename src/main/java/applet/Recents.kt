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
    /** [strays] are entries that can't be read, by the list they stand in. They are stored again as they are, unless that list is cleared. */
    private data class Lists(val words: List<String> = emptyList(), val people: List<Author> = emptyList(), val saved: List<String> = emptyList(),
        val shelf: List<String> = emptyList(), val strays: Map<String, List<Any>> = emptyMap())

    private var lists by mutableStateOf(Lists())
    val words get() = lists.words
    val people get() = lists.people
    val saved get() = lists.saved
    /** What the saved posts were searched for. */
    val shelf get() = lists.shelf
    private val gate = Mutex()
    private var owner = ""

    suspend fun open() = gate.withLock { load() }

    private suspend fun load() {
        val id = account.self?.id ?: return
        if (owner == id) return
        val stored = try { session.get(COLLECTION, ownerKey(id), Json)?.value } catch (_: ClientFailure) { return }
        if (id != account.self?.id) return
        val strays = HashMap<String, List<Any>>()
        fun <T> each(name: String, read: (Any) -> T?): List<T> {
            val value = stored?.opt(name)
            val rows = when (value) { null, JSONObject.NULL -> emptyList(); is JSONArray -> List(value.length()) { value.get(it) }; else -> listOf(JSONObject().put("unreadable", value)) }
            val bad = mutableListOf<Any>()
            val good = rows.mapNotNull { row -> runCatching { read(row) }.getOrNull().also { if (it == null) bad += row } }
            strays[name] = bad
            return good
        }
        lists = Lists(each("words") { it as? String }, each("people") { Read.author(it as JSONObject) }, each("saved") { it as? String }, each("shelf") { it as? String }, strays)
        owner = id
    }

    fun pin(text: String, want: Boolean, report: (String) -> Unit) {
        account.scope.launch {
            gate.withLock {
                load()
                if (owner.isEmpty()) return@withLock report("Couldn’t read your searches")
                if (want && text !in saved && saved.size >= MAX) return@withLock report("Remove a saved search before adding another")
                if (!store(lists.copy(saved = if (want) listOf(text) + (saved - text) else saved - text))) return@withLock report("Couldn’t update saved searches")
                report(if (want) "Search saved on this phone" else "Saved search removed")
            }
        }
    }

    fun add(text: String) = keep { it.copy(words = (listOf(text) + it.words.filter { one -> !one.equals(text, true) }).take(MAX)) }
    fun add(author: Author) = keep { it.copy(people = (listOf(author) + it.people.filter { one -> one.id != author.id }).take(MAX)) }
    fun shelve(text: String) = keep { it.copy(shelf = (listOf(text) + it.shelf.filter { one -> !one.equals(text, true) }).take(MAX)) }

    /** What the reader takes away stays in view until that is stored, and [failed] tells them when it is not. */
    fun remove(text: String, failed: (String) -> Unit) = keep(failed) { it.copy(words = it.words - text) }
    fun remove(author: Author, failed: (String) -> Unit) = keep(failed) { it.copy(people = it.people.filter { one -> one.id != author.id }) }
    fun clear(failed: (String) -> Unit) = keep(failed) { it.copy(words = emptyList(), people = emptyList(), strays = it.strays - setOf("words", "people")) }
    fun clearShelf(failed: (String) -> Unit) = keep(failed) { it.copy(shelf = emptyList(), strays = it.strays - "shelf") }

    /** How many of each lie here, and the [revision] this was counted at. */
    data class Tally(val recent: Int, val saved: Int, val revision: String?)

    /** Null when that can't be read. */
    suspend fun count(): Tally? = gate.withLock {
        load()
        val id = owner.ifEmpty { return@withLock null }
        val revision = try { session.get(COLLECTION, ownerKey(id), Json)?.revision } catch (_: ClientFailure) { return@withLock null }
        val now = lists
        Tally(now.words.size + now.people.size + now.shelf.size + (now.strays - "saved").values.sumOf { it.size }, now.saved.size + now.strays["saved"].orEmpty().size, revision)
    }

    /** Removes everything here for the account that is signed in. True once that is stored. */
    suspend fun erase(): Boolean = gate.withLock {
        load()
        owner.isNotEmpty() && store(Lists())
    }

    /** Another account is signed in. */
    fun forget() { owner = ""; lists = Lists() }

    private fun keep(failed: (String) -> Unit = {}, change: (Lists) -> Lists) {
        account.scope.launch {
            gate.withLock {
                load()
                if (owner.isEmpty() || !store(change(lists))) failed("Couldn’t change your searches on this phone")
            }
        }
    }

    /** Shows [next] once it is stored. If that fails, everything stays as it was. */
    private suspend fun store(next: Lists): Boolean {
        val id = owner
        fun all(name: String, rows: List<Any>) = JSONArray(rows + next.strays[name].orEmpty())
        val value = JSONObject().put("words", all("words", next.words)).put("people", all("people", next.people.map(::record)))
            .put("saved", all("saved", next.saved)).put("shelf", all("shelf", next.shelf))
        try { session.put(COLLECTION, ownerKey(id), value, session.get(COLLECTION, ownerKey(id), Json)?.revision, Json) } catch (_: ClientFailure) { return false }
        // Somebody else may have come in the meantime, and this is not theirs.
        if (owner == id) lists = next
        return true
    }

    private companion object { const val COLLECTION = "searches"; const val MAX = 20 }
}

/** A person as [Read.author] reads them back. */
fun record(author: Author): JSONObject = JSONObject().put("id", author.id).put("name", author.name).put("handle", author.handle)
    .put("avatar", author.avatar).put("verified", author.verified).put("square", author.square).put("badge", author.badge)
    .put("locked", author.locked).put("following", author.following).put("open", author.open)
