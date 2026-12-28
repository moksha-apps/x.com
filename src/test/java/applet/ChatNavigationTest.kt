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
}
