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
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import computer.nirvana.moksha.sdk.BatchReader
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
    /** The ID of the person X read it for, if it is one person's. */
    internal var owner = ""
    /** Counts how often its rows were taken away because the handle changed hands, so an answer still being read does not bring them back. */
    internal var turn = 0
    /** What the website said of it last. */
    internal var meta: JSONObject? = null
}

/** One record the website keeps, such as a profile header. Null until it has been read. */
@Stable
class Info(val key: String) {
    var value by mutableStateOf<JSONObject?>(null)
    /** None of the tries to read it worked. */
    var failed by mutableStateOf(false)
}

/** Who has one handle, as the newest answer that spoke of it said. The ID is empty when that answer found nobody there. */
@Stable
private class Claim {
    var id by mutableStateOf("")
    var at by mutableStateOf(-1L)
}

/** Reads the website's lists into memory. A list is followed for as long as the applet runs, or until [forget]. */
class Feeds(private val session: Session, private val account: Account) {
    private val listings = HashMap<String, Listing>()
    private val watches = HashMap<String, Job>()
    private val infos = HashMap<String, Info>()
    private val profiles = LinkedHashMap<String, ProfilePreview>()
    private val marks = HashMap<String, Mark>()
    private val bonds = HashMap<String, Bond>()
    private val claims = HashMap<String, Claim>()
    private val reading = BatchReader(session, parallelism = 2, rows = ROWS, timeoutMs = 5_000)

    /** Lists the reader added a post to, or took one from. The website shows that only once it has read them again. */
    val changed = HashSet<String>()

    /** A confirmed removal can leave its history immediately. X supplies ordering and membership on the next visit. */
    fun changed(place: Place, id: String, on: Boolean) {
        changed += place.list
        if (!on) listings[place.list]?.let { list -> list.rows = list.rows.filterNot { it.post?.id == id } }
    }

    /** New Home posts are waiting, for the dot on the Home tab. */
    val waiting: Boolean get() = home.any { it.waiting.isNotEmpty() }
    private val home = androidx.compose.runtime.mutableStateListOf<Listing>()

    fun mark(post: Post): Mark = marks.getOrPut(post.id) { Mark().apply { take(post) } }

    /** A post read since the applet started, whichever list it came from. */
    fun post(id: String): Post? = marks[id]?.post

    /** All that is known of this person now. Everything that asks about them shares it. */
    fun bond(author: Author): Bond = (if (author.id.isEmpty()) Bond("") else bonds.getOrPut(author.id) { Bond(author.id) }).apply { draw(author) }

    /** Only the people they approve can read this person. Whoever asks hears of nothing else that changes about them. */
    fun shut(id: String): Boolean = bonds.getOrPut(id) { Bond(id) }.shut == true

    /** Who has this handle now. Null when X has not said, or when whoever had it left. */
    fun owner(handle: String): Bond? {
        val name = handle.lowercase()
        return bonds[claim(name).id]?.takeIf { it.handle == name }
    }

    /**
     * The person with this [id] is not the one with this [handle]: somebody else has it by the newest word of X, or this
     * person has another one. What X has not spoken of is no contradiction.
     */
    fun clash(id: String, handle: String): Boolean {
        if (id.isEmpty()) return false
        val name = handle.lowercase()
        val has = bonds.getOrPut(id) { Bond(id) }.handle
        return claim(name).id.let { it.isNotEmpty() && it != id } || has.isNotEmpty() && has != name
    }

    /** The handle to look for this person under: the one they have now, or the one they came with if X has not said more. */
    fun handle(id: String, came: String): String {
        val now = bonds[id]?.handle.orEmpty()
        return if (now.isEmpty() || came.equals(now, true)) came else bonds[id]?.author?.handle?.takeIf { it.equals(now, true) } ?: now
    }

    private fun claim(name: String) = claims.getOrPut(name) { Claim() }

    /** Whether this is the reader, by the [id] where it is known. A typed name has none, and then whoever X last said has the [handle] counts. */
    fun own(handle: String, id: String = ""): Boolean {
        val self = account.self ?: return false
        return if (id.isNotEmpty()) id == self.id else !clash(self.id, handle) && (handle.equals(self.handle, true) || owner(handle)?.id == self.id)
    }

    /** Someone seen since the applet started, so their profile has a face and a name at once. */
    fun person(handle: String): Author? = owner(handle)?.author

    /** An interrupted follow names only the account ID. A reassigned handle cannot identify it. */
    fun personById(id: String): Author? = bonds[id]?.author?.takeIf {
        it.id == id && Site.profileName(it.handle) && owner(it.handle)?.id == id
    }

    /** Everybody seen since the applet started. */
    fun met(): List<Author> = bonds.values.mapNotNull { it.author }

    /** X shows their posts to anybody, nothing keeps them and the reader apart, and they have this handle now. */
    fun offers(author: Author): Boolean = bonds[author.id].let { it != null && it.shut == false && !it.apart && owner(author.handle) === it }

    /** Anybody can read all of the [post], also what it quotes, by what is known of its authors now. Whatever X did not say counts as no. */
    fun public(post: Post): Boolean = free(post) && bonds[post.author.id]?.shut == false && post.quote.let { it == null || it.bare || public(it) }

    /** This copy came as one that anybody may read, and the newest answer about the post does not take that back. */
    private fun free(post: Post) = post.free && marks[post.id]?.free != false

    /** Whether the [files] of the [post] itself may leave the applet, by the newest that X said of the post and its authors. */
    fun lends(post: Post, files: Set<String>): Boolean = public(post) && (marks[post.id]?.takeIf { it.post != null }?.files ?: post.own()).containsAll(files)

    /** The same for a drawing of the whole [post]. Each picture in it goes by the post that it belongs to. */
    fun lends(post: Post): Boolean = lends(post, post.own()) && post.quote.let { it == null || it.bare || lends(it, it.own()) }

    /**
     * The [post] may show to whoever holds the phone. It is public, and nothing between the reader and its authors speaks
     * against it. A post that came as a public one vouches for itself. Any other needs X's word that neither blocks the other.
     */
    fun open(post: Post): Boolean {
        val bond = bonds[post.author.id] ?: return false
        return free(post) && bond.shut == false && !bond.apart && (post.author.word.shut == false || bond.free) && post.quote.let { it == null || it.bare || open(it) }
    }

    /** Whether X last said that the person with this [id] blocks the reader, or the other way round. */
    fun apart(id: String) = bonds[id]?.apart == true

    /** Whether anything speaks against taking the post with this [id] into a thread that is saved. */
    fun closed(id: String) = post(id)?.let(::public) != true

    /**
     * Whether the words of the [post] may be stored. Neither its author nor the post itself may be closed to anybody by the
     * newest that X said. One that X has not told of since the applet started has only itself to say so.
     */
    fun keeps(post: Post): Boolean = post.author.word.shut == false && marks[post.id]?.free != false && bonds[post.author.id].let { it == null || it.shut == false }

    /** Takes a post as X answered it, for everything that shows it or asks what may be done with it. */
    fun take(post: Post) {
        for (each in listOfNotNull(post, post.quote)) mark(each).hear(each)
        meet(post)
    }

    /** Takes what a post says of its author and of whom it quotes. Nothing may draw a post before that. */
    fun meet(post: Post) { meet(post.author, post.asked); post.quote?.let(::meet) }

    /** Takes what one answer says of somebody, by when X was [asked] for it unless the answer itself knows. */
    fun meet(author: Author, asked: Long = 0L) {
        val at = if (author.word.at > 0) author.word.at else asked
        if (author.id.isEmpty()) return
        val bond = bonds.getOrPut(author.id) { Bond(author.id) }
        settle(author.handle, bond.handle) {
            if (author.handle.isNotEmpty()) claim(author.handle.lowercase(), author.id, at)
            bond.take(author, at)
        }
    }

    /** What X says of who may read the reader is kept where it is for anybody else. */
    internal fun meet(self: Self) { if (self.asked > 0) bonds.getOrPut(self.id) { Bond(self.id) }.take(Word(shut = self.protectedPosts, at = self.asked), self.asked) }

    /** The reader, with what is known now of who may read them. */
    fun self(): Self? = account.self?.let { it.copy(protectedPosts = bonds[it.id]?.shut) }

    /** Takes what a record or a row says of the people it names. */
    private fun hear(json: JSONObject) {
        for (name in listOf("author", "owner")) json.optJSONObject(name)?.takeIf { it.has("asked") }?.let { meet(Read.author(it)) }
        json.optJSONArray("people")?.let { list -> for (at in 0 until list.length()) list.optJSONObject(at)?.takeIf { it.has("asked") }?.let { meet(Read.author(it)) } }
    }

    /** X said at [at] that the person with this ID has the [handle], or with no ID that nobody has. */
    private fun bind(handle: String, id: String, at: Long) = settle(handle, bonds[id]?.handle.orEmpty()) {
        claim(handle.lowercase(), id, at)
        if (id.isNotEmpty()) bonds.getOrPut(id) { Bond(id) }.bind(handle, at)
    }

    private fun claim(name: String, id: String, at: Long) = claim(name).let { if (at >= it.at) { it.id = id; it.at = at } }

    /** Does what may give these handles to somebody else. What was read of the last owner then no longer belongs there. */
    private fun settle(vararg handles: String, change: () -> Unit) {
        val before = handles.filter { it.isNotEmpty() }.map { it.lowercase() }.distinct().map { it to owner(it)?.id }
        change()
        for ((handle, id) in before) if (owner(handle)?.id != id) moved(handle)
    }

    /** The [handle] is somebody else's now, or nobody's. Only what X read of its owner now stays. */
    private fun moved(handle: String) {
        profiles.remove(handle)
        for (part in FACTS) infos["$part:$handle"]?.let { info -> if (info.value?.let { fits(handle, it) } == false) info.value = null }
        for (part in OWNED) {
            val listing = listings["$part:$handle"] ?: continue
            if (listing.owner.isNotEmpty() && listing.owner == owner(handle)?.id) continue
            vacate(listing)
            // The website may have said whose list it is before anything else told of the change.
            val meta = listing.meta ?: continue
            if (meta.optString("owner").let { it.isNotEmpty() && it == owner(handle)?.id }) account.scope.launch { update(listing, meta) }
        }
    }

    private fun vacate(listing: Listing) {
        empty(listing)
        listing.known = false
        listing.run = ""
        listing.owner = ""
        listing.turn++
    }

    /** Whether something the website keeps under this [handle] is about whoever has it now. */
    private fun fits(handle: String, value: JSONObject): Boolean {
        val id = value.optJSONObject("author")?.optString("id") ?: value.optString("owner")
        return if (id.isEmpty()) claim(handle).let { it.id.isEmpty() && (it.at < 0 || value.has("state")) } else id == owner(handle)?.id
    }

    /** The handle in the name of one person's list or record. Null for any other. */
    private fun named(key: String, parts: List<String>) = key.substringAfterLast(':').takeIf { it.isNotEmpty() && key.substringBeforeLast(':', "") in parts && key !in COMMON }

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

    /** Stop watching the profile. Keep only public display text and artwork for a quick return. */
    internal fun closeProfile(handle: String) {
        val key = "profile:$handle"
        val seen = infos[key]?.value
        drop(key)
        if (seen == null || !account.open || !fits(handle, seen) || own(handle)) return
        val who = owner(handle) ?: return
        if (!who.clear) return
        val profile = Profile(seen)
        val person = profile.person ?: return
        if (person.author.id != who.id || !profile.whole || System.currentTimeMillis() - person.at !in 0..60_000L) return
        profiles.remove(handle)
        profiles[handle] = ProfilePreview(who.id, profile.banner, person.brief.text, SystemClock.elapsedRealtime())
        if (profiles.size > 6) profiles.remove(profiles.keys.first())
    }

    /** Neither a typed handle nor a different owner may pick up an earlier profile's details. */
    internal fun recentProfile(handle: String, id: String): ProfilePreview? {
        val preview = profiles[handle] ?: return null
        if (!account.open || id.isEmpty() || preview.id != id || own(handle, id) ||
            owner(handle)?.let { it.id == id && it.clear } != true || SystemClock.elapsedRealtime() - preview.at !in 0..30_000L) return null
        return preview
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
            row.post?.let { SavedHome.lasting(row) && open(it) } == true
        })
    }

    /** Starts a Home list with what an earlier run kept of it. The website's first answer joins it as any later one does. */
    fun start(saved: Lately) {
        for (row in saved.rows) row.post?.let(::take)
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
        profiles.clear()
        home.clear()
        marks.clear()
        bonds.clear()
        sizes.clear()
        claims.clear()
        changed.clear()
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
        val handle = named(info.key, FACTS)
        if (info.key.startsWith("profile:")) {
            if (it.has("author")) {
                Read.fill(it, info.value)
                meet(Read.person(it).author)
            } else if (it.has("state") && handle != null) bind(handle, "", it.optLong("at"))
        }
        else {
            hear(it)
            if (handle != null) it.optString("owner").takeIf { id -> id.isNotEmpty() }?.let { id -> bind(handle, id, it.optLong("ownerAt")) }
        }
        // An answer of X's can come late, when somebody else has the handle.
        if (handle == null || fits(handle, it)) info.value = it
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

    /**
     * X can answer for somebody's lists without a word of whose they are. They are the lists of whoever has the handle, if X
     * was asked after it last said who that is. Later word of somebody else takes them away again.
     */
    private fun heir(listing: Listing, handle: String, meta: JSONObject): String {
        val id = owner(handle)?.id.orEmpty()
        return id.takeIf { listing.key.startsWith("lists:") && (meta.optLong("asked") >= claim(handle).at || listing.owner == id && listing.run == meta.optString("run")) }.orEmpty()
    }

    private suspend fun update(listing: Listing, meta: JSONObject) {
        val handle = named(listing.key, OWNED)
        if (handle != null) {
            listing.meta = meta
            val id = meta.optString("owner").ifEmpty { heir(listing, handle, meta) }
            if (meta.optString("owner").isNotEmpty()) bind(handle, id, meta.optLong("ownerAt"))
            // A list that nobody vouches for is taken only while X has said nothing at all of who has the handle.
            if (if (id.isEmpty()) claim(handle).at >= 0 else owner(handle)?.id != id) return
            if (listing.owner != id && listing.known) vacate(listing)
            listing.owner = id
        }
        val turn = listing.turn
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
        val proof = account.proof.value
        if (proof == 0L || batches < held || newer < seen) return
        val path = "${listing.key}/$run"
        val keys = (held until batches).asSequence().map { "$path/$it" } +
            (seen until newer).reversed().asSequence().map { "$path/new$it" }
        fun current() = proof == account.proof.value && listing.turn == turn
        val decoded = reading.read(keys.map { query("batch", it) }, ::current) { items ->
            Read.rows(items.map { it.id to it.value })
        } ?: return
        // Apply author and post evidence in site order, never decoder completion order.
        for (page in decoded) for (row in page) {
            if (!current()) return
            row.post?.let(::take)
            row.person?.let { meet(it.author) }
            row.data?.let(::hear)
            row.people.forEach(::meet)
            row.posts.forEach(::take)
        }
        if (!current()) return
        val pages = decoded.take(batches - held)
        val above = decoded.drop(batches - held).flatten()
        if (part == "home") {
            home(listing, pages, above, fresh)
            settle(listing, meta, fresh || newer > seen)
            if (batches > 0 && held == 0 || newer > seen) {
                // [front] notices what the reader does with a post only when that has a place already.
                for (post in listing.site.take(SavedHome.MOST).flatMap { listOfNotNull(it.post, it.post?.quote) }) mark(post)
                // Its other rows stay as old as they are, however often a new one joins them.
                if (batches > 0 && held == 0) { listing.read = Moment(); listing.saved = null }
            }
            return
        }
        var below = emptyList<Entry>()
        for (batch in pages) for ((old, rows) in batch.groupBy { it.instead }) {
            if (listing.turn != turn) return
            val next = swap(below, old, rows)
            val shown = if (fresh) null else swap(listing.rows, old, rows)
            val waits = if (fresh) null else swap(listing.waiting, old, rows)
            if (shown != null) listing.rows = shown
            if (waits != null) listing.waiting = waits
            below = next ?: if (shown == null && waits == null) below + rows else below
        }
        if (listing.turn != turn) return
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
    private fun home(listing: Listing, pages: List<List<Entry>>, above: List<Entry>, fresh: Boolean) {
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
        val OWNED = listOf("posts", "replies", "media", "reposts", "verified", "known", "followers", "following", "affiliates", "lists", "lists:on")
        /** What the website keeps of one person, also by their handle. */
        val FACTS = listOf("profile", "about", "known", "tabs")
        /** Lists of lists that belong to nobody. */
        val COMMON = setOf("lists:on", "lists:discover")
        val KEPT = setOf("search", "explore", "story", "list", "lists", "members", "subscribers", "community", "communities", "blocked", "muted")
    }

    private fun query(feed: String, key: String) = Query(PRIMARY, feed, mapOf("feedKey" to key), "account", emptyList(), "private")

    /** The website can send the same place in the list twice. The first one stays where it is. */
    private fun join(first: List<Entry>, second: List<Entry>): List<Entry> {
        val keys = HashSet<String>()
        return (first + second).filter { keys.add(it.key) }
    }
}
