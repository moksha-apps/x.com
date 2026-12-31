package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * What one account searched for lately, newest first. X's website keeps no such list, so it stays on this phone and
 * leaves it only when the reader searches for it again.
 */
@Stable
class Recents(private val session: Session, private val account: Account) {
    /** [strays] is how many entries can't be read, by the list they stand in. Their document is left as it is until that list is cleared. */
    private data class Lists(val words: List<String> = emptyList(), val people: List<Author> = emptyList(), val saved: List<String> = emptyList(),
        val shelf: List<String> = emptyList(), val strays: Map<String, Int> = emptyMap())

    private var lists by mutableStateOf(Lists())
    val words get() = lists.words
    val people get() = lists.people
    val saved get() = lists.saved
    /** What the saved posts were searched for. */
    val shelf get() = lists.shelf
    private val gate = Mutex()
    private var owner = ""
    /** The documents that [lists] were read from. Another one is written where the last has something that can't be read. */
    private var pages = emptyList<Page>()

    suspend fun open() = gate.withLock { load() }

    private suspend fun load() {
        val id = account.self?.id ?: return
        if (owner == id) return
        val found = try { session.pages(COLLECTION, ownerKey(id)) } catch (_: ClientFailure) { return }
        val read = withContext(Dispatchers.Default) { found.fold(Lists()) { before, page -> read(page, before) } }
        if (id != account.self?.id) return
        lists = read
        pages = found
        owner = id
    }

    /** A list in a later document stands in place of the same one in an earlier one. */
    private fun read(page: Page, before: Lists): Lists {
        val strays = HashMap(before.strays)
        fun lost(name: String, count: Int) { if (count > 0) strays[name] = (strays[name] ?: 0) + count }
        val stored = page.value ?: return before.copy(strays = strays.also { lost(ALL, 1) })
        fun <T> each(name: String, old: List<T>, read: (Any) -> T?): List<T> {
            val value = stored.opt(name) ?: return old
            val rows = when (value) { JSONObject.NULL -> emptyList(); is JSONArray -> List(value.length()) { value.get(it) }; else -> return old.also { lost(name, 1) } }
            val good = rows.mapNotNull { row -> runCatching { read(row) }.getOrNull() }
            lost(name, rows.size - good.size)
            return good
        }
        return Lists(each("words", before.words) { it as? String }, each("people", before.people) { one -> (one as JSONObject).takeIf { Read.known(it) && it.word("id") != null }?.let(Read::author) }, each("saved", before.saved) { it as? String }, each("shelf", before.shelf) { it as? String }, strays)
    }

    fun pin(text: String, want: Boolean, report: (String) -> Unit) {
        account.scope.launch {
            gate.withLock {
                load()
                if (owner.isEmpty()) return@withLock report("Couldn’t read your searches")
                if (want && text !in saved && saved.size >= MAX) return@withLock report("Remove a saved search before adding another")
                if (!change(want) { it.copy(saved = if (want) listOf(text) + (it.saved - text) else it.saved - text) }) return@withLock report("Couldn’t update saved searches")
                report(if (want) "Search saved on this phone" else "Saved search removed")
            }
        }
    }

    fun add(text: String) = keep(again = true) { it.copy(words = (listOf(text) + it.words.filter { one -> !one.equals(text, true) }).take(MAX)) }
    fun add(author: Author) = keep(again = true) { it.copy(people = (listOf(author) + it.people.filter { one -> one.id != author.id }).take(MAX)) }
    fun shelve(text: String) = keep(again = true) { it.copy(shelf = (listOf(text) + it.shelf.filter { one -> !one.equals(text, true) }).take(MAX)) }

    /** What the reader takes away stays in view until that is stored, and [failed] tells them when it is not. */
    fun remove(text: String, failed: (String) -> Unit) = keep(failed) { it.copy(words = it.words - text) }
    fun remove(author: Author, failed: (String) -> Unit) = keep(failed) { it.copy(people = it.people.filter { one -> one.id != author.id }) }
    fun clear(failed: (String) -> Unit) = clear(listOf("words", "people"), failed)
    fun clearShelf(failed: (String) -> Unit) = clear(listOf("shelf"), failed)

    /** How many of each lie here, and the revision of each document this was counted in. */
    data class Tally(val recent: Int, val saved: Int, val revisions: Map<String, String>)

    /** Null when that can't be read. */
    suspend fun count(): Tally? = gate.withLock {
        owner = ""
        load()
        if (owner.isEmpty()) return@withLock null
        val now = lists
        Tally(now.words.size + now.people.size + now.shelf.size + (now.strays - "saved").values.sum(), now.saved.size + (now.strays["saved"] ?: 0), pages.associate { it.key to it.revision })
    }

    /** Removes everything here for the account that is signed in, as long as it still is what [seen] says. True once that is stored. */
    suspend fun erase(seen: Map<String, String>): Boolean = gate.withLock {
        val id = account.self?.id ?: return@withLock false
        val done = try { session.empty(COLLECTION, ownerKey(id), seen) } catch (_: ClientFailure) { false }
        owner = ""
        load()
        done && owner == id
    }

    /** Another account is signed in. */
    fun forget() { owner = ""; lists = Lists(); pages = emptyList() }

    private fun keep(failed: (String) -> Unit = {}, again: Boolean = false, edit: (Lists) -> Lists) {
        account.scope.launch { gate.withLock { if (!change(again, edit)) failed(FAILED) } }
    }

    /**
     * Stores what [edit] makes of the lists. When that fails they are read again, since something else may have been
     * stored. An addition is then tried [again]. What is taken away is not, because the person has not seen the new list.
     */
    private suspend fun change(again: Boolean, edit: (Lists) -> Lists): Boolean {
        load()
        if (owner.isEmpty()) return false
        if (store(edit(lists))) return true
        owner = ""
        load()
        return again && owner.isNotEmpty() && store(edit(lists))
    }

    /** Shows [next] once it is stored. If that fails, everything stays as it was. */
    private suspend fun store(next: Lists): Boolean {
        val id = owner
        val last = pages.lastOrNull()
        val whole = last?.value != null && read(last, Lists()).strays.isEmpty()
        val value = (if (whole) JSONObject(last!!.text) else JSONObject()).put("words", JSONArray(next.words)).put("people", JSONArray(next.people.map(::record)))
            .put("saved", JSONArray(next.saved)).put("shelf", JSONArray(next.shelf))
        val key = if (whole) last!!.key else if (pages.isEmpty()) ownerKey(id) else "${ownerKey(id)}-${pages.size}"
        val revision = try { session.put(COLLECTION, key, value, if (whole) last!!.revision else null, Json) } catch (_: ClientFailure) { return false }
        // Somebody else may have come in the meantime, and this is not theirs.
        if (owner == id) { lists = next; pages = (if (whole) pages.dropLast(1) else pages) + Page(key, revision, value.toString()) }
        return true
    }

    /**
     * Empties the lists [names] in every document, with what can't be read in them. A document that is no object at all may
     * hold some of them too. It stays as it is, and [failed] says so, as it does when only some of them could be emptied.
     */
    private fun clear(names: List<String>, failed: (String) -> Unit) {
        account.scope.launch {
            gate.withLock {
                load()
                val id = owner.ifEmpty { return@withLock failed(FAILED) }
                var some = false
                val done = try {
                    for (page in pages) if (page.value != null && names.any(page.value::has)) {
                        val value = JSONObject(page.text)
                        for (name in names) if (value.has(name)) value.put(name, JSONArray())
                        session.put(COLLECTION, page.key, value, page.revision, Json)
                        some = true
                    }
                    true
                } catch (_: ClientFailure) { false }
                val unread = pages.any { it.value == null }
                if (owner == id) { owner = ""; load() }
                if (!done) failed(if (some) "Not everything was cleared. Try again." else FAILED)
                else if (unread) failed("Cleared what could be read. Some stored searches can’t be read, so they stay on this phone.")
            }
        }
    }

    private companion object {
        const val COLLECTION = "searches"
        const val MAX = 20
        const val ALL = "all"
        const val FAILED = "Couldn’t change your searches on this phone"
    }
}

/** A person as [Read.author] reads them back. */
fun record(author: Author): JSONObject = JSONObject().put("id", author.id).put("name", author.name).put("handle", author.handle)
    .put("avatar", author.avatar).put("verified", author.verified).put("square", author.square).put("badge", author.badge)
    .put("locked", author.word.shut == true).put("following", author.word.follows).put("open", author.word.shut == false)
