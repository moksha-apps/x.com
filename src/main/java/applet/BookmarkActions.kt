package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import androidx.compose.runtime.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the reader wants for one post and how far it has come. It is stored before anything is sent, so an
 * interrupted one is offered again and never finished in silence. [seen] is the local revision it was chosen on.
 * [onX] is set once X has done its half. [at] is the day an undone removal puts back.
 */
class Choice(val snapshot: JSONObject, val folders: List<String>, val note: String, val seen: Long?, val remove: Boolean = false, val onX: Boolean = false, val at: Long? = null) {
    val post = Read.post(snapshot)
    fun reached() = Choice(snapshot, folders, note, seen, remove, true, at)
}

/** Bookmarks live on X, and folders and notes on this phone. X always comes first, and its answer is never undone here. */
@Stable
class Bookmarks(private val app: App, private val session: Session, private val account: Account, private val library: Library,
                private val actions: Actions, private val feeds: Feeds) {
    private val scope get() = account.scope
    /** Choices that have not come all the way, by post. Each stays stored until both sides are known. */
    val unfinished = mutableStateMapOf<String, Choice>()
    private var running by mutableStateOf(emptySet<String>())
    /** The one to offer first, and the one of a single post. Nothing is offered while it is still being done. */
    val left get() = unfinished.values.filter { it.post.id !in running }.let { all -> all.firstOrNull { it.onX } ?: all.firstOrNull() }
    fun left(id: String) = unfinished[id].takeIf { id !in running }
    fun busy(id: String) = id in running
    private val lock = Mutex()

    fun start() {
        scope.launch {
            library.open()
            val stored = load() ?: return@launch
            for (id in stored.keys()) unfinished.getOrPut(id) { choice(stored.getJSONObject(id)) }
            val left = left ?: return@launch
            val from = Site.post(left.post.author.handle, left.post.id)
            if (left.remove) unremoved(left)
            else if (left.onX) unfiled(left, from)
            else unconfirmed(left, from)
        }
    }

    fun clear() {
        unfinished.clear()
        running = emptySet()
        library.clear()
    }

    /** The plain tap. */
    fun toggle(post: Post, from: Place) {
        if (!feeds.mark(post).saved) run(post.id) {
            if (ask(post, true, from) != Outcome.DONE) return@run
            // A removal that was cut off is no longer wanted.
            unfinished[post.id]?.takeIf { it.remove }?.let { store(it, gone = true) }
            app.tell("Post added to your Bookmarks", "Add to folder", Icons.Check) { choose(post, from) }
        } else run(post.id) {
            // Without the library there is nothing known here to lose, and X can still be asked.
            val held = local(post.id)
            if (held != null && held.note.isNotEmpty()) app.show { RemoveSheet(app) { run(post.id) { remove(post, held, from) } } }
            else remove(post, held, from)
        }
    }

    fun choose(post: Post, from: Place) = app.show { FolderSheet(app, library, this@Bookmarks, post, from) }

    private suspend fun local(id: String): Saved? = try { if (library.shelf == Shelf.LOADING) library.open(); library.item(id) } catch (_: LibraryError) { null } catch (_: ClientFailure) { null }

    /** Files a post. X is asked only when something is added: taking a folder away concerns nothing but this phone. */
    fun file(choice: Choice, held: Saved?, from: Place): Unit = run(choice) {
        val adds = choice.folders.any { it !in held?.folders.orEmpty() } || choice.note.isNotEmpty() && choice.note != held?.note
        if (!adds) {
            if (held != null) settle(choice.reached(), from) else store(choice, gone = true)
            return@run
        }
        store(choice)
        when (ask(choice.post, true, from)) {
            Outcome.DONE -> settle(choice.reached(), from)
            Outcome.CHANGED -> store(choice, gone = true)
            Outcome.FAILED -> app.tell("X didn’t save this post. Your folder choice is kept.", "Try again") { choose(choice.post, from) }
            Outcome.UNSURE -> unconfirmed(choice, from)
        }
    }

    private suspend fun ask(post: Post, on: Boolean, from: Place): Outcome =
        suspendCancellableCoroutine { answer -> actions.save(post, on, from) { if (answer.isActive) answer.resume(it) } }

    /** Reads what X says first. A post X no longer has goes back to the reader. */
    fun finish(choice: Choice, from: Place): Unit = run(choice) {
        when (actions.saved(choice.post, from)) {
            true -> settle(choice.reached(), from)
            false -> choose(choice.post, from)
            null -> app.tell("Couldn’t check this post on X", "Try again") { finish(choice, from) }
        }
    }

    private suspend fun settle(choice: Choice, from: Place) {
        store(choice)
        try {
            library.keep(choice.snapshot, choice.folders, choice.note, choice.seen, choice.at)
            store(choice, gone = true)
            app.tell(glyph = Icons.Check, text = if (choice.at != null) "Bookmark restored" else when (choice.folders.size) {
                0 -> if (choice.note.isEmpty()) "Removed from your folders" else "Note saved"
                1 -> "Saved to ${library.name(choice.folders[0]) ?: "your folder"}"
                else -> "Saved to ${choice.folders.size} folders"
            })
        } catch (error: LibraryError) {
            if (error.code != "REVISION_CONFLICT" && error.code != "FOLDER_NOT_FOUND") return unfiled(choice, from)
            // What is here now is not what the reader chose from, so the choice is theirs again.
            store(choice, gone = true)
            app.tell("Your folders changed. Choose again.", "Open") { choose(choice.post, from) }
        } catch (_: ClientFailure) { unfiled(choice, from) }
    }

    private fun unconfirmed(choice: Choice, from: Place) = app.tell("X didn’t confirm the save. Nothing was added to a folder.", "Check again") { finish(choice, from) }

    private fun unfiled(choice: Choice, from: Place) = app.tell("Saved on X. Folder not confirmed.", "Finish filing") { finish(choice, from) }

    private suspend fun remove(post: Post, held: Saved?, from: Place) {
        if (held == null) {
            if (ask(post, false, from) != Outcome.DONE) return
            unfinished[post.id]?.let { store(it, gone = true) }
            return gone(post, null, from)
        }
        val choice = Choice(held.snapshot, held.folders, held.note, held.revision, remove = true)
        store(choice)
        when (ask(post, false, from)) {
            Outcome.DONE -> { store(choice.reached()); clean(choice.reached(), held, from) }
            Outcome.UNSURE -> unremoved(choice)
            else -> store(choice, gone = true)
        }
    }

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
                else { store(choice.reached()); clean(choice.reached(), held, from) }
            }
        }
    }

    /** The reader no longer wants a choice that X never confirmed. */
    fun drop(choice: Choice): Unit = run(choice) { store(choice, gone = true) }

    private suspend fun clean(choice: Choice, held: Saved, from: Place) {
        try { library.remove(held.post.id, held.revision) }
        catch (_: LibraryError) { return unremoved(choice) } catch (_: ClientFailure) { return unremoved(choice) }
        store(choice, gone = true)
        gone(feeds.post(held.post.id) ?: held.post, held, from)
    }

    private fun unremoved(choice: Choice) =
        if (choice.onX) app.tell("Removed on X. The copy in your folders is still here.", "Finish removal") { finishRemoval(choice) }
        else app.tell("X didn’t confirm the removal. The copy in your folders is still here.", "Check again") { finishRemoval(choice) }

    private fun gone(post: Post, held: Saved?, from: Place) = app.tell("Post removed from your Bookmarks", "Undo", Icons.Bookmark) { undo(post, held, from) }

    /** Saves on X again, then puts back the folders that still exist, the note and the day it was saved. */
    private fun undo(post: Post, held: Saved?, from: Place) {
        val folders = held?.folders.orEmpty().filter { library.name(it) != null }
        if (held != null && (folders.isNotEmpty() || held.note.isNotEmpty())) file(Choice(held.snapshot, folders, held.note, null, at = held.at), null, from)
        else run(post.id) { if (ask(post, true, from) == Outcome.DONE) app.tell("Bookmark restored", glyph = Icons.Check) }
    }

    /** Removes only what this phone keeps, for a post X has already let go. */
    fun removeCopy(held: Saved) {
        run(held.post.id) {
            try { library.remove(held.post.id, held.revision); app.tell("Removed from this phone") }
            catch (_: LibraryError) { app.tell("Couldn’t remove the copy") } catch (_: ClientFailure) { app.tell("Couldn’t remove the copy") }
        }
    }

    /** One step at a time for each post. A second tap while one runs is ignored. */
    private fun run(choice: Choice, step: suspend () -> Unit) = run(choice.post.id, step)

    private fun run(id: String, step: suspend () -> Unit) {
        if (id in running) return
        running = running + id
        scope.launch {
            try { step() } catch (_: LibraryError) { app.tell("Couldn’t open your folders") } catch (_: ClientFailure) { app.tell("Couldn’t open your folders") }
            // Those of another account were forgotten with it.
            finally { if (isActive) running = running - id }
        }
    }

    private suspend fun load() = account.self?.let { try { session.get(COLLECTION, ownerKey(it.id), Json)?.value } catch (_: ClientFailure) { null } }

    private suspend fun store(choice: Choice, gone: Boolean = false): Unit = lock.withLock {
        val id = choice.post.id
        if (gone) unfinished.remove(id) else unfinished[id] = choice
        val owner = account.self?.id ?: return
        val stored = session.get(COLLECTION, ownerKey(owner), Json)
        val value = stored?.value ?: JSONObject()
        if (gone) value.remove(id) else value.put(id, JSONObject().put("snapshot", choice.snapshot).put("folders", JSONArray(choice.folders))
            .put("note", choice.note).put("seen", choice.seen ?: JSONObject.NULL).put("remove", choice.remove).put("onX", choice.onX).put("at", choice.at))
        session.put(COLLECTION, ownerKey(owner), value, stored?.revision, Json)
    }

    private fun choice(json: JSONObject): Choice {
        val folders = json.getJSONArray("folders")
        return Choice(Library.open(json.getJSONObject("snapshot")), List(folders.length()) { folders.getString(it) }, json.getString("note"),
            if (json.isNull("seen")) null else json.getLong("seen"), json.getBoolean("remove"), json.getBoolean("onX"), if (json.isNull("at")) null else json.getLong("at"))
    }

    private companion object { const val COLLECTION = "filings" }
}
