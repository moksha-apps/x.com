package applet

import android.os.SystemClock
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import computer.nirvana.moksha.sdk.BrowserLane

/** A page of X that loads fast and holds no list. */
private const val LIGHT = "/settings"
/** From how many steps on going back is slower than opening the place once more. */
private const val FAR = 2
/** How long X gets to answer for a page it was brought back to. */
private const val ANSWER = 1_500L
/** X asks who has a profile as it goes there. Without an answer by then it had one already. */
private const val WHOSE = 2_500L
/** The pages of one profile, by its handle. */
private val profile = Regex("/(\\w{1,15})(?:/(?:with_replies|media|reposts))?")

/** What came of opening the real website. GONE means X showed something else, or not the post that was asked for, and OTHER that the page is somebody else's. */
enum class Shown { YES, NO, GONE, OTHER }

/**
 * The hidden website, which can be in one place at a time.
 *
 * A screen says where it wants the page with [want] and does not wait. An action borrows the page with [at],
 * and the page then returns to where the screen wants it. One lock keeps moves and actions from crossing.
 */
class WebPage(private val session: Session, private val account: Account, private val life: CoroutineScope, private val links: Flow<Boolean>) {
    lateinit var actions: Actions
    private val lane = BrowserLane()

    /** Counts the times the reader was given the website itself. What was put into its forms before may be something else by now. */
    var visits by mutableIntStateOf(0)
        private set

    private suspend inline fun <T> alone(
        priority: BrowserLane.Priority = BrowserLane.Priority.VISIBLE, work: () -> T
    ): T = lane.withLock(priority) { work() }

    private data class Demand(val place: Place, val read: Boolean)
    private val demand = MutableStateFlow(Demand(Site.forYou, false))
    private val target get() = demand.value.place
    private var tab = ""
    /** The website's own back entries, oldest first. */
    private val trail = ArrayDeque(listOf(Site.forYou.path))
    /** The profile X was sent to last, and when it set out for it. Another page of the same profile belongs to that visit. */
    private var whose = ""
    private var since = 0L
    /** The same moment on the clock that nobody can set. */
    private var went = 0L

    private val linked = MutableStateFlow(true)
    /**
     * Without a connection X's page can't be loaded again. The one that stands there still proves who is signed in, and
     * with it what was read stays readable. So it is left alone until the phone is connected.
     */
    val cut get() = !linked.value && account.here

    fun start() {
        life.launch { links.collect { linked.value = it } }
        life.launch {
            combine(demand, account.proof.map { it != 0L }.distinctUntilChanged(), linked) { next, proven, _ ->
                next.takeIf { proven && !it.read }
            }.collectLatest { next ->
                if (next != null) alone {
                    if (demand.value == next && account.proof.value != 0L && !account.visiting) go(next.place)
                }
            }
        }
    }

    /** With [read] the rows of [place] are in already. Every move ends the proof, so X's page stays where it is until something there is asked for. */
    fun withdraw() { demand.value = demand.value.copy(read = true) }

    /** A recipient lookup need not navigate back to history when the verified list is already complete. */
    internal fun keepHistory(place: Place) {
        if (place == target && (place == Site.likes || place == Site.bookmarks) && account.open) withdraw()
    }

    fun want(place: Place, read: Boolean = false) {
        if (place != target) reread = false
        demand.value = Demand(place, read)
    }

    /** The open place was read again because an answer had been thrown away. Once is enough, so this never goes round. */
    private var reread = false

    /** The page threw an answer away that it could not give to anybody. X does not send it twice, so the place is read again. */
    fun missed() {
        life.launch {
            alone {
                if (demand.value.read || reread || cut || account.visiting || !account.open || actions.revision("selectTab", "missed page") != "1") return@launch
                reread = true
                if (renew()) go(target)
            }
        }
    }

    /** Somebody else is signed in, so nothing that the last person opened is gone to any more. */
    fun forget() { want(Site.forYou); handed = null; afresh = true }
    /** The document was read for the last person, so it is loaded again before anything is read for this one. */
    private var afresh = false

    /** X was loaded from the start, and nobody has asked yet whether something came before the page named its reader. */
    private var young = true

    /** The website was not where it should be, so its tab is asked for again. */
    fun doubt() { tab = "" }

    /**
     * Reads [place] again from the start, after a failure or a change. X writes a page that is loaded directly into its
     * document, where no reply can be read. So a light page is loaded, which clears what X kept, and X moves on from there.
     * [still] is asked when the website is free. Once begun it is brought to its end, so X is never left halfway.
     */
    suspend fun again(place: Place, still: () -> Boolean = { true }) = alone(BrowserLane.Priority.INTERACTION) { still() && withContext(NonCancellable) { renew() && go(place) } }

    private suspend fun renew(): Boolean {
        if (cut) return false
        account.moving = true
        afresh = try { !recover(LIGHT) } finally { account.moving = false }
        // X hears of a move only once it has drawn itself, as the account proof shows.
        return !afresh && account.prove()
    }

    /** Loads X from the start, for a page that never arrived. The account is proven once it does. */
    fun reload() { life.launch { alone { if (!cut) recover(Site.forYou.path) } } }

    /** Runs [work] with the website at [place]. Null when it could not be brought there, or [still] says nobody waits for it any more. */
    suspend fun <T> at(place: Place, still: () -> Boolean = { true }, work: suspend () -> T): T? {
        val owner = account.self?.id
        // Others had their turn first, so this asks again before it moves anything, and once more on arrival.
        return alone(BrowserLane.Priority.INTERACTION) { if (owner != null && owner != account.self?.id || !still()) null else visit(place) { if (still()) work() else null } }
    }

    /** Runs [work] only if the website stands at [place] already. For tidying up, which is never worth a move. */
    suspend fun here(place: Place, work: suspend () -> Unit) {
        val owner = account.self?.id ?: return
        alone { if (owner == account.self?.id && account.proof.value != 0L && !account.visiting && trail.last() == place.path) work() }
    }

    private suspend fun <T> visit(place: Place, work: suspend () -> T): T? {
        return try {
            val there = go(place)
            // The account can have changed while this waited or on the way.
            currentCoroutineContext().ensureActive()
            if (there) work() else null
        } finally {
            val restore = demand.value
            if (restore.place != place && !restore.read) life.launch {
                alone {
                    if (restore == demand.value && !account.visiting && account.proof.value != 0L) go(restore.place)
                }
            }
        }
    }

    private suspend fun go(place: Place): Boolean = withContext(NonCancellable) {
        if (cut && trail.last() != place.path || afresh && !renew()) return@withContext false
        val moved = trail.last() == place.path || move(place.path)
        if (!moved || !account.prove()) return@withContext false
        if (young) {
            young = false
            // What came too early was thrown away, and X does not send it twice. One more load reads it for whoever is proven now.
            if (actions.revision("selectTab", "missed page") == "1") {
                if (cut) young = true
                if (!renew()) return@withContext false
                young = false
                if (trail.last() != place.path && !move(place.path) || !account.prove()) return@withContext false
            }
        }
        // Home's lists share one address, so the website's own tab chooses between them.
        if (place.path == "/home") place.list.isEmpty() || choose(place.list) else !place.shared || actions.selectTab(place.list)
    }

    /** The website remembers its tab, so it is asked only after a new page or another list. */
    private suspend fun choose(list: String): Boolean {
        if (tab == list) return true
        tab = if (actions.selectTab(list)) list else ""
        return tab == list
    }

    private fun leave(path: String) {
        val next = profile.matchEntire(path)?.groupValues?.get(1)?.lowercase().orEmpty()
        if (next != whose || next.isEmpty()) { since = System.currentTimeMillis(); went = SystemClock.elapsedRealtime() }
        whose = next
    }

    private suspend fun move(path: String): Boolean {
        account.moving = true
        try {
            // Each step back is a move of its own, so a place far back is opened anew.
            if (trail.lastIndexOf(path) in 0..trail.lastIndex - FAR) { leave(path); if (session.openPath(PRIMARY, path)) { trail.addLast(path); return true } }
            while (trail.size > 1 && path in trail && trail.last() != path) {
                trail.removeLast()
                leave(trail.last())
                if (!session.openPath(PRIMARY, trail.last(), back = true)) return restart(path)
            }
            if (trail.last() == path) return true
            leave(path)
            if (!session.openPath(PRIMARY, path)) return restart(path)
            trail.addLast(path)
            return true
        } catch (_: ClientFailure) {
            return restart(path)
        } finally {
            account.moving = false
        }
    }

    /**
     * The website ignored the move. A list loaded directly sends no reply to read, so X starts from a light page and moves
     * on from there. Home is the exception, since X asks for its lists after any load.
     */
    private suspend fun restart(path: String): Boolean {
        if (path != "/home" && path != LIGHT) {
            // X hears of a move only once it has drawn itself, as the account proof shows.
            if (!recover(LIGHT) || !account.prove()) return false
            leave(path)
            if (try { session.openPath(PRIMARY, path) } catch (_: ClientFailure) { false }) { trail.addLast(path); return true }
        }
        return recover(path)
    }

    /** Loads the address from the start. The website's back entries are then unknown. */
    private suspend fun recover(path: String): Boolean {
        young = true
        tab = ""
        trail.clear()
        trail.addLast(path)
        whose = ""
        leave(path)
        account.lost()
        return try { session.loadPath(PRIMARY, path) } catch (_: ClientFailure) { false }
    }

    /** Shows the real website at [place] to [owner] until they close it. With a [handoff] they change something there. */
    suspend fun reveal(owner: String?, place: Place, title: String, palette: Palette, handoff: Handoff? = null): Shown {
        return alone(BrowserLane.Priority.INTERACTION) { if (owner == account.self?.id) show(owner, place, title, palette, handoff) else Shown.NO }
    }

    private suspend fun show(owner: String?, place: Place, title: String, palette: Palette, handoff: Handoff?): Shown {
        if (cut || handoff?.prepare != null && (owner == null || handoff.loose)) return Shown.NO
        // Without a proof X may have gone elsewhere by itself, so where it was last brought says nothing.
        if ((account.here || account.phase == Phase.ASKED) && account.proof.value == 0L) lost()
        if (place.path != trail.last() && !move(place.path)) return Shown.NO
        if (handoff?.until == 0L) handoff.until = went + WHOSE
        // A list is read below such a leftover just as well, but nobody can see it there.
        if (actions.revision("selectTab", "shell page") == "1") {
            account.moving = true
            val clean = try { recover(place.path) } finally { account.moving = false }
            if (!clean) return Shown.NO
        }
        // The move ended the proof. What opens next is the account's own page, so it has to be theirs still.
        if (owner != null) {
            if (!account.still(owner)) return Shown.NO
            var found = opened(place, handoff)
            if (found < 0) return Shown.OTHER
            if (found == 0 && left(handoff) > 0) {
                // The website left this address by itself, or never went there. It is loaded once more before anybody is told.
                account.moving = true
                try { recover(place.path) } finally { account.moving = false }
                if (!account.still(owner)) return Shown.NO
                found = opened(place, handoff)
                if (found < 0) return Shown.OTHER
            }
            // Whoever is told to press something needs the very post in front of them.
            if (found < if (handoff == null || handoff.loose) 1 else 2) { lost(); return Shown.GONE }
            // Asking took a while. The person, the document and the place all have to be the same right before it shows.
            if (!account.still(owner)) return Shown.NO
            val proof = account.proof.value
            val now = looked(place, handoff)
            if (proof == 0L || account.proof.value != proof || account.self?.id != owner) return Shown.NO
            if (now < 0) return Shown.OTHER
            if (now < found) { lost(); return Shown.GONE }
            if (handoff?.prepare != null) {
                // The transfer runs once and never opens a less specific page on failure.
                if (now != 2 || !handoff.prepare.invoke()) return Shown.GONE
                if (!account.open || account.proof.value != proof || account.self?.id != owner) return Shown.NO
            }
        }
        visits++
        handed = Handed(visits, owner, place, handoff)
        account.visiting = true
        val shown = try { session.showWebsite(PRIMARY, WebsiteSheet(title, handoff?.todo ?: Site.note(place), palette.page.argb(), palette.accent.argb())) }
            catch (_: ClientFailure) { false }
        account.visiting = shown
        if (!shown) handed = null
        return if (shown) Shown.YES else Shown.NO
    }

    /** How the page answers for [place] after X's redirects: 0 elsewhere, 1 there without its post or person, 2 as asked, and -1 for somebody else's page. */
    private suspend fun opened(place: Place, handoff: Handoff?): Int {
        var found = 0
        for (turn in 0 until 32) {
            found = looked(place, handoff)
            // X may still be on its way for a while, and draws a post some time after its address.
            if (found == 2 || found < 0 || found == 1 && handoff?.loose != false || found == 0 && turn >= if (handoff?.person == true) 4 else 12) break
            val left = left(handoff)
            if (left <= 0) break
            delay(minOf(250, left))
        }
        return found
    }

    /** How long the page may still take to name its person, over all visits for the same press. Other pages have no such limit. */
    private fun left(handoff: Handoff?) = if (handoff?.person == true) handoff.until - SystemClock.elapsedRealtime() else Long.MAX_VALUE

    private suspend fun looked(place: Place, handoff: Handoff?) = actions.revision("selectTab", "opened ${place.path}${handoff?.about.orEmpty()}${if (handoff?.person == true) "&since=$since" else ""}").toIntOrNull() ?: 0

    /** X went somewhere by itself, as it does once a post is sent. Call this inside [at]. */
    fun lost() {
        tab = ""
        trail.clear()
        trail.addLast("")
        leave("")
    }

    private class Handed(val visit: Int, val owner: String?, val place: Place, val handoff: Handoff?)
    private var handed: Handed? = null
    /** The website that is open was not opened here for the person, or it stands where accounts are signed in, switched and left. */
    val risky get() = handed.let { it?.owner == null || it.place.path == Site.accounts.path || it.place.path == "/logout" || it.place.path == "/login" || it.place.path.startsWith("/i/flow") }

    /**
     * The reader may have gone anywhere on the website and may have become somebody else there. So X first goes to an address
     * that names nobody, and only there the account is proven. For the same person the page then goes past the place of a
     * change once more, since only X's own answer says how it stands now, and back to where the screen wants it. For
     * another person nothing of this visit is followed, and the applet starts at their Home.
     */
    fun returned() {
        val back = handed.also { handed = null }
        life.launch {
            val same = alone(BrowserLane.Priority.INTERACTION) {
                lost()
                // Nothing is proven where the reader left X's page. It is asked again to leave there for as long as they are willing to wait. See [Account.stuck].
                val neutral = try {
                    var left = move(LIGHT)
                    while (!left && (account.here || account.phase == Phase.ASKED) && !account.away) { delay(500); left = move(LIGHT) }
                    left
                } finally { account.back() }
                if (!neutral) { account.stuck(); return@alone false }
                if (account.phase == Phase.STUCK) account.retry()
                // What the person does next about their visit still waits for it, so one slow answer does not end that.
                withTimeoutOrNull(10_000) { while (!account.prove() && !account.open && !account.visiting) delay(100) }
                if (!account.open) return@alone false
                val same = back != null && back.owner == account.self?.id
                if (same && back?.handoff != null && back.handoff.prepare == null && go(back.place)) delay(ANSWER)
                go(target)
                same
            }
            if (same && back?.visit == visits && account.open && back.owner == account.self?.id) back.handoff?.after?.invoke()
        }
    }
}
