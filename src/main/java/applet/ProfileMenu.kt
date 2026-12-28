package applet

import android.content.ClipboardManager
import android.content.ClipData
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.foundation.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import android.content.Context
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val Handles = Regex("[a-zA-Z0-9_]{1,15}")

/** The menu of a profile. Reports have no native screen, so they open X. */
@Composable
fun PersonSheet(app: App, author: Author, bond: Bond?, own: Boolean) {
    val place = Site.profile(author.handle)
    val name = "@${author.handle}"
    SheetTitle(name)
    SheetRow("Share profile", Icons.Share) { app.hide(); app.share(place) }
    if (author.handle.matches(Handles)) SheetRow("Show QR code", Icons.QrCode) { app.open(CodeScreen(author.handle)) }
    SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(place)) }
    SheetRow("Send via Chat", Icons.Chat) { app.live?.let { app.passOn(it, null, Site.address(place)) } }
    if (own) {
        SheetRow("Drafts", Icons.File) { app.open(UnsentScreen()) }
        SheetRow("Lists you’re on", Icons.Lists) { app.open(ListedScreen(author.handle)) }
        SheetRow("Posts you liked", Icons.Heart) { app.open(OnXScreen(true)) }
        return
    }
    if (bond != null) SheetRow("Add to or remove from lists", Icons.Lists) { app.enlist(author) }
    SheetRow("Their lists", Icons.Lists) { app.lists(author.handle) }
    SheetRow("About this account", Icons.Info) { app.about(author.handle) }
    if (bond == null) return
    if (bond.follows) SheetRow("Turn off their reposts", Icons.Repost) { app.reveal(place, "Turn off reposts from $name") }
    SheetRow(if (bond.muting) "Unmute $name" else "Mute $name", if (bond.muting) Icons.SoundOn else Icons.SoundOff) { app.hide(); app.mute(author, !bond.muting) }
    SheetRow(if (bond.blocking) "Unblock $name" else "Block $name", Icons.Block) { app.hide(); app.block(author, !bond.blocking) }
    SheetRow("Report $name", Icons.Flag, colors.danger) { app.report(author) }
}

/** Newer phones say themselves that something was copied. */
fun App.copy(address: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", address))
    if (Build.VERSION.SDK_INT < 33) tell("Link copied")
}

/** A code that opens a profile when another phone's camera sees it. */
@Stable
class CodeScreen(private val handle: String) : Screen {
    override val key = "code:${handle.lowercase()}"
    override val place: Place? = null
    override val address = Site.profile(handle)
    override val bare = true
    override val rises = true

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "QR code", close = true)
        val rows = remember { profileCode(Site.address(Site.profile(handle))) }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            // Cameras read dark on light only, so the code keeps its colours in every theme.
            Canvas(Modifier.border(1.dp, colors.line, corner(12.dp)).background(Paper, corner(12.dp)).padding(24.dp).size(210.dp).semantics { contentDescription = "QR code of @$handle" }) {
                val step = (size.minDimension / rows.size).toInt().toFloat()
                val inset = ((size.minDimension - rows.size * step) / 2).toInt()
                for (y in rows.indices) for (x in rows.indices) if (rows[y][x]) drawRect(Ink, Offset(inset + x * step, inset + y * step), Size(step, step))
            }
            Label("@$handle", size = 19, color = colors.strong, weight = FontWeight.Bold)
            Label("Point a camera at this to open the profile.", size = 14.5, color = colors.quiet, align = TextAlign.Center)
            FlowRow(Modifier, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(10.dp)) {
                Pill("Share", quiet = true, height = 46.dp, glyph = Icons.Share) { app.shareCode(rows) }
                // The phone's own camera knows these codes, and the applet needs no camera of its own.
                Pill("Scan one", height = 46.dp, glyph = Icons.Camera) {
                    try { app.context.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
                    catch (_: ActivityNotFoundException) { app.tell("This phone has no camera app") }
                }
            }
        }
    }

    private companion object {
        val Paper = Color(0xFFFBF7EF)
        val Ink = Color(0xFF22100C)
    }
}
