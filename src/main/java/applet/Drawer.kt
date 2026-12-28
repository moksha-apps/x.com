package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

private class DrawerRow(val label: String, val glyph: Glyph, val open: (App, Self) -> Unit)

private fun site(label: String, glyph: Glyph, place: Place) = DrawerRow(label, glyph) { app, _ -> app.reveal(place, label) }

/** What the menu leads to. Each opens a native screen, or X while there is none. */
private val rows = listOf(
    DrawerRow("Profile", Icons.Person) { app, self -> app.person(self.handle) },
    DrawerRow("Saved", Icons.Bookmark) { app, _ -> app.open(HistoryScreen()) },
    DrawerRow("Likes", Icons.Heart) { app, _ -> app.open(HistoryScreen(onLikes = true)) },
    DrawerRow("Lists", Icons.Lists) { app, self -> app.lists(self.handle) },
    DrawerRow("Communities", Icons.Communities) { app, _ -> app.communities() },
    DrawerRow("Spaces", Icons.Mic) { app, _ -> app.open(SearchScreen("filter:spaces", opened = 1)) },
    DrawerRow(DRAFTS, Icons.File) { app, _ -> app.unsent() },
    site("Creator Studio", Icons.Poll, Place("/i/jf/creators/studio")),
    site("Premium", Icons.Premium, Place("/i/premium_sign_up")),
    DrawerRow("Settings and privacy", Icons.Settings) { app, _ -> app.settings() },
)

private const val DRAFTS = "Drafts"

private fun App.relations(self: Self, kind: String) {
    closeMenu()
    relations(Author(self.id, self.name, self.handle, self.avatar, "", false, "", false, false), kind)
}

@Composable
fun Drawer(app: App, self: Self?) {
    val open = app.drawer
    val width = minOf(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp * .81f, 360.dp)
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
        val scrim = colors.scrim
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = open.value) }
            .pointerInput(Unit) { detectTapGestures { app.closeMenu() } }.then(drag))
        Row(Modifier.width(width).fillMaxHeight().graphicsLayer { translationX = (open.value - 1f) * size.width }.background(colors.field).then(drag)
            .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "Menu" }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).systemBarsPadding().padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 16.dp), verticalAlignment = Alignment.Top) {
                    Avatar(self?.avatar.orEmpty(), 52.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Open profile") { app.closeMenu(); self?.let { app.person(it.handle) } })
                    Spacer(Modifier.weight(1f))
                    Tap(Icons.Switch, "Switch account", tint = colors.link) { app.closeMenu(); app.accounts() }
                }
                Label(self?.name.orEmpty(), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), 18, colors.strong, FontWeight.Bold, 2)
                Label("@" + self?.handle.orEmpty(), Modifier.padding(horizontal = 16.dp), 13, colors.quiet, lines = 1)
                FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) {
                    if (self != null) Tally(self.following, "following") { app.relations(self, "following") }
                    if (self != null) Tally(self.followers, "followers") { app.relations(self, "followers") }
                }
                Divider()
                for (row in rows) {
                    val kept = if (row.label == DRAFTS) app.live?.drafts?.list?.count { it.stage != Stage.OPEN } ?: 0 else 0
                    Line(row.label, glyph = row.glyph, value = if (kept > 0) "$kept" else "", leads = false) { app.closeMenu(); self?.let { row.open(app, it) } }
                    Divider()
                }
            }
            val edge = colors.line
            Spacer(Modifier.width(1.dp).fillMaxHeight().background(edge))
        }
    }
}

@Composable
private fun Tally(count: Long, word: String, open: () -> Unit) = Row(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = open).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    // X may not have said how many yet.
    if (count >= 0) Label("%,d ".format(count), size = 14, color = colors.strong, weight = FontWeight.Bold)
    Label(word, size = 14, color = colors.quiet)
}
