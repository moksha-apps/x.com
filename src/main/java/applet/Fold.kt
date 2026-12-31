package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

// A header over lists in tabs, as profiles, communities, lists and stories have it.

/** How far the header has gone up. 0 is open, and at [range] it is out of sight. */
@Stable
class Fold {
    var shift by mutableFloatStateOf(0f)
    var range = 0f
        private set
    /** Nearly all of the header is out of sight. */
    val closed by derivedStateOf { shift > 0f && shift > range * .88f }
    /** All of it is, so nothing in it may be pressed or focused. */
    val gone by derivedStateOf { shift > 0f && shift >= range }
    private var link: FoldScroll? = null

    /** What the lists under the header hand their scrolling to. */
    fun link(bars: Bars) = link ?: FoldScroll(this, bars).also { link = it }

    /** The header grows as its facts arrive. A closed one stays closed. */
    fun resize(to: Float) {
        if (to == range) return
        val closed = range > 0f && shift >= range
        range = to
        if (closed || shift > to) shift = to
    }
}

/** The header goes up before the list moves, and comes back once the list is at its top. */
class FoldScroll(private val fold: Fold, private val bars: Bars) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (available.y < 0f) move(available.y, source) else Offset.Zero
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0f) move(available.y, source) else Offset.Zero

    private fun move(by: Float, source: NestedScrollSource): Offset {
        val to = (fold.shift - by).coerceIn(0f, fold.range)
        val used = Offset(0f, fold.shift - to)
        if (used.y == 0f) return Offset.Zero
        fold.shift = to
        bars.onPostScroll(used, Offset.Zero, source)
        return used
    }
}

/** Puts [header] above a [body] of [sections], each of which has the fold's link. A finger on the header moves the open list too. */
@Composable
fun Folding(app: App, fold: Fold, pager: PagerState, sections: () -> List<Section>, header: @Composable () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    fun open() = sections().getOrNull(pager.currentPage)
    // A list can only be further down while the header is out of sight.
    LaunchedEffect(fold) {
        snapshotFlow { fold.shift < fold.range }.collect { shown ->
            if (shown) sections().forEach { if (it !== open()) it.scroll.requestScrollToItem(0) }
        }
    }
    val drag = rememberScrollableState { by -> open()?.let { -it.scroll.dispatchRawDelta(-by) } ?: 0f }
    Layout({
        Box((open()?.pull?.let { Modifier.nestedScroll(it) } ?: Modifier).nestedScroll(fold.link(app.bars)).scrollable(drag, Orientation.Vertical)
            .then(if (fold.closed) Modifier.clearAndSetSemantics { } else Modifier).sealed(false) { fold.gone }) { header() }
        Column(Modifier.background(colors.page), content = body)
    }, Modifier.fillMaxSize().clipToBounds()) { parts, limits ->
        val above = parts[0].measure(Constraints.fixedWidth(limits.maxWidth))
        fold.resize(above.height.toFloat())
        val below = parts[1].measure(Constraints.fixed(limits.maxWidth, limits.maxHeight))
        layout(limits.maxWidth, limits.maxHeight) {
            val top = above.height - fold.shift.roundToInt()
            below.placeWithLayer(0, top)
            // Above the lists, so that a face can travel over them to its place.
            above.placeWithLayer(0, top - above.height, 1f)
        }
    }
}
