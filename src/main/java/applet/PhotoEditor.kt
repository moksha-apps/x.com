package applet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import computer.nirvana.moksha.runtime.FileGrant
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.*

internal enum class Crop(val label: String, val ratio: Float) {
    ORIGINAL("Original", 0f), WIDE("Wide", 16f / 9), SQUARE("Square", 1f), TALL("Tall", 4f / 5)
}

internal data class FrameBounds(val left: Int, val top: Int, val width: Int, val height: Int)

/** What is changed about a photo: quarter [turn]s first, then the [crop], which [offset] and [slide] move from -4 to 4, and the light. */
internal data class Adjustment(val crop: Crop = Crop.ORIGINAL, val offset: Int = 0, val exposure: Int = 0, val turn: Int = 0, val slide: Float = 0f) {
    val sideways get() = turn % 2 != 0

    fun bounds(w: Int, h: Int): FrameBounds {
        val ratio = crop.ratio
        if (ratio == 0f) return FrameBounds(0, 0, w, h)
        val width = (h * ratio).roundToInt().coerceIn(1, w)
        val height = (w / ratio).roundToInt().coerceIn(1, h)
        val fraction = ((offset + slide).coerceIn(-4f, 4f) + 4) / 8f
        return FrameBounds(((w - width) * fraction).roundToInt(), ((h - height) * fraction).roundToInt(), width, height)
    }

    val gain get() = 2f.pow(exposure.coerceIn(-4, 4) / 2f)

    fun render(source: Bitmap): Bitmap {
        val w = if (sideways) source.height else source.width
        val h = if (sideways) source.width else source.height
        val (x, y, width, height) = bounds(w, h)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(light(gain)) }
        Canvas(result).apply {
            translate(-x.toFloat(), -y.toFloat())
            translate(w / 2f, h / 2f)
            rotate(90f * turn)
            translate(-source.width / 2f, -source.height / 2f)
            drawBitmap(source, 0f, 0f, paint)
        }
        return result
    }
}

private fun light(gain: Float) = floatArrayOf(gain, 0f, 0f, 0f, 0f, 0f, gain, 0f, 0f, 0f, 0f, 0f, gain, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

/** How many half steps of light bring a photo to an even brightness. Never so many that a night becomes a day. */
private fun evened(source: Bitmap): Int {
    val small = Bitmap.createScaledBitmap(source, 24, 24, true)
    val points = IntArray(24 * 24).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) }
    val mean = points.map { (.299 * (it shr 16 and 255) + .587 * (it shr 8 and 255) + .114 * (it and 255)) / 255 }.average().coerceIn(.02, 1.0)
    return (2 * log2(.48 / mean)).roundToInt().coerceIn(-2, 3)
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

/** Turns, crops and lightens the photos of one post that X does not have yet. Nothing holds until Done. */
@Composable
internal fun PhotoEditor(app: App, screen: ComposerScreen, first: Upload, close: () -> Unit) {
    val shots = remember { screen.draft.part.shots.filter { it.pending != null && it.picture != null }.ifEmpty { listOf(first) } }
    val edits = remember { mutableStateMapOf<Upload, Adjustment>().apply { shots.forEach { put(it, it.edit) } } }
    var shot by remember { mutableStateOf(first) }
    val changed = shots.any { edits[it] != it.edit }
    val leave = { if (changed) app.ask("Discard your edits?", "The photos stay as they were.", "Discard") { close() } else close() }
    screen.Guard(leave)
    TopBar(app, if (shots.size > 1) "Edit photos" else "Edit photo", close = true, leave = leave) { SaveButton("Done", false, true) { edits.forEach { (one, edit) -> one.edit = edit }; close() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        key(shot) { CropStage(edits[shot] ?: Adjustment(), requireNotNull(shot.picture)) { edits[shot] = it(edits[shot] ?: Adjustment()) } }
        if (shots.size > 1) Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).selectableGroup(), Arrangement.spacedBy(8.dp)) {
            shots.forEachIndexed { at, one ->
                val on = one === shot
                Image(requireNotNull(one.picture), "Photo ${at + 1}", Modifier.size(52.dp).clip(corner(10.dp)).border(if (on) 2.dp else 1.dp, if (on) colors.accent else colors.line, corner(10.dp)).selectable(on, role = Role.Tab) { shot = one }, contentScale = ContentScale.Crop)
            }
        }
        val edit = edits[shot] ?: Adjustment()
        Chips(Modifier.padding(top = 14.dp)) { for (crop in Crop.entries) Chip(crop.label, crop == edit.crop) { edits[shot] = edit.copy(crop = crop, offset = 0, slide = 0f) } }
        val scope = rememberCoroutineScope()
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(2.dp)) {
            Tap(Icons.Reload, "Rotate") { edits[shot] = edit.copy(turn = (edit.turn + 1) % 4, offset = 0, slide = 0f) }
            val lit = edit.exposure != 0
            Tap(Icons.Wand, "Improve the light", Modifier.semantics { stateDescription = if (lit) "On" else "Off" }.background(if (lit) colors.soft else Color.Transparent, corner(24.dp)), if (lit) colors.accent else colors.strong) {
                val one = shot
                if (lit) edits[one] = edit.copy(exposure = 0)
                else scope.launch {
                    val steps = withContext(Dispatchers.Default) { evened(requireNotNull(one.picture).asAndroidBitmap()) }
                    if (steps == 0) app.tell("The light is fine as it is") else edits[one] = (edits[one] ?: Adjustment()).copy(exposure = steps)
                }
            }
        }
        if (edit != Adjustment()) Label("An edited photo goes out at up to 1,024 pixels, as a still picture and without where it was taken.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 13, colors.quiet)
    }
}

/** The whole photo on a dark ground, with the part that stays inside a frame. The frame follows a finger. */
@Composable
private fun CropStage(edit: Adjustment, picture: ImageBitmap, change: ((Adjustment) -> Adjustment) -> Unit) {
    val now by rememberUpdatedState(edit)
    // Counted on, so that the fourth turn goes on in the same direction.
    var turns by remember { mutableIntStateOf(edit.turn) }
    LaunchedEffect(edit.turn) { turns += Math.floorMod(edit.turn - turns, 4) }
    val angle = animateFloatAsState(turns * 90f, Motion.back(), label = "turn")
    val gain = animateFloatAsState(edit.gain, Motion.quick(), label = "light")
    var held by remember { mutableStateOf(false) }
    val w = if (edit.sideways) picture.height else picture.width
    val h = if (edit.sideways) picture.width else picture.height
    val bounds = edit.bounds(w, h)
    val frame = animateRectAsState(Rect(bounds.left / w.toFloat(), bounds.top / h.toFloat(), (bounds.left + bounds.width) / w.toFloat(), (bounds.top + bounds.height) / h.toFloat()), if (held) snap() else Motion.quick(), label = "frame")
    val dark = Color(0xFF1D0D0B)
    val cream = Color(0xFFF7F0E3)
    val moves = bounds.width < w || bounds.height < h
    fun nudge(by: Float) = change { it.copy(slide = (it.offset + it.slide + by).coerceIn(-4f, 4f) - it.offset) }
    Spacer(Modifier.fillMaxWidth().height(370.dp).background(dark).clipToBounds().padding(20.dp).semantics {
        contentDescription = "Photo, ${edit.crop.label.lowercase()} crop" + if (edit.turn > 0) ", turned" else ""
        role = Role.Image
        if (moves) customActions = listOf(CustomAccessibilityAction(if (bounds.width < w) "Move frame left" else "Move frame up") { nudge(-1f); true }, CustomAccessibilityAction(if (bounds.width < w) "Move frame right" else "Move frame down") { nudge(1f); true })
    }.pointerInput(moves) {
        if (moves) detectDragGestures({ held = true }, { held = false }, { held = false }) { event, by ->
            event.consume()
            val (wide, high) = if (now.sideways) picture.height to picture.width else picture.width to picture.height
            val scale = minOf(size.width / wide.toFloat(), size.height / high.toFloat())
            val box = now.bounds(wide, high)
            val free = (if (box.width < wide) wide - box.width else high - box.height) * scale
            if (free > 0) nudge((if (box.width < wide) by.x else by.y) / free * 8)
        }
    }.drawBehind {
        val turn = Math.toRadians(angle.value.toDouble())
        val wide = abs(picture.width * cos(turn)) + abs(picture.height * sin(turn))
        val high = abs(picture.width * sin(turn)) + abs(picture.height * cos(turn))
        val scale = minOf(size.width / wide, size.height / high).toFloat()
        val shown = Size(picture.width * scale, picture.height * scale)
        rotate(angle.value) {
            drawImage(picture, dstOffset = IntOffset(((size.width - shown.width) / 2).roundToInt(), ((size.height - shown.height) / 2).roundToInt()), dstSize = IntSize(shown.width.roundToInt(), shown.height.roundToInt()),
                colorFilter = ColorFilter.colorMatrix(ColorMatrix(light(gain.value))))
        }
        // Where the photo lies once it has turned.
        val still = minOf(size.width / w, size.height / h)
        val (left, top) = (size.width - w * still) / 2 to (size.height - h * still) / 2
        val box = frame.value.run { Rect(left + this.left * w * still, top + this.top * h * still, left + right * w * still, top + this.bottom * h * still) }
        clipRect(box.left, box.top, box.right, box.bottom, ClipOp.Difference) { drawRect(dark.copy(alpha = .62f), Offset(-20.dp.toPx(), -20.dp.toPx()), Size(size.width + 40.dp.toPx(), size.height + 40.dp.toPx())) }
        drawRect(cream, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
    })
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
