package applet

import org.junit.Assert.*
import org.junit.Test

class PhoneOrderTest {
    @Test fun changesAtTheSiteRemoveOldChoicesAndAppendNewOnes() {
        val original = listOf("a", "b", "c")
        val preference = original.moved("b", -1)
        assertEquals(listOf("b", "a", "c"), preference)
        assertEquals(listOf("b", "a", "d"), displayOrder(listOf("d", "a", "b"), preference))
        assertEquals(original, displayOrder(original, emptyList()))
        assertEquals(original, preference.moved("b", 1))
    }

    @Test fun missingOrRepeatedKeysCannotInventRows() {
        val current = listOf("a", "b")
        assertSame(current, current.moved("a", -1))
        assertSame(current, current.moved("b", 1))
        assertSame(current, current.moved("missing", 1))
        assertEquals(current, displayOrder(current + "b", listOf("missing", "a", "a")))
        assertTrue(displayOrder(emptyList(), current).isEmpty())
    }
}
