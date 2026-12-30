package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class PhotoProvider : FileProvider()

/**
 * What says whether the [files] of the [post] may still leave the applet: the same person reads here, is proven now, and X
 * still lets everybody have them. It is asked again right before they go. What Android was given can't be taken back.
 */
internal fun App.lends(post: Post, files: Set<String>): () -> Boolean {
    val live = live
    val owner = live?.account?.self?.id
    return { live != null && owner != null && this.live === live && live.account.self?.id == owner && live.account.open && live.feeds.lends(post, files) }
}

/**
 * Whether it still [may], for work that took minutes. Each new page takes the proof away for a moment, so this waits a little
 * for it to come back. While the applet is out of sight nothing can be proven, and that time does not count.
 */
internal suspend fun App.proven(may: () -> Boolean): Boolean {
    val account = live?.account ?: return false
    while (true) {
        snapshotFlow { account.asleep }.first { !it }
        if (withTimeoutOrNull(5_000) { snapshotFlow(may).first { it } } == true) return true
        if (!account.asleep) return false
    }
}

/** Distinct from the post link. The receiver gets a read grant only for this public photo. */
internal fun App.sharePhoto(url: String, copy: Boolean, may: () -> Boolean) =
    shareImage("picture", copy, may) { images.shareFile(url) }

internal fun App.shareCode(rows: Array<BooleanArray>, may: () -> Boolean) =
    shareImage("QR image", false, may) { images.shareCodeFile(rows) }

/** A post drawn as a picture. */
internal fun App.sharePicture(image: ImageBitmap, may: () -> Boolean) =
    shareImage("picture", false, may) { images.shareBitmap(image) }

internal fun App.keepPicture(image: ImageBitmap, may: () -> Boolean) {
    val scope = live?.account?.scope ?: return
    scope.launch { tell(if (images.keep(image, may)) "Picture saved to your phone" else "Couldn’t save the picture") }
}

private fun App.shareImage(label: String, copy: Boolean, may: () -> Boolean, prepare: suspend () -> File?) {
    val account = live?.account ?: return
    val owner = account.self?.id ?: return
    fun current() = account.open && live?.account === account && account.self?.id == owner
    if (!current()) return
    account.scope.launch {
        try {
            val file = prepare()
            if (!current()) { file?.delete(); return@launch }
            if (file == null) return@launch tell("Couldn’t load the $label")
            if (!may()) { file.delete(); return@launch tell(if (copy) "Couldn’t copy this $label" else "Couldn’t share this $label") }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".photos", file)
            val clip = ClipData.newUri(context.contentResolver, "X $label", uri)
            if (copy) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                if (android.os.Build.VERSION.SDK_INT < 33) tell("Picture copied")
            } else {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = context.contentResolver.getType(uri) ?: "image/*"
                    clipData = clip
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share $label"))
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (current()) tell(if (copy) "Couldn’t copy this $label" else "Couldn’t share this $label")
        }
    }
}
