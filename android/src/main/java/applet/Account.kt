package applet

import android.content.Context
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
class Account(private val app: App, private val session: Session, private val life: CoroutineScope) {
    var phase by mutableStateOf(Phase.STARTING)
        private set
    var self by mutableStateOf<Self?>(null)
        private set
    /** Private rows are hidden: the reader may have changed account, or X's page can't say who is signed in. */
    var covered by mutableStateOf(false)
        private set
    /** The person is known and their rows may be seen and used. */
    val shown get() = phase == Phase.READY && !covered

    /**
     * Everything done for the person who is signed in runs here. It ends with them, so what they tapped can neither be
     * sent nor stored, nor told to the next person, who starts with a new one.
     */
    var scope = fresh()
        private set
    private fun fresh() = CoroutineScope(life.coroutineContext + SupervisorJob(life.coroutineContext[Job]))
    private val current = MutableStateFlow(0L)
    val proof: StateFlow<Long> = current.asStateFlow()
    private var count = 0L
    private val proving = Mutex()
    /** X's Home does not say the reader's name, so the last one seen is kept on this phone for each account. */
    private val names = app.context.getSharedPreferences("names", Context.MODE_PRIVATE)
    private var profile: Job? = null

    /** The applet itself is moving the page. A lost proof is expected and is taken again at the end of the move. */
    var moving = false

    /** An action has the page, and X may go elsewhere by itself, as it does once a post is sent. */
    var borrowed = false

    /** The reader is on the website itself, where nothing can be proven until they come back. */
    var visiting = false

    fun start() {
        // This watch says nothing about the person. While it is open the host also reports moves the website makes.
        life.launch {
            session.observe(Query(PRIMARY, "session", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)) { JSONObject(it) }.use { watch ->
                watch.states.collectLatest { state ->
                    if (state !is FeedState.Rows) return@collectLatest
                    when (state.items.singleOrNull()?.value?.optJSONObject("value")?.optString("phase")) {
                        "ready" -> { if (phase == Phase.SIGN_IN) app.closeWebsite(); prove() }
                        "signin" -> { forget(); profile?.cancel(); phase = Phase.SIGN_IN; covered = false }
                        "pending" -> lost()
                    }
                }
            }
        }
        life.launch {
            delay(20_000)
            if (phase == Phase.STARTING) phase = Phase.STUCK
        }
        // Rows stay through a move of the applet's own, but not for long.
        life.launch { proof.collectLatest { if (it == 0L && shown) { delay(5_000); if (shown) cover() } } }
    }

    fun cover() {
        covered = true
        current.value = 0
        app.playback.stop()
    }

    fun lost() {
        current.value = 0
        if (visiting || phase != Phase.READY) return
        if (!moving && !borrowed) cover()
        if (!moving) life.launch { prove() }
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
            if (phase == Phase.READY && !visiting) { cover(); phase = Phase.STUCK }
            return false
        }
        val before = self?.id
        if (before != null && before != found.id) forget()
        self = found
        if (before != found.id) app.welcome(found)
        phase = Phase.READY
        covered = false
        current.value = ++count
        before == null || before == found.id
    }

    /** Reads the profile line once, then keeps it current until the proof ends. */
    private suspend fun read(): Self? {
        profile?.cancel()
        val first = CompletableDeferred<Self?>()
        profile = life.launch {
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
        val key = ownerKey(id)
        val name = value.optString("name").ifEmpty { names.getString(key, "").orEmpty() }
        if (name.isNotEmpty() && name != names.getString(key, "")) names.edit().putString(key, name).apply()
        return Self(id, value.optString("handle"), name.ifEmpty { value.optString("handle") }, value.optString("avatar"),
            value.optLong("following"), value.optLong("followers"), value.optInt("notifications"), value.optInt("messages"))
    }

    fun retry() {
        // It stays covered until the proof is in.
        phase = if (self == null) Phase.STARTING else Phase.READY
        life.launch { prove() }
    }

    /** Someone else is signed in, or nobody. Nothing of the last person may stay. */
    private fun forget() {
        current.value = 0
        scope.cancel()
        scope = fresh()
        if (self != null) app.forget()
        self = null
    }
}
