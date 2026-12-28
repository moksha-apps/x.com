package applet

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ThreadSaveTest {
    private fun row(id: String, parent: String = "", author: String = "7", root: String = "10",
                    ad: Boolean = false, quote: Boolean = false, public: Boolean = true, excluded: Boolean = false): Entry {
        val post = Post(id, Author(author, "Sample", "sample", "", "", false, "", false, false, true),
            1, Words("Sample", emptyList()), false, Counts(0, 0, 0, 0, 0, 0), false, false, false, emptyList(),
            null, quote, null, null, null, null, "", "", "", "", false, ad, false, null, false, false,
            false, false, "", public, 0, parent = parent, thread = root, threadExcluded = excluded)
        return Entry("tweet-$id", "post", post, false, false, "conversation")
    }

    private fun chain(focal: String, vararg rows: Entry) = authorThread(focal, rows.toList()) { false }
    private val AuthorThread.ids get() = posts.map { it.id }

    @Test fun anInteriorPostRecoversBothDirectionsInReplyOrder() {
        val thread = chain("11", row("12", "11"), row("11", "10"), row("10"), row("12", "11"),
            row("13", "11", author = "8"), row("14", "13"), row("15", "11", root = "99"), row("16"))
        assertEquals(listOf("10", "11", "12"), thread.ids)
        assertFalse(thread.fork)
        assertFalse(thread.gap)
    }

    @Test fun onlyUnambiguousAuthorLinksCount() {
        val rows = listOf(row("10"), row("11", "10"), row("12", "10"), row("13", "11"))
        val fork = authorThread("10", rows) { false }
        assertEquals(listOf("10"), fork.ids)
        assertTrue(fork.fork)
        assertEquals(listOf("10", "11", "13"), authorThread("11", rows) { false }.ids)
        val missing = authorThread("13", rows) { it == "11" }
        assertEquals(listOf("13"), missing.ids)
        assertTrue(missing.gap)
        assertTrue(authorThread("13", rows) { it == "13" }.posts.isEmpty())
    }

    @Test fun doNotUseAdsQuotesRecommendationsOrPrivateRowsAsBridges() {
        for (bad in listOf(row("11", "10", ad = true), row("11", "10", quote = true),
            row("11", "10", public = false), row("11", "10", excluded = true))) {
            assertEquals(listOf("10"), chain("10", row("10"), bad, row("12", "11")).ids)
            assertTrue(chain("11", row("10"), bad).posts.isEmpty())
        }
    }

    @Test fun directLinksWorkWithoutAConversationIdButNeverGuessAcrossGaps() {
        val result = chain("11", row("10", root = ""), row("11", "10", root = ""), row("12", root = ""))
        assertEquals(listOf("10", "11"), result.ids)
        assertEquals(listOf("10"), chain("10", row("10"), row("11", "10"), row("11", "9")).ids)
        assertTrue(chain("11", row("10")).posts.isEmpty())
        assertEquals(listOf("10"), chain("10", row("10", "11"), row("11", "10", root = "11")).ids)
    }

    @Test fun duplicatesOnlyGainAnExplicitlyChosenNewFolder() {
        assertEquals(CopyResult.NEW, copyResult(null, "one"))
        assertEquals(CopyResult.EXISTING, copyResult(listOf("one"), ""))
        assertEquals(CopyResult.EXISTING, copyResult(listOf("one", "two"), "two"))
        assertEquals(CopyResult.FILED, copyResult(listOf("one"), "two"))
    }

    @Test fun proofLossDuringTheSaveLeavesTheUncertainItemForReview() = runBlocking {
        var valid = true
        val writes = mutableListOf<Int>()
        var pending = listOf(1, 2, 3)
        var count = 0
        try {
            saveInOrder(pending, { if (!valid) throw LibraryError("OWNER_CHANGED") }, {
                writes += it
                if (it == 2) valid = false
                CopyResult.NEW
            }, { pending = it }, { count++ })
            fail()
        } catch (error: LibraryError) { assertEquals("OWNER_CHANGED", error.code) }
        assertEquals(listOf(1, 2), writes)
        assertEquals(listOf(2, 3), pending)
        assertEquals(1, count)
    }

    @Test fun aFailedCheckpointStopsTheBatchAndReviewDoesNotDuplicateTheCopy() = runBlocking {
        val saved = mutableSetOf<Int>()
        var pending = listOf(1, 2)
        val results = mutableListOf<CopyResult>()
        val save: suspend (Int) -> CopyResult = { if (saved.add(it)) CopyResult.NEW else CopyResult.EXISTING }
        try {
            saveInOrder(pending, {}, save, { throw LibraryError("FULL") }, { fail() })
            fail()
        } catch (error: LibraryError) { assertEquals("FULL", error.code) }
        assertEquals(setOf(1), saved)
        saveInOrder(pending, {}, save, { pending = it }, { results += it })
        assertEquals(listOf(CopyResult.EXISTING, CopyResult.NEW), results)
        assertTrue(pending.isEmpty())
    }
}
