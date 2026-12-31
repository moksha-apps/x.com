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
        assertNull(target("https://example.org/i/chat/11-22"))
        for (route in listOf("pin", "settings", "new", "requests", "11-44")) assertNull(target("/i/chat/$route"))
        assertNull(chatTarget("", Contact("11", "", "", "", "/i/chat/group_12")))
        assertEquals("/i/chat/11-22", target("/i/chat/11:22"))
    }

    @Test fun sharesDeduplicateByDestinationInsteadOfDisplayName() {
        val share = ShareDraft("22", "Example")
        val person = Contact("11", "Sampler", "", "", "")
        val same = Contact("11-22", "Alias", "", "", "/i/chat/11-22")
        val group = Contact("group", "Sampler", "", "", "/i/chat/group")
        for (to in listOf(person, same, group, Contact("", "Bad", "", "", "/i/chat/new"))) share.change(to, true)
        assertEquals(listOf(person, group), share.chosen.toList())
        assertTrue(share.selected(same))
        share.change(same, false)
        assertEquals(listOf(group), share.chosen.toList())
        assertFalse(share.review(person))
    }

    @Test fun eachVisitNeedsItsOwnDecisionAndFailureKeepsEveryChatAndTheMessage() {
        val share = ShareDraft("22", "A link")
        val a = Contact("11", "A", "", "", "")
        val b = Contact("99", "B", "", "", "")
        share.change(a, true)
        share.change(b, true)
        share.note = "Read later"
        assertTrue(share.review(a))
        assertFalse(share.review(a))
        assertFalse(share.review(b))
        share.change(a, false)
        share.finish(b, true)
        assertSame(a, share.opened)
        share.finish(a, false)
        assertNull(share.opened)
        assertEquals(listOf(a, b), share.chosen.toList())
        assertEquals("Read later\nA link", forwarded(share.note, share.words))
        assertTrue(share.review(b))
        share.finish(a, true)
        assertSame(b, share.opened)
        share.finish(b, true)
        assertEquals(listOf(a), share.chosen.toList())
    }

    @Test fun recipientResultsMatchTheLatestAttemptEvenAfterTypingTheSameName() {
        val prior = Results("sample", emptyList(), "previous")
        val now = Results("sample", emptyList(), "now")
        assertFalse(prior.matches("sample", "now"))
        assertFalse(now.matches("other", "now"))
        assertFalse(Results("sample", emptyList()).matches("sample", ""))
        assertTrue(now.matches("sample", "now"))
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

    @Test fun inboxSearchUsesLoadedConversationsAndKeepsIdenticalMessageKeysSeparate() {
        fun thread(id: String) = Thread(id, "/i/chat/$id", "Sample", "", "", "", false, false)
        val a = Talk(thread("11-22").path)
        val b = Talk(thread("22-33").path)
        for (chat in listOf(a, b)) {
            chat.known = true
            chat.items = listOf(row("same", "First"), row("latest", "Second"))
        }
        a.gone["latest"] = true
        a.edited["same"] = "Updated"
        val inbox = listOf(thread("11-22"), thread("22-33"), thread("11-22"))
        val hits = searchableMessages(inbox, listOf(a, b), emptySet())
        assertEquals(listOf("Updated", "Second", "First"), hits.map { it.text })
        assertTrue(hits.all { it.current() })
        assertEquals(listOf("Updated"), searchableMessages(inbox, listOf(a, b), setOf(b.path)).map { it.text })
        assertTrue(searchableMessages(emptyList(), listOf(a, b), emptySet()).isEmpty())
        a.edited["same"] = "Changed again"
        assertFalse(hits.first().current())
        b.forget()
        assertFalse(hits.last().current())
    }

    @Test fun messageExcerptsKeepTheMatchAndWholeCharacters() {
        val result = messageExcerpt("a🌲" + "x".repeat(47) + "Needle" + "y".repeat(200), "needle")
        assertTrue(result.startsWith("…🌲"))
        assertTrue(result.contains("Needle"))
        assertTrue(result.endsWith("…"))
        assertEquals("", messageExcerpt("new value", "old"))
    }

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
