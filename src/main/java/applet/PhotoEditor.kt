package applet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.FileGrant
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class Crop(val label: String, val ratio: Float) {
    ORIGINAL("Original", 0f), SQUARE("Square", 1f), WIDE("Landscape", 16f / 9), TALL("Portrait", 4f / 5)
}

internal data class FrameBounds(val left: Int, val top: Int, val width: Int, val height: Int)

internal data class Adjustment(val crop: Crop = Crop.ORIGINAL, val offset: Int = 0, val exposure: Int = 0) {
    fun bounds(w: Int, h: Int): FrameBounds {
        val ratio = crop.ratio
        if (ratio == 0f) return FrameBounds(0, 0, w, h)
        val width = (h * ratio).roundToInt().coerceIn(1, w)
        val height = (w / ratio).roundToInt().coerceIn(1, h)
        val fraction = (offset.coerceIn(-4, 4) + 4) / 8f
        return FrameBounds(((w - width) * fraction).roundToInt(), ((h - height) * fraction).roundToInt(), width, height)
    }

    val gain get() = 2f.pow(exposure.coerceIn(-4, 4) / 2f)

    fun render(source: Bitmap): Bitmap {
        val (x, y, width, height) = bounds(source.width, source.height)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            val g = gain
            colorFilter = ColorMatrixColorFilter(floatArrayOf(
                g,0f,0f,0f,0f, 0f,g,0f,0f,0f, 0f,0f,g,0f,0f, 0f,0f,0f,1f,0f))
        }
        Canvas(result).drawBitmap(source, Rect(x, y, x + width, y + height), Rect(0, 0, width, height), paint)
        return result
    }
}

@Composable
internal fun photoPreview(shot: Upload): androidx.compose.ui.graphics.ImageBitmap {
    val source = requireNotNull(shot.picture)
    val edit = shot.edit
    if (edit == Adjustment()) return source
    val preview by produceState(source, edit) {
        value = withContext(Dispatchers.Default) { edit.render(source.asAndroidBitmap()).asImageBitmap() }
    }
    return preview
}

@Composable
internal fun PhotoEditor(shot: Upload, close: () -> Unit) {
    val source = shot.picture ?: return
    var edit by remember(shot) { mutableStateOf(shot.edit) }
    val preview by produceState<Bitmap?>(null, edit) {
        val requested = edit
        value = withContext(Dispatchers.Default) { requested.render(source.asAndroidBitmap()) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Back, "Cancel changes") { close() }
        Label("Edit photo", Modifier.weight(1f), 18, colors.strong)
        Pill("Reset", quiet = true) { edit = Adjustment() }
        Pill("Done") { shot.edit = edit; close() }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        preview?.let { Image(it.asImageBitmap(), "Edited preview", Modifier.fillMaxWidth().heightIn(max = 300.dp)) }
        val bounds = edit.bounds(source.width, source.height)
        Label(if (edit == Adjustment()) "Original file" else "Edited copy · ${bounds.width} × ${bounds.height} pixels · still image",
            Modifier.padding(vertical = 12.dp), 14, colors.quiet)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (crop in Crop.entries) Chip(crop.label, crop == edit.crop) { edit = edit.copy(crop = crop, offset = 0) }
        }
        if (edit.crop != Crop.ORIGINAL) Adjust(if (bounds.width < source.width) "Horizontal position" else "Vertical position", edit.offset) {
            edit = edit.copy(offset = it)
        }
        Adjust("Exposure", edit.exposure) { edit = edit.copy(exposure = it) }
        Label("Editing uses the preview and removes animation and metadata. Reset to attach the original.", color = colors.quiet, size = 14)
    }
}

@Composable
private fun Adjust(label: String, value: Int, set: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f))
        Tap(Icons.Minus, "Decrease $label") { set((value - 1).coerceAtLeast(-4)) }
        Label(if (label == "Exposure") "${value / 2f} EV" else value.toString())
        Tap(Icons.Plus, "Increase $label") { set((value + 1).coerceAtMost(4)) }
    }
}

/** The runtime reads the file until the attachment step finishes. No path enters the draft. */
internal suspend fun Live.withPhoto(app: App, shot: Upload, attach: suspend (FileGrant) -> Unit) {
    val grant = shot.pending ?: return
    if (shot.edit == Adjustment()) return attach(grant)
    val source = requireNotNull(shot.picture)
    val file = File.createTempFile("photo-", ".png", app.context.cacheDir)
    try {
        withContext(Dispatchers.IO) {
            val bitmap = shot.edit.render(source.asAndroidBitmap())
            try {
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
        }
        val edited = session.offerFiles(PRIMARY, listOf(file)).single()
        try { attach(edited) } finally { withContext(NonCancellable) { runCatching { session.release(edited) } } }
    } finally { file.delete() }
}
