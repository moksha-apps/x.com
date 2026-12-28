package applet

import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.*
import org.json.JSONObject

/** Rebuild a local excerpt from the exported fields. Never follow links or load attachments from a file. */
private class BackupItem {
    var id = ""
    var handle = ""
    var author = ""
    var text = ""
    var open = false
    var locked = false
    var more = false
    var posted = 0L
    var likes = 0L
    var saved = 0L
    var note = ""
    val folders = mutableListOf<String>()

    fun snapshot(): JSONObject {
        Site.post(handle, id) // Apply the same address checks as a post from the website.
        require(posted >= 0 && saved >= 0 && likes >= 0)
        val post = JSONObject().put("id", id).put("at", posted).put("text", text).put("more", more)
            .put("counts", JSONObject().put("like", likes))
            .put("author", JSONObject().put("name", author).put("handle", handle)
                .put("open", open && !locked).put("locked", locked))
        return Library.snapshot(Read.post(post))
    }
}

private inline fun JsonReader.fields(crossinline read: (String) -> Unit) {
    beginObject()
    while (hasNext()) read(nextName())
    endObject()
}

private fun JsonReader.item(): BackupItem {
    val item = BackupItem()
    fields { key ->
        when (key) {
            "savedAtMs" -> item.saved = nextLong()
            "note" -> item.note = nextString().also { require(it == it.points(Library.NOTE_MAX)) }
            "folders" -> {
                beginArray()
                while (hasNext()) {
                    val name = nextString()
                    require(name.isNotBlank() && name == name.points(Library.NAME_MAX) && item.folders.size < 20)
                    item.folders.add(name)
                }
                endArray()
            }
            "post" -> fields { field ->
                when (field) {
                    "id" -> item.id = nextString()
                    "at" -> item.posted = nextLong()
                    "text" -> item.text = nextString().also { require(it == it.bytes(3200)) }
                    "more" -> item.more = nextBoolean()
                    "counts" -> fields { if (it == "like") item.likes = nextLong() else skipValue() }
                    "author" -> fields {
                        when (it) {
                            "name" -> item.author = nextString().points(60)
                            "handle" -> item.handle = nextString()
                            "open" -> item.open = nextBoolean()
                            "locked" -> item.locked = nextBoolean()
                            else -> skipValue()
                        }
                    }
                    else -> skipValue()
                }
            }
            else -> skipValue()
        }
    }
    return item
}

/** Stream one record at a time. A retry can skip everything committed before interruption. */
internal suspend fun restoreBackup(app: App, live: Live, uri: Uri) {
    val library = live.library
    val owner = live.account.self?.id ?: return
    if (library.restoring || library.shelf != Shelf.READY) return app.tell("Wait for the library to be ready")
    library.restoring = true
    library.restored = 0
    var skipped = 0
    try {
        withContext(Dispatchers.IO) {
            val stream = requireNotNull(app.context.contentResolver.openInputStream(uri))
            JsonReader(stream.bufferedReader()).use { input ->
                input.beginArray()
                while (input.hasNext()) {
                    ensureActive()
                    val item = input.item()
                    val snapshot = item.snapshot()
                    withContext(Dispatchers.Main.immediate) {
                        check(live.account.shown && owner == live.account.self?.id)
                        if (live.bookmarks.busy(item.id) || item.id in live.bookmarks.unfinished || library.item(item.id) != null) {
                            skipped++
                        } else {
                            val ids = item.folders.map { name ->
                                (library.folders.firstOrNull { it.name.equals(name, true) } ?: library.create(name)).id
                            }.distinct()
                            library.keep(snapshot, ids, item.note, null, item.saved)
                            library.restored++
                        }
                    }
                }
                input.endArray()
                require(input.peek() == JsonToken.END_DOCUMENT)
            }
        }
        app.tell("Restored ${library.restored} posts · $skipped skipped")
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        app.tell("Stopped after ${library.restored} posts. Check the file and try again. Existing copies stay unchanged.")
    } finally {
        if (live.account.self?.id == owner) library.restoring = false
    }
}
