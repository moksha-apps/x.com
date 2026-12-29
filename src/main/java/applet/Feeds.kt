package applet

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.FailureCode
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

/** One list from the website, joined from its batches. The website's order is kept. */
@Stable
class Listing(val key: String) {
    var rows by mutableStateOf<List<Entry>>(emptyList())
    /** New posts wait here until the reader asks for them, so the page never shifts by itself. */
    var waiting by mutableStateOf<List<Entry>>(emptyList())
    /** The first answer has arrived, so an empty list is really empty. */
    var known by mutableStateOf(false)
    var more by mutableStateOf(true)
    var loading by mutableStateOf(false)
    /** "", "limit", "changed", "failed" or "stopped". */
    var problem by mutableStateOf("")
    /** The reader pulled to refresh, so new posts may go straight to the top. */
    internal var asked by mutableStateOf(false)
    /** The website could not read the list since the reader asked. */
    internal var refused by mutableStateOf(false)
    internal var ended by mutableStateOf(false)
    /** The website took everything back that it had said was in here, and nothing has taken its place. */
    val withdrawn get() = disputed > 0 && rows.isEmpty() && problem.isNotEmpty()
    val caughtUp get() = key.startsWith("home:") && ended && known && !more && !loading && !asked && !refused &&
        problem.isEmpty() && !apart && waiting.isEmpty() && rows.isNotEmpty() && rows.last().key == site.lastOrNull()?.key
    /** For a Home list, all that the website holds of it now. The [rows] can be from before it started again. */
    internal var site by mutableStateOf(emptyList<Entry>())
    /** For a Home list, the rows that can be brought back. What the website takes away or replaces changes here too. */
    internal var past = emptyList<Entry>()
    /** The website started again too far on to meet the [rows], so nothing it sends can follow them. */
    var apart by mutableStateOf(false)
        internal set
    /** When the website read the top of a Home list as a whole. What has joined it since is newer. */
    internal var read by mutableStateOf<Moment?>(null)
    /** What an earlier run kept of a Home list, until the website has read it. */
    internal var saved by mutableStateOf<Front?>(null)
    /** The row for more replies that was pressed last, until its answer is in. */
    var opening by mutableStateOf("")
    internal var run = ""
    /** When the website's rows last turned out to belong to another list, perhaps. */
    internal var disputed = 0L
    internal var held by mutableStateOf(0)
    internal var newer = 0
}

/** One record the website keeps, such as a profile header. Null until it has been read. */
@Stable
class Info(val key: String) {
    var value by mutableStateOf<JSONObject?>(null)
    /** None of the tries to read it worked. */
    var failed by mutableStateOf(false)
}

/** Whom X shows at one handle, as it described them last at [at]. */
@Stable
class Met {
    var author by mutableStateOf<Author?>(null)
        internal set
    internal var at = 0L
}

/** Reads the website's lists into memory. A list is followed for as long as the applet runs, or until [forget]. */
class Feeds(private val session: Session, private val account: Account) {
    private val listings = HashMap<String, Listing>()
    private val watches = HashMap<String, Job>()
    private val infos = HashMap<String, Info>()
    private val marks = HashMap<String, Mark>()
    private val posts = HashMap<String, Post>()
    private val bonds = HashMap<String, Bond>()
    private val people = HashMap<String, Met>()
    /** The handle each person had last, by their ID. */
    private val handles = HashMap<String, String>()
    private val reading = Semaphore(2)

    /** Lists the reader added a post to, or took one from. The website shows that only once it has read them again. */
    val changed = HashSet<String>()

    /** New Home posts are waiting, for the dot on the Home tab. */
    val waiting: Boolean get() = home.any { it.waiting.isNotEmpty() }
    private val home = androidx.compose.runtime.mutableStateListOf<Listing>()

    fun mark(post: Post): Mark = marks.getOrPut(post.id) { Mark().apply { take(post) } }

    /** A post read since the applet started, whichever list it came from. */
    fun post(id: String): Post? = posts[id]

    /** What every button for this person shows. */
    fun bond(author: Author): Bond = bonds.getOrPut(author.id) { Bond().apply { guess(author) } }

    /** Someone seen since the applet started, so their profile has a face and a name at once. */
    fun person(handle: String): Author? = people[handle.lowercase()]?.author

    /** The same for a page that has to follow what X says of them next. */
    fun met(handle: String): Met = people.getOrPut(handle.lowercase()) { Met() }

    /** People seen since the applet started whose posts X shows to anybody. */
    fun known(): List<Author> = people.values.mapNotNull { it.author }.filter { it.open && !it.locked }

    /** X's answers can be read late or twice, so who may see somebody is what the newest of them says and not the last one read. */
    private fun meet(author: Author, at: Long) {
        val met = met(author.handle)
        val held = met.author
        if (held != null && at < met.at) {
            met.author = held.over(author)
            return
        }
        val handle = author.handle.lowercase()
        // Somebody who took another handle has left the old one, and whoever has it now is somebody else.
        handles.put(author.id, handle)?.takeIf { it != handle }?.let { left -> people[left]?.takeIf { it.author?.id == author.id }?.author = null }
        if (held != null && held.id != author.id) moved(handle, held.id, author.id)
        met.author = author.over(held)
        met.at = at
        bonds[author.id]?.guess(author)
    }

    /** The [handle] is somebody else's now, so what was read of its last owner no longer belongs there. */
    private fun moved(handle: String, from: String, to: String) {
        for (part in listOf("profile", "about", "known", "tabs")) infos["$part:$handle"]?.let { if (it.value?.optJSONObject("author")?.optString("id") != to) it.value = null }
        for (part in OWNED) {
            val listing = listings["$part:$handle"] ?: continue
            val people = listing.rows.mapNotNull { it.post?.author?.id }
            if (from !in people && to in people) continue
            empty(listing)
            listing.known = false
            listing.run = ""
        }
    }

    private fun meet(person: Person) {
        meet(person.author, person.at)
        bond(person.author).take(person)
    }

    fun follow(key: String): Listing = listings.getOrPut(key) {
        Listing(key).also { listing -> if (key.startsWith("home:")) home.add(listing); watches[key] = account.scope.launch { watch(listing) } }
    }

    fun forget(key: String) {
        watches.remove(key)?.cancel()
        listings.remove(key)?.let(home::remove)
    }

    /** A record published with `info(key, …)` on the page. Followed until [drop]. */
    fun info(key: String): Info = infos.getOrPut(key) { Info(key).also { info -> watches["info $key"] = account.scope.launch { watch(info) } } }

    /** How long a list was when its page was last left. A list that was not read to its end has no size. */
    private val sizes = mutableStateMapOf<String, Int>()
    fun size(key: String) = sizes[key]?.toString().orEmpty()
    fun count(key: String, size: Int) { sizes[key] = size }

    fun drop(key: String) {
        watches.remove("info $key")?.cancel()
        infos.remove(key)
    }

    /** The Home list whose first posts are kept for the next start. */
    var front by mutableStateOf("")
    /** The one that is kept now. */
    private var kept = ""

    /** X's page has read this list, and nothing about it is open. Lists that tell of something new have to be asked again. */
    fun whole(key: String) = !key.startsWith("notifications") && listings[key].let { it != null && it.known && it.rows.isNotEmpty() && it.problem.isEmpty() && !it.asked }

    /** What may be kept of it now. Before the website has read it, that is what is left of the last time. */
    fun front(): Front? {
        // Until the website has read the list the reader is on, the one from before stays kept.
        val listing = home.find { it.key == front && it.read != null } ?: home.find { it.key == kept } ?: return null
        kept = listing.key
        val now = listing.read?.let { Front(listing.key, it, listing.site.take(SavedHome.MOST)) } ?: listing.saved ?: return null
        return Front(now.list, now.at, now.rows.filter { row ->
            val people = listOfNotNull(row.post?.author, row.post?.quote?.author).mapNotNull { bonds[it.id] }
            SavedHome.lasting(row) && people.none { it.muting || it.blocking }
        })
    }

    /** Starts a Home list with what an earlier run kept of it. The website's first answer joins it as any later one does. */
    fun start(saved: Lately) {
        for (post in saved.rows.flatMap { listOfNotNull(it.post, it.post?.quote) }) { posts[post.id] = post; mark(post); bond(post.author) }
        kept = saved.list
        follow(saved.list).let { it.rows = saved.rows; it.saved = Front(saved.list, saved.at, saved.rows) }
    }

    /** Waits until the website has read list [key], but not for long. */
    suspend fun settled(key: String) { withTimeoutOrNull(8_000) { snapshotFlow { follow(key).known }.first { it } } }

    fun clear() {
        watches.values.forEach { it.cancel() }
        watches.clear()
        listings.clear()
        infos.clear()
        home.clear()
        marks.clear()
        bonds.clear()
        sizes.clear()
        people.clear()
        handles.clear()
        posts.clear()
        kept = ""
    }

    /** The reader's own new [reply] stands first under the post it answers, until the website reads that page again. */
    fun replied(post: Post, reply: Post) {
        mark(post).replies++
        for (order in Order.entries) {
            val listing = listings[Site.post(post.author.handle, post.id, order).list] ?: continue
            val at = listing.rows.indexOfFirst { it.post?.id == post.id } + 1
            if (at > 0) listing.rows = join(listing.rows.take(at) + Entry(OWN + reply.id, "post", reply, false, false, ""), listing.rows.drop(at))
        }
    }

    /** Shows a Home list as the website has it now. */
    fun show(listing: Listing) {
        if (listing.site.isEmpty()) return
        // Rows further down than the website has read stay, as long as nothing above them changed.
        if (listing.site.indices.any { listing.rows.getOrNull(it)?.key != listing.site[it].key }) listing.rows = listing.site
        listing.waiting = emptyList()
        listing.apart = false
    }

    /** Puts the [Listing.past] rows back. What the website has above them waits. */
    fun restore(listing: Listing) { if (listing.past.isNotEmpty()) keep(listing, listing.past) }

    /** For you has no order, so what the website has now can as well follow the end of what was there. */
    fun carry(listing: Listing) {
        listing.rows = join(listing.rows, listing.site)
        listing.waiting = emptyList()
        listing.apart = false
    }

    /** Leaves [rows] where the reader has them. Of the website's list, what comes before the first row they share waits, and the rest joins at the end. */
    private fun keep(listing: Listing, rows: List<Entry>) {
        val now = listing.site.associateBy { it.key }
        val known = rows.mapTo(HashSet()) { it.key }
        val meet = listing.site.indexOfFirst { it.key in known }
        val kept = rows.map { now[it.key] ?: it }
        listing.apart = meet < 0 && listing.site.isNotEmpty()
        listing.rows = if (meet < 0) kept else join(kept, listing.site.drop(meet))
        listing.waiting = if (meet < 0) listing.site else listing.site.take(meet)
    }

    private suspend fun watch(listing: Listing) = watch("timeline", listing.key, { listing.problem = "failed" }) { state ->
        state.items.singleOrNull()?.let { it.value.optJSONObject("value") }?.let { update(listing, it) }
    }

    private suspend fun watch(info: Info) = watch(info.key, { info.failed = true }) {
        if (info.key.startsWith("profile:") && it.has("author")) {
            Read.fill(it, info.value)
            meet(Read.person(it))
        }
        info.value = it
        info.failed = false
    }

    /**
     * Hands each new value of a record to [take], which keeps what it needs. Followed until the caller is cancelled. The page
     * sends it in parts, whose keys say which value they belong to and how many there are.
     */
    suspend fun watch(key: String, fail: () -> Unit = {}, take: (JSONObject) -> Unit) = watch("info", key, fail) { state ->
        val value = withContext(Dispatchers.Default) {
            val names = state.items.map { it.id.split('/') }
            val whole = names.isNotEmpty() && names.all { it[0] == names[0][0] && it[2].toInt() == names.size }
            if (whole) JSONObject(state.items.joinToString("") { part -> part.value.let { it.optJSONObject("value") ?: it }.getString("text") }) else null
        }
        value?.let(take)
    }

    /**
     * Hands each new state of a feed to [take] until the caller is cancelled. The host ends a private watch whenever the
     * website moves, so each new proof opens it again. One that ends or cannot be opened while the proof holds is tried
     * again for about twenty seconds, and [fail] is told only once none of that helped.
     */
    private suspend fun watch(feed: String, key: String, fail: () -> Unit, take: suspend (FeedState.Rows<JSONObject>) -> Unit) = account.proof.collectLatest { proof ->
        if (proof == 0L) return@collectLatest
        var tries = 0
        var heard = false
        while (true) {
            val began = SystemClock.elapsedRealtime()
            try {
                session.observeObjects(query(feed, key), Bounds(0, ROWS)).use { watch ->
                    watch.states.takeWhile { it !is FeedState.Failed && it !is FeedState.Closed }.collectLatest { state ->
                        if (state is FeedState.Rows) { if (state.items.isNotEmpty()) heard = true; take(state) }
                    }
                }
            } catch (_: ClientFailure) { }
            // Rows alone do not make it sound, since one that breaks after each of them would be opened forever. Neither does
            // time alone, since one that never says anything could then put off the word that it failed for good.
            if (heard && SystemClock.elapsedRealtime() - began > LASTED) tries = 0
            // From here on only a new proof opens it again, and trying again by hand brings one.
            if (++tries == TRIES) { fail(); return@collectLatest }
            delay((500L shl tries.coerceAtMost(4)))
        }
    }

    private suspend fun update(listing: Listing, meta: JSONObject) {
        val disputed = meta.optLong("disputed")
        if (disputed > listing.disputed) { listing.disputed = disputed; empty(listing) }
        val run = meta.getString("run")
        val batches = meta.getInt("batches")
        val newer = meta.getInt("newer")
        val fresh = run != listing.run
        // With new rows, a problem is what is left of an earlier try at the end of the list.
        if (meta.optString("problem").isNotEmpty() && if (fresh) batches == 0 else batches <= listing.held && newer <= listing.newer) listing.refused = true
        // Reading the list again did not work. The rows from before are better than none.
        if (fresh && batches == 0 && listing.rows.isNotEmpty() && meta.optString("problem").isNotEmpty()) {
            listing.asked = false
            // Rows from an earlier run have nothing below them yet, so their end says what went wrong.
            if (!listing.known) listing.problem = meta.optString("problem")
            return
        }
        val held = if (fresh) 0 else listing.held
        val seen = if (fresh) 0 else listing.newer
        val part = listing.key.substringBefore(':')
        if (part == "home") {
            home(listing, "${listing.key}/$run", held until batches, seen until newer, fresh)
            settle(listing, meta, fresh || newer > seen)
            if (batches > 0 && held == 0 || newer > seen) {
                // [front] notices what the reader does with a post only when that has a place already.
                for (post in listing.site.take(SavedHome.MOST).flatMap { listOfNotNull(it.post, it.post?.quote) }) { mark(post); bond(post.author) }
                // Its other rows stay as old as they are, however often a new one joins them.
                if (batches > 0 && held == 0) { listing.read = Moment(); listing.saved = null }
            }
            return
        }
        var below = emptyList<Entry>()
        for (batch in held until batches) for ((old, rows) in read("${listing.key}/$run/$batch").groupBy { it.instead }) {
            val next = swap(below, old, rows)
            val shown = if (fresh) null else swap(listing.rows, old, rows)
            val waits = if (fresh) null else swap(listing.waiting, old, rows)
            if (shown != null) listing.rows = shown
            if (waits != null) listing.waiting = waits
            below = next ?: if (shown == null && waits == null) below + rows else below
        }
        val above = (seen until newer).reversed().flatMap { read("${listing.key}/$run/new$it") }
        val steady = listing.rows.isNotEmpty() && !listing.asked
        when {
            // Notifications have no button for new ones, so they join at the top at once. A new start that meets none of the rows held replaces them.
            part == "notifications" && !fresh -> listing.rows = join(above, join(listing.rows, below))
            fresh && steady && part == "notifications" && below.any { row -> listing.rows.any { it.key == row.key } } -> listing.rows = join(join(above, below), listing.rows)
            // After its own page was shown, the website starts from its saved copy and sends only the older rows that follow it.
            fresh && part == "notifications" && follows(listing.rows, below) -> listing.rows = join(listing.rows, below)
            // The same for lists without a place for waiting rows. The next rows still join at the end.
            fresh && steady && part in KEPT -> Unit
            fresh -> { listing.rows = join(above, below); listing.waiting = emptyList() }
            else -> {
                if (below.isNotEmpty()) listing.rows = grow(listing.rows, below)
                if (above.isNotEmpty() && listing.asked) listing.rows = join(join(above, listing.waiting), listing.rows)
                if (listing.asked) listing.waiting = emptyList() else if (above.isNotEmpty()) listing.waiting = join(above, listing.waiting)
            }
        }
        settle(listing, meta, fresh || above.isNotEmpty())
    }

    /** Nobody can say any more that these rows belong here, so none of them stays, not even to be brought back. */
    private fun empty(listing: Listing) {
        listing.rows = emptyList()
        listing.waiting = emptyList()
        listing.site = emptyList()
        listing.past = emptyList()
        listing.read = null
        listing.saved = null
        listing.apart = false
        listing.loading = false
        listing.asked = false
        listing.opening = ""
    }

    /** What [meta] says is in the list by now. [moved] when it started again or has new rows at its top. */
    private fun settle(listing: Listing, meta: JSONObject, moved: Boolean) {
        val batches = meta.getInt("batches")
        if (moved) listing.asked = false
        listing.run = meta.getString("run")
        listing.held = batches
        listing.newer = meta.getInt("newer")
        listing.more = meta.optBoolean("more")
        listing.ended = meta.opt("ended") == true
        listing.problem = meta.optString("problem")
        listing.known = batches > 0 || listing.problem.isNotEmpty()
    }

    /** Home never moves by itself: the reader keeps their place, and [show] brings what is new. Nothing changes before all of it is read. */
    private suspend fun home(listing: Listing, path: String, batches: IntRange, news: IntRange, fresh: Boolean) {
        val pages = batches.map { read("$path/$it") }
        val above = news.reversed().flatMap { read("$path/new$it") }
        var site = if (fresh) emptyList() else listing.site
        var rows = listing.rows
        var added = emptyList<Entry>()
        for (page in pages) for ((old, next) in page.groupBy { it.instead }) {
            val held = swap(site, old, next)
            listing.past = swap(listing.past, old, next) ?: listing.past
            val shown = swap(rows, old, next)
            if (shown != null) rows = shown
            if (held != null) site = held else if (shown == null) { site = join(site, next); added = added + next }
        }
        listing.site = join(above, site)
        when {
            rows.isEmpty() -> { listing.rows = listing.site; listing.waiting = emptyList() }
            fresh || listing.apart -> keep(listing, rows)
            else -> {
                listing.rows = join(rows, added)
                val known = rows.mapTo(HashSet()) { it.key }
                listing.waiting = listing.site.takeWhile { it.key !in known }
            }
        }
    }

    private suspend fun read(key: String): List<Entry> = reading.withPermit {
        val rows = withTimeoutOrNull(5_000) {
            session.observeObjects(query("batch", key), Bounds(0, ROWS)).use { watch ->
                val state = watch.states.first { it is FeedState.Failed || it is FeedState.Closed || it is FeedState.Rows && it.complete && it.items.size == it.total }
                (state as? FeedState.Rows)?.let { found -> withContext(Dispatchers.Default) { Read.rows(found.items.map { it.id to it.value }) } }
            }
        } ?: throw ClientFailure(FailureCode.unavailable)
        for (row in rows) for (post in listOfNotNull(row.post, row.post?.quote)) {
            posts[post.id] = post
            mark(post).take(post)
            meet(post.author, post.asked)
        }
        for (row in rows) row.person?.let(::meet)
        rows
    }

    /** X sent [rows] in place of what it sent before as [old]. Null when that is not among [held]. */
    private fun swap(held: List<Entry>, old: String, rows: List<Entry>): List<Entry>? {
        val at = if (old.isEmpty()) -1 else held.indexOfFirst { it.key == old || it.group == old }
        return if (at < 0) null else held.take(at) + rows + held.drop(at).filter { it.key != old && it.group != old }
    }

    private fun follows(held: List<Entry>, rows: List<Entry>): Boolean {
        val last = held.lastOrNull()?.data?.optLong("at") ?: return false
        return (rows.firstOrNull()?.data?.optLong("at") ?: return false) < last
    }

    /** More replies of a conversation take the place of the row that offered them. Everything else joins at the end. */
    private fun grow(rows: List<Entry>, below: List<Entry>): List<Entry> {
        val offer = rows.indexOfFirst { it.kind == "more" && it.group == below[0].group }
        return if (offer < 0) join(rows, below) else join(join(rows.take(offer), below), rows.drop(offer + 1))
    }

    private companion object {
        /** The most rows a feed holds. */
        const val ROWS = 150
        const val TRIES = 6
        /** How long a watch must have run to count as a sound one, in milliseconds. */
        const val LASTED = 10_000L
        /** The lists of one person, which are named by their handle. */
        val OWNED = listOf("posts", "replies", "media", "reposts", "verified", "known", "followers", "following", "affiliates")
        val KEPT = setOf("search", "explore", "story", "list", "lists", "members", "subscribers", "community", "communities", "blocked", "muted")
    }

    private fun query(feed: String, key: String) = Query(PRIMARY, feed, mapOf("feedKey" to key), "account", emptyList(), "private")

    /** The website can send the same place in the list twice. The first one stays where it is. */
    private fun join(first: List<Entry>, second: List<Entry>): List<Entry> {
        val keys = HashSet<String>()
        return (first + second).filter { keys.add(it.key) }
    }
}
