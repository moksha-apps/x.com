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
    val live = app.live ?: return
    val handle = live.feeds.handle(author.id, author.handle)
    val name = "@$handle"
    SheetTitle(name)
    // Each row asks again when it is pressed, since X can say otherwise in between.
    Theirs(app, live, author.id, handle) { Rows(app, author, bond, own, name) }
}

@Composable
private fun Rows(app: App, author: Author, bond: Bond?, own: Boolean, name: String) {
    SheetRow("Share profile", Icons.Share) { app.hide(); app.named(author) { app.share(Site.profile(it)) } }
    if (author.handle.matches(Handles)) SheetRow("Show QR code", Icons.QrCode) { app.named(author) { app.open(CodeScreen(it, author.id)) } }
    SheetRow("Copy link", Icons.Link) { app.hide(); app.named(author) { app.copy(Site.address(Site.profile(it))) } }
    SheetRow("Send via Chat", Icons.Chat) { app.named(author) { handle -> app.live?.let { app.passOn(it, null, Site.address(Site.profile(handle))) } } }
    if (own) {
        SheetRow("Drafts", Icons.File) { app.open(UnsentScreen()) }
        SheetRow("Lists you’re on", Icons.Lists) { app.named(author) { app.open(ListedScreen(it, author.id)) } }
        SheetRow("Posts you liked", Icons.Heart) { app.open(OnXScreen(true)) }
        return
    }
    if (bond != null) SheetRow("Add to or remove from lists", Icons.Lists) { app.enlist(author) }
    SheetRow("Their lists", Icons.Lists) { app.named(author) { app.lists(it, author.id) } }
    SheetRow("About this account", Icons.Info) { app.about(author) }
    if (bond == null) return
    if (bond.follows == true) SheetRow("Turn off their reposts", Icons.Repost) { app.reposts(author) }
    // Each press does what its row said, also when X says otherwise in between.
    val muting = bond.muting == true
    val blocking = bond.blocking == true
    SheetRow(if (muting) "Unmute $name" else "Mute $name", if (muting) Icons.SoundOn else Icons.SoundOff) { app.mute(author, !muting) }
    SheetRow(if (blocking) "Unblock $name" else "Block $name", Icons.Block) { app.block(author, !blocking) }
    SheetRow("Report $name", Icons.Flag, colors.danger) { app.report(author) }
}

/** Newer phones say themselves that something was copied. */
fun App.copy(address: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", address))
    if (Build.VERSION.SDK_INT < 33) tell("Link copied")
}

/** A code that opens a profile when another phone's camera sees it. It names a handle, so it is there only while that is still the person's with this [id]. */
@Stable
class CodeScreen(private val handle: String, private val id: String) : Screen {
    override val key = "code:${handle.lowercase()}"
    override val place: Place? = null
    override val address = Site.profile(handle)
    override val bare = true
    override val rises = true

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "QR code", close = true)
        val rows = remember { profileCode(Site.address(Site.profile(handle))) }
        Theirs(app, live, id, handle) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            // Cameras read dark on light only, so the code keeps its colours in every theme.
            Canvas(Modifier.border(1.dp, colors.line, corner(12.dp)).background(Paper, corner(12.dp)).padding(24.dp).size(210.dp).semantics { contentDescription = "QR code of @$handle" }) {
                val step = (size.minDimension / rows.size).toInt().toFloat()
                val inset = ((size.minDimension - rows.size * step) / 2).toInt()
                for (y in rows.indices) for (x in rows.indices) if (rows[y][x]) drawRect(Ink, Offset(inset + x * step, inset + y * step), Size(step, step))
            }
            Label("@$handle", size = 19, color = colors.strong, weight = FontWeight.Bold)
            Label("Point a camera at this to open the profile.", size = 14.5, color = colors.quiet, align = TextAlign.Center)
            FlowRow(Modifier, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(10.dp)) {
                Pill("Share", quiet = true, height = 46.dp, glyph = Icons.Share) { app.shareCode(rows) { !live.feeds.clash(id, handle) } }
            }
        } }
    }

    private companion object {
        val Paper = Color(0xFFFBF7EF)
        val Ink = Color(0xFF22100C)
    }
}
