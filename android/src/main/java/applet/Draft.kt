package applet

import android.icu.text.BreakIterator
import android.util.Patterns
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What X allows in one post, in its own way of counting. */
const val POST_MAX = 280
const val THREAD_MAX = 25
const val SHOTS_MAX = 4

/** A picture, GIF or video of a post. X already holds it, and [state] is how it is doing there: "busy", "ready" or "failed". */
@Stable
class Upload(kind: String, val picture: ImageBitmap?, val url: String, val ratio: Float) {
    /** A file without a preview is taken for a video until X shows a photo. */
    var kind by mutableStateOf(kind)
    var state by mutableStateOf("busy")
    /** X's own name for it, once X's composer has it. It can be changed there from then on. */
    var tile by mutableStateOf("")
    val placed get() = tile.isNotEmpty()
    var alt by mutableStateOf("")
}

/** One post of a thread. */
@Stable
class Piece(text: String = "") {
    var field by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    val shots = mutableStateListOf<Upload>()
    val tagged = mutableStateListOf<Author>()
    val text get() = field.text
    val empty get() = text.isBlank() && shots.isEmpty()
}

@Stable
class Poll(choices: List<String> = listOf("", ""), minutes: Int = 1_440) {
    val choices = mutableStateListOf<String>().apply { addAll(choices) }
    var minutes by mutableIntStateOf(minutes)
}

/** How far a draft has come. An [UNSURE] one may be on X already, so it is never sent again without the reader. */
enum class Stage { OPEN, KEPT, SENDING, FAILED, UNSURE }

/** What the reader is writing: a post, a reply, a quote or a thread. */
@Stable
class Draft(val replyTo: Post? = null, val quote: Post? = null, val unsent: String = "", val scheduled: String = "", val token: String = UUID.randomUUID().toString()) {
    val parts = mutableStateListOf(Piece())
    var active by mutableIntStateOf(0)
    var poll by mutableStateOf<Poll?>(null)
    /** When X is to send it, or 0 for now. */
    var at by mutableLongStateOf(0L)
    /** Who can reply, in X's own words. */
    var audience by mutableStateOf(EVERYONE)
    var stage by mutableStateOf(Stage.OPEN)
    var changed = System.currentTimeMillis()

    val part get() = parts[active.coerceIn(parts.indices)]
    val thread get() = parts.size > 1
    val empty get() = parts.all { it.empty } && poll == null
    /** X asks who can reply only for a new post that goes out now. */
    val open get() = replyTo == null && at == 0L
    val place get() = Site.compose(replyTo?.id.orEmpty(), quote?.id.orEmpty(), unsent, scheduled)
    val ready get() = parts.all { it.text.weight() <= POST_MAX && it.shots.none { shot -> shot.state == "failed" || !shot.placed } && (!it.empty || quote != null && !thread) } &&
        poll?.let { it.choices.all(String::isNotBlank) && parts[0].text.isNotBlank() } != false

    /** Pictures are left out. They were only lent, and X forgets them when the applet closes. */
    fun json(): JSONObject = JSONObject().put("token", token).put("stage", stage.name).put("changed", changed).put("active", active).put("at", at).put("audience", audience)
        .put("unsent", unsent).put("scheduled", scheduled).put("texts", JSONArray(parts.map { it.text })).put("shots", parts.sumOf { it.shots.size })
        .put("replyTo", replyTo?.let(::record)).put("quote", quote?.let(::record))
        .put("poll", poll?.let { JSONObject().put("choices", JSONArray(it.choices.toList())).put("minutes", it.minutes) })

    companion object {
        const val EVERYONE = "Everyone"

        fun read(json: JSONObject) = Draft(json.optJSONObject("replyTo")?.let(Read::post), json.optJSONObject("quote")?.let(Read::post),
            json.optString("unsent"), json.optString("scheduled"), json.getString("token")).apply {
            val texts = json.getJSONArray("texts")
            parts.clear()
            repeat(texts.length()) { parts += Piece(texts.getString(it)) }
            if (parts.isEmpty()) parts += Piece()
            active = json.optInt("active").coerceIn(parts.indices)
            at = json.optLong("at")
            audience = json.optString("audience", EVERYONE)
            changed = json.optLong("changed")
            stage = Stage.valueOf(json.getString("stage"))
            poll = json.optJSONObject("poll")?.let { poll -> Poll(poll.getJSONArray("choices").let { list -> List(list.length()) { list.getString(it) } }, poll.getInt("minutes")) }
        }

        /** As much of a post as the composer shows. */
        private fun record(post: Post): JSONObject = JSONObject().put("id", post.id).put("author", record(post.author)).put("at", post.at).put("text", post.text)
            .put("spans", JSONArray(post.words.spans.map { JSONObject().put("start", it.start).put("end", it.end).put("kind", it.kind).put("to", it.to) }))
            .put("media", JSONArray(post.media.take(1).map { JSONObject().put("type", it.type).put("image", it.image).put("width", it.width).put("height", it.height).put("alt", it.alt) }))
    }
}

/**
 * What one account is writing, kept on this phone while it is typed, so a restart loses no words. X's own drafts are
 * X's. Here stay the open one, those X cannot keep, and those whose sending did not work out.
 */
@Stable
class Drafts(private val session: Session, private val account: Account, private val scope: CoroutineScope) {
    val list = mutableStateListOf<Draft>()
    private var owner = ""
    private var saved = ""

    /** Reads what was left. Gives back the one that was still open. */
    suspend fun start(): Draft? {
        val id = account.self?.id ?: return null
        if (owner == id) return null
        val stored = try { session.get(COLLECTION, ownerKey(id), Json)?.value } catch (_: ClientFailure) { return null }
        val found = stored?.optJSONArray("drafts").items { runCatching { Draft.read(it) }.getOrNull() }.filterNotNull()
        // The applet ended while X was answering, so nobody knows whether it went out.
        found.forEach { if (it.stage == Stage.SENDING) it.stage = Stage.UNSURE }
        list.removeAll { true }
        list.addAll(found)
        owner = id
        val open = found.firstOrNull { it.stage == Stage.OPEN }
        found.forEach { if (it !== open && it.stage == Stage.OPEN) it.stage = Stage.KEPT }
        return open
    }

    fun keep(draft: Draft, stage: Stage) {
        draft.stage = stage
        draft.changed = System.currentTimeMillis()
        list.removeAll { it === draft || it.token == draft.token }
        if (!draft.empty || stage != Stage.OPEN) list.add(0, draft)
        while (list.size > MAX) list.removeAt(list.lastIndex)
        store()
    }

    fun remove(draft: Draft) { list.removeAll { it.token == draft.token }; store() }

    /** Another account is signed in. */
    fun forget() { owner = ""; saved = ""; list.clear() }

    private fun store() {
        val id = owner.ifEmpty { return }
        val value = JSONObject().put("drafts", JSONArray(list.map(Draft::json)))
        val text = value.toString()
        if (text == saved) return
        saved = text
        scope.launch {
            // Only the newest is written when several wait.
            if (saved !== text || owner != id) return@launch
            try { session.put(COLLECTION, ownerKey(id), value, session.get(COLLECTION, ownerKey(id), Json)?.revision, Json) } catch (_: ClientFailure) { if (saved === text) saved = "" }
        }
    }

    private companion object { const val COLLECTION = "drafts"; const val MAX = 30 }
}

/** How much of X's 280 the text takes. A link always counts 23, an emoji 2, and so does a letter of most scripts beyond the alphabets. */
fun String.weight(): Int {
    var total = 0
    var from = 0
    for (link in links()) { total += plain(from, link.first) + 23; from = link.last + 1 }
    return total + plain(from, length)
}

/** Where the links are, as X sees them. */
fun String.links(): List<IntRange> {
    if ('.' !in this) return emptyList()
    val found = Patterns.WEB_URL.matcher(this)
    val links = mutableListOf<IntRange>()
    while (found.find()) if (found.start() == 0 || this[found.start() - 1] !in "@#$") links += found.start() until found.end()
    return links
}

private fun String.plain(from: Int, to: Int): Int {
    var total = 0
    val signs = BreakIterator.getCharacterInstance()
    signs.setText(substring(from, to))
    var start = signs.first()
    var end = signs.next()
    while (end != BreakIterator.DONE) {
        // An emoji can be many signs, which X counts as one.
        val first = codePointAt(from + start)
        if (first >= 0x1F000 || first in 0x2600..0x27BF || (from + start until from + end).any { this[it] == '\uFE0F' }) total += 2
        else { var at = from + start; while (at < from + end) { val point = codePointAt(at); total += if (light(point)) 1 else 2; at += Character.charCount(point) } }
        start = end
        end = signs.next()
    }
    return total
}

private fun light(point: Int) = point <= 4351 || point in 8192..8205 || point in 8208..8223 || point in 8242..8247
