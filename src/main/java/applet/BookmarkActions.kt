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
    internal var threads by mutableStateOf<ThreadSaves?>(null)
        private set
    val busy get() = running.isNotEmpty() || threads?.idle != true
    fun busy(id: String) = id in running || threads?.running(id) == true
    private val lock = Mutex()
    val preferences = SavePreferences(app)

    fun start() {
        val owner = account.self?.id ?: return
        preferences.open(owner)
        val copies = ThreadSaves(session, account, owner, library) {
            lock.withLock {
                val stored = session.get(COLLECTION, ownerKey(owner), Json)?.value ?: return@withLock
                for (id in stored.keys()) unfinished.getOrPut(id) { choice(stored.getJSONObject(id)) }
            }
        }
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

    fun clear() {
        threads = null
        preferences.close()
        unfinished.clear()
        running = emptySet()
        library.clear()
    }

    fun toggle(post: Post, from: Place) = run(post.id) {
        library.open()
        val held = library.item(post.id)
        val pending = unfinished[post.id]
        when {
            pending != null -> app.open(HistoryScreen())
            held != null -> removeCopy(held)
            preferences.ask -> choose(post, from)
            else -> settle(Choice(Library.snapshot(post), preferences.initial(library), "", null, local = true), from)
        }
    }

    fun choose(post: Post, from: Place) = app.show { FolderSheet(app, library, this@Bookmarks, post, from) }

    fun file(choice: Choice, from: Place) = run(choice) { settle(choice, from) }

    /** Explicitly changing a website bookmark leaves every local copy and note alone. */
    fun website(post: Post, on: Boolean, from: Place) {
        if (busy(post.id) || unfinished.containsKey(post.id)) {
            app.tell("Finish the pending save first", "Saved") { app.open(HistoryScreen()) }
            return
        }
        actions.save(post, on, from) {
            if (it == Outcome.DONE) app.tell(if (on) "Bookmarked on X" else "Removed from X bookmarks", "Undo") {
                website(post, !on, from)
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

    private suspend fun settle(choice: Choice, from: Place) {
        store(choice)
        try {
            library.keep(choice.snapshot, choice.folders, choice.note, choice.seen, choice.at)
            store(choice, gone = true)
            val label = when {
                choice.at != null -> "Saved post restored"
                choice.seen != null -> "Saved post updated"
                choice.folders.isNotEmpty() -> "Saved in ${choice.folders.size} " + if (choice.folders.size == 1) "folder" else "folders"
                else -> "Saved on this phone"
            }
            val post = app.live?.feeds?.post(choice.post.id)
            val live = app.live
            if (choice.seen == null && choice.at == null && post != null && live != null && live.leads(post, from)) app.tell(label, "Save the whole thread", Icons.Bookmark) { app.reviewThread(live, from, post) }
            else if (preferences.offer && choice.seen == null && choice.at == null && choice.local && post != null &&
                app.live?.feeds?.mark(post)?.saved == false) {
                app.tell(label, "Bookmark on X", Icons.Bookmark) { website(post, true, from) }
            } else app.tell(label, "Edit folders and note", Icons.Bookmark) { choose(choice.post, from) }
        } catch (error: LibraryError) {
            if (error.code !in setOf("REVISION_CONFLICT", "FOLDER_NOT_FOUND")) return interrupted(choice, from)
            app.tell("Saved details changed. Review your choices.", "Review") { choose(choice.post, from) }
        } catch (_: ClientFailure) { interrupted(choice, from) }
    }

    /** The open page shows [post] with more of its author's own thread below it. */
    private fun Live.leads(post: Post, from: Place) = threads?.idle == true && app.visits.top.let { it.key == "post:${post.id}" && it.place == from } &&
        authorThread(post.id, feeds.follow(from.list).rows, feeds::unavailable).posts.let { it.size > 1 && it.first().id == post.id }

    private fun interrupted(choice: Choice, from: Place) =
        app.tell("Local save interrupted", "Review") { choose(choice.post, from) }

    private fun unconfirmed(choice: Choice, from: Place) = app.tell("X didn’t confirm the save. Your choices are kept.", "Check again") { finish(choice, from) }
    private fun unfiled(choice: Choice, from: Place) = app.tell("Saved on X. Folder not confirmed.", "Finish filing") { finish(choice, from) }

    /** Ends a removal that was cut off, by what both sides say now. A post that X still has keeps its copy here. */
    fun finishRemoval(choice: Choice): Unit = run(choice) {
        val from = Site.post(choice.post.author.handle, choice.post.id)
        when (actions.saved(choice.post, from)) {
            null -> app.tell("Couldn’t check this post on X", "Try again") { finishRemoval(choice) }
            true -> { store(choice, gone = true); app.tell("This post is saved on X, so its folders and note were kept.") }
            false -> {
                val held = library.item(choice.post.id)
                if (held == null) { store(choice, gone = true); app.tell("Removed") }
                else if (held.revision != choice.seen) { store(choice, gone = true); app.tell("This post changed here, so its folders and note were kept.") }
                else { store(choice, gone = true); removeCopy(held) }
            }
        }
    }

    /** The reader no longer wants a choice that X never confirmed. */
    fun drop(choice: Choice): Unit = run(choice) { store(choice, gone = true) }

    private fun unremoved(choice: Choice) =
        app.tell("Removal interrupted. Your local copy is still here.", "Review") { finishRemoval(choice) }

    fun removeCopy(held: Saved) {
        app.ask("Remove this saved post?", "This removes the copy, its note and all folder memberships on this phone. Your bookmark on X stays as it is.", "Remove") {
            run(held.post.id) {
                library.remove(held.post.id, held.revision)
                app.tell("Removed from this phone", "Undo", Icons.Bookmark) {
                    val folders = held.folders.filter { library.name(it) != null }
                    file(Choice(held.snapshot, folders, held.note, null, at = held.at, local = true), Site.bookmarks)
                }
            }
        }
    }

    /** One step at a time for each post. A second tap while one runs is ignored. */
    private fun run(choice: Choice, step: suspend () -> Unit) = run(choice.post.id, step)

    private fun run(id: String, step: suspend () -> Unit) {
        if (busy(id)) return
        running = running + id
        scope.launch {
            try { step() } catch (_: LibraryError) { app.tell("Couldn’t open your folders") } catch (_: ClientFailure) { app.tell("Couldn’t open your folders") }
            // Those of another account were forgotten with it.
            finally { if (isActive) running = running - id }
        }
    }

    private suspend fun store(choice: Choice, gone: Boolean = false): Unit = lock.withLock {
        val id = choice.post.id
        if (gone) unfinished.remove(id) else unfinished[id] = choice
        val owner = account.self?.id ?: return
        val stored = session.get(COLLECTION, ownerKey(owner), Json)
        val value = stored?.value ?: JSONObject()
        if (gone) value.remove(id) else value.put(id, JSONObject().put("snapshot", choice.snapshot).put("folders", JSONArray(choice.folders))
            .put("note", choice.note).put("seen", choice.seen ?: JSONObject.NULL).put("remove", choice.remove).put("onX", choice.onX).put("at", choice.at).put("local", choice.local))
        session.put(COLLECTION, ownerKey(owner), value, stored?.revision, Json)
    }

    private fun choice(json: JSONObject): Choice {
        val folders = json.getJSONArray("folders")
        return Choice(Library.open(json.getJSONObject("snapshot")), List(folders.length()) { folders.getString(it) }, json.getString("note"),
            if (json.isNull("seen")) null else json.getLong("seen"), json.getBoolean("remove"), json.getBoolean("onX"), if (json.isNull("at")) null else json.getLong("at"), json.optBoolean("local"))
    }

    private companion object { const val COLLECTION = "filings" }
}
