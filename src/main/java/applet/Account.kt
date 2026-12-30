package applet

import androidx.compose.runtime.snapshotFlow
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
                val followers: Long, val notifications: Int, val messages: Int, val protectedPosts: Boolean? = null, /** When X was asked for [protectedPosts], or 0. */ val asked: Long = 0L) {
    /** The same person, for what takes anybody. */
    val author get() = Author(id, name, handle, avatar, "", false, "", false, false)
}

/** In ASKED the person is proven, but was removed here before, or nobody can tell. Nothing of theirs is built or shown until they say what happens. */
enum class Phase { STARTING, SIGN_IN, READY, ASKED, STUCK, LOCKED }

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
    /** The reader may have become somebody else on the website, so what was opened in a chat is dropped as well. */
    var covered by mutableStateOf(false)
        private set
    /** Somebody was proven, and nothing says that they have left. The pages stay built for them. This never says that anything private may show. */
    val here get() = phase == Phase.READY
    /** The person is proven at this very moment. Only then does anything of theirs show, see [Guard], or is done for them, see [App.sure]. */
    val open get() = here && !covered && proven
    /** Somebody is on the screen, so the proof is taken again whenever it is lost. */
    private val met get() = here || phase == Phase.ASKED
    /** The reader has not said yet whether the account that was removed here is used again. It holds until they do, or leave X. */
    private var undecided = false
    /** Whose own things the applet was given. That happens once, see [App.welcome]. */
    private var welcomed: String? = null
    private fun welcome(person: Self) { if (welcomed != person.id) { welcomed = person.id; app.welcome(person) } }
    /** Who that question is about. Null while nobody is proven. */
    val asked get() = self?.takeIf { phase == Phase.ASKED && proven }
    private var proven by mutableStateOf(false)
    /** The proof has been missing for a while, so the reader hears of it. */
    var late by mutableStateOf(false)
        private set
    /** Since when there is no proof. */
    private var since = SystemClock.elapsedRealtime()
    /** The applet is out of sight, where X's page may stand still. No wait counts then. */
    var asleep by mutableStateOf(false)
        private set

    /**
     * Everything done for the person who is signed in runs here. It ends with them, so what they tapped can neither be
     * sent nor stored, nor told to the next person, who starts with a new one.
     */
    var scope by mutableStateOf(fresh())
        private set
    private fun fresh() = CoroutineScope(life.coroutineContext + SupervisorJob(life.coroutineContext[Job]))
    private val current = MutableStateFlow(0L)
    val proof: StateFlow<Long> = current.asStateFlow()
    private var count = 0L
    /** Goes up with every proof and every loss of one, so an answer that was asked for before either is not taken for a new one. */
    private var era = 0L
    private fun note(proof: Long) { era++; if (proof == 0L && proven) since = SystemClock.elapsedRealtime(); proven = proof != 0L; current.value = proof; app.touches.lost() }
    private val proving = Mutex()
    /** X's Home does not say the reader's name, so the last one seen is kept on this phone for each account. */
    private val names = app.choices.names
    /** Names seen since the start. They are stored once the reader does something about their accounts. See [acted]. */
    private val fresh = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var acting = false
    private fun name(key: String) = fresh[key] ?: names.read<String>(key) ?: ""
    private val gone = app.choices.removals
    /** Removed in this run, so the name is not written down again before X has signed them out. */
    private var unnamed = ""
    private var profile: Job? = null
    /** Somebody has been signed in here before. */
    val known get() = names.values.isNotEmpty()

    /** Whether the reader removed it here before. Null when what was written about that can't be read. */
    fun removed(id: String) = gone.of(ownerKey(id))
    /** A removal began and may not have been finished. */
    fun unfinished(id: String) = gone.begun(ownerKey(id))
    /** Writes down that a removal begins. Nothing may be deleted when this is false. */
    suspend fun removing(id: String) = gone.begin(ownerKey(id))
    /** Nothing was deleted after all. */
    fun spare(id: String) = gone.drop(ownerKey(id))
    /** Part of it may be left, so the reader is asked what happens with the account. */
    fun unsettle() { undecided = true; if (phase == Phase.READY) phase = Phase.ASKED }
    fun remove(id: String) {
        unnamed = ownerKey(id)
        gone.add(unnamed)
        fresh.remove(unnamed)
        names.edit { remove(unnamed) }
        undecided = true
        if (phase == Phase.READY) phase = Phase.ASKED
    }

    /** The reader goes on with [person], who was removed here before. False when that is no longer the one who is signed in. */
    suspend fun keep(person: Self): Boolean {
        if (!still(person.id) || phase != Phase.ASKED) return false
        stay(person.id)
        undecided = false
        welcome(person)
        phase = Phase.READY
        return true
    }

    /** The reader signs in, adds, switches or manages accounts. That stores the names, and the one of whoever is proven next. */
    fun acted() { acting = true; store() }

    private fun store() {
        val kept = names.values
        val next = fresh.filter { (key, name) -> key != unnamed && kept[key] != name }
        if (next.isNotEmpty()) names.edit { next.forEach { (key, name) -> putString(key, name) } }
    }
    fun stay(id: String) { unnamed = ""; gone.drop(ownerKey(id)) }

    /** The applet itself is moving the page. A lost proof is expected and is taken again at the end of the move. */
    var moving = false

    /** The reader is on the website itself, or X's page still stands where they left it. Nothing is proven there. See [WebPage.returned]. */
    var visiting by mutableStateOf(false)
    /** X's page is at a neutral address again, unless the website has come up once more. */
    fun back() { visiting = app.away }
    /** The website itself is on the screen. */
    val away get() = app.away
    /** X could not be brought anywhere, so nobody can be proven. */
    fun stuck() { if (met) { cover(); phase = Phase.STUCK } }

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
        life.launch { snapshotFlow { met && !proven && !(visiting && app.away) && !asleep }.collectLatest { waits -> late = false; if (waits) wait() } }
    }

    /** Asks X's page again until it answers, while all that is private stays hidden. The reader is told after a while, and later decides. */
    private suspend fun wait() = coroutineScope {
        val began = SystemClock.elapsedRealtime()
        val asking = launch { while (true) { if (!moving) prove(); delay(250) } }
        while (true) {
            val waited = SystemClock.elapsedRealtime() - maxOf(began, since)
            late = waited >= LATE
            if (waited >= LONG) break
            delay(250)
        }
        asking.cancel()
        stuck()
    }

    private var waiting: Job? = null

    /** The first proof can take a while, but the reader is not left waiting for good. */
    private fun patience() {
        waiting?.cancel()
        waiting = life.launch { delay(20_000); if (phase == Phase.STARTING) phase = Phase.STUCK }
    }

    fun cover() {
        covered = true
        note(0)
        app.playback.stop()
    }

    /** X's page moved or was loaded again, which ends the proof. What is private hides at once. A private video pauses with it, and one that can be heard ends. */
    fun lost() {
        val feeds = app.live?.feeds
        if (!app.playback.muted || (app.small?.let { feeds?.open(it.clip.post) != true } ?: app.visits.top.personal(feeds))) app.playback.rest()
        note(0)
        if (!visiting && !moving && met) life.launch { prove() }
    }

    /** The applet leaves the screen, and with it the proof ends. */
    fun sleep() { asleep = true; note(0) }
    fun wake() {
        asleep = false
        // While the applet was away the page could not prove anything, which says nothing about the connection.
        if (visiting) return
        if (phase == Phase.STUCK) retry() else if (met) life.launch { prove() }
    }

    /** For work that goes on after a wait: whether [owner] is, by a proof that holds now, still the one signed in. */
    suspend fun still(owner: String?) = owner != null && prove() && self?.id == owner

    /** Proves the account again and returns whether it is still the same person. False also when X's page gave no answer in time. */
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
                    delay(50)
                }
                null
            }
            // The page moved on or the website came up while this was read, so it says nothing about now.
        } while (found != null && (asked != era || visiting))
        if (found == null) return false
        val (before, handle) = self?.id to self?.handle
        if (before != null && before != found.id) forget()
        self = found
        app.live?.feeds?.meet(found)
        if (before != found.id) {
            undecided = removed(found.id) != false
            if (!undecided) welcome(found)
        }
        phase = if (undecided) Phase.ASKED else Phase.READY
        covered = false
        note(++count)
        if (acting) { acting = false; store() }
        if (before != null && before != found.id && !undecided) app.tell("Now using @${found.handle}", "Switch back") { app.reveal(Site.accounts, "Choose @$handle") }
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
                            is FeedState.Rows -> state.items.singleOrNull()?.value?.let { if (!first.complete(it) && it.id == self?.id) { self = it; app.live?.feeds?.meet(it) } }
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
        val name = if (value.has("name")) value.optString("name") else name(key)
        if (key != unnamed && name.isNotEmpty()) fresh[key] = name
        // The website says less while it starts, so what it leaves out stays as it is known of the same person. An empty
        // picture or a zero is not left out.
        val before = self?.takeIf { it.id == id }
        fun count(name: String, known: Long?) = if (value.has(name)) value.optLong(name, -1) else known ?: -1
        return Self(id, value.optString("handle"), name.ifEmpty { value.optString("handle") }, if (value.has("avatar")) value.optString("avatar") else before?.avatar.orEmpty(),
            count("following", before?.following), count("followers", before?.followers),
            count("notifications", before?.notifications?.toLong() ?: 0).toInt(), count("messages", before?.messages?.toLong() ?: 0).toInt(), value.opt("protectedPosts") as? Boolean, value.optLong("asked"))
    }

    fun retry() {
        // It stays covered until the proof is in.
        phase = if (self == null) Phase.STARTING else if (undecided) Phase.ASKED else Phase.READY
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
        unnamed = ""
        undecided = false
        welcomed = null
        self = null
    }

    private companion object {
        /** How long the proof may be missing before the reader hears of it, and before they are asked to try again. */
        const val LATE = 5_000L
        const val LONG = 30_000L
    }
}
