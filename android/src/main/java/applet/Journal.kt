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

/** Writes on their way to X, by account. It holds identifiers only: no text and no names. */
class Journal(private val session: Session) {
    private val lock = Mutex()

    suspend fun open(owner: String, identity: Submission): Boolean = change(owner) {
        it.put(identity.submissionId, JSONObject().put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision))
    }

    suspend fun close(owner: String, identity: Submission) { change(owner) { it.remove(identity.submissionId) } }

    suspend fun left(owner: String): List<Submission> = lock.withLock {
        val stored = try { session.get(COLLECTION, ownerKey(owner), Json)?.value } catch (_: ClientFailure) { null } ?: return emptyList()
        stored.keys().asSequence().map { id ->
            val entry = stored.getJSONObject(id)
            Submission(PRIMARY, entry.getString("command"), entry.getString("target"), id, entry.getString("attempt"), entry.getString("revision"))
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
