package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * What one account searched for lately, newest first. X's website keeps no such list, so it stays on this phone and
 * leaves it only when the reader searches for it again.
 */
@Stable
class Recents(private val session: Session, private val account: Account, private val scope: CoroutineScope) {
    var words by mutableStateOf<List<String>>(emptyList())
        private set
    var people by mutableStateOf<List<Author>>(emptyList())
        private set
    private var owner = ""

    suspend fun open() {
        val id = account.self?.id ?: return
        if (owner == id) return
        val stored = try { session.get(COLLECTION, ownerKey(id), Json)?.value } catch (_: ClientFailure) { return }
        words = stored?.optJSONArray("words")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty()
        people = stored?.optJSONArray("people").items(Read::author)
        owner = id
    }

    fun add(text: String) = keep { words = (listOf(text) + words.filter { !it.equals(text, true) }).take(MAX) }
    fun add(author: Author) = keep { people = (listOf(author) + people.filter { it.id != author.id }).take(MAX) }
    fun remove(text: String) = keep { words = words - text }
    fun remove(author: Author) = keep { people = people.filter { it.id != author.id } }
    fun clear() = keep { words = emptyList(); people = emptyList() }

    /** Another account is signed in. */
    fun forget() { owner = ""; words = emptyList(); people = emptyList() }

    private fun keep(change: () -> Unit) {
        scope.launch {
            open()
            if (owner.isEmpty()) return@launch
            change()
            val value = JSONObject().put("words", JSONArray(words)).put("people", JSONArray(people.map(::record)))
            // The list on screen is right either way. One that could not be kept is only missing after a restart.
            try { session.put(COLLECTION, ownerKey(owner), value, session.get(COLLECTION, ownerKey(owner), Json)?.revision, Json) } catch (_: ClientFailure) { }
        }
    }

    private companion object { const val COLLECTION = "searches"; const val MAX = 20 }
}

/** A person as [Read.author] reads them back. */
fun record(author: Author): JSONObject = JSONObject().put("id", author.id).put("name", author.name).put("handle", author.handle)
    .put("avatar", author.avatar).put("verified", author.verified).put("square", author.square).put("badge", author.badge)
    .put("locked", author.locked).put("following", author.following)
