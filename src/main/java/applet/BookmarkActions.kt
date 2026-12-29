package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import androidx.compose.runtime.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the reader wants for one post and how far it has come. It is stored before anything is sent, so an
 * interrupted one is offered again and never finished in silence. [seen] is the local revision it was chosen on.
 * [onX] is set once X has done its half. [at] is the day an undone removal puts back.
 */
class Choice(val snapshot: JSONObject, val folders: List<String>, val note: String, val seen: Long?, val remove: Boolean = false, val onX: Boolean = false, val at: Long? = null, val local: Boolean = false) {
    val post = Read.post(snapshot)
}

/** A local save never sends content to X. Older unfinished website operations still require reconciliation. */
@Stable
class Bookmarks(private val app: App, private val session: Session, private val account: Account, private val library: Library,
                private val actions: Actions) {
    private val scope get() = account.scope
    /** Choices that have not come all the way, by post. Each stays stored until both sides are known. */
    val unfinished = mutableStateMapOf<String, Choice>()
    private var running by mutableStateOf(emptySet<String>())
    /** The one to offer first, and the one of a single post. Nothing is offered while it is still being done. */
    val left get() = unfinished.values.filter { it.post.id !in running }.let { all -> all.firstOrNull { it.onX } ?: all.firstOrNull() }
    fun left(id: String) = unfinished[id].takeIf { id !in running }
    /** Stored saves that can't be read, by the name each is stored under. They stay as they are. */
    var damaged by mutableStateOf(emptySet<String>())
        private set
    /** Where the save of the post [id] is stored. A damaged one keeps its name, so a new one takes another. */
    private fun slot(id: String): String { var name = id; while (name in damaged) name += "~"; return name }
    internal var threads by mutableStateOf<ThreadSaves?>(null)
        private set
    val busy get() = running.isNotEmpty() || threads?.idle != true
    /** Something the reader began is still going on or waits for them. What can't be read is not that. */
    val open get() = running.isNotEmpty() || unfinished.isNotEmpty() || threads?.let { it.active || it.pending != null } == true
    /** How many saves lie here that can't be read. A whole record that says nothing counts as one. */
    val unread get() = damaged.size + (threads?.damaged ?: 0) + if (threads?.failed == true) 1 else 0
    fun busy(id: String) = id in running || threads?.running(id) == true
    private val lock = Mutex()
    /** What stood under each name when it was last read or stored here. Only that is written over. */
    private var read = emptyMap<String, String>()
    private val filings = Changes(session, COLLECTION) { _, value -> runCatching { choice(value as JSONObject) }.isSuccess }
    val preferences = SavePreferences(app)

    fun start() {
        val owner = account.self?.id ?: return
        preferences.open(owner)
        val copies = ThreadSaves(session, account, owner, library) { lock.withLock { reload(owner) } }
        threads = copies
        scope.launch {
            library.open()
            if (library.shelf == Shelf.READY) launch index@{
                if (library.count > 0 && said { library.index() }.isNotEmpty()) return@index
                app.live?.let { checkForBookmarks(app, it) }
            }
            copies.restore()
            val left = left ?: return@launch
            val from = Site.post(left.post.author.handle, left.post.id)
            if (left.local) interrupted(left, from)
            else if (left.remove) unremoved(left)
            else if (left.onX) unfiled(left, from)
            else unconfirmed(left, from)
        }
    }

    private fun keys(owner: String) = listOf(ownerKey(owner), ownerKey("thread:$owner"))

    /** The revision of each document here, by its record, for telling whether anything changed. Null when that can't be read. */
    suspend fun stamp(): Map<String, Map<String, String>>? {
        val owner = account.self?.id ?: return null
        return try { keys(owner).associateWith { key -> session.pages(COLLECTION, key).associate { it.key to it.revision } } } catch (_: ClientFailure) { null }
    }

    /** The person removes everything of theirs, also what can't be read, as long as it still is what [seen] says. True once none of it is left. */
    suspend fun erase(seen: Map<String, Map<String, String>>): Boolean {
        val owner = account.self?.id ?: return false
        if (!lock.withLock { keys(owner).all { session.empty(COLLECTION, it, seen[it] ?: return false) } }) return false
        // Read again, so this is what is really still here.
        threads?.restore()
        return unread == 0
    }

    fun clear() {
        threads = null
        preferences.close()
        unfinished.clear()
        damaged = emptySet()
        read = emptyMap()
        running = emptySet()
        library.clear()
    }

    fun toggle(post: Post, from: Place) = run(post.id) {
        library.open()
        val held = library.item(post.id)
        val pending = unfinished[post.id]
        when {
            pending != null -> app.open(SavedScreen())
            held != null -> removeCopy(held)
            preferences.ask -> choose(post, from)
            else -> settle(Choice(Library.snapshot(post), preferences.initial(library), "", null, local = true), from)
        }
    }

    /** [filed] is a post that was saved before, so only its categories are asked for. */
    fun choose(post: Post, from: Place, filed: Boolean = false) = app.show { CategorySheet(app, library, this@Bookmarks, post, from, filed) }

    /** [label] is what the reader hears once it is done, when that is something more exact than that it was saved. */
    /** [stored] runs once the choice is on this phone, so an editor can wait for that before it closes. */
    fun file(choice: Choice, from: Place, label: String = "", stored: () -> Unit = {}) = run(choice) { settle(choice, from, label, stored) }

    /** Explicitly changing a website bookmark leaves every local copy and note alone. */
    fun website(post: Post, on: Boolean) = if (on && Effects.on("setSaved")) add(post) else visit(post, on)

    /** The person presses X's own button. */
    private fun visit(post: Post, on: Boolean) {
        if (busy(post.id) || unfinished.containsKey(post.id)) {
            app.tell("Finish the pending save first", "Saved") { app.open(SavedScreen()) }
            return
        }
        app.onSite(post, "Bookmarks on X", if (on) "To bookmark it on X too, press the bookmark under this post." else "To take it out of your bookmarks on X, press the bookmark under this post. Your copy here stays.")
    }

    /** One new bookmark on X and nothing else: nothing is filed or copied here, and it is neither tried again nor taken back. */
    private fun add(post: Post) {
        val live = app.live ?: return
        val mark = live.feeds.mark(post)
        if ("setSaved" in mark.busy) return
        if (live.transfer.running) return app.tell("X’s bookmarks are being copied. Try again when that’s done.")
        mark.busy("setSaved", true)
        scope.launch {
            var outcome = Outcome.UNSURE
            try {
                outcome = actions.bookmark(post)
                if (outcome == Outcome.DONE) {
                    if (!mark.saved) mark.saves++
                    mark.said(true)
                    live.feeds.changed += Site.bookmarks.list
                }
            } finally { mark.busy("setSaved", false, outcome != Outcome.FAILED) }
            when (outcome) {
                Outcome.DONE -> app.tell("Bookmarked on X")
                Outcome.FAILED -> app.tell("This wasn’t bookmarked on X", "Do it on X") { visit(post, true) }
                else -> app.tell("Not confirmed by X", "Check on X") { app.reveal(Site.post(post.author.handle, post.id), "Post") }
            }
        }
    }

    /** Old versions asked X before filing. Check that action without replaying it. */
    fun finish(choice: Choice, from: Place): Unit = run(choice) {
        if (choice.local || choice.onX) return@run settle(choice, from)
        when (actions.saved(choice.post, from)) {
            true -> settle(choice, from)
            false -> choose(choice.post, from)
            null -> app.tell("Couldn’t check this post on X", "Check again") { finish(choice, from) }
        }
    }

    private suspend fun settle(choice: Choice, from: Place, said: String = "", stored: () -> Unit = {}) {
        store(choice)
        stored()
        try {
            library.keep(choice.snapshot, choice.folders, choice.note, choice.seen, choice.at)
            store(choice, gone = true)
            preferences.used(choice.folders)
            val fresh = choice.seen == null && choice.at == null
            val names = joined(choice.folders.mapNotNull(library::name))
            val label = said.ifEmpty { if (choice.at != null) "Back in saved" else if (names.isNotEmpty()) "Saved to $names" else if (fresh) "Saved" else "In no category now" }
            val live = app.live
            val post = live?.feeds?.post(choice.post.id)
            // Someone who wants both presses X's own bookmark for X's half.
            val both = fresh && choice.local && preferences.both && post != null && !live.feeds.mark(post).saved
            if (fresh && post != null && live.leads(post, from)) app.tell(label, "Save the whole thread", Icons.BookmarkFill) { app.reviewThread(live, from, post) }
            else if (both) app.tell(label, "Add on X", Icons.BookmarkFill) { visit(post!!, true) }
            else if (said.isNotEmpty() || choice.at != null) app.tell(label, null, Icons.BookmarkFill)
            else app.tell(label, if (names.isEmpty()) "Add to category" else "Change", Icons.BookmarkFill) { choose(choice.post, from) }
        } catch (error: LibraryError) {
            if (error.code !in setOf("REVISION_CONFLICT", "FOLDER_NOT_FOUND")) return interrupted(choice, from)
            app.tell("This post changed here in the meantime", "Look again") { choose(choice.post, from) }
        } catch (_: ClientFailure) { interrupted(choice, from) }
    }

    /** The open page shows [post] with more of its author's own thread below it. */
    private fun Live.leads(post: Post, from: Place) = threads?.idle == true && app.visits.top.let { it.key == "post:${post.id}" && it.place == from } &&
        authorThread(post.id, feeds.follow(from.list).rows, { false }).posts.let { it.size > 1 && it.first().id == post.id }

    private fun interrupted(choice: Choice, from: Place) =
        app.tell("This post wasn’t saved yet", "Look again") { choose(choice.post, from) }

    private fun unconfirmed(choice: Choice, from: Place) = app.tell("X didn’t confirm this. Your choices are kept.", "Check again") { finish(choice, from) }
    private fun unfiled(choice: Choice, from: Place) = app.tell("Saved on X. Its categories aren’t confirmed.", "Finish") { finish(choice, from) }

    /** Ends a removal that was cut off, by what both sides say now. A post that X still has keeps its copy here. */
    fun finishRemoval(choice: Choice): Unit = run(choice) {
        val from = Site.post(choice.post.author.handle, choice.post.id)
        when (actions.saved(choice.post, from)) {
            null -> app.tell("Couldn’t check this post on X", "Try again") { finishRemoval(choice) }
            true -> { store(choice, gone = true); app.tell("This post is saved on X, so its categories and note were kept.") }
            false -> {
                val held = library.item(choice.post.id)
                if (held == null) { store(choice, gone = true); app.tell("Removed") }
                else if (held.revision != choice.seen) { store(choice, gone = true); app.tell("This post changed here, so its categories and note were kept.") }
                else removeCopy(held, asks = true) { store(choice, gone = true) }
            }
        }
    }

    /** The reader no longer wants a choice that X never confirmed. */
    fun drop(choice: Choice): Unit = run(choice) { store(choice, gone = true) }

    private fun unremoved(choice: Choice) =
        app.tell("This post wasn’t removed yet. Your copy is still here.", "Look again") { finishRemoval(choice) }

    /**
     * Only what cannot be seen at a glance, a note or categories, is asked about first. A removal an earlier run was
     * asked for [asks] again, because that wish is old. [after] runs once the copy is gone.
     */
    fun removeCopy(held: Saved, asks: Boolean = false, after: suspend () -> Unit = {}) {
        fun remove() = run(held.post.id) {
            library.remove(held.post.id, held.revision)
            after()
            app.tell("Removed from saved", "Undo", Icons.Bookmark) {
                val folders = held.folders.filter { library.name(it) != null }
                file(Choice(held.snapshot, folders, held.note, null, at = held.at, local = true), Site.bookmarks)
            }
        }
        val count = held.folders.size
        val place = if (count == 0) "" else "in ${if (count == 1) library.name(held.folders[0]) ?: "1 category" else "$count categories"}"
        val text = when {
            count == 0 && held.note.isEmpty() -> if (asks) "Your copy on this phone goes. X keeps its own bookmarks." else return remove()
            held.note.isEmpty() -> "It’s $place."
            count == 0 -> "It has a note. The note goes too."
            else -> "It’s $place and has a note. Both go too."
        }
        app.ask("Remove from saved?", text, "Remove", "Keep") { remove() }
    }

    /** One step at a time for each post. A second tap while one runs is ignored. */
    private fun run(choice: Choice, step: suspend () -> Unit) = run(choice.post.id, step)

    private fun run(id: String, step: suspend () -> Unit) {
        if (busy(id)) return
        running = running + id
        scope.launch {
            try { step() } catch (error: LibraryError) { app.tell(if (error.code == CHANGED) "This save changed here in the meantime, so look at it again" else "Your saved posts couldn’t be opened") } catch (_: ClientFailure) { app.tell("Your saved posts couldn’t be opened") }
            // Those of another account were forgotten with it.
            finally { if (isActive) running = running - id }
        }
    }

    private suspend fun store(choice: Choice, gone: Boolean = false): Unit = lock.withLock {
        val id = choice.post.id
        val name = slot(id)
        val owner = account.self?.id ?: return
        val next = if (gone) Changes.closed() else JSONObject().put("snapshot", choice.snapshot).put("folders", JSONArray(choice.folders))
            .put("note", choice.note).put("seen", choice.seen ?: JSONObject.NULL).put("remove", choice.remove).put("onX", choice.onX).put("at", choice.at).put("local", choice.local)
        try {
            filings.change(ownerKey(owner), name) {
                if (it?.toString() != read[name]) throw LibraryError(CHANGED)
                if (gone && it == null) null else next
            }
        } catch (failed: Exception) {
            if (failed is ClientFailure || failed is LibraryError) try { if (owner == account.self?.id) reload(owner) } catch (_: ClientFailure) { }
            throw failed
        }
        if (owner != account.self?.id) return
        if (gone) { read = read - name; unfinished.remove(id) } else { read = read + (name to JSONObject(next.toString()).toString()); unfinished[id] = choice }
    }

    /** Shows what is stored now. A choice that is still the same stays the one that is shown. */
    private suspend fun reload(owner: String) {
        val now = filings.entries(ownerKey(owner))
        if (owner != account.self?.id) return
        val bad = mutableSetOf<String>()
        val good = LinkedHashMap<String, Choice>()
        for ((name, value) in now) runCatching { choice(value as JSONObject) }.onFailure { bad += name }
            .onSuccess { good[it.post.id] = if (read[name] == value.toString()) unfinished[it.post.id] ?: it else it }
        read = now.mapValues { it.value.toString() }
        damaged = bad
        unfinished.keys.retainAll(good.keys)
        unfinished.putAll(good)
    }

    private fun choice(json: JSONObject): Choice {
        val folders = json.getJSONArray("folders")
        return Choice(Library.open(json.getJSONObject("snapshot")), List(folders.length()) { folders.getString(it) }, json.getString("note"),
            if (json.isNull("seen")) null else json.getLong("seen"), json.getBoolean("remove"), json.getBoolean("onX"), if (json.isNull("at")) null else json.getLong("at"), json.optBoolean("local"))
    }

    private companion object { const val COLLECTION = "filings"; const val CHANGED = "REVISION_CONFLICT" }
}
