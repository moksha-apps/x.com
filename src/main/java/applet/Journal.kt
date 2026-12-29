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
 * and is gone once it ends. An entry that can't be read is never written over, and it takes nothing from the others.
 */
class Journal(private val session: Session) {
    private val lock = Mutex()

    suspend fun open(owner: String, identity: Submission, view: Boolean = false): Boolean = change(owner) {
        if (it.has(identity.submissionId)) return@change false
        it.put(identity.submissionId, JSONObject().put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision).put("view", view).put("at", System.currentTimeMillis()))
        true
    }

    suspend fun told(owner: String, identity: Submission) { change(owner) { it.entry(identity)?.put("told", true) != null } }

    suspend fun away(owner: String, identity: Submission): Boolean = change(owner) { it.entry(identity)?.put("told", true)?.put("away", true) != null }

    suspend fun close(owner: String, identity: Submission) { change(owner) { it.entry(identity) != null && it.remove(identity.submissionId) != null } }

    /** What has no answer yet, oldest first. Null when none of it can be read, which says nothing about what is on it. */
    suspend fun left(owner: String): Record? = lock.withLock {
        val stored = try { session.get(COLLECTION, ownerKey(owner), Raw)?.value } catch (_: ClientFailure) { return null } ?: return Record(emptyList(), emptyList())
        val value = parsed(stored) ?: return null
        val damaged = mutableListOf<String?>()
        val left = value.keys().asSequence().toList().mapNotNull { id ->
            left(id, value.opt(id)).also { if (it == null) damaged += (value.opt(id) as? JSONObject)?.word("target") }
        }
        Record(left.sortedBy { it.at }, damaged)
    }

    private fun left(id: String, value: Any?): Left? {
        val entry = value as? JSONObject ?: return null
        val (command, target) = (entry.word("command") ?: return null) to (entry.word("target") ?: return null)
        val (attempt, before) = (entry.word("attempt") ?: return null) to (entry.word("revision") ?: return null)
        // Moksha refuses names and identifiers that it could not have given out.
        val identity = try { Submission(PRIMARY, command, target, id, attempt, before) } catch (_: IllegalArgumentException) { return null }
        return Left(identity, entry.optBoolean("view"), entry.optBoolean("told"), entry.optBoolean("away"), entry.optLong("at"))
    }

    /** Only the very entry of [identity], and only while it can be read. */
    private fun JSONObject.entry(identity: Submission): JSONObject? =
        optJSONObject(identity.submissionId)?.takeIf { left(identity.submissionId, it)?.identity == identity }

    /** [edit] says whether there is anything to store. */
    private suspend fun change(owner: String, edit: (JSONObject) -> Boolean): Boolean = lock.withLock {
        try {
            val stored = session.get(COLLECTION, ownerKey(owner), Raw)
            val value = if (stored == null) JSONObject() else parsed(stored.value) ?: return false
            if (!edit(value)) return false
            session.put(COLLECTION, ownerKey(owner), value, stored?.revision, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    private companion object { const val COLLECTION = "operations" }
}
