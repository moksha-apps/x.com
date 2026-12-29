package applet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*

/** One explicit text save. Never serialize a chat row, an attachment or the reply target. */
internal class ChatDraft(val text: String, val saved: Long, val revision: UUID = UUID.randomUUID()) {
    init { require(text.isNotBlank() && text.length <= TEXT_MAX) }

    fun current(now: Long) = saved >= 0 && now >= saved && now - saved < DAY

    fun seal(key: SecretKey, address: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(address.toByteArray())
        val words = text.toByteArray()
        val body = ByteBuffer.allocate(24 + words.size).putLong(saved)
            .putLong(revision.mostSignificantBits).putLong(revision.leastSignificantBits).put(words)
        require(cipher.iv.size == 12)
        return cipher.iv + cipher.doFinal(body.array())
    }

    companion object {
        const val DAY = 86_400_000L

        fun open(bytes: ByteArray, key: SecretKey, address: String): ChatDraft {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
            cipher.updateAAD(address.toByteArray())
            val data = ByteBuffer.wrap(cipher.doFinal(bytes, 12, bytes.size - 12))
            val saved = data.long
            val revision = UUID(data.long, data.long)
            return ChatDraft(Charsets.UTF_8.decode(data).toString(), saved, revision)
        }
    }
}

internal fun chatAddress(owner: String, path: String): String {
    require(owner.isNotBlank())
    Site.talk(path)
    return ownerKey("chat/$owner/$path")
}

/**
 * All calls use the same IO lane. Each account has a folder of its own. Signing out or changing account leaves the text
 * where it is, unreadable to anyone else, until its day is over or the person removes it.
 */
internal class ChatDrafts(private val context: Context) {
    private val directory get() = File(context.noBackupFilesDir, "chat-drafts")
    private fun folder(owner: String) = File(directory, ownerKey("chat-drafts/$owner"))

    private fun file(owner: String, address: String): AtomicFile {
        val now = File(folder(owner), address)
        // Texts used to lie together. The address already names the owner, so only theirs can move here.
        val before = File(directory, address)
        // One that cannot be moved is used where it is, so it is neither lost nor taken for absent.
        if (!now.exists() && before.isFile) { folder(owner).mkdirs(); if (!before.renameTo(now)) return AtomicFile(before) }
        return AtomicFile(now)
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private fun read(owner: String, address: String): ChatDraft? {
        val file = file(owner, address)
        if (!file.baseFile.exists()) return null
        require(file.baseFile.length() in 1..32_768L)
        val draft = ChatDraft.open(file.readFully(), key(false), address)
        val now = System.currentTimeMillis()
        if (draft.current(now)) return draft
        // A clock that was set back does not make it old.
        if (now >= draft.saved) file.delete()
        return null
    }

    suspend fun load(owner: String, address: String) = withContext(lane) { read(owner, address) }

    suspend fun change(owner: String, address: String, expected: UUID?, next: ChatDraft?) = withContext(lane) {
        check(read(owner, address)?.revision == expected)
        val file = file(owner, address)
        if (next == null) {
            file.delete()
            check(!file.baseFile.exists())
        } else {
            val bytes = next.seal(key(true), address)
            ensureActive()
            folder(owner).mkdirs()
            val output = file.startWrite()
            try {
                output.write(bytes)
                ensureActive()
                file.finishWrite(output)
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
            check(read(owner, address)?.revision == next.revision)
        }
    }

    /**
     * Removes the texts of this account alone, once the person has asked for that. True when none is left that can be told
     * to be theirs. An old one that lies apart carries no owner, so only those of the chats in [paths] are found. Nothing
     * goes unless every text is still as in [seen].
     */
    suspend fun erase(owner: String, paths: Collection<String>, seen: Set<String>): Boolean = withContext(lane) {
        if (marks(owner) != seen) return@withContext false
        val old = paths.mapNotNull { path -> runCatching { File(directory, chatAddress(owner, path)) }.getOrNull() }
        old.forEach { AtomicFile(it).delete() }
        val own = folder(owner)
        own.listFiles()?.forEach { it.delete() }
        old.none { it.exists() } && (!own.exists() || own.listFiles()?.isEmpty() == true)
    }

    /**
     * How many texts lie here. [ours] are this account's, the old ones of the chats in [paths] among them. [unnamed] ones do
     * not say whose they are. [files] names what each says. Null when that cannot be read.
     */
    data class Tally(val ours: Int, val unnamed: Int, val files: Set<String>)

    suspend fun count(owner: String, paths: Collection<String>): Tally? = withContext(lane) {
        fun texts(of: File) = if (!of.exists()) emptySet() else of.listFiles()?.filter { it.isFile }?.mapTo(HashSet()) { it.name.removeSuffix(".bak").removeSuffix(".new") }
        val own = texts(folder(owner)) ?: return@withContext null
        val old = texts(directory) ?: return@withContext null
        val known = paths.mapNotNullTo(HashSet()) { path -> runCatching { chatAddress(owner, path) }.getOrNull() }
        Tally((own + old.filter { it in known }).size, old.count { it !in known }, marks(owner) ?: return@withContext null)
    }

    /** Each file with a digest of its sealed bytes, which are never the same for two saves. */
    private fun marks(owner: String): Set<String>? = try {
        listOf(folder(owner), directory).filter { it.exists() }.flatMapTo(HashSet()) { of ->
            (of.listFiles() ?: return null).filter { it.isFile }.map { "${it.path} ${MessageDigest.getInstance("SHA-256").digest(it.readBytes()).toHexString()}" }
        }
    } catch (_: IOException) { null }

    private companion object {
        val lane = Dispatchers.IO.limitedParallelism(1)
        const val ALIAS = "chat-draft"
    }
}

/** A reload creates another object for the same revision. A new save always gets a new revision. */
internal fun Talk.holdsDraft(previous: ChatDraft?) = draftReady && previous?.revision == savedDraft?.revision

internal fun Talk.restore(draft: ChatDraft, now: Long): Boolean {
    if (!draft.current(now) || field.text.isNotEmpty() || answers != null ||
        shots.isNotEmpty() || parcels.isNotEmpty() || !open) return false
    field = TextFieldValue(draft.text, TextRange(draft.text.length))
    return true
}

/** Read only after the same account has unlocked this chat. A saved copy never submits a message. */
@Composable
internal fun ChatDraftBar(app: App, live: Live, talk: Talk) {
    val proof = live.account.proof.collectAsState().value
    val owner = live.account.self?.id ?: return
    if (proof == 0L || !live.canRead(talk) || app.visits.top.place != talk.place) return
    val address = remember(owner, talk) { chatAddress(owner, talk.path) }
    LaunchedEffect(proof, address, talk.draftChange) {
        try {
            val draft = live.chatDrafts.load(owner, address)
            if (live.canRead(talk) && proof == live.account.proof.value) {
                talk.savedDraft = draft
                talk.draftReady = true
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            talk.draftReady = false
            app.tell("Couldn’t open saved chat text")
        }
    }
    val draft = talk.savedDraft ?: return
    if (!talk.draftReady) return
    LaunchedEffect(draft) {
        delay((draft.saved + ChatDraft.DAY - System.currentTimeMillis()).coerceIn(0, ChatDraft.DAY))
        talk.draftChange++
    }
    Banner("You saved text for this chat", Icons.Edit, action = "Open") {
        app.show {
            val currentProof by live.account.proof.collectAsState()
            fun current() = app.live === live && live.canRead(talk) && live.account.self?.id == owner &&
                live.account.proof.value == proof && talk.holdsDraft(draft) && draft.current(System.currentTimeMillis())
            if (currentProof != proof || !current()) return@show Label("Draft unavailable", Modifier.padding(24.dp))
            SheetTitle("Saved text")
            Label(draft.text, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp))
            Label("Check this chat on X before restoring. A previous send may have arrived.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13.5, colors.quiet)
            SheetRow("Restore text", Icons.Edit) {
                app.hide()
                if (current() && !talk.restore(draft, System.currentTimeMillis())) app.tell("Finish or check your current message first")
            }
            SheetRow("Check on X", Icons.Globe) { app.reveal(talk.place, talk.name) }
            SheetRow("Discard saved text", Icons.Trash, colors.danger) {
                app.ask("Discard saved text?", "This removes the copy on this phone.", "Discard") {
                    if (current()) app.changeChatDraft(talk, draft, null)
                }
            }
        }
    }
}

internal fun App.changeChatDraft(talk: Talk, previous: ChatDraft?, next: ChatDraft?) {
    val live = live ?: return
    val owner = live.account.self?.id ?: return
    if (!live.canRead(talk) || !talk.holdsDraft(previous)) return
    val address = chatAddress(owner, talk.path)
    talk.draftReady = false
    scope.launch {
        try {
            live.chatDrafts.change(owner, address, previous?.revision, next)
            if (live.canRead(talk)) {
                talk.savedDraft = next
                if (next != null) tell("Text saved on this phone")
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (live.canRead(talk)) tell("Couldn’t update the saved text. Check the draft again.")
        } finally {
            talk.draftChange++
        }
    }
}

@Composable
internal fun SaveChatText(app: App, talk: Talk) {
    val live = app.live ?: return
    val proof = live.account.proof.collectAsState().value
    val text = talk.field.text
    if (proof == 0L || !talk.draftReady || !live.canRead(talk) || text.isBlank() || text.length > TEXT_MAX) return
    val old = talk.savedDraft
    val action = if (old == null) "Save" else "Replace"
    SheetRow("$action text draft on this phone", Icons.Edit) {
        app.ask("$action this draft?", "Keep an encrypted copy of just this text for up to 24 hours. It opens again only for this account. Photos and reply details stay out of the copy.", action) {
            if (proof == live.account.proof.value && app.live === live && talk.field.text == text)
                app.changeChatDraft(talk, old, ChatDraft(text, System.currentTimeMillis()))
        }
    }
}

/** Puts the words of a message X refused back into an empty field. One that may have arrived stays out. */
fun Talk.rewrite(parcel: Parcel): Boolean {
    if (parcel.state != Going.FAILED || parcel !in parcels) return false
    if (field.text.isNotEmpty() || answers != null || shots.isNotEmpty()) return false
    field = TextFieldValue(parcel.text, TextRange(parcel.text.length))
    answers = parcel.answers
    parcels -= parcel
    return true
}
