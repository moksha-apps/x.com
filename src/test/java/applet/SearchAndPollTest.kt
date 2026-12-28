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

    @Test fun searchLinksEncodeUserInputAsOneQueryParameter() {
        val place = Site.search("tea & coffee #local")
        assertTrue(place.path.contains("%26"))
        assertTrue(place.path.contains("%23"))
        assertFalse(place.path.contains("&"))
    }

    @Test fun pollLimitsIncludeBoundaryValuesAndRejectBlankChoices() {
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
