package applet

import androidx.compose.ui.text.input.TextFieldValue
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class ChatDraftTest {
    private val path = "/i/chat/11-22"
    private val now = 1_800_000_000_000L

    @Test fun encryptedTextRequiresTheSameOwnerAndConversation() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val address = chatAddress("11", path)
        val draft = ChatDraft("  A draft\nline two 😀", now)
        val bytes = draft.seal(key, address)
        val restored = ChatDraft.open(bytes, key, address)
        assertEquals(draft.text, restored.text)
        assertEquals(draft.saved, restored.saved)
        assertEquals(draft.revision, restored.revision)
        assertNotEquals(draft.revision, ChatDraft(draft.text, now).revision)
        for (other in listOf(chatAddress("22", path), chatAddress("11", "/i/chat/group_12"))) {
            assertTrue(runCatching { ChatDraft.open(bytes, key, other) }.isFailure)
        }
        assertTrue(runCatching { chatAddress("", path) }.isFailure)
        assertTrue(runCatching { chatAddress("11", "/other") }.isFailure)
    }

    @Test fun aDraftExpiresAndCannotReplaceNewTextOrRetryAnUncertainSend() {
        val draft = ChatDraft("Saved", now)
        val talk = Talk(path)
        assertFalse(talk.restore(draft, now - 1))
        assertFalse(talk.restore(draft, now + ChatDraft.DAY))
        talk.field = TextFieldValue("Keep")
        assertFalse(talk.restore(draft, now))
        assertEquals("Keep", talk.field.text)
        talk.field = TextFieldValue()
        talk.parcels.add(Parcel("Saved", null, emptyList(), 0).apply { state = Going.UNSURE })
        assertFalse(talk.restore(draft, now))
        assertEquals(Going.UNSURE, talk.parcels.single().state)
        talk.parcels.clear()
        talk.open = false
        assertFalse(talk.restore(draft, now))
        talk.open = true
        assertTrue(talk.restore(draft, now + ChatDraft.DAY - 1))
        assertEquals("Saved", talk.field.text)
        assertTrue(talk.parcels.isEmpty())
    }

    @Test fun confirmationRecognizesAReloadButNeverClearsANewerSave() {
        val talk = Talk(path)
        val first = ChatDraft("Same words", now)
        talk.savedDraft = ChatDraft(first.text, now, first.revision)
        assertFalse(talk.holdsDraft(first))
        talk.draftReady = true
        assertTrue(talk.holdsDraft(first))
        talk.savedDraft = ChatDraft(first.text, now)
        assertFalse(talk.holdsDraft(first))
        assertFalse(talk.holdsDraft(null))
    }

    @Test fun onlyAnOutstandingRefusalCanReturnToTheComposer() {
        val talk = Talk(path)
        val parcel = Parcel("Refused", null, emptyList(), 0)
        talk.parcels.add(parcel)
        assertFalse(talk.rewrite(parcel))
        parcel.state = Going.UNSURE
        assertFalse(talk.rewrite(parcel))
        parcel.state = Going.FAILED
        assertTrue(talk.rewrite(parcel))
        assertEquals(parcel.text, talk.field.text)
        talk.field = TextFieldValue()
        assertFalse(talk.rewrite(parcel))
    }

    @Test fun aSavedCopyIsBoundedAndHasNoReplyOrAttachment() {
        val draft = ChatDraft("字".repeat(TEXT_MAX), now)
        val bytes = draft.seal(KeyGenerator.getInstance("AES").generateKey(), chatAddress("11", path))
        assertTrue(bytes.size < 32_768)
        assertTrue(runCatching { ChatDraft("x".repeat(TEXT_MAX + 1), now) }.isFailure)
        assertTrue(runCatching { ChatDraft("  ", now) }.isFailure)
    }
}
