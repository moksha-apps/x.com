package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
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
    DrawerRow("Saved", Icons.Bookmark) { app, _ -> app.open(SavedScreen()) },
    DrawerRow("Likes", Icons.Heart) { app, _ -> app.open(OnXScreen(true)) },
    DrawerRow("Lists", Icons.Lists) { app, self -> app.lists(self.handle) },
    DrawerRow("Communities", Icons.Communities) { app, _ -> app.communities() },
    DrawerRow("Spaces", Icons.Mic) { app, _ -> app.open(SpacesScreen()) },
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

/**
 * The menu. Until somebody is known it shows its rows without a name, and none of them leads anywhere yet. Later the name, the
 * picture and the numbers hide whenever the proof ends. The rows stay, since they are the same for everybody.
 */
@Composable
fun Drawer(app: App, self: Self?) {
    val open = app.drawer
    val known = self != null
    val width = minOf(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp * .81f, 360.dp)
    app.menuWidth = with(androidx.compose.ui.platform.LocalDensity.current) { width.toPx() }
    val away by remember { derivedStateOf { open.value == 0f && !open.isRunning } }
    // Building the menu takes longer than a swipe, so it is made ahead, once the first posts are in, and then only hidden.
    var made by remember { mutableStateOf(false) }
    LaunchedEffect(self != null) { if (self != null) { delay(1_500); made = true } }
    if (!made && away) return
    // Closing, it no longer answers.
    val shut = { open.targetValue == 0f }
    Box(Modifier.fillMaxSize()) {
        val drag = Modifier.draggable(rememberDraggableState { app.dragMenu(it) }, Orientation.Horizontal, onDragStopped = { app.settleMenu(it) })
        // This covers the whole page, so it has a place only while the menu is out. Hidden, no touch meant for the page can end there.
        Spacer(Modifier.placed { !away }.fillMaxSize().sealed(false, shut).graphicsLayer { alpha = open.value }.background(colors.scrim)
            .pointerInput(Unit) { detectTapGestures { app.closeMenu() } }.then(drag))
        // The panel is drawn once, as one picture, and that picture moves. Hidden, it stands so far out that no touch at the edge reaches it.
        Row(Modifier.width(width).fillMaxHeight().graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
            translationX = if (away) -2f * size.width else (open.value - 1f) * size.width
        }.sealed(false, shut).background(colors.field).then(drag)
            .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "Menu" }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).systemBarsPadding().padding(bottom = 12.dp)) {
                if (!known) Nobody() else Veil(stand = { Nobody() }) { Column {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 16.dp), verticalAlignment = Alignment.Top) {
                        Avatar(self.avatar, 52.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Open profile") { app.closeMenu(); app.person(self.handle) })
                        Spacer(Modifier.weight(1f))
                        Tap(Icons.Switch, "Switch account", tint = colors.link) { app.closeMenu(); app.accounts() }
                    }
                    Label(self.name, Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), 18, colors.strong, FontWeight.Bold, 2)
                    Label("@${self.handle}", Modifier.padding(horizontal = 16.dp), 13, colors.quiet, lines = 1)
                    FlowRow(Modifier.heightIn(min = 50.dp).padding(start = 16.dp, end = 16.dp, bottom = 6.dp), Arrangement.spacedBy(16.dp)) {
                        Tally(self.following, "following") { app.relations(self, "following") }
                        Tally(self.followers, if (self.followers == 1L) "follower" else "followers") { app.relations(self, "followers") }
                    }
                } }
                Divider()
                for (row in rows) {
                    val kept = if (known && marked() && row.label == DRAFTS) app.live?.drafts?.list?.count { it.stage != Stage.OPEN } ?: 0 else 0
                    Line(row.label, if (known) Modifier else Modifier.alpha(.45f).semantics { disabled() }, glyph = row.glyph, value = if (kept > 0) "$kept" else "", leads = false, open = if (known) ({ app.closeMenu(); row.open(app, self) }) else null)
                    Divider()
                }
            }
            val edge = colors.line
            Spacer(Modifier.width(1.dp).fillMaxHeight().background(edge))
        }
    }
}

/** The head of the menu while X has not said who is signed in. It is as high as the other one. */
@Composable
private fun Nobody() {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(600); late = true }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        Spacer(Modifier.size(52.dp).background(colors.bones, CircleShape))
        Label(if (late) "Checking your account" else "", Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, 18, colors.quiet, FontWeight.Medium, 1)
        Label("", size = 13, lines = 1)
        Spacer(Modifier.height(50.dp))
    }
}
