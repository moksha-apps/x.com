package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
}

@Composable
fun BottomBar(app: App, self: Self?, modifier: Modifier) {
    val edge = colors.divider
    Row(modifier.fillMaxWidth().background(colors.page).drawBehind { drawRect(edge, size = size.copy(height = 1f)) }
        .navigationBarsPadding().height(56.dp).selectableGroup()) {
        for (tab in Tab.entries) {
            val chosen = app.visits.tab == tab
            Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { app.choose(tab) }
                .semantics { selected = chosen; contentDescription = tab.label }, Alignment.Center) {
                Icon(if (chosen) tab.fill else tab.line, colors.strong)
                val count = when (tab) { Tab.NOTIFICATIONS -> self?.notifications ?: 0; Tab.CHAT -> self?.messages ?: 0; else -> 0 }
                if (tab == Tab.HOME && app.live?.feeds?.waiting == true) Spacer(Modifier.offset(11.dp, (-10).dp).size(8.dp).background(colors.chip, CircleShape))
                if (count > 0) Box(Modifier.offset(10.dp, (-9).dp).defaultMinSize(16.dp, 16.dp).background(colors.chip, CircleShape).padding(horizontal = 4.dp), Alignment.Center) {
                    Label(if (count > 99) "99+" else count.toString(), size = 11, color = colors.onChip, lines = 1)
                }
            }
        }
    }
}

/** A page's own bar, with Back. */
@Composable
fun TopBar(app: App, title: String, end: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(Icons.Back, "Back") { app.back() }
        Label(title, Modifier.padding(start = 12.dp).weight(1f).semantics { heading() }, 20, colors.strong, FontWeight.Bold, 1)
        end()
    }

private class DrawerRow(val label: String, val glyph: Glyph, val open: (App, Self) -> Unit)

private fun site(label: String, glyph: Glyph, place: (Self) -> Place) = DrawerRow(label, glyph) { app, self -> app.reveal(place(self), label) }

/** The drawer's rows. Each opens a native screen, or X while there is none. */
private val main = listOf(
    site("Profile", Icons.Person) { Site.profile(it.handle) },
    site("Premium", Icons.SealLine) { Place("/i/premium_sign_up") },
    site("Communities", Icons.Communities) { Site.profile(it.handle, "/communities") },
    DrawerRow("History", Icons.Bookmark) { app, _ -> app.open(HistoryScreen()) },
    site("Lists", Icons.Lists) { Site.profile(it.handle, "/lists") },
    site("Creator Studio", Icons.Rocket) { Place("/i/jf/creators/studio") },
)

@Composable
fun Drawer(app: App, self: Self?) {
    val open = app.drawer
    val width = minOf(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 52.dp, 360.dp)
    app.menuWidth = with(androidx.compose.ui.platform.LocalDensity.current) { width.toPx() }
    val away by remember { derivedStateOf { open.value == 0f && !open.isRunning } }
    // Building the menu takes longer than a swipe, so it is made ahead, once the first posts are in, and then only hidden.
    var made by remember { mutableStateOf(false) }
    LaunchedEffect(self != null) { if (self != null) { delay(1_500); made = true } }
    if (away && !made) return
    Box(Modifier.fillMaxSize().layout { inner, limits ->
        val placed = inner.measure(limits)
        layout(placed.width, placed.height) { if (!away) placed.place(0, 0) }
    }) {
        val drag = Modifier.draggable(rememberDraggableState { app.dragMenu(it) }, Orientation.Horizontal, onDragStopped = { app.settleMenu(it) })
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = .4f * open.value) }
            .pointerInput(Unit) { detectTapGestures { app.closeMenu() } }.then(drag))
        Column(Modifier.width(width).fillMaxHeight().graphicsLayer { translationX = (open.value - 1f) * size.width }
            .clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)).background(colors.page).then(drag)
            .pointerInput(Unit) { detectTapGestures { } }.systemBarsPadding().semantics { paneTitle = "Menu" }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(self?.avatar.orEmpty(), 40.dp)
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable { app.closeMenu(); app.reveal(Place("/account/switch"), "Accounts") }, Alignment.Center) {
                        Box(Modifier.size(22.dp).border(1.6.dp, colors.strong, CircleShape), Alignment.Center) { Icon(Icons.More, colors.strong, size = 13.dp, label = "Accounts") }
                    }
                }
                Label(self?.name.orEmpty(), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), 20, colors.strong, FontWeight.Bold, 1)
                Label("@" + self?.handle.orEmpty(), Modifier.padding(start = 16.dp, top = 3.dp), 15, colors.quiet, lines = 1)
                Row(Modifier.padding(start = 16.dp, top = 9.dp, bottom = 18.dp)) {
                    if (self != null && self.following >= 0) Tally(self.following, "Following")
                    if (self != null && self.followers >= 0) Tally(self.followers, "Followers", Modifier.padding(start = 12.dp))
                }
                Divider(Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
                for (row in main) Line(row, 56.dp, 24.dp, 20, FontWeight.Bold) { app.closeMenu(); self?.let { row.open(app, it) } }
                Divider(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                Line(DrawerRow("Settings and privacy", Icons.Settings) { _, _ -> }, 48.dp, 20.dp, 16, FontWeight.Medium) { app.closeMenu(); app.reveal(Site.settings, "Settings") }
                Line(DrawerRow("Help Center", Icons.Help) { _, _ -> }, 48.dp, 20.dp, 16, FontWeight.Medium) { app.closeMenu(); app.link("https://help.x.com/") }
            }
            Tap(if (colors.dark) Icons.Moon else Icons.Sun, "Display", Modifier.padding(start = 4.dp, bottom = 8.dp)) { app.show { LookSheet(app) } }
        }
    }
}

@Composable
private fun Tally(count: Long, word: String, modifier: Modifier = Modifier) = Row(modifier) {
    Label(short(count), size = 14, color = colors.strong, weight = FontWeight.Bold)
    Label(" $word", size = 14, color = colors.quiet)
}

@Composable
private fun Line(row: DrawerRow, height: Dp, icon: Dp, size: Int, weight: FontWeight, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = height).clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(row.glyph, colors.strong, size = icon)
        Label(row.label, Modifier.padding(start = if (icon > 20.dp) 12.dp else 13.dp), size, colors.strong, weight, 1)
    }

@Composable
fun Avatar(url: String, size: Dp, modifier: Modifier = Modifier, square: Boolean = false) =
    Picture(url, with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }, modifier.size(size), if (square) RoundedCornerShape(size / 8) else CircleShape)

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
            delay(if (current.action == null) 3_000 else 6_000)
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
