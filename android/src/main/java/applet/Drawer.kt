package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

private class DrawerRow(val label: String, val glyph: Glyph, val open: (App, Self) -> Unit)

private fun site(label: String, glyph: Glyph, place: (Self) -> Place) = DrawerRow(label, glyph) { app, self -> app.reveal(place(self), label) }

/** The drawer's rows. Each opens a native screen, or X while there is none. */
private val main = listOf(
    DrawerRow("Profile", Icons.Person) { app, self -> app.person(self.handle) },
    site("Premium", Icons.SealLine) { Place("/i/premium_sign_up") },
    site("Communities", Icons.Communities) { Site.profile(it.handle, "/communities") },
    DrawerRow("History", Icons.Bookmark) { app, _ -> app.open(HistoryScreen()) },
    DrawerRow("Lists", Icons.Lists) { app, self -> app.lists(self.handle) },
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
                    Avatar(self?.avatar.orEmpty(), 40.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Open profile") { app.closeMenu(); self?.let { app.person(it.handle) } })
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
                Line(DrawerRow("Settings and privacy", Icons.Settings) { _, _ -> }, 48.dp, 20.dp, 16, FontWeight.Medium) { app.closeMenu(); app.settings() }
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
