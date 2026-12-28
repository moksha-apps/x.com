package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class PhotoProvider : FileProvider()

/** Distinct from the post link. The receiver gets a read grant only for this public photo. */
internal fun App.sharePhoto(url: String, copy: Boolean) {
    val account = live?.account ?: return
    val owner = account.self?.id ?: return
    if (!account.shown) return
    account.scope.launch {
        try {
            val file = images.shareFile(url) ?: return@launch tell("Couldn’t load the photo")
            if (!account.shown || account.self?.id != owner) return@launch
            val uri = FileProvider.getUriForFile(context, context.packageName + ".photos", file)
            val clip = ClipData.newUri(context.contentResolver, "Photo", uri)
            if (copy) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                if (android.os.Build.VERSION.SDK_INT < 33) tell("Photo copied")
            } else {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = context.contentResolver.getType(uri) ?: "image/*"
                    clipData = clip
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share photo"))
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            tell(if (copy) "Couldn’t copy this photo" else "Couldn’t share this photo")
        }
    }
}
