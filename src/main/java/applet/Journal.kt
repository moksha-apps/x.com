package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** A name for what is stored for one account, which does not say whose it is. */
fun ownerKey(owner: String) = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }

/** Something that was cut off, or that X never answered. [told] once the reader knows of it, and [away] once they have looked at it. */
class Left(val identity: Submission, val view: Boolean, val told: Boolean, val away: Boolean = false, val at: Long = System.currentTimeMillis())

/** What stands in a [Journal]. [damaged] holds what each entry that can't be read still names, or null where it names nothing. */
class Record(val left: List<Left>, val damaged: List<String?>)

/**
 * What is on its way to X, by account. A write is kept by its identifiers only, without text. A view may name its list,
 * and is gone once it ends. A document with an entry that can't be read is never written again, so that entry stays as
 * it is to the last byte. What changes from then on stands in a further document, and the last one that names an entry counts.
 */
class Journal(private val session: Session) {
    private val lock = Mutex()

    suspend fun open(owner: String, identity: Submission, view: Boolean = false): Boolean = change(owner, identity.submissionId) {
        if (it != null) null
        else JSONObject().put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision).put("view", view).put("at", System.currentTimeMillis())
    }

    suspend fun told(owner: String, identity: Submission) { change(owner, identity.submissionId) { entry(identity, it)?.put("told", true) } }

    suspend fun away(owner: String, identity: Submission): Boolean =
        change(owner, identity.submissionId) { entry(identity, it)?.put("told", true)?.put("away", true) }

    suspend fun close(owner: String, identity: Submission) { change(owner, identity.submissionId) { entry(identity, it)?.let { closed() } } }

    /** What has no answer yet, oldest first. Null when none of it can be read, which says nothing about what is on it. */
    suspend fun left(owner: String): Record? = lock.withLock {
        val stored = try { documents(owner) } catch (_: ClientFailure) { null } ?: return null
        val damaged = mutableListOf<String?>()
        val left = merged(stored).mapNotNull { (id, value) ->
            left(id, value).also { if (it == null) damaged += (value as? JSONObject)?.word("target") }
        }
        Record(left.sortedBy { it.at }, damaged)
    }

    private class Stored(val key: String, val revision: String, val value: JSONObject)

    /** Every document of [owner], oldest first, or null when one of them says nothing sensible. */
    private suspend fun documents(owner: String): List<Stored>? {
        val found = mutableListOf<Stored>()
        while (true) {
            val key = key(owner, found.size)
            val stored = session.get(COLLECTION, key, Raw) ?: return found
            found += Stored(key, stored.revision, parsed(stored.value) ?: return null)
        }
    }

    private fun key(owner: String, at: Int) = if (at == 0) ownerKey(owner) else "${ownerKey(owner)}-$at"

    private fun merged(stored: List<Stored>): Map<String, Any?> {
        val all = LinkedHashMap<String, Any?>()
        for ((at, document) in stored.withIndex()) for (id in document.value.keys()) {
            val value = document.value.opt(id)
            if (at > 0 && ended(value)) all.remove(id) else all[id] = value
        }
        return all
    }

    /** Stands in a further document for an entry that an earlier one still holds. */
    private fun closed() = JSONObject().put("closed", true)
    private fun ended(value: Any?) = value is JSONObject && value.length() == 1 && value.opt("closed") == true

    private fun left(id: String, value: Any?): Left? {
        val entry = value as? JSONObject ?: return null
        val (command, target) = (entry.word("command") ?: return null) to (entry.word("target") ?: return null)
        val (attempt, before) = (entry.word("attempt") ?: return null) to (entry.word("revision") ?: return null)
        // Moksha refuses names and identifiers that it could not have given out.
        val identity = try { Submission(PRIMARY, command, target, id, attempt, before) } catch (_: IllegalArgumentException) { return null }
        return Left(identity, entry.optBoolean("view"), entry.optBoolean("told"), entry.optBoolean("away"), entry.optLong("at"))
    }

    /** [value], only if it is the very entry of [identity] and can be read. */
    private fun entry(identity: Submission, value: Any?): JSONObject? =
        (value as? JSONObject)?.takeIf { left(identity.submissionId, it)?.identity == identity }

    /** [edit] takes what stands under [id] and returns what is to stand there, or null when there is nothing to store. */
    private suspend fun change(owner: String, id: String, edit: (Any?) -> JSONObject?): Boolean = lock.withLock {
        try {
            val stored = documents(owner) ?: return false
            val next = edit(merged(stored)[id]) ?: return false
            val last = stored.lastOrNull()
            val whole = last != null && last.value.keys().asSequence().all { last.value.opt(it).let { value -> left(it, value) != null || stored.size > 1 && ended(value) } }
            val value = if (whole) last!!.value else JSONObject()
            val earlier = if (whole) stored.dropLast(1) else stored
            if (ended(next) && earlier.none { it.value.has(id) }) value.remove(id) else value.put(id, next)
            session.put(COLLECTION, if (whole) last!!.key else key(owner, stored.size), value, if (whole) last!!.revision else null, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    private companion object { const val COLLECTION = "operations" }
}
