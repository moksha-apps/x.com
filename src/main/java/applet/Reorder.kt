package applet

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/** Moves rows of a list with a finger on their handle. The rows it passes make room, and [done] hears the new order once it is let go. */
@Stable
class Reorder(private val scroll: LazyListState, private val done: (List<String>) -> Unit) {
    var order by mutableStateOf(emptyList<String>())
    var held by mutableStateOf<String?>(null)
        private set
    private var shift by mutableFloatStateOf(0f)
    private var before = emptyList<String>()

    /** How far the held row is from the place it has now. */
    fun shift(key: String) = if (held == key) shift else 0f

    fun lift(key: String) { held = key; shift = 0f; before = order }

    fun drag(by: Float): Float {
        val key = held ?: return 0f
        shift += by
        val rows = scroll.layoutInfo.visibleItemsInfo
        val mine = rows.find { it.key == key } ?: return 0f
        val middle = mine.offset + shift + mine.size / 2f
        val over = rows.find { it.key != key && it.key in order && middle > it.offset && middle < it.offset + it.size }
        if (over != null) {
            val (from, to) = order.indexOf(key) to order.indexOf(over.key as String)
            val passed = if (to > from) middle > over.offset + over.size / 2f else middle < over.offset + over.size / 2f
            if (passed) {
                shift += if (to > from) -over.size.toFloat() else over.size.toFloat()
                order = order.toMutableList().apply { add(to, removeAt(from)) }
            }
        }
        // Near an edge the list goes on by itself.
        val info = scroll.layoutInfo
        val (top, bottom) = mine.offset + shift to mine.offset + shift + mine.size
        return if (top < info.viewportStartOffset && by < 0) by else if (bottom > info.viewportEndOffset && by > 0) by else 0f
    }

    fun drop() { if (held == null) return; held = null; shift = 0f; done(order) }

    /** The finger was cut off, so nothing was chosen. */
    fun stop() { if (held == null) return; held = null; shift = 0f; order = before }

    fun move(key: String, by: Int) { order = order.moved(key, by); done(order) }

    suspend fun roll(by: Float) { if (by != 0f) scroll.scrollBy(by) }
}

/** The row that is being moved lies above the others. */
@Composable
fun Modifier.lifted(moves: Reorder, key: String): Modifier {
    val up = animateFloatAsState(if (moves.held == key) 1f else 0f, Motion.quick(), label = "lift")
    return zIndex(if (moves.held == key) 1f else 0f).graphicsLayer { translationY = moves.shift(key); shadowElevation = 6.dp.toPx() * up.value }
}

@Composable
fun Handle(moves: Reorder, key: String, name: String) {
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    Box(Modifier.size(48.dp).pointerInput(moves, key) {
        detectDragGestures({ touch.performHapticFeedback(HapticFeedbackType.LongPress); moves.lift(key) }, { moves.drop() }, { moves.stop() }) { change, by ->
            change.consume()
            val roll = moves.drag(by.y)
            if (roll != 0f) scope.launch { moves.roll(roll) }
        }
    }.semantics {
        contentDescription = "Reorder $name"
        customActions = listOf(CustomAccessibilityAction("Move up") { moves.move(key, -1); true }, CustomAccessibilityAction("Move down") { moves.move(key, 1); true })
    }, Alignment.Center) { Icon(Icons.Rows, colors.quiet) }
}
