package applet

import org.junit.Assert.*
import org.junit.Test

class SearchAndPollTest {
    @Test fun outsideLinksRequireAnHttpsHostWithoutUserInfo() {
        assertTrue(webAddress("https://example.org/path?q=a&b=c"))
        for (url in listOf("https:///missing", "https://user@example.org", "http://example.org", "javascript:void(0)", "file:///local", "https://example.org/ spaces")) {
            assertFalse(webAddress(url))
        }
    }

    @Test fun unknownBadgesDoNotQualifyForVerifiedAlerts() {
        for (badge in listOf("blue", "government", "business")) assertTrue(verifiedBadge(badge))
        for (badge in listOf("", "true", "none", "unverified")) assertFalse(verifiedBadge(badge))
    }

    @Test fun aSearchCanBeReopenedWithoutLosingPlaceOrThresholds() {
        val query = Wanted(all = "train", exact = "rail map", from = "sample", near = "New Delhi", minLikes = "10", replies = "-filter:replies")
        assertEquals(5, query.activeFilters)
        assertEquals(query, Wanted.read(query.text))
        assertEquals(0, Wanted.read("two words").activeFilters)
    }

    @Test fun resetOnlyDropsFiltersAndIndividualChipsKeepTheRest() {
        val query = Wanted(all = "train", tags = "local", about = "sample", within = "7d", language = "en",
            who = "filter:follows", holds = "filter:images", replies = "-filter:replies")
        assertEquals(query, Wanted.read(query.text))
        assertEquals(7, query.each.size)
        for ((_, without) in query.each) {
            assertEquals(6, without.activeFilters)
            assertEquals(without, Wanted.read(without.text))
        }
        assertEquals("train", query.reset().text)
        assertEquals("train OR bus", Wanted.read("train OR bus").reset().text)
    }

    @Test fun searchLinksEncodeUserInputAsOneQueryParameter() {
        val place = Site.search("tea & coffee #local")
        assertTrue(place.path.contains("%26"))
        assertTrue(place.path.contains("%23"))
        assertFalse(place.path.contains("&"))
    }

    @Test fun theConfirmedQuarterHourStaysInsideTheAllowedWindow() {
        for (seconds in 0 until 900) {
            val now = 1_800_000_000_000L + seconds * 1000
            for (minutes in listOf(5, 6, 15, 37, 10_079, 10_080)) {
                val end = pollEnd(now, minutes)
                assertTrue(validEnd(now, end))
                assertTrue(kotlin.math.abs(end - now - minutes * 60_000L) < 900_000L)
            }
        }
        val end = 1_800_000_000_000L
        assertTrue(validEnd(end - 300_000, end))
        assertFalse(validEnd(end - 299_999, end))
        assertFalse(validEnd(end - 604_800_001, end))
        assertFalse(validEnd(end - 900_000, end + 1))
    }

    @Test fun remindersFindTheFirstMissingDescriptionAcrossTheThread() {
        val draft = Draft()
        val movie = Upload("video", null, "", 1f)
        val photo = Upload("photo", null, "", 1f)
        val gif = Upload("gif", null, "", 1f)
        draft.part.shots.addAll(listOf(movie, photo))
        draft.parts.add(Piece().also { it.shots.add(gif) })
        assertSame(photo, draft.undescribed())
        photo.alt = "Trees"
        gif.alt = "  "
        assertSame(gif, draft.undescribed())
        gif.alt = "A waving hand"
        assertNull(draft.undescribed())
    }

    @Test fun pollLimitsIncludeBoundaryValuesAndRejectBlankChoices() {
        assertEquals("🌲".repeat(25), "🌲".repeat(26).points(CHOICE))
        val options = listOf("🌲".repeat(25), "Oak")
        assertTrue(validPoll(options, 5))
        assertTrue(validPoll(options, 10_080))
        assertFalse(validPoll(options, 4))
        assertFalse(validPoll(options, 10_081))
        assertFalse(validPoll(options + " ", 15))
        assertFalse(validPoll(options + "x".repeat(26), 15))
        assertFalse(validPoll(options.take(1), 15))
        assertFalse(validPoll(options + listOf("a", "b", "c"), 15))
    }
}
