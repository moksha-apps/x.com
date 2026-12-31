package applet

import org.junit.Assert.*
import org.junit.Test

class PostToggleTest {
    private fun post(liked: Boolean, saved: Boolean, asked: Long = 1) = Post(
        "12", Author("1", "Sample", "sample", "", "", false, "", false, false),
        1, Words("Sample", emptyList()), false, Counts(0, 0, 8, 0, 3, 0), liked, false, saved, emptyList(),
        null, false, null, null, null, null, "", "", "", "", false, false, false, null, false, false,
        false, false, "", true, asked)

    @Test fun oneGesturePerTargetSurvivesLateTimelineUpdates() {
        val mark = Mark().apply { hear(post(false, false)) }
        assertTrue(mark.start(PostToggle.LIKE, true))
        assertTrue(mark.liked)
        assertEquals(9L, mark.likes)
        assertFalse(mark.start(PostToggle.LIKE, false))
        assertEquals(1, mark.burst)
        mark.hear(post(false, false, 2))
        mark.recount("setLiked")
        assertEquals(9L, mark.likes)
        mark.finish(PostToggle.LIKE, false, Outcome.DONE)
        mark.hear(post(false, false, 3))
        assertTrue(mark.liked)
        assertEquals(9L, mark.likes)
        assertTrue(mark.busy.isEmpty())
    }

    @Test fun anUnconfirmedUnlikeAndFailedBookmarkRestoreIndependentCounts() {
        val mark = Mark().apply { hear(post(true, false)) }
        assertTrue(mark.start(PostToggle.LIKE, false))
        assertTrue(mark.start(PostToggle.BOOKMARK, true))
        assertEquals(7L, mark.likes)
        assertEquals(4L, mark.saves)
        mark.finish(PostToggle.LIKE, true, Outcome.UNSURE)
        assertTrue(mark.liked)
        assertEquals(setOf("setSaved"), mark.busy)
        mark.finish(PostToggle.BOOKMARK, false, Outcome.FAILED)
        assertFalse(mark.saved)
        assertEquals(8L, mark.likes)
        assertEquals(3L, mark.saves)
        assertTrue(mark.busy.isEmpty())
    }

    @Test fun reviewNeedsTheSameOperationAndTheWholePostId() {
        assertEquals("12", PostToggle.LIKE.postId("like 12"))
        assertEquals("12", PostToggle.BOOKMARK.postId("bookmark 12"))
        for (bad in listOf("like 0", "bookmark 12", "like 12x", "like 12 34", "like " + "1".repeat(21))) {
            assertNull(PostToggle.LIKE.postId(bad))
        }
        assertFalse(Effects.on("setReposted"))
    }
}
