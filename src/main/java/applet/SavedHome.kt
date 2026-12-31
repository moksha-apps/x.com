package applet

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import org.json.JSONArray
import org.json.JSONObject

/** When something was read. The clock can be set to another time, so the time since the phone started is kept too. */
class Moment(val wall: Long = System.currentTimeMillis(), val up: Long = SystemClock.elapsedRealtime())

/** The top of a Home list as the website last had it. */
class Front(val list: String, val at: Moment, val rows: List<Entry>)

/** What an earlier run kept of Home. [owner] is known only by its [ownerKey]. */
class Lately(val owner: String, val list: String, val at: Moment, val rows: List<Entry>)

/**
 * The first posts of Home, kept so that the next start has something to read the moment the account is proven.
 *
 * Only posts that anybody can read are kept, and nothing of what the reader did with them. X still picked them for one
 * person, and which list they were on tells about that person too. So they are read into memory early, and nobody is
 * told that they are there until [claim] is asked for the person they belong to.
 */
class SavedHome(private val context: Context, private val life: CoroutineScope) {
    private var held: Lately? = null
    /** The [ownerKey] of who is signed in, once that is proven. */
    private var owner = ""
    private var last: Front? = null
    /** The [Vault.turn] this window's account belongs to. Another window may find out first that somebody signed out. */
    private var turn = Vault.turn.value

    /** Reads what is kept. An answer that comes after the proof only shows whether it may stay. */
    fun open() {
        life.launch { Vault.turn.collect { if (it != turn) close() } }
        life.launch {
            val began = turn
            val found = withContext(Vault.lane) { Vault.read(context) } ?: return@launch
            if (began != Vault.turn.value) return@launch
            if (owner.isNotEmpty()) { if (found.owner != owner) drop(); return@launch }
            held = found
            delay(Vault.left(found.at))
            check()
        }
    }

    /** The person with this [id] is proven to be signed in. Gives back what was kept for them, once. */
    fun claim(id: String): Lately? {
        check()
        if (turn != Vault.turn.value) close()
        turn = Vault.turn.value
        owner = ownerKey(id)
        val found = held ?: return null
        if (found.owner != owner) { drop(); return null }
        held = null
        return found
    }

    /** Keeps [front] in place of what was kept before. */
    fun keep(id: String, front: Front) {
        if (turn != Vault.turn.value || owner != ownerKey(id)) return
        val before = last
        if (before != null && before.at === front.at && before.list == front.list && before.rows == front.rows) return
        last = front
        val (now, whose) = turn to owner
        Vault.scope.launch { Vault.write(context, now, whose, front) }
    }

    /** Nothing of it stays, neither here nor on the phone. */
    fun purge() {
        owner = ""
        drop()
    }

    /** The same, while whoever is signed in now stays so. */
    private fun drop() {
        last = null
        // Whatever is being written now is out of date from here on.
        turn = Vault.turn.updateAndGet { it + 1 }
        // At once, in case the applet is ended before the rest is done.
        Vault.delete(context)
        Vault.scope.launch { Vault.clear(context) }
        close()
    }

    /** It is too old by now to be shown any longer. */
    fun check() {
        if (held?.let { Vault.recent(it.at) } != false) return
        close()
        // Reading removes what is too old. By now another window may have kept something newer.
        Vault.scope.launch { Vault.read(context) }
    }

    fun close() { held = null }

    companion object {
        const val MOST = 20

        /** Whether anybody can read all that [entry] shows, so that it may be kept. */
        fun lasting(entry: Entry): Boolean {
            val post = entry.post ?: return false
            return entry.kind == "post" && open(post) && post.repostedBy.isEmpty() && post.context.isEmpty() && post.poll == null && (post.quote == null || open(post.quote) && post.quote.poll == null)
        }

        private fun open(post: Post) = post.anyone && post.author.word.shut == false && !post.ad && !post.sensitive &&
            listOfNotNull(post.author.avatar, post.author.badge, post.card?.image, post.article?.image).plus(post.media.map { it.image }).all { it.isEmpty() || PICTURE.matches(it) }

        private val PICTURE = Regex("https://(pbs|abs)\\.twimg\\.com/[^\\s#@]{1,600}")
    }
}

/** The one file, encrypted with a key that never leaves the phone. Its work runs in turn, away from the screen, and outlives it. */
private object Vault {
    val lane = Dispatchers.IO.limitedParallelism(1)
    val scope = CoroutineScope(SupervisorJob() + lane)
    /** Moves on with every purge, so that nothing from before it is written or shown after it. */
    val turn = MutableStateFlow(0)

    private const val KEY = "saved-home"
    private const val STORE = "AndroidKeyStore"
    /** Names the shape of what is inside. Another one is not shown. */
    private val FORMAT = "saved-home 1".toByteArray()
    private const val TAG = 128
    private const val SIZE = 512 * 1024
    private const val DAY = 24 * 60 * 60 * 1000L
    private val LISTS = setOf(Site.forYou.list, Site.following.list)

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "saved-home"))

    fun delete(context: Context) = file(context).delete()

    fun left(at: Moment) = DAY - maxOf(System.currentTimeMillis() - at.wall, SystemClock.elapsedRealtime() - at.up)
    fun recent(at: Moment) = System.currentTimeMillis() - at.wall in 0 until DAY && SystemClock.elapsedRealtime() - at.up < DAY

    private fun boot(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun read(context: Context): Lately? {
        val file = file(context)
        if (!file.baseFile.exists()) return null
        val found = try {
            require(file.baseFile.length() <= SIZE)
            val bytes = file.readFully()
            val size = bytes[0].toInt()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key() ?: error("The key is gone"), GCMParameterSpec(TAG, bytes, 1, size))
            cipher.updateAAD(FORMAT)
            saved(JSONObject(String(cipher.doFinal(bytes, 1 + size, bytes.size - 1 - size))), boot(context))
            // What can't be read may still be whole, and only its age is a reason to remove it. A newer list takes its place.
        } catch (_: Exception) { return null }
        if (left(found.at) <= 0) { clear(context); return null }
        return found.takeIf { recent(it.at) && SystemClock.elapsedRealtime() >= it.at.up && it.list in LISTS && it.rows.isNotEmpty() && it.rows.distinctBy(Entry::key).size == it.rows.size }
    }

    private fun saved(json: JSONObject, boot: Int): Lately {
        val wall = json.getLong("wall")
        // The time since the phone started says nothing once it has started again.
        val at = Moment(wall, if (json.getInt("boot") == boot) json.getLong("up") else SystemClock.elapsedRealtime())
        val list = json.getString("list")
        val rows = Read.rows(json.getJSONArray("rows").items { it.getString("key") to it }).filter(SavedHome::lasting)
        return Lately(json.getString("owner"), list, at, rows)
    }

    fun write(context: Context, turn: Int, owner: String, front: Front) {
        if (turn != this.turn.value) return
        // The website has a new list, so an older one is not shown again just because none of the new one can be kept.
        if (front.rows.isEmpty() || front.list !in LISTS) return file(context).delete()
        try {
            val json = JSONObject().put("owner", owner).put("list", front.list).put("wall", front.at.wall).put("up", front.at.up).put("boot", boot(context)).put("rows", Shape.rows(front.rows))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key() ?: made())
            cipher.updateAAD(FORMAT)
            val sealed = cipher.doFinal(json.toString().toByteArray())
            if (sealed.size > SIZE - 64) return file(context).delete()
            val file = file(context)
            val out = file.startWrite()
            try {
                out.write(cipher.iv.size)
                out.write(cipher.iv)
                out.write(sealed)
                if (turn == this.turn.value) file.finishWrite(out) else file.failWrite(out)
            } catch (failed: Exception) { file.failWrite(out); throw failed }
        } catch (_: Exception) { }
    }

    fun clear(context: Context) {
        file(context).delete()
        try { KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(KEY) } catch (_: Exception) { }
    }

    private fun key() = KeyStore.getInstance(STORE).apply { load(null) }.getKey(KEY, null) as? SecretKey

    private fun made(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        generateKey()
    }
}

/** Writes rows as [Read] takes them. What is not named here is not kept, such as whether the reader liked a post, or a video's address. */
private object Shape {
    fun rows(rows: List<Entry>) = JSONArray().apply {
        rows.forEachIndexed { at, row ->
            // A post of the same conversation may be missing here, and then no line leads to it.
            put(JSONObject().put("key", row.key).put("kind", row.kind).put("group", row.group).put("post", post(row.post!!))
                .put("above", row.above && rows.getOrNull(at - 1)?.group == row.group).put("below", row.below && rows.getOrNull(at + 1)?.group == row.group))
        }
    }

    private fun post(post: Post): JSONObject = words(post.words).put("id", post.id).put("anyone", post.anyone).put("at", post.at).put("more", post.more).put("replyTo", post.replyTo).put("replyToId", post.replyToId).put("ai", post.ai)
        .put("author", post.author.run { JSONObject().put("id", id).put("name", name).put("handle", handle).put("avatar", avatar).put("verified", verified).put("square", square).put("badge", badge).put("open", word.shut == false) })
        .put("counts", post.counts.run { JSONObject().put("reply", reply).put("repost", repost).put("like", like).put("quote", quote).put("bookmark", bookmark).put("view", view) })
        .put("media", list(post.media) { JSONObject().put("type", it.type).put("image", it.image).put("width", it.width).put("height", it.height).put("alt", it.alt).put("ms", it.ms) })
        .put("quote", post.quote?.let(::post) ?: if (post.quoteGone) JSONObject().put("gone", true).put("why", post.quoteWhy) else null)
        .put("card", post.card?.run { JSONObject().put("title", title).put("site", site).put("url", url).put("image", image).put("large", large).put("ratio", ratio.toDouble()) })
        .put("article", post.article?.run { JSONObject().put("title", title).put("image", image).put("preview", preview) })
        .put("note", post.note?.run { words(words).put("id", id) })
        .put("translation", post.translation?.run { words(words).put("from", from).put("more", more) })

    private fun words(words: Words) = JSONObject().put("text", words.text)
        .put("spans", list(words.spans) { JSONObject().put("start", it.start).put("end", it.end).put("kind", it.kind).put("to", it.to) })

    private fun <T> list(items: List<T>, write: (T) -> JSONObject) = JSONArray().apply { for (item in items) put(write(item)) }
}
