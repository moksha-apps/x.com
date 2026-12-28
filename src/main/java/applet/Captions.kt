package applet

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Words that are shown from one moment to another, in milliseconds. */
class Cue(val from: Long, val to: Long, val text: String)

/** The words of a video from the playlist at [stream], in the reader's language when X has it. Empty when it has none. */
suspend fun captions(stream: String): List<Cue> = withContext(Dispatchers.IO) {
    try {
        val tracks = page(stream).lineSequence().filter { it.startsWith("#EXT-X-MEDIA:") && "TYPE=SUBTITLES" in it }
            .map { line -> TRACK.findAll(line).associate { it.groupValues[1] to it.groupValues[2].trim('"') } }.filter { !it["URI"].isNullOrEmpty() }.toList()
        val language = Locale.getDefault().language
        val track = tracks.firstOrNull { it["LANGUAGE"]?.startsWith(language) == true } ?: tracks.firstOrNull { it["DEFAULT"] == "YES" } ?: tracks.firstOrNull() ?: return@withContext emptyList()
        val list = beside(stream, track.getValue("URI"))
        page(list).lines().filter { it.isNotBlank() && !it.startsWith("#") }.take(PARTS).flatMap { cues(page(beside(list, it.trim()))) }.distinctBy { it.from to it.text }.sortedBy { it.from }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        emptyList()
    }
}

private fun cues(file: String): List<Cue> = file.replace("\r\n", "\n").split(Regex("\n{2,}")).mapNotNull { block ->
    val lines = block.lines()
    val at = lines.indexOfFirst { "-->" in it }.takeIf { it >= 0 } ?: return@mapNotNull null
    val (from, to) = lines[at].split("-->").map { moment(it.trim().substringBefore(' ')) ?: return@mapNotNull null }
    val text = lines.drop(at + 1).joinToString("\n").replace(Regex("<[^>]*>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&").trim()
    if (text.isEmpty()) null else Cue(from, to, text)
}

/** 01:02:03.450 or 02:03.450 in milliseconds. */
private fun moment(text: String): Long? = text.split(':').takeIf { it.size in 2..3 }?.fold(0.0 as Double?) { sum, part -> part.toDoubleOrNull()?.let { value -> sum?.let { it * 60 + value } } }?.let { (it * 1000).toLong() }

private fun beside(base: String, path: String) = URI(base).resolve(path).toString()

private fun page(url: String): String {
    if (!url.startsWith(VIDEOS)) throw IOException("Another place")
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.instanceFollowRedirects = false
    connection.connectTimeout = 8_000
    connection.readTimeout = 12_000
    try {
        if (connection.responseCode != 200) throw IOException("No answer")
        return connection.inputStream.use { it.pictureBytes(LIMIT) }?.decodeToString() ?: throw IOException("Too long")
    } finally { connection.disconnect() }
}

private val TRACK = Regex("""([A-Z-]+)=("[^"]*"|[^,]*)""")
/** Where X keeps its videos. */
internal const val VIDEOS = "https://video.twimg.com/"
private const val LIMIT = 1 shl 20
private const val PARTS = 200
