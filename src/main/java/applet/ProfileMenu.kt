package applet

import android.content.ClipboardManager
import android.content.ClipData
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

/** The menu of a profile. Reports have no native screen, so they open X. */
@Composable
fun PersonSheet(app: App, author: Author, bond: Bond?, own: Boolean) {
    val place = Site.profile(author.handle)
    val name = "@${author.handle}"
    SheetRow("Share", Icons.Share) { app.hide(); app.share(place) }
    if (author.handle.matches(Regex("[a-zA-Z0-9_]{1,15}"))) SheetRow("QR code", Icons.Share) { app.show { ProfileCode(app, place, name) } }
    SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(place)) }
    SheetRow("Send via Chat", Icons.Chat) { app.live?.let { app.passOn(it, null, Site.address(place)) } }
    if (own) {
        SheetRow("My likes", Icons.Heart) { app.open(HistoryScreen(onLikes = true)) }
        SheetRow("Edit profile", Icons.Edit) { app.editProfile() }
        return
    }
    if (bond == null) return
    if (bond.follows) SheetRow("Post alerts and reposts on X", Icons.BellFill) { app.reveal(place, name) }
    SheetRow("About this account", Icons.Info) { app.about(author.handle) }
    SheetRow("Add/remove from Lists", Icons.Lists) { app.enlist(author) }
    SheetRow("View Lists", Icons.Lists) { app.lists(author.handle) }
    SheetRow(if (bond.muting) "Unmute $name" else "Mute $name", if (bond.muting) Icons.SoundOn else Icons.SoundOff) { app.hide(); app.mute(author, !bond.muting) }
    SheetRow(if (bond.blocking) "Unblock $name" else "Block $name", Icons.Block) { app.hide(); app.block(author, !bond.blocking) }
    SheetRow("Report $name", Icons.Flag) { app.report(author) }
}

/** Newer phones say themselves that something was copied. */
fun App.copy(address: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", address))
    if (Build.VERSION.SDK_INT < 33) tell("Link copied")
}

@Composable
private fun ProfileCode(app: App, place: Place, name: String) {
    val address = Site.address(place)
    val rows = remember(address) { profileCode(address) }
    SheetTitle(name)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(264.dp).semantics { contentDescription = "Profile QR code for $name" }) {
            drawRect(Color.White)
            val step = (size.minDimension / (rows.size + 8)).toInt().toFloat()
            val inset = ((size.minDimension - rows.size * step) / 2).toInt()
            for (y in rows.indices) for (x in rows.indices) {
                if (rows[y][x]) drawRect(Color.Black, Offset(inset + x * step, inset + y * step), Size(step, step))
            }
        }
    }
    Label(address, Modifier.padding(20.dp))
    SheetRow("Share QR image", Icons.Share) { app.hide(); app.shareCode(rows) }
    SheetRow("Share profile link", Icons.Share) { app.hide(); app.share(place) }
    SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(address) }
}
