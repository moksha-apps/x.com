package applet

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.InputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

private const val MAX_PNG = 1024 * 1024
private val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

/** The provider can return any type or size. Check the PNG header before asking Android to decode pixels. */
internal fun profilePng(input: InputStream): ByteArray? {
    val data = ByteArray(MAX_PNG + 1)
    var used = 0
    while (used < data.size) {
        val count = input.read(data, used, data.size - used)
        if (count < 0) break
        if (count == 0) return null
        used += count
    }
    if (used !in 45..MAX_PNG || !data.copyOfRange(0, 8).contentEquals(signature)) return null
    val header = ByteBuffer.wrap(data, 8, 21)
    if (header.int != 13 || header.int != 0x49484452 || header.int != PROFILE_SIDE || header.int != PROFILE_SIDE) return null
    if (header.get().toInt() != 8 || header.get().toInt() !in setOf(2, 6)) return null
    return data.copyOf(used)
}

/** This reads a single temporary Android grant. Neither the image nor its address leaves the phone. */
internal suspend fun readProfile(resolver: ContentResolver, uri: Uri): String? = runInterruptible(Dispatchers.IO) {
    if (uri.scheme != "content") return@runInterruptible null
    try {
        val png = resolver.openInputStream(uri)?.use(::profilePng) ?: return@runInterruptible null
        val bounds = BitmapFactory.Options().also { it.inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(png, 0, png.size, bounds)
        if (bounds.outMimeType != "image/png" || bounds.outWidth != PROFILE_SIDE || bounds.outHeight != PROFILE_SIDE)
            return@runInterruptible null
        val options = BitmapFactory.Options().also { it.inPreferredConfig = Bitmap.Config.ARGB_8888; it.inScaled = false }
        val image = BitmapFactory.decodeByteArray(png, 0, png.size, options) ?: return@runInterruptible null
        try {
            if (image.width != PROFILE_SIDE || image.height != PROFILE_SIDE) return@runInterruptible null
            val pixels = IntArray(PROFILE_SIDE * PROFILE_SIDE)
            image.getPixels(pixels, 0, PROFILE_SIDE, 0, 0, PROFILE_SIDE, PROFILE_SIDE)
            scanProfile(pixels)
        } finally {
            image.recycle()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}
