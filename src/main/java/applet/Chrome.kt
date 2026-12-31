package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

val BarHeight = 56.dp
val TabsHeight = 46.dp

/** The bar at the foot, with its words. */
val NavHeight = 58.dp

/** The bars slide away while the reader moves down a list, and return as soon as they move up. */
@Stable
class Bars(private val scope: CoroutineScope) : NestedScrollConnection {
    /** 0 is shown and 1 is hidden. Read it only while drawing. */
    val hidden = Animatable(0f)
    private var shift by mutableFloatStateOf(0f)
    val level get() = shift
    /** They are out of sight, so nothing in them may be pressed, focused or read out. It changes in the very frame they come back. */
    val gone by derivedStateOf { shift >= .98f }
    /** Somebody who hears the screen has no way to see that they left, so for them the bars stay. */
    var fixed = false
        set(value) { field = value; if (value) show() }
    var travel = 1f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f && !fixed) shift = (shift - consumed.y / travel).coerceIn(0f, 1f)
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (shift > 0f && shift < 1f) {
            hidden.snapTo(shift)
            hidden.animateTo(if (shift > .5f) 1f else 0f, Motion.settle()) { shift = value }
        }
        return Velocity.Zero
    }

    fun show() {
        if (shift == 0f) return
        scope.launch { hidden.snapTo(shift); hidden.animateTo(0f, Motion.quick()) { shift = value } }
    }

    /** A list that is still at its top has nothing to put where the bars were, so they come back. */
    suspend fun over(scroll: LazyListState) {
        if (shift == 0f || scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > shift * travel) return
        hidden.snapTo(shift)
        hidden.animateTo(0f, Motion.quick()) { shift = value }
    }
}

@Composable
fun BottomBar(app: App, self: Self?, modifier: Modifier) {
    val (edge, mark) = colors.divider to colors.accent
    val at = animateFloatAsState(app.visits.tab.ordinal.toFloat(), Motion.settle(), label = "tab")
    Row(modifier.fillMaxWidth().background(colors.field).drawBehind {
        drawRect(edge, size = size.copy(height = 1.dp.toPx()))
        val width = size.width / Tab.entries.size
        drawRect(mark, Offset(width * at.value, 0f), Size(width, 2.dp.toPx()))
    }.navigationBarsPadding().height(NavHeight).selectableGroup()) {
        // The words stay readable without outgrowing the bar when the phone's text is large.
        val scale = LocalDensity.current.fontScale
        val size = 11.5f * minOf(1f, 1.25f / scale)
        for (tab in Tab.entries) {
            val chosen = app.visits.tab == tab
            val guard = LocalGuard.current
            val count = when (tab) { Tab.NOTIFICATIONS -> self?.notifications ?: 0; Tab.CHAT -> self?.messages ?: 0; else -> 0 }
            Column(Modifier.weight(1f).fillMaxHeight().combinedClickable(remember { MutableInteractionSource() }, Press, role = Role.Tab, onLongClickLabel = if (tab == Tab.EXPLORE) "Search X" else null,
                onLongClick = if (tab == Tab.EXPLORE) ({ app.find() }) else null) { app.choose(tab) }
                .semantics(mergeDescendants = true) { selected = chosen; contentDescription = if (count > 0 && guard?.open != false) "${tab.label}, $count new" else tab.label }.padding(top = 8.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                val ink by animateColorAsState(if (chosen) colors.accent else colors.quiet, Motion.quick(), label = "tab")
                // A count grown by large text spills over the icon and never moves the word below it.
                Box(Modifier.size(23.dp), Alignment.Center) {
                    Icon(tab.glyph, ink, size = 23.dp, wash = chosen)
                    if (tab == Tab.HOME && app.live?.feeds?.waiting == true) Spacer(Modifier.veiled().offset(13.dp, (-9).dp).size(7.dp).background(colors.chip, corner(4.dp)))
                    if (count > 0) Badge(count, Modifier.veiled().wrapContentSize(unbounded = true).offset(14.dp, (-7).dp))
                }
                Label(tab.label, Modifier.clearAndSetSemantics { }, size, ink, if (chosen) FontWeight.Bold else FontWeight.Medium, 1)
            }
        }
    }
}

/** How many are new. */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) =
    Box(modifier.defaultMinSize(16.dp, 16.dp).background(colors.chip, corner(8.dp)).padding(horizontal = 4.dp), Alignment.Center) {
        Label(if (count > 99) "99+" else count.toString(), size = 10.5, color = colors.onChip, weight = FontWeight.Bold, lines = 1)
    }

/** The reader's own picture at the top of a tab's first page. It opens the menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MenuButton(app: App, live: Live) =
    Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(onClickLabel = "Open menu", role = Role.Button,
        onLongClickLabel = "Switch account", onLongClick = { app.accounts() }) { app.menu() }.semantics { contentDescription = "Menu" }, Alignment.Center) {
        Avatar(live.account.self?.avatar.orEmpty(), 32.dp, Modifier.veiled())
    }

/** A page's own bar, with Back. */
@Composable
fun TopBar(app: App, title: String, detail: String = "", edge: Boolean = true, close: Boolean = false, leave: () -> Unit = { app.back() }, end: @Composable RowScope.() -> Unit = {}) {
    val line = colors.divider
    Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).then(if (edge) Modifier.drawBehind { drawRect(line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) } else Modifier)
        .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(if (close) Icons.Close else Icons.Back, if (close) "Close" else "Back", action = leave)
        Column(Modifier.padding(horizontal = 4.dp).weight(1f)) {
            Label(title, Modifier.semantics { heading() }, 18, colors.strong, FontWeight.Bold, 1, height = 22f)
            if (detail.isNotEmpty()) Label(detail, size = 12.5, color = colors.quiet, lines = 1, height = 16f)
        }
        end()
    }
}

/** The bar of a tab's first page, with the page's name in large letters. */
@Composable
fun MainBar(title: String, modifier: Modifier = Modifier, start: (@Composable () -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().height(BarHeight).padding(start = if (start == null) 16.dp else 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        start?.invoke()
        Label(title, Modifier.padding(start = if (start == null) 0.dp else 4.dp).weight(1f).semantics { heading() }, 24, colors.strong, FontWeight.Bold, 1, height = 28f, tracking = (-.02).em)
        end()
    }

@Composable
fun Avatar(url: String, size: Dp, modifier: Modifier = Modifier, square: Boolean = false, before: Dp = 0.dp) = with(androidx.compose.ui.platform.LocalDensity.current) {
    Picture(url, size.roundToPx(), modifier.size(size), if (square) corner(size / 8) else CircleShape, before = before.roundToPx())
}

/** No message stands over this while [on]. */
@Composable
fun Modifier.kept(app: App, on: Boolean = true): Modifier {
    if (!on) return this
    val key = remember { Any() }
    DisposableEffect(app) { onDispose { app.kept -= key } }
    return onGloballyPositioned { app.kept[key] = it.boundsInWindow() }
}

/** Moves a message down by [drop], and from there the shortest way off whatever is [kept]. It stays below [top]. */
private fun Modifier.beside(app: App, top: Int, drop: () -> Float) = layout { inner, limits ->
    val made = inner.measure(limits)
    layout(made.width, made.height) {
        val spot = coordinates?.positionInWindow() ?: Offset.Zero
        val wide = coordinates?.findRootCoordinates()?.size?.width ?: 0
        val base = Rect(spot + Offset(0f, drop()), Size(made.width.toFloat(), made.height.toFloat()))
        val gap = 8.dp.toPx()
        val taken = app.kept.values.filter { !it.isEmpty }
        val to = if (taken.none(base::overlaps)) base else taken.flatMap { listOf(
            base.translate(0f, it.top - gap - base.bottom), base.translate(0f, it.bottom + gap - base.top),
            base.translate(it.left - gap - base.right, 0f), base.translate(it.right + gap - base.left, 0f)) }
            .filter { place -> place.top >= top + gap && place.bottom <= base.bottom && place.left >= gap && place.right <= wide - gap && taken.none(place::overlaps) }
            .minByOrNull { (it.topLeft - base.topLeft).getDistance() } ?: base
        made.place((to.left - spot.x).roundToInt(), (to.top - spot.y).roundToInt())
    }
}

/** The message above the bottom bar, with at most one next step. */
@Composable
fun ToastHost(app: App) {
    var last by remember { mutableStateOf<Toast?>(null) }
    val shown = remember { Animatable(0f) }
    val patience = LocalAccessibilityManager.current
    val current = app.toast
    LaunchedEffect(current) {
        if (current != null) {
            last = current
            snapshotFlow { app.may(current) }.first { it }
            shown.animateTo(1f, Motion.rise())
            // The time runs only while there is something to read, and is longer for whoever asked Android for more of it.
            val plain = if (current.action == null) 3_000L else 6_000L
            val long = patience?.calculateRecommendedTimeoutMillis(plain, containsIcons = current.glyph != null, containsText = true, containsControls = current.action != null) ?: plain
            snapshotFlow { app.may(current) }.collectLatest { seen -> if (seen) { delay(long); app.quiet(current) } }
        } else {
            shown.animateTo(0f, Motion.fall())
            last = null
        }
    }
    val toast = last?.takeIf(app::meant) ?: return
    val bare = app.visits.top.bare
    Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = if (bare) app.visits.top.foot else NavHeight + 12.dp), Alignment.BottomCenter) {
        val shape = corner(14.dp)
        val drop = with(LocalDensity.current) { NavHeight.toPx() }
        val top = WindowInsets.statusBars.getTop(LocalDensity.current)
        Row(Modifier.beside(app, top) { if (bare) 0f else app.bars.level * drop }.passing { app.toast !== toast }.then(if (toast.owner == null) Modifier else Modifier.mine()).widthIn(max = 560.dp).fillMaxWidth().graphicsLayer { alpha = shown.value; translationY = if (app.kept.isEmpty()) (1f - shown.value) * 28.dp.toPx() else 0f }
            .shadow(8.dp, shape).clip(shape).background(colors.toast).pointerInput(toast) { detectVerticalDragGestures { _, by -> if (by > 6f) app.quiet(toast) } }
            .semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 48.dp).padding(start = 14.dp, end = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            toast.glyph?.let { Icon(it, colors.onToast, size = 19.dp) }
            Label(toast.text, Modifier.weight(1f).padding(vertical = 11.dp), 14.5, colors.onToast, lines = 3)
            toast.action?.let { action -> Say(action, color = colors.toastAction) {
                // One that is on its way out no longer answers.
                if (app.toast === toast && app.may(toast)) { app.quiet(toast); toast.run() }
            } }
        }
    }
}
