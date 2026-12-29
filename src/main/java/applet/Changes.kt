package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.FailureCode
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One stored document as it was read. [value] is null when it is no object at all. */
internal class Page(val key: String, val revision: String, val text: String) {
    val value: JSONObject? = parsed(text)
}

/** The documents of one record, oldest first: the first under [key] and further ones beside it. */
internal suspend fun Session.pages(collection: String, key: String): List<Page> {
    val found = mutableListOf<Page>()
    while (true) {
        val at = if (found.isEmpty()) key else "$key-${found.size}"
        val stored = get(collection, at, Raw) ?: return found
        found += withContext(Dispatchers.Default) { Page(at, stored.revision, stored.value) }
    }
}

/**
 * Empties every one of [seen], which is what the person was asked about. It stops at the first one that has changed
 * since or that can't be written. True once all of them are empty and none was added.
 */
internal suspend fun Session.empty(collection: String, key: String, seen: Map<String, String>): Boolean {
    if (pages(collection, key).associate { it.key to it.revision } != seen) return false
    return try { seen.forEach { (at, revision) -> put(collection, at, JSONObject(), revision, Json) }; pages(collection, key).all { it.value?.length() == 0 } } catch (_: ClientFailure) { false }
}

/**
 * A record of entries by name. A document with an entry that isn't [readable] is never written again, so that entry stays
 * as it is to the last byte. What changes from then on stands in a further document, and the last one that names an entry counts.
 */
internal class Changes(private val session: Session, private val collection: String, private val readable: (String, Any?) -> Boolean) {
    /** What stands under each name. It fails when a whole document says nothing sensible, because that may be about any of them. */
    suspend fun entries(key: String): Map<String, Any?> = documents(key).let { withContext(Dispatchers.Default) { merged(it) } }

    /** [edit] takes what stands under [id] and gives what is to stand there, or null when there is nothing to store. */
    suspend fun change(key: String, id: String, edit: (Any?) -> JSONObject?): Boolean {
        // The entry is looked at again when somebody else stored something in between.
        repeat(2) { try { return once(key, id, edit) } catch (failed: ClientFailure) { if (failed.code != FailureCode.conflict) throw failed } }
        return once(key, id, edit)
    }

    private suspend fun once(key: String, id: String, edit: (Any?) -> JSONObject?): Boolean {
        val stored = documents(key)
        val now = withContext(Dispatchers.Default) { merged(stored)[id] }
        val next = edit(now) ?: return false
        val last = stored.lastOrNull()
        val whole = withContext(Dispatchers.Default) { last != null && last.value!!.let { value -> value.keys().asSequence().all { name -> value.opt(name).let { readable(name, it) || stored.size > 1 && ended(it) } } } }
        val value = if (whole) last!!.value!! else JSONObject()
        val earlier = if (whole) stored.dropLast(1) else stored
        if (ended(next) && earlier.none { it.value!!.has(id) }) value.remove(id) else value.put(id, next)
        session.put(collection, if (whole) last!!.key else if (stored.isEmpty()) key else "$key-${stored.size}", value, if (whole) last!!.revision else null, Json)
        return true
    }

    private suspend fun documents(key: String) = session.pages(collection, key).onEach { if (it.value == null) throw ClientFailure(FailureCode.outOfSync) }

    private fun merged(stored: List<Page>): Map<String, Any?> {
        val all = LinkedHashMap<String, Any?>()
        for ((at, document) in stored.withIndex()) for (id in document.value!!.keys()) {
            val value = document.value.opt(id)
            if (at > 0 && ended(value)) all.remove(id) else all[id] = value
        }
        return all
    }

    private fun ended(value: Any?) = value is JSONObject && value.length() == 1 && value.opt("closed") == true

    companion object {
        /** Takes an entry away. In a further document it stands for one that an earlier document still holds. */
        fun closed(): JSONObject = JSONObject().put("closed", true)
    }
}
