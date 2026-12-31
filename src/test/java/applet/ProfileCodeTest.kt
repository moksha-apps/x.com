package applet

import java.security.MessageDigest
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
