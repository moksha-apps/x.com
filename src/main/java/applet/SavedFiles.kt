package applet

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

enum class CopyFormat(val label: String, val detail: String, val mime: String, val extension: String) {
    PAGE("Web page", "Readable in any browser", "text/html", "html"),
    TABLE("Spreadsheet (CSV)", "One row for each post", "text/csv", "csv"),
    DATA("Full backup", "Can be brought back into this applet", "application/json", "json")
}

/** Writes everything saved, or one [folder], into a file of the reader's own. */
@Composable
fun ExportSheet(app: App, live: Live, folder: Folder? = null) {
    var format by remember { mutableStateOf(CopyFormat.PAGE) }
    var notes by remember { mutableStateOf(false) }
    SheetTitle("Save a copy as a file")
    Divider()
    if (folder != null) Label("${posts(folder.count)} in ${folder.name}", Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), 13.5, colors.quiet)
    Column(Modifier.selectableGroup()) { for (each in CopyFormat.entries) Option(each.label, format == each, detail = each.detail) { format = each } }
    Divider()
    Ticked("Include notes", notes, detail = "Anyone with the file can read them") { notes = it }
    Wide("Choose where to save", Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        val owner = live.account.self?.id
        if (owner != null && live.account.shown) {
            app.hide()
            (app.context as MainActivity).export(ExportRequest(owner, live.account.scope, format, notes, folder?.id.orEmpty()))
        }
    }
}

/** Retain the request only while the owning account and activity still exist. */
class ExportRequest(val owner: String, val scope: CoroutineScope, val format: CopyFormat, private val notes: Boolean, private val folder: String = "") {
    suspend fun write(app: App, library: Library, uri: Uri) {
        val revision = library.version
        val folders = library.folders.associate { it.id to it.name }
        try {
            var count = 0
            withContext(Dispatchers.IO) {
                val stream = app.context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                stream.bufferedWriter().use { out ->
                    when (format) {
                        CopyFormat.PAGE -> out.append("<!doctype html><meta charset=utf-8><title>Saved posts</title><h1>Saved posts</h1>")
                        CopyFormat.TABLE -> out.append("Author,Post,Posted (ms),Saved (ms),URL,Categories" + if (notes) ",Note\r\n" else "\r\n")
                        CopyFormat.DATA -> out.append("[")
                    }
                    var after = ""
                    do {
                        val page = withContext(Dispatchers.Main.immediate) {
                            if (library.version != revision || app.live?.account?.shown != true ||
                                app.live?.account?.self?.id != owner || app.live?.account?.scope !== scope) throw LibraryError("CHANGED")
                            library.page(folder, "", after)
                        }
                        for (item in page.items) {
                            ensureActive()
                            val post = item.post
                            val url = Site.address(Site.post(post.author.handle, post.id))
                            val names = item.folders.mapNotNull(folders::get)
                            val author = "@" + post.author.handle
                            when (format) {
                                CopyFormat.PAGE -> {
                                    out.append("<article><h2><a href=\"$url\">$author</a></h2><p>")
                                    out.append(android.text.TextUtils.htmlEncode(post.text)).append("</p><p>")
                                    out.append(android.text.TextUtils.htmlEncode(names.joinToString())).append("</p>")
                                    if (notes) out.append("<aside>").append(android.text.TextUtils.htmlEncode(item.note)).append("</aside>")
                                    out.append("</article>")
                                }
                                CopyFormat.TABLE -> {
                                    val fields = listOf(author, post.text, post.at.toString(), item.at.toString(), url, names.joinToString()) +
                                        if (notes) listOf(item.note) else emptyList()
                                    out.append(fields.joinToString(",") { csv(it) }).append("\r\n")
                                }
                                CopyFormat.DATA -> {
                                    if (count > 0) out.append(",")
                                    val record = JSONObject().put("post", Library.snapshot(post)).put("url", url)
                                        .put("folders", JSONArray(names)).put("savedAtMs", item.at)
                                    if (notes) record.put("note", item.note)
                                    out.append(record.toString())
                                }
                            }
                            count++
                        }
                        after = page.next
                    } while (after.isNotEmpty())
                    if (format == CopyFormat.DATA) out.append("]")
                }
            }
            app.tell("Saved a copy of $count posts")
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            app.tell("Export interrupted. The file may be incomplete.")
        }
    }
}

internal fun csv(value: String): String {
    val safe = if (value.trimStart().firstOrNull()?.let { it in "=+-@" } == true) "'$value" else value
    return "\"" + safe.replace("\"", "\"\"") + "\""
}
