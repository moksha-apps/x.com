package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class PhotoProvider : FileProvider()

/** Distinct from the post link. The receiver gets a read grant only for this public photo. */
internal fun App.sharePhoto(url: String, copy: Boolean) =
    shareImage("picture", copy) { images.shareFile(url) }

internal fun App.shareCode(rows: Array<BooleanArray>) =
    shareImage("QR image", false) { images.shareCodeFile(rows) }

/** A post drawn as a picture. */
internal fun App.sharePicture(image: ImageBitmap) =
    shareImage("picture", false) { images.shareBitmap(image) }

internal fun App.keepPicture(image: ImageBitmap) {
    val scope = live?.account?.scope ?: return
    scope.launch { tell(if (images.keep(image)) "Picture saved to your phone" else "Couldn’t save the picture") }
}

private fun App.shareImage(label: String, copy: Boolean, prepare: suspend () -> File?) {
    val account = live?.account ?: return
    val owner = account.self?.id ?: return
    val proof = account.proof.value
    fun current() = account.shown && live?.account === account && account.self?.id == owner &&
        proof > 0 && account.proof.value == proof
    if (!current()) return
    account.scope.launch {
        try {
            val file = prepare()
            if (!current()) return@launch
            if (file == null) return@launch tell("Couldn’t load the $label")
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
