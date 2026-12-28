package applet

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalChoicesTest {
    @Test fun firstLaunchAndLegacySettings() {
        for (night in listOf(false, true)) {
            assertEquals(Look.MOKSHA, initialLook(null, night))
            assertEquals(Look.MOKSHA, initialLook("unknown", night))
            assertEquals(Look.BLACK, initialLook("DIM", night))
            for (look in Look.entries) assertEquals(look, initialLook(look.name, night))
        }
        assertEquals(Look.WHITE, initialLook("SYSTEM", false))
        assertEquals(Look.BLACK, initialLook("SYSTEM", true))
    }

    @Test fun privateNotesAndSearchTextKeepWholeCodePoints() {
        val note = "🌲".repeat(1_000)
        assertEquals(note, (note + "x").points(Library.NOTE_MAX))
        assertEquals("🌲".repeat(280), note.points(280))
        assertEquals(note, (note + " " + "x".repeat(200)).bytes(4096).substringBefore(' '))
        assertEquals("abc", "abc🌲".bytes(6))
        assertEquals("abc🌲", "abc🌲".bytes(7))
    }

    @Test fun undoCanLeaveEarlierMembershipsAlone() {
        val selected = setOf("first", "second", "third")
        val memberships = mapOf("first" to listOf("other", "folder"), "second" to emptyList(),
            "third" to listOf("other"), "unselected" to listOf("folder"))
        val added = folderChanges(selected, memberships, "folder", true)
        assertEquals(setOf("second", "third"), added)
        assertEquals(setOf("first"), folderChanges(selected, memberships, "folder", false))
        val updated = memberships.mapValues { (id, old) -> if (id in added) old + "folder" else old }
        assertEquals(emptySet<String>(), folderChanges(selected, updated, "folder", true))
        assertEquals(memberships, updated.mapValues { (id, now) -> if (id in added) now - "folder" else now })
    }

    @Test fun exportedCsvEscapesQuotesNewlinesAndFormulaPrefixes() {
        assertEquals("\"a,\"\"b\"\"\nc\"", csv("a,\"b\"\nc"))
        for (value in listOf("=1+2", "\t+2", " -3", "@name"))
            assertEquals("\"'$value\"", csv(value))
        assertEquals("\"\"", csv(""))
    }
}
