package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable

/** The menu of a profile. Reports have no native screen, so they open X. */
@Composable
fun PersonSheet(app: App, author: Author, bond: Bond?, own: Boolean) {
    val place = Site.profile(author.handle)
    val name = "@${author.handle}"
    SheetRow("Share", Icons.Share) { app.hide(); app.share(place) }
    SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(place)) }
    SheetRow("Send via Chat", Icons.Chat) { app.open(NewMessageScreen(Site.address(place))) }
    if (own || bond == null) return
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
