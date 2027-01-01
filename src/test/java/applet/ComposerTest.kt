package applet

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class ComposerTest {
    private fun parent(bare: Boolean = false) = Post(
        "12", Author("1", if (bare) "" else "Sample", "sample", "", "", false, "", false, false),
        1, Words(if (bare) "" else "Sample", emptyList()), false, Counts(0, 0, 0, 0, 0, 0), false, false, false, emptyList(),
        null, false, null, null, null, null, "", "", "", "", false, false, false, null, false, false,
        false, false, "", true, 1)

    @Test fun aQuoteCanBeKeptBeforeTypingButAnEmptyReplyCloses() {
        val post = parent()
        val quote = Draft(quote = post)
        assertFalse(quote.empty)
        assertEquals("12", quote.content().quote)
        assertTrue(ComposerScreen(quote).back())
        assertFalse(ComposerScreen(Draft(replyTo = post)).back())
        assertFalse(ComposerScreen(Draft()).back())
        quote.clean(quote.content())
        assertFalse(ComposerScreen(quote).back())
    }

    @Test fun anOldReplyCannotClearNewWriting() {
        val answer = Answer(parent())
        val old = answer.take()
        answer.draft.part.edit(TextFieldValue("A second reply"))
        answer.finish(old)
        assertEquals("A second reply", answer.draft.part.text)
        answer.finish(answer.draft)
        assertTrue(answer.draft.empty)
    }

    @Test fun aReopenedAddressNeverPromisesPublicVisibilityOrAnUnfinishedCheck() {
        val draft = Draft(replyTo = parent(bare = true))
        val self = Self("1", "sample", "", "", 0, 0, 0, 0).copy(protectedPosts = false)
        assertEquals("Check the audience on X", draft.seen(self))
        assertTrue(draft.destination(self).contains("Check the reply destination on X"))
        draft.fill(parent())
        assertFalse(draft.replyTo!!.bare)
        assertEquals("12", draft.content().replyTo)
    }

    @Test fun theManualChoiceCannotTransferToAnotherOwnerTargetOrRevision() {
        val draft = Draft(replyTo = parent())
        draft.owner = "1"
        draft.part.edit(TextFieldValue("A sample reply"))
        val given = draft.content()
        val place = draft.place
        fun matches() = draft.matchesChoice("1", given, place, "sample")
        assertTrue(matches())
        assertFalse(draft.matchesChoice("2", given, place, "sample"))
        assertFalse(draft.matchesChoice("1", given, Site.compose(replyTo = "13"), "sample"))
        assertFalse(draft.matchesChoice("1", given, place, "another"))
        draft.lend(given)
        assertTrue(matches())
        assertFalse(draft.free)
        draft.sent = true
        assertFalse(matches())
        draft.sent = false
        draft.part.edit(TextFieldValue("Different words"))
        assertFalse(matches())
    }

    @Test fun onlyPlainTextCanEnterTheReviewFlow() {
        val draft = Draft(replyTo = parent())
        assertFalse(draft.plainForReview())
        draft.part.edit(TextFieldValue("Two lines\nwith an emoji 🌲"))
        assertTrue(draft.plainForReview())
        draft.at = 123L
        assertFalse(draft.plainForReview())
        draft.at = 0L
        draft.audience = "Other"
        assertFalse(draft.plainForReview())
        draft.audience = Draft.EVERYONE
        draft.parts.add(Piece("Thread"))
        assertFalse(draft.plainForReview())
        draft.parts.removeAt(1)
        draft.lost = 1
        assertFalse(draft.plainForReview())
        draft.lost = 0
        draft.lend(draft.content())
        assertTrue(draft.doubt)
        assertFalse(draft.plainForReview())
        assertFalse(Effects.on("sendPost"))
    }

    @Test fun tokensRespectSelectionsLinksAndTheRestOfTheSentence() {
        val part = Piece("Try #Oc today")
        part.edit(TextFieldValue(part.text, TextRange(7)))
        assertEquals("#Oc", part.word())
        part.complete("#Oc", "#Ocean")
        assertEquals("Try #Ocean today", part.text)
        assertEquals(TextRange(10), part.field.selection)
        part.complete("#Oc", "#October")
        assertEquals("Try #Ocean today", part.text)
        for (selection in listOf(TextRange(6), TextRange(4, 10))) {
            part.edit(TextFieldValue(part.text, selection))
            assertEquals("", part.word())
        }
        for (word in listOf("tea@home", "https://example.org/a#water", "life##tree", "@abcdefghijklmnop")) {
            assertEquals("", Piece(word).word())
        }
        val mention = Piece("Meet @sa")
        mention.complete("@sa", "@sample")
        assertEquals("Meet @sample ", mention.text)
        assertEquals("#海", Piece("Try #海").word())
    }

    @Test fun onlyDistinctMatchingHashtagsAreOffered() {
        val spans = listOf("#Sea", "#sea", "#Sky", "#Food", "#sea side", "#spring!").map { Span(0, 1, "tag", it) }
        assertEquals(listOf("#Sea", "#Sky"), topicSuggestions("#s", (spans + Span(0, 1, "link", "#Sand")).asSequence()))
        assertEquals(8, topicSuggestions("#", (1..20).asSequence().map { Span(0, 1, "tag", "#Sea$it") }).size)
    }

    @Test fun aRejectedPasteOrCompletionKeepsThePreviousFieldIntact() {
        val part = Piece("x".repeat(3997) + " #s")
        val old = part.field
        part.complete("#s", "#Sea")
        assertTrue(part.tooLong)
        assertEquals(old, part.field)
        part.edit(TextFieldValue("x".repeat(3999) + "🌊"))
        assertEquals(old, part.field)
        part.edit(TextFieldValue("x".repeat(3998) + "🌊"))
        assertEquals(4000, part.text.length)
        assertFalse(part.tooLong)
    }

    @Test fun publicVisibilityNeedsPositiveEvidence() {
        val draft = Draft()
        val self = Self("1", "sample", "", "", 0, 0, 0, 0)
        assertFalse(draft.destination(self).contains("Public"))
        assertTrue(draft.destination(self.copy(protectedPosts = true)).contains("Protected"))
        assertTrue(draft.destination(self.copy(protectedPosts = false)).contains("Public"))
    }
}
