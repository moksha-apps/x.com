package applet

import android.icu.text.BreakIterator
import android.util.Patterns
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.client.Document
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What X allows in one post, in its own way of counting. */
const val POST_MAX = 280
internal const val FIELD_MAX = 4_000
const val THREAD_MAX = 25
internal const val CHOICE = 25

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
    internal var pending by mutableStateOf<computer.nirvana.moksha.runtime.FileGrant?>(null)
    internal var edit by mutableStateOf(Adjustment())
}

/** One post of a thread. */
@Stable
class Piece(text: String = "") {
    var field by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    var tooLong by mutableStateOf(false)
        private set

    fun edit(next: TextFieldValue) {
        if (next.text != text) tooLong = next.text.length > FIELD_MAX
        if (next.text.length <= FIELD_MAX || next.text.length <= text.length) field = next
    }

    val shots = mutableStateListOf<Upload>()
    internal fun shift(shot: Upload, by: Int) {
        val from = shots.indexOf(shot)
        val to = from + by
        if (from < 0 || shot.pending == null || shots.getOrNull(to)?.pending == null) return
        shots.add(to, shots.removeAt(from))
    }
    val text get() = field.text
    val empty get() = text.isBlank() && shots.isEmpty()
}

internal fun validPoll(choices: List<String>, minutes: Int): Boolean =
    choices.size in 2..4 && minutes in 5..10_080 && choices.all {
        it.isNotBlank() && it.codePointCount(0, it.length) <= CHOICE
    }

@Stable
class Poll(choices: List<String> = listOf("", ""), minutes: Int = 1_440) {
    val choices = mutableStateListOf<String>().apply { addAll(choices) }
    var minutes by mutableIntStateOf(minutes)
}

internal val Draft.community: String
    get() = replyTo?.contextOf?.takeIf { it.length in 1..20 && it.all { digit -> digit in '0'..'9' } }.orEmpty()

internal fun Draft.destination(self: Self?): String {
    val audience = when {
        community.isNotEmpty() -> "Community · " + replyTo?.context.orEmpty().ifBlank { community }
        replyTo?.bare == true -> "Checking reply destination"
        self?.protectedPosts == true -> "Protected posts"
        self?.protectedPosts == false -> "Public"
        else -> "Your profile · Account privacy applies"
    }
    return "Posting as @${self?.handle.orEmpty()} · $audience"
}

/** How far a draft has come. An [UNSURE] one may be on X already, so it is never sent again without the reader. */
enum class Stage { OPEN, KEPT, SENDING, FAILED, UNSURE }

/** What the reader is writing: a post, a reply, a quote or a thread. */
@Stable
class Draft(replyTo: Post? = null, quote: Post? = null, val unsent: String = "", val scheduled: String = "", val token: String = UUID.randomUUID().toString()) {
    var replyTo by mutableStateOf(replyTo)
        private set
    var quote by mutableStateOf(quote)
        private set
    val parts = mutableStateListOf(Piece())
    var active by mutableIntStateOf(0)
    var poll by mutableStateOf<Poll?>(null)
    /** When X is to send it, or 0 for now. */
    var at by mutableLongStateOf(0L)
    /** Who can reply, in X's own words. */
    var audience by mutableStateOf(EVERYONE)
    var stage by mutableStateOf(Stage.OPEN)
    var changed = System.currentTimeMillis()
    /** The write that last tried to bring this to X, by its target. */
    var attempt = ""
    /** Whose it is, from the first time it is kept. */
    var owner = ""
    /** How many pictures and videos it had before the applet was closed. They were only lent, so they have to be added again. */
    var lost by mutableIntStateOf(0)
    /** What is stored of it, for as long as the person has changed nothing in it. */
    private var origin: JSONObject? = null
    private var first = ""
    /** The applet ended while this was on its way. */
    var cut = false
    /** The write of an earlier run that this was stored with before its end was clear. What is found out about it since is only shown, until the person changes or removes the draft. */
    var loose: String? = null
    /** It was sent once without a clear answer. That stays true until the reader removes it, whatever is changed in it. */
    var doubt by mutableStateOf(false)
    /** X itself confirmed that it went out. */
    var sent by mutableStateOf(false)
    /** It could not be stored the last time, which is said once. */
    var failing = false

    internal val pending get() = parts.any { part -> part.shots.any { it.pending != null } }

    internal fun move(part: Piece, by: Int) {
        val from = parts.indexOf(part)
        val to = from + by
        if (from < 0 || to !in parts.indices || parts.slice(minOf(from, to)..maxOf(from, to)).any { piece ->
            piece.shots.any { it.pending == null }
        }) return
        parts.add(to, parts.removeAt(from))
        active = to
    }

    fun undescribed() = parts.firstNotNullOfOrNull { part ->
        part.shots.firstOrNull { it.kind != "video" && it.alt.isBlank() }
    }

    val part get() = parts[active.coerceIn(parts.indices)]
    val thread get() = parts.size > 1
    val empty get() = parts.all { it.empty } && poll == null && lost == 0
    /** X asks who can reply only for a new post that goes out now. */
    val open get() = replyTo == null && at == 0L
    val place get() = Site.compose(replyTo?.id.orEmpty(), quote?.id.orEmpty(), unsent, scheduled)
    /** The words, choices and pictures can go. Pictures may still have to go to X first. */
    val fits get() = parts.all { !it.tooLong && it.text.length <= FIELD_MAX && it.text.weight() <= POST_MAX && it.shots.none { shot -> shot.state == "failed" } && (!it.empty || quote != null && !thread) } &&
        poll?.let { validPoll(it.choices, it.minutes) && parts[0].text.isNotBlank() } != false
    val ready get() = fits && parts.all { part -> part.shots.all { it.placed } }

    /** Too much for one post becomes a thread. Only plain words can be split. */
    val splits get() = !thread && poll == null && quote == null && at == 0L && scheduled.isEmpty() && unsent.isEmpty() && parts[0].shots.isEmpty() && parts[0].text.weight() > POST_MAX && parts[0].text.pieces().size in 2..THREAD_MAX

    fun split() {
        if (!splits) return
        val pieces = parts[0].text.pieces()
        parts[0].edit(TextFieldValue(pieces[0], TextRange(pieces[0].length)))
        pieces.drop(1).forEach { parts += Piece(it) }
        active = parts.lastIndex
    }

    /** X shows the answered or quoted post, which was only kept by its address. */
    fun fill(post: Post) { if (replyTo?.id == post.id) replyTo = post; if (quote?.id == post.id) quote = post }

    /** The person wrote it here, or changed something since it was read back. */
    val touched get() = origin == null || sign() != first

    /** What a person can change in it. Which post is open or what X says about the answered one is no change. */
    private fun sign() = listOf(parts.map { it.text }, at, audience, poll?.let { it.choices.toList() to it.minutes }, lost, parts.sumOf { it.shots.size }, replyTo?.id, quote?.id).toString()

    /** What is to be stored. Of an untouched one that is the record it came from, with only how far it has come. */
    internal fun kept(): String {
        if (touched) { origin = null; return json().toString() }
        val same = origin!!
        fun put(name: String, now: Any, before: Any?) { if (now != before) same.put(name, now) }
        put("stage", stage.name, same.optString("stage"))
        put("attempt", attempt, same.optString("attempt"))
        put("doubt", doubt, same.optBoolean("doubt"))
        put("sent", sent, same.optBoolean("sent"))
        return same.toString()
    }

    /** Pictures are left out. They were only lent, and X forgets them when the applet closes. How many there were stays. */
    fun json(): JSONObject = JSONObject().put("token", token).put("stage", stage.name).put("changed", changed).put("active", active).put("at", at).put("audience", audience).put("attempt", attempt).put("doubt", doubt).put("sent", sent)
        .put("unsent", unsent).put("scheduled", scheduled).put("texts", JSONArray(parts.map { it.text })).put("shots", lost + parts.sumOf { it.shots.size })
        .put("replyTo", replyTo?.let(::record)).put("quote", quote?.let(::record))
        .put("poll", poll?.let { JSONObject().put("choices", JSONArray(it.choices.toList())).put("minutes", it.minutes) })

    companion object {
        const val EVERYONE = "Everyone"

        fun read(json: JSONObject) = Draft(json.optJSONObject("replyTo")?.let(::source), json.optJSONObject("quote")?.let(::source),
            json.optString("unsent"), json.optString("scheduled"), json.getString("token")).apply {
            val texts = json.getJSONArray("texts")
            parts.clear()
            repeat(texts.length()) { parts += Piece(texts.getString(it)) }
            if (parts.isEmpty()) parts += Piece()
            active = json.optInt("active").coerceIn(parts.indices)
            at = json.optLong("at")
            audience = json.optString("audience", EVERYONE)
            changed = json.optLong("changed")
            attempt = json.optString("attempt")
            doubt = json.optBoolean("doubt")
            sent = json.optBoolean("sent")
            lost = json.optInt("shots").coerceAtLeast(0)
            stage = Stage.valueOf(json.getString("stage"))
            poll = json.optJSONObject("poll")?.let { poll -> Poll(poll.getJSONArray("choices").let { list -> List(list.length()) { list.getString(it) } }, poll.getInt("minutes")) }
            origin = JSONObject(json.toString())
            first = sign()
        }

        /** As much of a public post as the composer shows. Of any other one only its address, and X is asked for it again. */
        private fun record(post: Post): JSONObject {
            if (!post.author.open) return address(post.id, post.at, post.author.handle)
            val text = post.text.bytes(4_000)
            return JSONObject().put("id", post.id).put("author", record(post.author)).put("at", post.at).put("text", text)
                .put("contextOf", post.contextOf).put("context", post.context)
                .put("spans", JSONArray(post.words.spans.filter { it.end <= text.length }.map { JSONObject().put("start", it.start).put("end", it.end).put("kind", it.kind).put("to", it.to) }))
                .put("media", JSONArray(post.media.take(1).map { JSONObject().put("type", it.type).put("image", it.image).put("width", it.width).put("height", it.height).put("alt", it.alt.bytes(1_000)) }))
        }

        fun address(id: String, at: Long, handle: String) = JSONObject().put("id", id).put("at", at).put("author", JSONObject().put("handle", handle))

        /** An older record does not say that its post is public, so nothing but its address is used. */
        private fun source(json: JSONObject): Post = Read.post(json).let { if (it.author.open) it else Read.post(address(it.id, it.at, it.author.handle)) }
    }
}

/** The stored drafts of one account, each in a document of its own. The place of one that is gone is used again. Reading them changes nothing. */
internal class Records(private val session: Session, private val owner: String) {
    private val lock = Mutex()
    private val texts = HashMap<String, String>()
    private val places = HashMap<String, Int>()
    private val free = ArrayDeque<Int>()
    /** The revision of each document as it was read or last written here. Only that one is written over. */
    private val revisions = HashMap<String, String>()
    /** They used to share one document. Each stays in it until its draft is stored again or removed. */
    private var shared = emptyList<JSONObject>()
    /** Something in that document can't be read, so it is never written again and stays exactly as it is. */
    private var locked = false
    /** Drafts that a damaged record or a second, different copy also claims. Nobody can say which one counts, so none is changed. */
    private val reserved = HashSet<String>()
    /** The next new place. It lies after every one that was found and every one that was ever set aside, see [reserve]. */
    private var size = 0
    /** How many places were set aside so far, as stored. Null when that isn't stored or can't be read. */
    private var top: Int? = null
    /** Every draft since the first one here was stored after its place had been set aside. */
    private var whole = false
    /** Some place gave no answer. It may hold anything, so it is asked again at the next reading. */
    private var silent = false
    /** Records that are here and can't be read. They stay as they are. */
    var broken = 0
        private set
    /** Whether these are certainly all. An earlier version set no places aside, so one of its drafts may lie past a gap. */
    var sure = false
        private set
    var loaded = false
        private set

    suspend fun all(): List<JSONObject> = lock.withLock { if (silent) loaded = false; load(); withContext(Dispatchers.Default) { texts.values.map(::JSONObject) } }

    /** What lies here at this moment, read anew. Null when some place gives no answer, since that may be a draft too. */
    suspend fun count(): Tally? = lock.withLock {
        loaded = false
        try { load() } catch (_: ClientFailure) { return null }
        if (silent) null else Tally(texts.keys.toSet(), broken, sure, revisions.toMap())
    }

    /** The drafts by name, how many more can't be read, whether that is certainly all, and the revision of every document here. */
    data class Tally(val tokens: Set<String>, val broken: Int, val sure: Boolean, val revisions: Map<String, String>)

    /** Stores [text] for the draft [token], or takes the draft away. Calls are answered in turn, and true means it is stored. */
    suspend fun put(token: String, text: String?): Boolean = lock.withLock {
        try {
            load()
            if (token in reserved) return false
            if (texts[token] == text) return true
            val also = shared.any { it.optString("token") == token }
            val old = places[token]
            if (text != null || old != null || also && locked) {
                val place = old ?: free.firstOrNull() ?: size
                // The old copy has to stay where it is, so a note beside it says that this draft is gone.
                val note = text == null && also && locked
                val value = text ?: if (note) JSONObject().put(GONE, token).toString() else "{}"
                // Nothing is known to be in a new place. Should there be something after all, it is not written over but read.
                if (place == size) reserve(place + 1)
                write("$owner-$place", value)
                if (place == size) size++
                free.remove(place)
                if (text != null || note) places[token] = place else { places.remove(token); free += place }
            }
            if (also && !locked) {
                val rest = shared.filter { it.optString("token") != token }
                write(owner, JSONObject().put("drafts", JSONArray(rest)).toString())
                shared = rest
            }
            if (text != null) texts[token] = text else texts.remove(token)
            true
        } catch (_: ClientFailure) {
            // Something else may have been stored there, so the next one starts from what is there now.
            loaded = false
            false
        }
    }

    /** Takes away every draft here, and those that can't be read, as long as all is still as in [seen]. True once none is left. */
    suspend fun erase(seen: Map<String, String>): Boolean = lock.withLock {
        try {
            loaded = false
            load()
            if (silent || revisions != seen) return false
            for (key in seen.keys) if (key != "$owner-$TOP") write(key, "{}")
            loaded = false
            load()
            texts.isEmpty() && broken == 0
        } catch (_: ClientFailure) { loaded = false; false }
    }

    /**
     * Stores that places up to [next] are in use before one of them is. So a later reading knows how far to look, whatever
     * lies in between. The number never goes down, also not when all drafts are removed.
     */
    private suspend fun reserve(next: Int) {
        if (next <= (top ?: 0)) return
        write("$owner-$TOP", JSONObject().put("size", next).put("whole", whole).toString())
        top = next
    }

    private suspend fun load() {
        if (loaded) return
        texts.clear(); places.clear(); free.clear(); reserved.clear(); revisions.clear(); size = 0; broken = 0; locked = false; silent = false; sure = false
        val mark = session.get(COLLECTION, "$owner-$TOP", Raw)?.also { revisions["$owner-$TOP"] = it.revision }?.value
        val said = mark?.let(::parsed)
        top = (said?.opt("size") as? Int)?.takeIf { it in 0..MOST && said.opt("whole") is Boolean }
        val found = stored(top ?: 0)
        val raw = session.get(COLLECTION, owner, Raw)?.also { revisions[owner] = it.revision }?.value
        // Many long drafts take a while to go through, which no frame waits for. The lock is held until that is done.
        withContext(Dispatchers.Default) { sort(found, raw) }
        // Where nothing at all was ever stored, the first draft starts the count. A draft past the count came from an earlier version.
        whole = if (mark == null) found.isEmpty() && raw == null else top != null && said!!.getBoolean("whole") && size <= top!!
        size = maxOf(size, top ?: 0)
        sure = whole && !silent
        loaded = true
    }

    /** Tells the drafts in [found] and in the [older] shared document from what is gone, damaged or claimed twice. */
    private fun sort(found: List<Pair<Int, String?>>, older: String?) {
        val gone = HashSet<String>()
        fun readable(draft: JSONObject) = draft.word("token") != null && runCatching { Draft.read(draft) }.isSuccess
        // Each is read by itself. One that says nothing sensible keeps its place, and the next one is looked at all the same.
        for ((place, raw) in found) {
            size = place + 1
            if (raw == null) { broken++; silent = true; continue }
            val stored = parsed(raw)
            val token = stored?.word("token") ?: stored?.word(GONE)
            if (stored?.length() == 0) free += place
            else if (stored != null && stored.length() == 1 && stored.word(GONE) != null) {
                // A draft and the note that it is gone contradict each other, whichever comes first.
                gone += token!!
                if (places.putIfAbsent(token, place) != null) reserved += token
            }
            else if (stored == null || !readable(stored)) { broken++; token?.let(reserved::add) }
            else if (token!! in places) { broken++; reserved += token }
            else { texts[token] = stored.toString(); places[token] = place }
        }
        val together = older?.let(::parsed)
        val old = together?.optJSONArray("drafts")
        if (older != null && old == null && together?.length() != 0) { broken++; locked = true }
        val rows = List(old?.length() ?: 0) { old!!.optJSONObject(it) }
        shared = rows.filterNotNull().filter(::readable)
        if (shared.size < rows.size) { broken += rows.size - shared.size; locked = true }
        val apart = texts.keys + gone
        // A copy of its own is newer than the one in the shared document. Where only that one is left, a damaged namesake casts doubt on it.
        rows.filterNotNull().filter { !readable(it) }.mapNotNull { it.word("token") }.filterTo(reserved) { it !in apart }
        for ((token, copies) in shared.groupBy { it.getString("token") }) if (token !in apart) {
            texts[token] = copies[0].toString()
            if (copies.any { it.toString() != texts[token] }) { reserved += token; broken += copies.size - 1 }
        }
        // The place that gave no answer may hold a newer copy, or say that the draft is gone.
        if (silent) shared.mapNotNullTo(reserved) { draft -> draft.getString("token").takeIf { it !in apart } }
        for (token in reserved) if (texts.remove(token) != null) broken++
    }

    /**
     * What stands in each place, by its number. Null stands for one that gives no answer. Moksha can't name the places in
     * use, so all are asked in groups, past the [top] ones set aside and until a whole group is known to be empty.
     */
    private suspend fun stored(top: Int): List<Pair<Int, String?>> {
        val found = mutableListOf<Pair<Int, String?>>()
        var doubtful = 0
        while (true) {
            val from = found.size
            val group = coroutineScope { List(GROUP) { async { look("$owner-${from + it}") } }.awaitAll() }
            group.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { if (group.all { one -> one.isFailure }) throw it }
            group.forEachIndexed { at, one ->
                val stored = if (one.isFailure) null else one.getOrThrow()
                if (stored != null) revisions["$owner-${from + at}"] = stored.revision
                found += from + at to if (one.isFailure) null else stored?.value ?: ""
            }
            if (group.any { it.getOrNull() != null }) { doubtful = 0; continue }
            // A place without an answer may hold a draft, so such a group is no end. After a few of them the end stays unknown.
            if (found.size >= top && (group.all { it.isSuccess } || ++doubtful == DOUBTS)) return found.filter { it.second != "" }
        }
    }

    private suspend fun look(key: String): Result<Document<String>?> {
        repeat(2) { try { return Result.success(session.get(COLLECTION, key, Raw)) } catch (_: ClientFailure) { } }
        return try { Result.success(session.get(COLLECTION, key, Raw)) } catch (failed: ClientFailure) { Result.failure(failed) }
    }

    private suspend fun write(key: String, text: String) { revisions[key] = session.put(COLLECTION, key, JSONObject(text), revisions[key], Json) }

    private companion object { const val COLLECTION = "drafts"; const val GONE = "gone"; const val GROUP = 16; const val TOP = "top"; const val MOST = 4_096; const val DOUBTS = 4 }
}

/**
 * What one account is writing, kept on this phone while it is typed, so a restart loses no words. X's own drafts are
 * X's. Here stay the open one, those X cannot keep, and those whose sending did not work out.
 */
@Stable
class Drafts(private val session: Session, private val account: Account, private val life: CoroutineScope, private val tell: (String) -> Unit) {
    val list = mutableStateListOf<Draft>()
    private val records = HashMap<String, Records>()
    private var owner = ""
    /** Drafts taken away since the applet began, so that a reading from just before doesn't bring one back. */
    private val deleted = HashSet<String>()

    /** What is kept here could not be read, which is not the same as nothing being here. [start] can be called again. */
    var unread by mutableStateOf(false)
        private set

    /** How many drafts here can't be read. They are neither shown nor changed. */
    var broken by mutableIntStateOf(0)
        private set

    /** False when an earlier version may have left drafts here that can't be found. */
    var sure by mutableStateOf(true)
        private set

    /** Reads what was left, and writes nothing. Gives back the one that was still open. */
    suspend fun start(): Draft? {
        val id = account.self?.id ?: return null
        if (owner == id && !unread) return null
        owner = id
        val mine = records.getOrPut(id) { Records(session, ownerKey(id)) }
        var stored: List<JSONObject>? = null
        for (wait in listOf(300L, 1_500L, 0L)) {
            stored = try { mine.all() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { delay(wait); null }
            if (stored != null) break
        }
        val read = stored?.let { all -> withContext(Dispatchers.Default) { all.mapNotNull { runCatching { Draft.read(it) }.getOrNull() } } }
        // Somebody else may have signed in meanwhile. From here on nothing waits, so all of it shows at once.
        if (owner != id) return null
        if (account.self?.id != id) { owner = ""; return null }
        unread = read == null
        broken = mine.broken
        sure = read == null || mine.sure
        if (read == null) { tell("Couldn’t open the drafts on this phone"); return null }
        val found = read.filter { one -> one.token !in deleted && list.none { it.token == one.token } }.sortedByDescending { it.changed }
        found.forEach {
            it.owner = id
            if (it.stage == Stage.SENDING || it.stage == Stage.FAILED || it.stage == Stage.UNSURE) it.loose = it.attempt
            // The applet ended while X was answering, so nobody knows whether it went out.
            // One that was only on its way to X's drafts can be saved twice without harm.
            if (it.stage == Stage.SENDING) { if (it.attempt.startsWith("keep ")) it.stage = Stage.KEPT else { it.cut = true; it.stage = Stage.UNSURE } }
            if (it.stage == Stage.UNSURE) it.doubt = true
        }
        list.addAll(found)
        val open = found.firstOrNull { it.stage == Stage.OPEN }
        found.forEach { if (it !== open && it.stage == Stage.OPEN) it.stage = Stage.KEPT }
        return open
    }

    /** The answer is whether it is stored. */
    fun keep(draft: Draft, stage: Stage): Deferred<Boolean> {
        val touched = draft.touched
        if (stage == Stage.OPEN && touched && draft.empty) return remove(draft)
        draft.stage = stage
        if (touched) {
            draft.changed = System.currentTimeMillis()
            list.removeAll { it.token == draft.token }
            list.add(0, draft)
        }
        return store(draft, draft.kept())
    }

    /** It leaves the list only once it is gone from this phone. The answer is whether it is. */
    fun remove(draft: Draft): Deferred<Boolean> = store(draft, null)

    /** What of the person's is stored here now. Null when that can't be read. */
    internal suspend fun count(): Records.Tally? = records[owner]?.count()

    /** The person removes everything they were writing here, as long as it still is what [seen] says. True once it is gone. */
    internal suspend fun erase(seen: Records.Tally): Boolean = (records[owner]?.erase(seen.revisions) == true).also { if (it) { list.clear(); broken = 0 } }

    /**
     * How a write of an earlier run ended. The draft only shows it, and what is stored stays as it is. True when no
     * draft needs the record of that write any more. While one does, [resolved] tells when the person has dealt with it.
     */
    fun ended(attempt: String, outcome: Outcome): Boolean {
        if (records[owner]?.loaded != true) return false
        // One that can't be read, or that was not found, may be the one that is meant.
        val draft = list.firstOrNull { it.attempt == attempt } ?: return broken == 0 && sure || !attempt.startsWith("send ") && !attempt.startsWith("keep ")
        // The person went on with it, so it is theirs.
        if (draft.loose != attempt) return true
        if (!draft.touched && draft.stage != Stage.OPEN) {
            if (outcome == Outcome.DONE) { draft.stage = Stage.KEPT; draft.doubt = false; draft.sent = attempt.startsWith("send ") }
            else if (outcome == Outcome.FAILED && draft.stage == Stage.UNSURE && !draft.thread) { draft.stage = Stage.FAILED; draft.doubt = false }
        }
        return false
    }

    /** A write goes on record before it starts. So a draft that was cut off without one in [recorded] never went out. */
    fun settle(recorded: Set<String>) = list.filter { it.cut && it.attempt.isNotEmpty() && it.attempt !in recorded }.forEach { ended(it.attempt, Outcome.FAILED) }

    /** Told once the person's own change to a draft is stored, or the draft is gone, with the write that it was last tried with. */
    var resolved: (String) -> Unit = {}

    /** Another account is signed in. */
    fun forget() { owner = ""; unread = false; broken = 0; sure = true; list.clear() }

    private fun store(draft: Draft, text: String?): Deferred<Boolean> {
        if (draft.owner.isEmpty()) draft.owner = owner
        val mine = records[draft.owner]?.takeIf { draft.owner == owner } ?: return CompletableDeferred(false)
        return life.async {
            mine.put(draft.token, text).also { stored ->
                if (stored && text != null) deleted -= draft.token
                if (stored) draft.loose?.let { draft.loose = null; resolved(it) }
                if (text == null) { if (stored) { deleted += draft.token; list.removeAll { it.token == draft.token } } else tell("The draft couldn’t be deleted. It’s still on this phone.") }
                else {
                    if (!stored && !draft.failing) tell("Your draft couldn’t be saved on this phone")
                    draft.failing = !stored
                }
            }
        }
    }
}

/** Cuts a long text at the end of a sentence, or else between two words, so that every part is short enough for one post. */
internal fun String.pieces(): List<String> {
    val pieces = mutableListOf<String>()
    var rest = trim()
    while (rest.weight() > POST_MAX) {
        val most = rest.limit().coerceAtLeast(1)
        val part = rest.take(most)
        val sentence = maxOf(part.lastIndexOf('\n'), SENTENCE.findAll(part).lastOrNull()?.range?.last ?: -1)
        val word = part.indexOfLast { it.isWhitespace() }
        // A very short first part would read worse than a sentence that goes on.
        val cut = if (sentence > most / 3) sentence + 1 else if (word > 0) word else if (part.last().isHighSurrogate() && most > 1) most - 1 else most
        pieces += rest.take(cut).trim()
        rest = rest.drop(cut).trim()
    }
    if (rest.isNotEmpty()) pieces += rest
    return pieces.filter { it.isNotEmpty() }
}

private val SENTENCE = Regex("""[.!?…](?=\s)""")

/** The first place where the text is too long. */
internal fun String.limit(): Int {
    var low = 0
    var high = length
    while (low < high) { val middle = (low + high + 1) / 2; if (take(middle).weight() <= POST_MAX) low = middle else high = middle - 1 }
    return low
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
