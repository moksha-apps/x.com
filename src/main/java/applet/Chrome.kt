package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

val BarHeight = 56.dp
val TabsHeight = 48.dp

/** The bars slide away while the reader moves down a list, and return as soon as they move up. */
@Stable
class Bars : NestedScrollConnection {
    /** 0 is shown and 1 is hidden. Read it only while drawing. */
    val hidden = Animatable(0f)
    private var shift by mutableFloatStateOf(0f)
    val level get() = shift
    var travel = 1f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) shift = (shift - consumed.y / travel).coerceIn(0f, 1f)
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (shift > 0f && shift < 1f) {
            hidden.snapTo(shift)
            hidden.animateTo(if (shift > .5f) 1f else 0f, Motion.quick()) { shift = value }
        }
        return Velocity.Zero
    }

    fun show() { shift = 0f }

    /** A list that is still at its top has nothing to put where the bars were, so they come back. */
    suspend fun over(scroll: LazyListState) {
        if (shift == 0f || scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > shift * travel) return
        hidden.snapTo(shift)
        hidden.animateTo(0f, Motion.quick()) { shift = value }
    }
}

@Composable
fun BottomBar(app: App, self: Self?, modifier: Modifier) {
    val edge = colors.divider
    Row(modifier.fillMaxWidth().background(colors.page).drawBehind { drawRect(edge, size = size.copy(height = 1f)) }
        .navigationBarsPadding().height(56.dp).selectableGroup()) {
        for (tab in Tab.entries) {
            val chosen = app.visits.tab == tab
            val count = when (tab) { Tab.NOTIFICATIONS -> self?.notifications ?: 0; Tab.CHAT -> self?.messages ?: 0; else -> 0 }
            Box(Modifier.weight(1f).fillMaxHeight().combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Tab, onLongClickLabel = if (tab == Tab.EXPLORE) "Search X" else null,
                onLongClick = if (tab == Tab.EXPLORE) ({ app.find() }) else null) { app.choose(tab) }
                .semantics { selected = chosen; contentDescription = if (count > 0) "${tab.label}, $count new" else tab.label }, Alignment.Center) {
                Icon(if (chosen) tab.fill else tab.line, colors.strong)
                if (tab == Tab.HOME && app.live?.feeds?.waiting == true) Spacer(Modifier.offset(11.dp, (-10).dp).size(8.dp).background(colors.chip, CircleShape))
                if (count > 0) Box(Modifier.offset(10.dp, (-9).dp).defaultMinSize(16.dp, 16.dp).background(colors.chip, CircleShape).padding(horizontal = 4.dp), Alignment.Center) {
                    Label(if (count > 99) "99+" else count.toString(), size = 11, color = colors.onChip, lines = 1)
                }
            }
        }
    }
}

/** The reader's own picture at the top of a tab's first page. It opens the menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MenuButton(app: App, live: Live) =
    Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(onClickLabel = "Open menu", role = Role.Button,
        onLongClickLabel = "Switch account on X", onLongClick = { app.reveal(Place("/account/switch"), "Accounts") }) { app.menu() }.semantics { contentDescription = "Menu" }, Alignment.Center) {
        Avatar(live.account.self?.avatar.orEmpty(), 32.dp)
    }

/** A page's own bar, with Back. */
@Composable
fun TopBar(app: App, title: String, end: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Back, "Back") { app.back() }
        Label(title, Modifier.padding(start = 12.dp).weight(1f).semantics { heading() }, 20, colors.strong, FontWeight.Bold, 1)
        end()
    }

@Composable
fun Avatar(url: String, size: Dp, modifier: Modifier = Modifier, square: Boolean = false, before: Dp = 0.dp) = with(androidx.compose.ui.platform.LocalDensity.current) {
    Picture(url, size.roundToPx(), modifier.size(size), if (square) RoundedCornerShape(size / 8) else CircleShape, before = before.roundToPx())
}

/** The message at the top of the screen, with at most one next step. */
@Composable
fun ToastHost(app: App) {
    var last by remember { mutableStateOf<Toast?>(null) }
    val shown = remember { Animatable(0f) }
    val current = app.toast
    LaunchedEffect(current) {
        if (current != null) {
            last = current
            shown.animateTo(1f, Motion.rise())
            delay(if (current.glyph == Icons.Bookmark) 5_000 else if (current.action == null) 3_000 else 6_000)
            app.quiet(current)
        } else {
            shown.animateTo(0f, Motion.fall())
            last = null
        }
    }
    val toast = last ?: return
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp, start = 24.dp, end = 24.dp), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 340.dp).width(IntrinsicSize.Max).graphicsLayer { alpha = shown.value; translationY = (shown.value - 1f) * 40.dp.toPx() }
            .clip(RoundedCornerShape(18.dp)).background(colors.toast).pointerInput(Unit) { detectTapGestures { } }.semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                toast.glyph?.let { Icon(it, colors.onToast, Modifier.padding(end = 10.dp), 20.dp) }
                Label(toast.text, Modifier.weight(1f, false), 15, colors.onToast, FontWeight.Medium)
            }
            toast.action?.let { action ->
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 36.dp).clip(RoundedCornerShape(10.dp)).background(colors.onToast.copy(alpha = .16f))
                    .clickable(role = Role.Button) { app.quiet(toast); toast.run() }.padding(horizontal = 24.dp), Alignment.Center) {
                    Label(action, size = 15, color = colors.onToast, weight = FontWeight.Bold, lines = 1)
                }
            }
        }
    }
}
