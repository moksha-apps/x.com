package applet

import org.junit.Assert.*
import org.junit.Test

class ChatNavigationTest {
    @Test fun preferTheExistingConversationAndRejectMalformedDestinations() {
        fun target(path: String) = chatTarget("22", Contact("11", "", "", "", path))?.path
        assertEquals("/i/chat/group_12", target("/i/chat/group_12"))
        assertEquals("/i/chat/11-22", target(""))
        assertNull(target("/i/chat/../other"))
        assertNull(target("https://example.org"))
    }

    @Test fun forwardingPreservesDraftTextAndFormatting() {
        assertEquals("message", forwarded("", "message"))
        assertEquals("  unfinished…\nnext", forwarded("  unfinished…", "next"))
        assertEquals("line 1\nline 2\nnext", forwarded("line 1\nline 2", "next"))
    }

    @Test fun eachAttachmentAppearsInExactlyOneSpecializedFilter() {
        for (kind in listOf("picture", "link", "post", "voice", "other")) {
            val part = Attachment(kind, "", "", "", "", "", "", 1f, false)
            assertTrue(ChatFilter.ALL.accepts(part))
            assertEquals(1, ChatFilter.entries.drop(1).count { it.accepts(part) })
        }
    }

    private fun row(key: String, text: String, token: String = "") = Item(key, "message", Words(text, emptyList()),
        false, "Friend", "", "", "", "sent", "", "", "", emptyList(), emptyList(), token, "")

    @Test fun searchUsesCurrentTextAndOmitsDeletedMessages() {
        val talk = Talk("/i/chat/11-22")
        talk.items = listOf(row("1", "Old"), row("2", "New"), row("3", "New"))
        talk.edited["1"] = "New"
        talk.gone["2"] = true
        assertEquals(listOf("3", "1"), talk.matching(ChatFilter.ALL, "new").map { it.key })
        assertTrue(talk.matching(ChatFilter.ALL, "old").isEmpty())
        assertTrue(talk.matching(ChatFilter.MEDIA, "").isEmpty())
    }

    @Test fun selectionCopiesCurrentTextInChatOrderAndRejectsMissingRows() {
        val talk = Talk("/i/chat/11-22")
        talk.items = listOf(row("1", "First"), row("2", "Second"), row("3", ""))
        val keys = linkedSetOf("2", "1")
        assertEquals("First\nSecond", talk.selectedText(keys))
        talk.edited["2"] = "Changed"
        assertEquals("First\nChanged", talk.selectedText(keys))
        assertNull(talk.selectedText(keys + "3"))
        assertNull(talk.selectedText(keys + "missing"))
        talk.gone["1"] = true
        assertNull(talk.selectedText(keys))
        talk.forget()
        assertNull(talk.selectedText(setOf("2")))
    }

    @Test fun selectionExcludesPendingDuplicatesAndOversizeCopies() {
        val talk = Talk("/i/chat/11-22")
        val pending = Parcel("Test", null, emptyList(), 0)
        talk.parcels.add(pending)
        talk.items = listOf(row("1", "Test", pending.token), row("2", "x".repeat(64_001)))
        assertNull(talk.selectedText(setOf("1")))
        assertNull(talk.selectedText(setOf("2")))
        assertTrue(talk.matching(ChatFilter.ALL, "Test").isEmpty())
    }

    @Test fun messageDetailsNeverInferReceiptFromSendState() {
        val item = row("1", "Body")
        assertEquals(listOf("From" to "Friend"), item.details())
    }

    @Test fun jumpFindsTheSameKeyAfterHistoryAndPendingRowsChange() {
        val talk = Talk("/i/chat/11-22")
        val pending = Parcel("Sending", null, emptyList(), 0)
        talk.items = listOf(row("1", "First"), row("2", "Second"))
        assertEquals(1, talk.rowIndex("1"))
        talk.parcels.add(pending)
        talk.items = listOf(row("0", "Older")) + talk.items + row("3", "Sending", pending.token)
        assertEquals(3, talk.rowIndex("1"))
        assertNull(talk.rowIndex("3"))
        assertNull(talk.rowIndex("missing"))
        talk.gone["1"] = true
        assertNull(talk.rowIndex("1"))
    }
}
