package applet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun applyGroups(before: Map<String, List<String>>, changes: List<Filing>) = before.mapValues { (id, folders) ->
        val edits = changes.filter { id in it.ids }
        assertTrue(edits.size <= 1)
        val edit = edits.singleOrNull()?.changes ?: return@mapValues folders.toSet()
        ((folders.toSet() + edit.add) - edit.remove).also { assertTrue(it.size <= 20) }
    }

    @Test fun categorySwapAtCapacityIsOneRequestAndCanBeReversed() {
        val atLimit = List(20) { "folder$it" }
        val before = mapOf("one" to atLimit, "two" to listOf("folder0", "new"), "three" to listOf("new"))
        val edits = requireNotNull(filings(before, linkedMapOf("new" to true, "folder0" to false)))
        val forward = filingBatches(edits, undo = false)
        assertEquals(1, forward.size)
        assertEquals(setOf("one", "two"), forward.single().ids)
        assertEquals(Memberships(setOf("new"), setOf("folder0")), forward.single().changes)
        val after = applyGroups(before, forward)
        assertEquals((atLimit.toSet() - "folder0") + "new", after["one"])
        assertEquals(setOf("new"), after["two"])
        assertEquals(before.mapValues { it.value.toSet() }, applyGroups(after.mapValues { it.value.toList() }, filingBatches(edits, undo = true)))
    }

    @Test fun rejectTheWholeSelectionBeforeWritingAnyOverLimitEdit() {
        val before = mapOf("first" to listOf("one"), "next" to List(20) { "slot$it" })
        assertEquals(null, filings(before, mapOf("other" to true)))
        assertEquals(null, filings(before, mapOf("one" to false, "other" to true)))
        assertEquals(emptyList<Filing>(), filings(before, mapOf("missing" to false)))
    }

    @Test fun movingAWholeCategoryPreservesTheOriginalOverlapOnUndo() {
        val before = mapOf("one" to listOf("from", "other"), "two" to listOf("from", "to"), "three" to listOf("to"))
        val groups = moveFilings(setOf("one", "two"), setOf("two", "three"), "from", "to")
        val forward = filingBatches(groups, undo = false)
        assertEquals(1, forward.size)
        val after = applyGroups(before, forward)
        assertEquals(setOf("other", "to"), after["one"])
        assertEquals(setOf("to"), after["two"])
        val undo = filingBatches(groups, undo = true)
        assertEquals(2, undo.size)
        assertEquals(before.mapValues { it.value.toSet() }, applyGroups(after.mapValues { it.value.toList() }, undo))
    }

    @Test fun differentRemovalsAcrossMoreThanTwentyCategoriesStayWithinServiceLimits() {
        val before = (1..100).associate { "post$it" to listOf("old$it") }
        val wanted = (1..100).associate { "old$it" to false } + ("new" to true)
        val groups = requireNotNull(filings(before, wanted))
        val forward = filingBatches(groups, undo = false)
        for (step in forward) assertTrue(step.changes.remove.size <= 20)
        val after = applyGroups(before, forward)
        assertTrue(after.values.all { it == setOf("new") })
        assertEquals(before.mapValues { it.value.toSet() }, applyGroups(after.mapValues { it.value.toList() }, filingBatches(groups, undo = true)))
    }

    @Test fun exportedCsvEscapesQuotesNewlinesAndFormulaPrefixes() {
        assertEquals("\"a,\"\"b\"\"\nc\"", csv("a,\"b\"\nc"))
        for (value in listOf("=1+2", "\t+2", " -3", "@name"))
            assertEquals("\"'$value\"", csv(value))
        assertEquals("\"\"", csv(""))
    }
}
