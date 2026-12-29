package applet

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Immutable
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
                val followers: Long, val notifications: Int, val messages: Int, val protectedPosts: Boolean? = null)

enum class Phase { STARTING, SIGN_IN, READY, STUCK, LOCKED }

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
    val shown get() = phase == Phase.READY && !covered && !resting
    /** The person is proven at this very moment. During a move of X's page they are not, though public rows stay. See [Guard]. */
    val open get() = shown && proven
    private var proven by mutableStateOf(false)

    /** X's page was loaded again, or moved by itself as an action was expected to make it do. The rows stay to look at, but nobody can use them before the next proof. */
    var resting by mutableStateOf(false)
        private set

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
    /** Goes up with every proof and every loss of one, so an answer that was asked for before either is not taken for a new one. */
    private var era = 0L
    private fun note(proof: Long) { era++; proven = proof != 0L; current.value = proof }
    private val proving = Mutex()
    /** X's Home does not say the reader's name, so the last one seen is kept on this phone for each account. */
    private val names = app.context.getSharedPreferences("names", Context.MODE_PRIVATE)
    /** Names seen since the start. They are stored once the reader does something about their accounts. See [acted]. */
    private val fresh = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var acting = false
    private fun name(key: String) = fresh[key] ?: names.all[key] as? String ?: ""
    /**
     * Accounts the reader removed here while X may still have them signed in. It only makes the applet ask again.
     * Nothing is ever deleted because of what stands here.
     */
    private val gone = app.context.getSharedPreferences("removed", Context.MODE_PRIVATE)
    /** Removed in this run, so the name is not written down again before X has signed them out. */
    private var unnamed = ""
    private var profile: Job? = null
    /** Somebody has been signed in here before. */
    val known get() = names.all.isNotEmpty()

    fun removed(id: String) = gone.contains(ownerKey(id))
    fun remove(id: String) {
        unnamed = ownerKey(id)
        gone.edit().putLong(unnamed, System.currentTimeMillis()).apply()
        fresh.remove(unnamed)
        names.edit().remove(unnamed).apply()
    }

    /** The reader signs in, adds, switches or manages accounts. That stores the names, and the one of whoever is proven next. */
    fun acted() { acting = true; store() }

    private fun store() {
        val kept = names.all
        val next = fresh.filter { (key, name) -> key != unnamed && kept[key] != name }
        if (next.isNotEmpty()) names.edit().apply { next.forEach(::putString) }.apply()
    }
    fun stay(id: String) { unnamed = ""; gone.edit().remove(ownerKey(id)).apply() }

    /** The applet itself is moving the page. A lost proof is expected and is taken again at the end of the move. */
    var moving = false

    /** Until when X may go to another address by itself, because an action that makes it do so runs or has just ended. */
    private var expected = 0L
    fun leaving(millis: Long) { expected = SystemClock.elapsedRealtime() + millis }

    /** The reader is on the website itself, or X's page still stands where they left it. Nothing is proven there. See [WebPage.returned]. */
    var visiting = false
    /** X's page is at a neutral address again, unless the website has come up once more. */
    fun back() { visiting = app.away }
    /** X could not be brought anywhere, so nobody can be proven. */
    fun stuck() { if (phase == Phase.READY) { cover(); phase = Phase.STUCK } }

    fun start() {
        // This watch says nothing about the person. While it is open the host also reports moves the website makes.
        life.launch {
            // It ends when the session does, which can be while it is still being opened. Only a session that lives on is watched again.
            while (session.failure.value == null) {
                try {
                    session.observeObjects(Query(PRIMARY, "session", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)).use { watch ->
                        watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.collectLatest { state ->
                            if (state !is FeedState.Rows) return@collectLatest
                            val said = state.items.singleOrNull()?.value?.optJSONObject("value")
                            when (said?.optString("phase")) {
                                "ready" -> {
                                    if (phase == Phase.SIGN_IN || phase == Phase.LOCKED) app.closeWebsite()
                                    prove()
                                    if (said.optBoolean("missed")) app.live?.web?.missed()
                                }
                                "signin" -> {
                                    // The one who was here has left, so their removal is complete. A question about anybody else waits for them.
                                    self?.let { stay(it.id) }
                                    forget(); profile?.cancel(); phase = Phase.SIGN_IN; covered = false
                                }
                                // X still knows the person, so what is open waits for them. Nothing private shows meanwhile.
                                "locked" -> { cover(); phase = Phase.LOCKED }
                                "pending" -> lost()
                            }
                        }
                    }
                } catch (_: ClientFailure) { }
                delay(500)
            }
        }
        patience()
        // Rows stay through a move of the applet's own, but not for long.
        life.launch { proof.collectLatest { if (it == 0L && phase == Phase.READY && !covered) { delay(if (resting && !moving) 2_000 else 5_000); if (phase == Phase.READY) cover() } } }
    }

    private var waiting: Job? = null

    /** The first proof can take a while, but the reader is not left waiting for good. */
    private fun patience() {
        waiting?.cancel()
        waiting = life.launch { delay(20_000); if (phase == Phase.STARTING) phase = Phase.STUCK }
    }

    fun cover() {
        covered = true
        resting = false
        note(0)
        app.playback.stop()
    }

    /** The applet is about to load X's page from the start, which ends the proof for longer than a move does. */
    fun loading() {
        if (phase == Phase.READY && !covered && !visiting) { resting = true; app.playback.stop() }
        note(0)
    }

    fun lost() {
        if (!moving && !visiting && phase == Phase.READY && !covered) {
            if (SystemClock.elapsedRealtime() > expected) cover() else { resting = true; app.playback.stop() }
        }
        note(0)
        if (visiting || phase != Phase.READY) return
        if (!moving) life.launch { prove() }
    }

    /** For work that goes on after a wait: whether [owner] is, by a proof that holds now, still the one signed in. */
    suspend fun still(owner: String?) = owner != null && prove() && self?.id == owner

    /** Proves the account again and returns whether it is still the same person. */
    suspend fun prove(): Boolean = proving.withLock {
        if (current.value != 0L) return true
        val until = SystemClock.elapsedRealtime() + 5_000
        var asked: Long
        var found: Self?
        do {
            asked = era
            found = withTimeoutOrNull(until - SystemClock.elapsedRealtime()) {
                while (!visiting) {
                    asked = era
                    val proven = try { session.verifyAccount(PRIMARY) } catch (_: ClientFailure) { false }
                    val person = if (proven) read() else null
                    if (person != null) return@withTimeoutOrNull person
                    delay(120)
                }
                null
            }
            // The page moved on or the website came up while this was read, so it says nothing about now.
        } while (found != null && (asked != era || visiting))
        if (found == null) {
            if (phase == Phase.READY && !visiting) { cover(); phase = Phase.STUCK }
            return false
        }
        val (before, handle) = self?.id to self?.handle
        if (before != null && before != found.id) forget()
        self = found
        if (before != found.id) app.welcome(found)
        phase = Phase.READY
        covered = false
        resting = false
        note(++count)
        if (acting) { acting = false; store() }
        if (before != null && before != found.id) app.tell("Now using @${found.handle}", "Switch back") { app.reveal(Site.accounts, "Choose @$handle") }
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
        val name = value.optString("name").ifEmpty { name(key) }
        if (key != unnamed && name.isNotEmpty()) fresh[key] = name
        // The website says less while it starts, so what is known of the same person stays.
        val before = self?.takeIf { it.id == id }
        fun count(name: String, known: Long?) = value.optLong(name, -1).let { if (it < 0) known ?: it else it }
        return Self(id, value.optString("handle"), name.ifEmpty { value.optString("handle") }, value.optString("avatar").ifEmpty { before?.avatar.orEmpty() },
            count("following", before?.following), count("followers", before?.followers), value.optInt("notifications"), value.optInt("messages"), value.opt("protectedPosts") as? Boolean)
    }

    fun retry() {
        // It stays covered until the proof is in.
        phase = if (self == null) Phase.STARTING else Phase.READY
        if (phase == Phase.STARTING) patience()
        life.launch { prove() }
    }

    /** Someone else is signed in, or nobody. Nothing of the last person may stay. */
    private fun forget() {
        note(0)
        scope.cancel()
        scope = fresh()
        // The lists were followed in the scope that just ended, also before anybody was known.
        if (self != null) app.forget() else { app.live?.feeds?.clear(); app.saved.purge() }
        expected = 0
        unnamed = ""
        resting = false
        self = null
    }
}
