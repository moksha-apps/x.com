package applet

import org.junit.Assert.*
import org.junit.Test

class HomeOptionsTest {
    @Test fun wholeWordsAndHashtagsMatchWithoutTreatingTextAsAPattern() {
        assertTrue(matchesTopic("Vote in the #Elections", "elections"))
        assertTrue(matchesTopic("A #Train trip", "#train"))
        assertFalse(matchesTopic("A Train trip", "#train"))
        assertFalse(matchesTopic("restrained", "train"))
        assertFalse(matchesTopic("#train_times", "train"))
        assertTrue(matchesTopic("A C++ class", "c++"))
        assertFalse(matchesTopic("News", ".*"))
        assertTrue(matchesTopic("ΦΩΣ και ήλιος", "φως"))
    }

    @Test fun expiredAndInvalidTopicsDisappearWithoutRenewingOtherEntries() {
        val now = 1_800_000_000_000L
        val stored = setOf("$now:gone", "bad:input", "${now + WEEK_MS}:ice:cream", "${now + 10}:  ")
        assertEquals(mapOf("ice:cream" to now + WEEK_MS), activeTopics(stored, now))
        assertTrue(activeTopics(stored, now + WEEK_MS).isEmpty())
    }

    private fun item(key: String, group: String, at: Long, likes: Long): Entry {
        val post = Post(key, Author("1", "Sample", "sample", "", "", false, "", false, false),
            at, Words("Sample", emptyList()), false, Counts(0, 0, likes, 0, 0, 0), false, false, false, emptyList(),
            null, false, null, null, null, null, "", "", "", "", false, false, false, null, false, false,
            false, false, "", true, 0)
        return Entry(key, "post", post, false, false, group)
    }

    @Test fun sortingKeepsConversationsTogetherAndLeavesWebsiteRowsUntouched() {
        val rows = listOf(item("a", "first", 10, 8), item("b", "second", 30, 1),
            item("c", "second", 40, 9), Entry("notice", "note", null, false, false, "other"),
            item("d", "last", 20, 10))
        fun keys(order: FollowingOrder) = followingRows(rows, order).map { it.key }
        assertEquals(listOf("b", "c", "d", "notice", "a"), keys(FollowingOrder.LATEST))
        assertEquals(listOf("d", "b", "c", "notice", "a"), keys(FollowingOrder.TRENDING))
        assertSame(rows, followingRows(rows, FollowingOrder.SITE))
        assertEquals(listOf("a", "b", "c", "notice", "d"), keys(FollowingOrder.SITE))
    }
}
