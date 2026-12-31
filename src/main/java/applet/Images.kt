package applet

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.http.HttpResponseCache
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Loads pictures from the website's image server, at the size they are drawn. */
class Images(context: Context, private val scope: CoroutineScope) {
    private val memory = object : LruCache<String, ImageBitmap>(32 shl 20) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val shared = File(context.cacheDir, "photo-exports")
    private val kept = File(context.cacheDir, "pictures")
    /** Where pictures lie on the phone. */
    val folders = listOf(kept, shared)
    private val resolver = context.contentResolver
    /** One picture on its way, for as many places as [wait] for it. */
    private class Load(val spell: Int, val work: Deferred<ImageBitmap?>) { var waits = 0; @Volatile var begun = false }
    private val loading = HashMap<String, Load>()
    /** Whether the phone has a connection. Asked only once a picture waits. */
    val linked: StateFlow<Boolean> = links(context).onEach { if (it != linked.value) spell++ }.stateIn(scope, SharingStarted.Lazily, online(context))
    /** Counts how often the connection came or went. What was asked for before that is not waited for any more. */
    private var spell = 0
    private val fetching = Semaphore(6)
    private val decoding = Semaphore(2)

    init {
        scope.launch(Dispatchers.IO) {
            runCatching { HttpResponseCache.install(kept, KEPT) }
            // The system grants a recipient temporary access. Clean up after an interrupted app process too.
            val cutoff = System.currentTimeMillis() - SHARE_TIME
            shared.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }

    fun ready(url: String): ImageBitmap? = memory.get(url)

    suspend fun load(url: String, width: Int): ImageBitmap? {
        memory.get(url)?.let { return it }
        val load = loading[url]?.takeIf { it.spell == spell } ?: run {
            lateinit var load: Load
            load = Load(spell, scope.async(start = CoroutineStart.LAZY) {
                try { read(url, width) { load.begun = true }?.also { memory.put(url, it) } } finally { if (loading[url] === load) loading.remove(url) }
            })
            load.also { loading[url] = it }
        }
        load.waits++
        // Rows leave the screen while their pictures arrive. One that has begun is kept, since the row often comes back. One
        // that still stands in line makes room when nobody waits for it any more.
        try { return load.work.await() } finally {
            if (--load.waits == 0 && !load.begun && load.work.isActive) { if (loading[url] === load) loading.remove(url); load.work.cancel() }
        }
    }

    /** The provider can only serve this directory of temporary files. */
    suspend fun shareFile(url: String): File? = withContext(Dispatchers.IO) {
        val original = originalPhoto(url) ?: return@withContext null
        val bytes = fetching.withPermit { fetch(original) } ?: return@withContext null
        val type = photoType(bytes) ?: return@withContext null
        ensureActive()
        export(type) { it.writeBytes(bytes) }
    }

    internal suspend fun shareCodeFile(rows: Array<BooleanArray>): File = withContext(Dispatchers.IO) {
        val image = ProfileImage(rows)
        val bitmap = Bitmap.createBitmap(image.pixels, image.side, image.side, Bitmap.Config.ARGB_8888)
        try {
            export("png") { file ->
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun shareBitmap(image: ImageBitmap): File = withContext(Dispatchers.IO) { val bytes = png(image); export("png") { it.writeBytes(bytes) } }

    /** What Compose draws can live on the graphics chip, where it cannot be read. */
    private fun png(image: ImageBitmap): ByteArray {
        val bitmap = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        return try { ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray() } finally { bitmap.recycle() }
    }

    private fun export(type: String, write: (File) -> Unit): File {
        check(shared.isDirectory || shared.mkdirs() || shared.isDirectory)
        val file = File.createTempFile("photo-", ".$type", shared)
        try {
            write(file)
            scope.launch(Dispatchers.IO) { delay(SHARE_TIME); file.delete() }
            return file
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    /** Puts the largest size of a picture among the phone's own pictures, if it still [may] leave once it is there. */
    suspend fun keep(url: String, may: () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        val bytes = fetching.withPermit { fetch(originalPhoto(url) ?: sized(url, Int.MAX_VALUE)) } ?: return@withContext false
        val type = photoType(bytes) ?: return@withContext false
        ensureActive()
        insert(bytes, type, may)
    }

    suspend fun keep(image: ImageBitmap, may: () -> Boolean): Boolean = withContext(Dispatchers.IO) { runCatching { png(image) }.getOrNull()?.let { insert(it, "png", may) } == true }

    /** Other apps see the picture only once all of it is written and it [may] still leave. */
    private suspend fun insert(bytes: ByteArray, type: String, may: () -> Boolean): Boolean {
        val hides = Build.VERSION.SDK_INT >= 29
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "X_${System.currentTimeMillis()}")
            put(MediaStore.Images.Media.MIME_TYPE, "image/$type")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/X")
            if (hides) put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val place = runCatching { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return false
        var done = false
        try {
            done = runCatching { resolver.openOutputStream(place)!!.use { it.write(bytes) } }.isSuccess && withContext(Dispatchers.Main.immediate) { may() } &&
                (!hides || runCatching { resolver.update(place, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) > 0 }.getOrDefault(false))
        } finally {
            if (!done) runCatching { resolver.delete(place, null, null) }
        }
        return done
    }

    fun trim() = memory.evictAll()

    /** Forgets every picture. They load again when they are next shown. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        memory.evictAll()
        shared.listFiles()?.forEach { it.delete() }
        runCatching { HttpResponseCache.getInstalled()?.delete(); HttpResponseCache.install(kept, KEPT) }
        Unit
    }

    private suspend fun read(url: String, width: Int, begins: () -> Unit): ImageBitmap? = withContext(Dispatchers.IO) {
        val bytes = fetching.withPermit { begins(); fetch(url) } ?: return@withContext null
        decoding.withPermit { runCatching { decode(bytes, width).apply { prepareToDraw() }.asImageBitmap() }.getOrNull() }
    }

    /** Without a connection only what lies on the phone is looked for, and nothing goes to the network. */
    private suspend fun fetch(url: String): ByteArray? {
        if (!HOSTS.containsMatchIn(url)) return null
        repeat(2) { attempt ->
            val alone = !linked.value
            if (alone && attempt > 0) return null
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                if (alone) connection.setRequestProperty("Cache-Control", "only-if-cached, max-stale=" + Int.MAX_VALUE)
                connection.connectTimeout = 8_000
                connection.readTimeout = 12_000
                try {
                    if (connection.responseCode == 200) {
                        if (connection.contentLengthLong > IMAGE_LIMIT) return null
                        return connection.inputStream.use { it.pictureBytes(IMAGE_LIMIT) }
                    }
                    if (connection.responseCode < 500) return null
                } finally { connection.disconnect() }
            } catch (_: java.io.IOException) { if (attempt == 0) delay(400) }
        }
        return null
    }


    companion object {
        private const val KEPT = 64L shl 20
        /** X's own pictures, and the GIFs it offers for a post. */
        private val HOSTS = Regex("^https://(pbs\\.twimg|abs\\.twimg|media\\d*\\.giphy|i\\.giphy)\\.com/")

        /** The website keeps each picture in a few sizes. This names the smallest that covers [width]. */
        fun sized(url: String, width: Int): String = when {
            url.contains("/profile_images/") -> url.replace(Regex("_(normal|bigger|mini|x96|200x200|400x400)(\\.\\w+)$"), when { width <= 73 -> "_bigger$2"; width <= 96 -> "_x96$2"; width <= 200 -> "_200x200$2"; else -> "_400x400$2" })
            url.contains("/profile_banners/") -> url.trimEnd('/') + when { width <= 300 -> "/300x100"; width <= 600 -> "/600x200"; else -> "/1500x500" }
            url.contains("twimg.com/media/") && !url.contains("name=") -> {
                val type = url.substringAfterLast('.', "jpg").takeIf { it.length in 3..4 } ?: "jpg"
                url.substringBeforeLast(".$type") + "?format=$type&name=" + when { width <= 700 -> "small"; width <= 1300 -> "medium"; else -> "large" }
            }
            else -> url
        }
    }
}

val LocalImages = staticCompositionLocalOf<Images> { error("No image loader") }

/** Draws a picture cropped to fill its place, [width] pixels wide. Only drawing runs again when it arrives.
 * Until then it shows the same picture at [before] pixels, when a list already loaded that. One that failed says so and is
 * asked for [again] when it is pressed, unless something else already stands in its place. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun Picture(url: String, width: Int, modifier: Modifier = Modifier, shape: Shape = RectangleShape, label: String? = null, back: Color = colors.field, before: Int = 0, again: Boolean = true) {
    val images = LocalImages.current
    val address = remember(url, width) { Images.sized(url, width) }
    val coming = remember(address) { Coming(images.ready(address), address.isNotEmpty()) }
    val small = remember(address) { if (before > 0 && coming.picture == null) images.ready(Images.sized(url, before)) else null }
    val settled = LocalSettled.current
    // Most pictures are here already as a row comes back, and nothing runs for those.
    coming.drawn?.let { drawn ->
        LaunchedEffect(coming) {
            // A row that is only made ahead, or lies in the tab beside this one, does not take the connection from those that are read.
            // The same goes for one that another page has covered since. It goes on from where it was once it is seen again.
            drawn.await()
            // One that did not arrive is asked for again a few times, each time after a longer pause, and also as the reader comes
            // back to it and as the phone gets a connection. Without one only the phone itself is asked, which does not count.
            var failed = 0
            var presses = 0
            var joined = true
            snapshotFlow { settled() to coming.presses }.combine(images.linked) { (seen, pressed), linked -> Triple(seen, pressed, linked) }.mapLatest { (seen, pressed, linked) ->
                if (pressed != presses) { presses = pressed; failed = 0 }
                if (linked && !joined) failed = 0
                joined = linked
                while (seen && coming.picture == null && failed < GIVES_UP) {
                    coming.picture = images.load(address, width)
                    coming.lost = coming.picture == null && small == null
                    if (coming.picture != null || !linked) break
                    if (++failed < GIVES_UP) delay(PAUSE shl 2 * (failed - 1))
                }
                val here = seen && coming.picture != null
                if (here) animate(coming.shown, 1f, animationSpec = Motion.quick()) { value, _ -> coming.shown = value }
                here
            }.first { it }
        }
    }
    // On something as small as a face there is no room to say it, nor to press it.
    val lost = coming.lost && again && width >= with(LocalDensity.current) { 64.dp.toPx() }
    val quiet = colors.quiet
    val retry = if (lost) Modifier.clickable(null, null, onClickLabel = "Load the picture again", role = Role.Button) { coming.lost = false; coming.presses++ } else Modifier
    Canvas(modifier.then(if (label.isNullOrEmpty()) Modifier else Modifier.semantics { contentDescription = label }).clip(shape).then(retry)) {
        coming.drawn?.complete(Unit)
        val shown = coming.shown
        val picture = coming.picture
        // A picture that hides all of its bed is drawn without one.
        if (!(shown == 1f && picture?.asAndroidBitmap()?.hasAlpha() == false)) drawRect(back)
        small?.let { if (shown < 1f) fill(it, 1f) }
        picture?.let { fill(it, shown) }
        if (lost) translate(center.x - 12.dp.toPx(), center.y - 12.dp.toPx()) { scale(density, density, Offset.Zero) { drawPath(Icons.Reload.path, quiet, style = Stroke(Icons.Reload.line, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
    }
}

/** A picture on its way into its place, or [ready] from the start. [drawn] is there only while one is still to come, and ends as its place is first drawn. */
@Stable
private class Coming(ready: ImageBitmap?, any: Boolean) {
    var picture by mutableStateOf(ready)
    var shown by mutableFloatStateOf(if (ready == null) 0f else 1f)
    /** The last try brought nothing, and nothing smaller stands in for it. */
    var lost by mutableStateOf(false)
    /** How often the reader asked for it again. */
    var presses by mutableIntStateOf(0)
    val drawn = if (ready == null && any) CompletableDeferred<Unit>() else null
}

private fun DrawScope.fill(image: ImageBitmap, alpha: Float) {
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val seen = IntSize((size.width / scale).roundToInt().coerceAtMost(image.width), (size.height / scale).roundToInt().coerceAtMost(image.height))
    drawImage(image, IntOffset((image.width - seen.width) / 2, (image.height - seen.height) / 2), seen, IntOffset.Zero,
        IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = alpha, filterQuality = FilterQuality.Low)
}

private const val IMAGE_LIMIT = 16 shl 20
/** How often a picture may fail with a connection before its place stays as it is. */
private const val GIVES_UP = 4
/** How long the first pause after a failure is. Each one after that is four times as long. */
private const val PAUSE = 2_000L
private const val SHARE_TIME = 60 * 60 * 1000L

/** Count actual bytes, including chunked responses without a content length. */
internal fun InputStream.pictureBytes(limit: Int): ByteArray? {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(16_384)
    while (true) {
        val size = read(buffer)
        if (size < 0) return bytes.toByteArray()
        if (size > limit - bytes.size()) return null
        bytes.write(buffer, 0, size)
    }
}

private fun photoType(bytes: ByteArray): String? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    return bounds.outMimeType?.removePrefix("image/")?.takeIf { it in setOf("jpeg", "webp", "png", "gif") }
}

private val photo = Regex("""https://pbs\.twimg\.com/media/([a-zA-Z0-9_-]{1,128})(?:\.(jpg|png|webp|jpeg))?(?:\?([^#]*))?""")

/** Keep the media id and known format only, dropping unrelated query parameters. */
internal fun originalPhoto(url: String): String? {
    val (id, suffix, query) = photo.matchEntire(url)?.destructured ?: return null
    val type = query.split("&").firstOrNull { it.startsWith("format=") }?.substringAfter("=") ?: suffix
    if (type !in setOf("jpg", "jpeg", "png", "webp")) return null
    return "https://pbs.twimg.com/media/$id?format=$type&name=orig"
}

/** Reads a picture no larger than it takes to fill [width] by [height]. Without a height only the width counts. */
internal fun decode(bytes: ByteArray, width: Int, height: Int = 0): Bitmap {
    if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val scale = maxOf(width.toFloat() / info.size.width, height.toFloat() / info.size.height)
        if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var step = 1
    while (bounds.outWidth / (step * 2) >= width && bounds.outHeight / (step * 2) >= height) step *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = step })
}
