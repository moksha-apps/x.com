package applet

import org.junit.Assert.*
import org.junit.Test

class PhotoTest {
    @Test fun onlyPublicMediaPathsCanRequestTheOriginal() {
        val id = "https://pbs.twimg.com/media/abcd_123"
        val expected = "$id?format=jpg&name=orig"
        assertEquals(expected, originalPhoto("$id.jpg"))
        assertEquals(expected, originalPhoto("$id?format=jpg&name=large&extra=ignored"))
        assertNull(originalPhoto("https://example.org/media/abcd.jpg"))
        assertNull(originalPhoto("https://pbs.twimg.com/profile_images/test.jpg"))
        assertNull(originalPhoto("$id?format=html"))
    }

    @Test fun streamLimitIncludesTheLastByteAndRejectsOversizedInput() {
        val bytes = ByteArray(16385) { it.toByte() }
        assertArrayEquals(bytes, bytes.inputStream().pictureBytes(bytes.size))
        assertNull(bytes.inputStream().pictureBytes(bytes.size - 1))
        assertArrayEquals(byteArrayOf(), byteArrayOf().inputStream().pictureBytes(0))
    }
}
