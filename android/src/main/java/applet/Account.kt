package applet

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

@Immutable
data class Self(val id: String, val handle: String, val name: String, val avatar: String, val following: Long,
                val followers: Long, val notifications: Int, val messages: Int)

enum class Phase { STARTING, SIGN_IN, READY, STUCK }

/**
 * Who is signed in, and whether that is proven right now.
 *
 * Every move of the website ends the proof. [proof] is 0 without one and a new number with each fresh one, so
 * whatever reads private data collects it and starts again on each number.
 */
class Account(private val session: Session, private val scope: CoroutineScope, private val signedIn: suspend () -> Unit, private val changed: () -> Unit) {
    var phase by mutableStateOf(Phase.STARTING)
        private set
    var self by mutableStateOf<Self?>(null)
        private set
    /** Private rows are hidden: the reader was away, or on the website, and may have changed account there. */
    var covered by mutableStateOf(false)
        private set
    private val current = MutableStateFlow(0L)
    val proof: StateFlow<Long> = current.asStateFlow()
    private var count = 0L
    private val proving = Mutex()
    private var profile: Job? = null

    /** The applet itself is moving the page. A lost proof is expected and is taken again at the end of the move. */
    var moving = false

    /** The reader is on the website itself, where nothing can be proven until they come back. */
    var visiting = false

    fun start() {
        // This watch says nothing about the person. While it is open the host also reports moves the website makes.
        scope.launch {
            session.observe(Query(PRIMARY, "session", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)) { JSONObject(it) }.use { watch ->
                watch.states.collectLatest { state ->
                    if (state !is FeedState.Rows) return@collectLatest
                    when (state.items.singleOrNull()?.value?.optJSONObject("value")?.optString("phase")) {
                        "ready" -> { if (phase == Phase.SIGN_IN) signedIn(); prove() }
                        "signin" -> { forget(); phase = Phase.SIGN_IN }
                    }
                }
            }
        }
        scope.launch {
            delay(20_000)
            if (phase == Phase.STARTING) phase = Phase.STUCK
        }
    }

    fun cover() {
        covered = true
        current.value = 0
    }

    fun lost() {
        current.value = 0
        if (!moving && !visiting && phase == Phase.READY) scope.launch { prove() }
    }

    /** Proves the account again and returns whether it is still the same person. */
    suspend fun prove(): Boolean = proving.withLock {
        if (current.value != 0L) return true
        val found = withTimeoutOrNull(5_000) {
            while (!visiting) {
                val proven = try { session.verifyAccount(PRIMARY) } catch (_: ClientFailure) { false }
                val person = if (proven) read() else null
                if (person != null) return@withTimeoutOrNull person
                delay(120)
            }
            null
        }
        if (found == null) {
            if (phase == Phase.READY && !visiting) phase = Phase.STUCK
            return false
        }
        val before = self
        if (before != null && before.id != found.id) forget()
        self = found
        phase = Phase.READY
        covered = false
        current.value = ++count
        before == null || before.id == found.id
    }

    /** Reads the profile line once, then keeps it current until the proof ends. */
    private suspend fun read(): Self? {
        profile?.cancel()
        val first = CompletableDeferred<Self?>()
        profile = scope.launch {
            try {
                session.observe(Query(PRIMARY, "self", emptyMap(), "account", emptyList(), "private"), Bounds(0, 1)) { self(JSONObject(it)) }.use { watch ->
                    watch.states.collect { state ->
                        when (state) {
                            is FeedState.Rows -> state.items.singleOrNull()?.value?.let { if (!first.complete(it) && it.id == self?.id) self = it }
                            is FeedState.Failed, FeedState.Closed -> first.complete(null)
                            FeedState.Loading -> Unit
                        }
                    }
                }
            } catch (_: ClientFailure) { first.complete(null) }
        }
        return withTimeoutOrNull(2_000) { first.await() }
    }

    private fun self(record: JSONObject): Self? {
        val value = record.optJSONObject("value") ?: return null
        val id = value.optString("id")
        if (id.isEmpty()) return null
        return Self(id, value.optString("handle"), value.optString("name").ifEmpty { value.optString("handle") }, value.optString("avatar"),
            value.optLong("following"), value.optLong("followers"), value.optInt("notifications"), value.optInt("messages"))
    }

    fun retry() {
        phase = if (self == null) Phase.STARTING else Phase.READY
        scope.launch { prove() }
    }

    /** Someone else is signed in, or nobody. Nothing of the last person may stay. */
    private fun forget() {
        current.value = 0
        profile?.cancel()
        if (self != null) changed()
        self = null
    }
}
