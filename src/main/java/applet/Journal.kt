package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A name for what is stored for one account, which does not say whose it is. */
fun ownerKey(owner: String) = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }

/** Something that was cut off, or that X never answered. [told] once the reader knows of it, and [away] once they have looked at it. */
class Left(val identity: Submission, val view: Boolean, val told: Boolean, val away: Boolean = false, val at: Long = System.currentTimeMillis(), val reviewing: Boolean = false)

/** What stands in a [Journal]. [damaged] holds what each entry that can't be read still names, or null where it names nothing. */
class Record(val left: List<Left>, val damaged: List<String?>)

/**
 * What is on its way to X, by account. A write is kept by its identifiers only, without text. A view may name its list,
 * and is gone once it ends. An entry that can't be read stays as it is, see [Changes].
 */
class Journal(session: Session) {
    private val lock = Mutex()
    private val record = Changes(session, "operations") { id, value -> left(id, value) != null }

    suspend fun open(owner: String, identity: Submission, view: Boolean = false): Boolean = change(owner, identity.submissionId) {
        if (it != null) null
        else JSONObject().put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision).put("view", view).put("at", System.currentTimeMillis())
    }

    suspend fun told(owner: String, identity: Submission) { change(owner, identity.submissionId) { entry(identity, it)?.put("told", true) } }

    /** Record the person's review before asking the host to retire the receipt. */
    suspend fun reviewing(owner: String, identity: Submission): Boolean =
        change(owner, identity.submissionId) { entry(identity, it)?.put("told", true)?.put("reviewing", true) }

    suspend fun away(owner: String, identity: Submission): Boolean =
        change(owner, identity.submissionId) { entry(identity, it)?.put("reviewing", false)?.put("away", true) }

    suspend fun close(owner: String, identity: Submission) { change(owner, identity.submissionId) { entry(identity, it)?.let { Changes.closed() } } }

    /**
     * What has no answer yet, oldest first. Null when it can't be read now, which says nothing about what is on it. A whole
     * document that says nothing sensible counts as damaged and names nothing, so nothing new is sent while it lies there.
     */
    suspend fun left(owner: String): Record? = lock.withLock {
        val stored = try { record.entries(ownerKey(owner)) } catch (_: ClientFailure) { return null }
        withContext(Dispatchers.Default) {
            val damaged = stored.lost.mapTo(mutableListOf<String?>()) { null }
            val left = stored.values.mapNotNull { (id, value) ->
                left(id, value).also { if (it == null) damaged += (value as? JSONObject)?.word("target") }
            }
            Record(left.sortedBy { it.at }, damaged)
        }
    }

    /** An older entry may lack what is said about it, but nothing of another type is taken for an answer. */
    private fun left(id: String, value: Any?): Left? {
        val entry = value as? JSONObject ?: return null
        val (command, target) = (entry.word("command") ?: return null) to (entry.word("target") ?: return null)
        val (attempt, before) = (entry.word("attempt") ?: return null) to (entry.word("revision") ?: return null)
        fun said(name: String): Boolean? = if (entry.has(name)) entry.opt(name) as? Boolean else false
        val (view, told, away) = listOf("view", "told", "away").map { said(it) ?: return null }
        val at = if (entry.has("at")) entry.opt("at").let { (it as? Long) ?: (it as? Int)?.toLong() } ?: return null else 0L
        // Moksha refuses names and identifiers that it could not have given out.
        val identity = try { Submission(PRIMARY, command, target, id, attempt, before) } catch (_: IllegalArgumentException) { return null }
        return Left(identity, view, told, away, at, said("reviewing") ?: return null)
    }

    /** [value], only if it is the very entry of [identity] and can be read. */
    private fun entry(identity: Submission, value: Any?): JSONObject? =
        (value as? JSONObject)?.takeIf { left(identity.submissionId, it)?.identity == identity }

    private suspend fun change(owner: String, id: String, edit: (Any?) -> JSONObject?): Boolean =
        lock.withLock { try { record.change(ownerKey(owner), id, edit) } catch (_: ClientFailure) { false } }
}
