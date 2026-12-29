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

/** What is on its way to X, by account. A write is kept by its identifiers only, without text. A view may name its list, and is gone once it ends. */
class Journal(private val session: Session) {
    private val lock = Mutex()

    suspend fun open(owner: String, identity: Submission, view: Boolean = false): Boolean = change(owner) {
        it.put(identity.submissionId, JSONObject().put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision).put("view", view).put("at", System.currentTimeMillis()))
    }

    suspend fun told(owner: String, identity: Submission) { change(owner) { it.optJSONObject(identity.submissionId)?.put("told", true) } }

    suspend fun away(owner: String, identity: Submission): Boolean = change(owner) { it.optJSONObject(identity.submissionId)?.put("told", true)?.put("away", true) }

    suspend fun close(owner: String, identity: Submission) { change(owner) { it.remove(identity.submissionId) } }

    /** What has no answer yet, oldest first. Null when the record cannot be read, which says nothing about what is on it. */
    suspend fun left(owner: String): List<Left>? = lock.withLock {
        val stored = try { session.get(COLLECTION, ownerKey(owner), Json)?.value } catch (_: ClientFailure) { return null } ?: return emptyList()
        stored.keys().asSequence().map { it to stored.getJSONObject(it) }.sortedBy { (_, entry) -> entry.optLong("at") }.map { (id, entry) ->
            Left(Submission(PRIMARY, entry.getString("command"), entry.getString("target"), id, entry.getString("attempt"), entry.getString("revision")),
                entry.optBoolean("view"), entry.optBoolean("told"), entry.optBoolean("away"), entry.optLong("at"))
        }.toList()
    }

    private suspend fun change(owner: String, edit: (JSONObject) -> Unit): Boolean = lock.withLock {
        try {
            val stored = session.get(COLLECTION, ownerKey(owner), Json)
            val value = stored?.value ?: JSONObject()
            edit(value)
            session.put(COLLECTION, ownerKey(owner), value, stored?.revision, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    private companion object { const val COLLECTION = "operations" }
}
