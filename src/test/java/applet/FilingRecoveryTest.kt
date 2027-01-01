package applet

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FilingRecoveryTest {
    private val change = Memberships(setOf("new"), setOf("old"))
    private val overlap = Memberships(emptySet(), setOf("old"))
    private fun ids(start: Int, end: Int) = (start..end).mapTo(linkedSetOf()) { "post$it" }
    private val edits = listOf(Filing(ids(1, 80), change), Filing(ids(81, 220), overlap))

    @Test fun aRefusedSecondBatchKeepsOnlyTheOriginalChangesOfTheFirstHundred() = runBlocking {
        var revision = 4L
        val writes = mutableListOf<Filing>()
        val result = fileInOrder(edits, revision, false, { revision }, { part ->
            writes += part
            if (writes.size == 2) throw LibraryError("MEMBERSHIP_LIMIT")
            revision++
            part.ids.size
        }, { _, _ -> error("A refusal needs no reconciliation") })
        assertEquals(listOf(ids(1, 100), ids(101, 200)), writes.map { it.ids })
        assertFalse(result.complete)
        assertEquals(100, result.confirmed)
        assertEquals(0, result.uncertain)
        assertEquals(5L, result.revision)
        assertEquals(listOf(edits.first(), Filing(ids(81, 100), overlap)), result.undo)
        writes.clear()
        val back = fileInOrder(result.undo, result.revision, true, { revision }, { part ->
            writes += part
            revision++
            part.ids.size
        }, { _, _ -> false })
        assertTrue(back.complete)
        assertTrue(back.undo.isEmpty())
        assertEquals(listOf(Filing(ids(1, 80), change.reverse()), Filing(ids(81, 100), overlap.reverse())), writes)
    }

    @Test fun aLostReplyDoesNotRepeatTheBatchOrGrantUndoOfUnconfirmedPosts() = runBlocking {
        var revision = 9L
        val writes = mutableListOf<Filing>()
        val result = fileInOrder(edits, revision, false, { revision }, { part ->
            writes += part
            revision++
            if (writes.size == 1) part.ids.size else null
        }, { part, observed -> part.ids == ids(101, 200) && observed == 11L })
        assertEquals(2, writes.size)
        assertEquals(100, result.confirmed)
        assertEquals(100, result.uncertain)
        assertEquals(11L, result.revision)
        assertEquals(ids(1, 100), result.undo.flatMap { it.ids }.toSet())
        assertFalse(result.conflict)
        assertFalse(result.complete)
    }

    @Test fun anInterruptedUndoCanContinueOnlyForUntouchedPostsAtTheNewRevision() = runBlocking {
        var revision = 10L
        val writes = mutableListOf<Filing>()
        val failed = fileInOrder(edits, revision, true, { revision }, { part ->
            writes += part
            if (writes.size == 2) null else { revision++; part.ids.size }
        }, { _, _ -> false })
        assertEquals(80, failed.confirmed)
        assertEquals(100, failed.uncertain)
        assertEquals(40, failed.reversible)
        assertEquals(11L, failed.revision)
        val completed = fileInOrder(failed.undo, failed.revision, true, { revision }, { part ->
            writes += part
            revision++
            part.ids.size
        }, { _, _ -> false })
        assertTrue(completed.complete)
        assertEquals(40, completed.confirmed)
        assertEquals(Filing(ids(181, 220), overlap.reverse()), writes.last())
        assertEquals(220, writes.flatMap { it.ids }.distinct().size)
        assertEquals(220, writes.sumOf { it.ids.size })
    }

    @Test fun aRejectedUndoCanContinueFromTheRefusedPartButNeverAfterAnotherEdit() = runBlocking {
        var revision = 1L
        val partial = fileInOrder(edits, revision, true, { revision }, { part ->
            if (revision == 2L) throw LibraryError("NOT_OPEN")
            revision++
            part.ids.size
        }, { _, _ -> false })
        assertEquals(80, partial.confirmed)
        assertEquals(140, partial.reversible)
        assertEquals(listOf(edits.last()), partial.undo)
        revision++
        val refusal = fileInOrder(partial.undo, partial.revision, true, { revision },
            { error("Never write over a newer revision") }, { _, _ -> false })
        assertTrue(refusal.conflict)
        assertEquals(0, refusal.reversible)
        assertEquals(0, refusal.confirmed)
    }

    @Test fun aLostRefreshPreservesTheCommittedPartAndChecksBeforeUndo() = runBlocking {
        var revision = 12L
        val result = fileInOrder(edits, revision, false, { revision.takeIf { it == 12L } }, { part ->
            revision++
            part.ids.size
        }, { _, _ -> false })
        assertEquals(100, result.confirmed)
        assertEquals(100, result.reversible)
        assertEquals(13L, result.revision)
        assertFalse(result.refreshed)
        val restored = fileInOrder(result.undo, result.revision, true, { revision }, { part ->
            revision++
            part.ids.size
        }, { _, _ -> false })
        assertTrue(restored.complete)
        assertEquals(100, restored.confirmed)
    }

    @Test fun anUnexplainedIncrementOrMismatchedRowsBlockEveryUndo() = runBlocking {
        for (delta in 1L..2L) {
            var revision = 20L
            val result = fileInOrder(edits, revision, false, { revision }, { part ->
                if (revision == 20L) { revision++; part.ids.size }
                else { revision += delta; null }
            }, { _, _ -> false })
            assertTrue(result.conflict)
            assertEquals(100, result.confirmed)
            assertEquals(100, result.uncertain)
            assertEquals(0, result.reversible)
        }
    }

    @Test fun aPartialCountIsNotEvidenceOfWhichPostsChanged() = runBlocking {
        var revision = 1L
        val result = fileInOrder(edits, revision, false, { revision }, { revision++; 75 }, { _, _ -> false })
        assertFalse(result.complete)
        assertEquals(100, result.uncertain)
        assertEquals(0, result.confirmed)
        assertEquals(0, result.reversible)
    }

    @Test fun ownerLossDoesNotReturnAnotherAccountsUndo() = runBlocking {
        var revision = 1L
        try {
            fileInOrder(edits, revision, false, { revision }, { part ->
                if (revision == 2L) throw LibraryError("OWNER_CHANGED")
                revision++
                part.ids.size
            }, { _, _ -> false })
            fail()
        } catch (error: LibraryError) { assertEquals("OWNER_CHANGED", error.code) }
    }
}
