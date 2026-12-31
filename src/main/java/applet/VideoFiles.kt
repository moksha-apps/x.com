package applet

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Puts a video among the phone's own videos. Other apps see it only once all of it is there and it still [may] leave. Android 10 and later. */
suspend fun keepVideo(context: Context, url: String, may: suspend () -> Boolean): Boolean = withContext(Dispatchers.IO) {
    if (!url.startsWith(VIDEOS)) return@withContext false
    val resolver = context.contentResolver
    val place = runCatching {
        resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "X_${System.currentTimeMillis()}")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/X")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        })
    }.getOrNull() ?: return@withContext false
    var done = false
    try {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 20_000
        try {
            if (connection.responseCode != 200) throw IOException("No answer")
            val whole = connection.contentLengthLong
            var copied = 0L
            resolver.openOutputStream(place)!!.use { out ->
                connection.inputStream.use { from ->
                    val buffer = ByteArray(65_536)
                    while (true) {
                        ensureActive()
                        val size = from.read(buffer)
                        if (size < 0) break
                        out.write(buffer, 0, size)
                        copied += size
                    }
                }
            }
            if (copied == 0L || whole > 0 && copied != whole) throw IOException("Cut off")
        } finally { connection.disconnect() }
        done = withContext(Dispatchers.Main.immediate) { may() } && resolver.update(place, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) > 0
    } catch (_: IOException) {
    } catch (_: SecurityException) {
    } finally {
        if (!done) runCatching { resolver.delete(place, null, null) }
    }
    done
}
