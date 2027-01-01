package applet

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class ProfileCodeTest {
    @Test fun exportedPixelsPreserveEveryModuleAndQuietZone() {
        val rows = profileCode(Site.address(Site.profile("test_fixture")))
        val image = ProfileImage(rows)
        assertEquals(528, image.side)
        for (y in 0 until image.side) for (x in 0 until image.side) {
            val black = rows.getOrNull(y / 16 - 4)?.getOrNull(x / 16 - 4) == true
            assertEquals(if (black) 0xff000000.toInt() else -1, image.pixels[y * image.side + x])
        }
    }

    private fun png(handle: String): ByteArray {
        val image = ProfileImage(profileCode(Site.address(Site.profile(handle))))
        val bitmap = BufferedImage(image.side, image.side, BufferedImage.TYPE_INT_RGB)
        bitmap.setRGB(0, 0, image.side, image.side, image.pixels, 0, image.side)
        return ByteArrayOutputStream().use { stream ->
            assertTrue(ImageIO.write(bitmap, "png", stream))
            stream.toByteArray()
        }
    }

    @Test fun sharedPngRoundTripsAndSupportsQuarterTurns() {
        for (handle in listOf("a", "sample_Fixture", "abcdefghijklmno")) {
            val bytes = requireNotNull(profilePng(png(handle).inputStream()))
            val bitmap = ImageIO.read(bytes.inputStream())
            val side = bitmap.width
            var pixels = bitmap.getRGB(0, 0, side, side, null, 0, side)
            repeat(4) {
                assertEquals(handle, scanProfile(pixels))
                val prior = pixels
                pixels = IntArray(prior.size) { index -> prior[(side - 1 - index % side) * side + index / side] }
            }
        }
    }

    @Test fun rejectOversizedOrWrongFormatBeforePixelDecoding() {
        val image = png("sample")
        assertNull(profilePng(ByteArray(0).inputStream()))
        assertNull(profilePng(image.copyOf(32).inputStream()))
        assertNull(profilePng(image.copyOf(1024 * 1024 + 1).inputStream()))
        assertNull(profilePng(image.copyOf().apply { this[0] = 0 }.inputStream()))
        for (offset in listOf(16, 20)) for (size in listOf(0, 527, 529, Int.MAX_VALUE)) {
            val changed = image.copyOf()
            ByteBuffer.wrap(changed).putInt(offset, size)
            assertNull(profilePng(changed.inputStream()))
        }
    }

    @Test fun rejectOtherAddressesReservedPagesAndAlteredSymbols() {
        for (address in listOf("https://example.org/user", "https://x.com/home", "https://x.com/LOGOUT",
            "https://x.com/i", "https://x.com/user?next=1", "https://x.com/name/", "https://x.com/abcdefghijklmnop")) {
            assertNull(scanProfile(ProfileImage(profileCode(address)).pixels))
        }
        val code = profileCode("https://x.com/user")
        val clean = ProfileImage(code)
        assertNull(scanProfile(clean.pixels.copyOf(42)))
        assertNull(scanProfile(clean.pixels.copyOf().apply { this[0] = 0xff000000.toInt() }))
        assertNull(scanProfile(clean.pixels.copyOf().apply { this[lastIndex] = 0 }))
        for ((x, y) in listOf(0 to 0, 6 to 9, 8 to 8, 12 to 13, 24 to 24)) {
            val altered = Array(25) { code[it].copyOf() }
            altered[y][x] = !altered[y][x]
            assertNull(scanProfile(ProfileImage(altered).pixels))
        }
    }

    @Test fun profilesMatchTheScannedSymbols() {
        val expected = mapOf(
            "a" to "28c417ab2ab943a9fd47beb3c8e3b378239392a7794d6430a1ef95912508f45b",
            "test_fixture" to "d8088df11e22de897ff58ac40820824e7a2300384a952392ac159baa41e5ed4a",
            "abcdefghijklmno" to "14b57190daebb745836c849c87b2a372b80d29f0c7ca6ecc1c3c865b46f17d37"
        )
        for ((handle, digest) in expected) {
            val rows = profileCode(Site.address(Site.profile(handle)))
            assertEquals(25, rows.size)
            assertTrue(rows.all { it.size == 25 })
            val grid = rows.joinToString("") { row -> row.joinToString("") { if (it) "1" else "0" } }
            val bytes = MessageDigest.getInstance("SHA-256").digest(grid.toByteArray())
            assertEquals(digest, bytes.joinToString("") { "%02x".format(it) })
        }
    }
}
