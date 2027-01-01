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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
        replyTo?.bare == true -> "Check the reply destination on X"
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
    private var shown by mutableIntStateOf(0)
    /** The part that was written in last. The parts can have changed places since, so the same number may name another. */
    private var writing: Piece? = parts[0]
    var active: Int
        get() = shown
        set(value) {
            val next = parts.getOrNull(value)
            if (next !== writing) anew()
            writing = next
            shown = value
        }
    /**
     * It only ever grows: each time that another part is written in, and each time that something begins to be done with the
     * draft. What the keyboard still holds from before then belongs nowhere, also when everything looks the same again.
     */
    internal var edition by mutableIntStateOf(0)
        private set
    internal fun anew() { edition++ }
    var poll by mutableStateOf<Poll?>(null)
    /** When X is to send it, or 0 for now. */
    var at by mutableLongStateOf(0L)
    /** Empty in older drafts, which only recorded the instant. */
    var zone by mutableStateOf("")
    /** Keep the selected destination with the draft. The community's display name is only a hint for this visit. */
    var communityId by mutableStateOf("")
        private set
    var communityName by mutableStateOf("")
        private set
    val canChooseCommunity get() = replyTo == null && quote == null && !thread && at == 0L && unsent.isEmpty() && scheduled.isEmpty()
    fun chooseCommunity(id: String, name: String) {
        if (!canChooseCommunity || !free || id.isNotEmpty() && !id.matches(Regex("[1-9][0-9]{0,19}"))) return
        communityId = id
        communityName = if (id.isEmpty()) "" else name.trim().take(100)
    }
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
    /** What was stored of it when it was read back, character for character. */
    internal var source: String? = null
        private set
    /** What it said then, for as long as the person has changed nothing in it. */
    private var first: Content? = null
    /** What was last given to be stored, and whether that worked. */
    internal var asked: Any? = null
    internal var answer: Deferred<Boolean>? = null
    /** The write of an earlier run that this was stored with before its end was clear. What is found out about it since is only shown, until the person changes or removes the draft. */
    var loose: String? = null
    /** It was sent once without a clear answer. That stays true until the reader removes it, whatever is changed in it. */
    var doubt by mutableStateOf(false)
    /** X itself confirmed that it went out. */
    var sent by mutableStateOf(false)
    /** What is being done with it on its way to X. Until that has ended it can't be changed, sent again or answered for. */
    var hold by mutableStateOf("")
        private set
    /** The last time that it was given to X. An answer that belongs to an earlier time says nothing about it. */
    internal var turn: Any? = null
        private set
    /** Exactly what X was given, while that may be there. Null when nobody wrote down what it was. */
    internal var lent: Content? = null
    /** What it says now may not be what X was given. That also counts when it isn't known what X was given. */
    val newer get() = doubt && lent != content().settled()
    /** It may be on X, and nothing here tells which words went there. */
    val unknown get() = doubt && lent == null
    /** Starts something that has to end with [release], and gives back the name of this time. */
    internal fun take(doing: String): Any = Any().also { hold = doing; turn = it; anew() }
    /** False when something else has begun since. */
    internal fun release(mine: Any): Boolean = (turn === mine && hold.isNotEmpty()).also { if (it) hold = "" }
    /** [given] is on its way to X, and it is all that this says at this moment. */
    internal fun lend(given: Content) { own(); doubt = true; lent = given.settled() }
    /** Nothing here leads to sending it while X may have it already, or has it. */
    val free get() = hold.isEmpty() && !doubt && !sent && !going && !fixed && stage != Stage.SENDING && stage != Stage.UNSURE
    /** The last change to it could not be stored, which is said once. */
    var failing by mutableStateOf(false)
    /** What was last given to be stored is stored. */
    internal var kept = false
    /** It is on its way off this phone. Nothing more of it is stored, so nothing brings it back. */
    var going by mutableStateOf(false)
        private set
    internal fun going(now: Boolean) { if (now) anew(); going = now }
    /** A newer copy of it was found and stands in the list instead, so nothing of this one is stored. */
    internal var past by mutableStateOf(false)
    /** This is an older copy, and the place that may hold the newer one gives no answer. */
    internal var held by mutableStateOf(false)
    /** It can be read and copied, and nothing else, since what is stored may be newer. */
    val fixed get() = held || past
    /** What is stored still says that it was open when the applet ended. */
    internal var woke = false
    /** The version that the person last kept or opened, as it is certainly stored. What is stored while they type never takes its place. */
    internal var base: String? = null
    /** It stays until the person deletes it, also when every word in it is taken out. */
    val saved get() = base != null || doubt
    private var heir: Draft? = null
    /** The same words as a draft of its own, always the same one. The newer copy may say that it went out, so this one is not free before the person has looked. */
    fun copy(): Draft = heir?.takeIf { !it.going && !it.past } ?: Draft(replyTo, quote, unsent, scheduled).also { next ->
        val now = content()
        next.parts.clear()
        now.texts.forEach { next.parts += Piece(it) }
        next.active = active.coerceIn(next.parts.indices)
        next.at = now.at
        next.zone = now.zone
        next.communityId = now.communityId
        next.communityName = communityName
        next.audience = now.audience
        next.poll = now.choices?.let { Poll(it, now.minutes) }
        next.lost = now.lost + now.shots
        next.doubt = true
        heir = next
    }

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
    // A quote has an attachment before its first word. A reply with no words can close directly.
    val empty get() = quote == null && parts.all { it.empty } && poll == null && lost == 0 && audience == EVERYONE && at == 0L
    /** A reply inherits its conversation's settings. Other drafts can keep a requested reply rule. */
    val open get() = replyTo == null
    val timeable get() = canChooseCommunity && poll == null && communityId.isEmpty()
    val place get() = if (communityId.isNotEmpty()) Site.community(communityId)
        else Site.compose(replyTo?.id.orEmpty(), quote?.id.orEmpty(), unsent, scheduled)
    /** The words, choices and pictures can go. Pictures may still have to go to X first. */
    val fits get() = parts.all { !it.tooLong && it.text.length <= FIELD_MAX && it.text.weight() <= POST_MAX && it.shots.none { shot -> shot.state == "failed" } && (!it.empty || quote != null && !thread) } &&
        poll?.let { validPoll(it.choices, it.minutes) && parts[0].text.isNotBlank() } != false
    val ready get() = fits && parts.all { part -> part.shots.all { it.placed } }

    /** Too much for one post becomes a thread. Only plain words can be split. */
    val splits get() = !thread && poll == null && quote == null && at == 0L && communityId.isEmpty() && scheduled.isEmpty() && unsent.isEmpty() && parts[0].shots.isEmpty() && parts[0].text.weight() > POST_MAX && parts[0].text.pieces().size in 2..THREAD_MAX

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
    val touched get() = first == null || content() != first

    /** What a person can change in it, as it is now. Which post is open or what X says about the answered one is no change. */
    internal fun content() = Content(parts.map { it.text }, at, audience, poll?.choices?.toList(), poll?.minutes ?: 0, lost, parts.sumOf { it.shots.size }, replyTo?.id, quote?.id, zone, communityId)

    /** From here on it is the person's own, also when they put back what it said at first. */
    internal fun own() { first = null }

    /** All of [now] is stored under the drafts, so opening it again is no change. */
    internal fun clean(now: Content) { if (content() == now) first = now }

    /** The version in [base], with what is known by now about whether it went out. */
    internal fun before(): Draft? = base?.let { text -> read(JSONObject(text), text) }?.also {
        it.owner = owner
        it.doubt = doubt
        it.sent = sent
        it.attempt = attempt
        it.lent = lent
        it.loose = loose
        it.stage = if (stage == Stage.UNSURE) stage else Stage.KEPT
    }

    /**
     * All of it as it is at this moment. Later changes to the draft don't reach it, so it can wait to be stored. Of a post
     * that this doesn't [keep][keeps] the words of, only the address goes in.
     */
    internal fun snapshot(keeps: (Post) -> Boolean = { true }): Snapshot {
        fun Post.held() = if (bare || keeps(this)) this else Read.post(address(id, at, author.handle))
        return Snapshot(token, content(), stage, attempt, doubt, sent, unsent, scheduled, changed, active, replyTo?.held(), quote?.held(), source, lent)
    }

    fun json(): JSONObject = snapshot().json()

    companion object {
        const val EVERYONE = "Everyone"

        /** Fails when anything in it has another type than it is written with, because a later save would then change what it said. */
        fun read(json: JSONObject, raw: String = json.toString()): Draft = Draft(json.optJSONObject("replyTo")?.let(::source), json.optJSONObject("quote")?.let(::source),
            json.optString("unsent"), json.optString("scheduled"), json.getString("token")).apply {
            require(sound(json))
            val texts = json.getJSONArray("texts")
            parts.clear()
            repeat(texts.length()) { parts += Piece(texts.getString(it)) }
            if (parts.isEmpty()) parts += Piece()
            active = json.optInt("active").coerceIn(parts.indices)
            at = json.optLong("at")
            zone = json.optString("zone")
            communityId = json.optString("communityId")
            require(communityId.isEmpty() || canChooseCommunity && communityId.matches(Regex("[1-9][0-9]{0,19}")))
            audience = json.optString("audience", EVERYONE)
            changed = json.optLong("changed")
            attempt = json.optString("attempt")
            doubt = json.optBoolean("doubt")
            sent = json.optBoolean("sent")
            lent = json.optJSONObject("given")?.let(Content::read)
            lost = json.optInt("shots").coerceAtLeast(0)
            stage = Stage.valueOf(json.getString("stage"))
            poll = json.optJSONObject("poll")?.let { poll -> Poll(poll.getJSONArray("choices").let { list -> List(list.length()) { list.getString(it) } }, poll.getInt("minutes")) }
            source = raw
            base = json.opt("base").there()?.let { kept ->
                // A version that can't be read is damage like any other, so none of it is written over.
                require(kept is JSONObject && kept.opt("base").there() == null && read(kept).token == token)
                kept.toString()
            } ?: raw
            first = content()
        }

        /** As much of a public post as the composer shows. Of any other one only its address, and X is asked for it again. */
        internal fun record(post: Post, open: Boolean = post.author.word.shut == false): JSONObject {
            if (!open) return address(post.id, post.at, post.author.handle)
            val text = post.text.bytes(4_000)
            return JSONObject().put("id", post.id).put("author", record(post.author)).put("at", post.at).put("text", text)
                .put("contextOf", post.contextOf).put("context", post.context)
                .put("spans", JSONArray(post.words.spans.filter { it.end <= text.length }.map { JSONObject().put("start", it.start).put("end", it.end).put("kind", it.kind).put("to", it.to) }))
                .put("media", JSONArray(post.media.take(1).map { JSONObject().put("type", it.type).put("image", it.image).put("width", it.width).put("height", it.height).put("alt", it.alt.bytes(1_000)) }))
        }

        fun address(id: String, at: Long, handle: String) = JSONObject().put("id", id).put("at", at).put("author", JSONObject().put("handle", handle))

        /** Whether every part that is there has its own type. One that is missing came with a later version. */
        private fun sound(json: JSONObject): Boolean {
            val poll = json.opt("poll").there()
            val texts = json.opt("texts") as? JSONArray ?: return false
            return json.have<String>("token", "stage", "audience", "attempt", "unsent", "scheduled", "zone", "communityId") && json.numbers("changed", "active", "at", "shots", "lent") &&
                json.have<Boolean>("doubt", "sent") && texts.every { it is String } &&
                listOf("replyTo", "quote").all { name -> json.opt(name).there().let { it == null || it is JSONObject && Read.sound(it) } } &&
                json.opt("given").there().let { it == null || it is JSONObject && runCatching { Content.read(it) }.isSuccess } && (poll == null || poll is JSONObject && poll.opt("minutes") is Int && (poll.opt("choices") as? JSONArray)?.every { it is String } == true)
        }

        private fun Any?.there() = takeIf { it != JSONObject.NULL }

        /** An older record does not say that its post is public, so nothing but its address is used. */
        private fun source(json: JSONObject): Post = Read.post(json).let { if (it.author.word.shut == false) it else Read.post(address(it.id, it.at, it.author.handle)) }
    }
}

/** What a person can change in a draft. Two of these are compared part by part. */
@Immutable
internal data class Content(val texts: List<String>, val at: Long, val audience: String, val choices: List<String>?, val minutes: Int, val lost: Int, val shots: Int, val replyTo: String?, val quote: String?, val zone: String = "", val communityId: String = "") {
    /** All of it as one text, letter for letter. */
    val words get() = texts.joinToString("\n\n")
    /** The same after a restart, when the pictures it had are only a number. */
    fun settled() = copy(lost = lost + shots, shots = 0)

    fun json(): JSONObject = JSONObject().put("texts", JSONArray(texts)).put("at", at).put("audience", audience).put("choices", choices?.let(::JSONArray)).put("minutes", minutes)
        .put("shots", lost + shots).put("replyTo", replyTo).put("quote", quote).put("zone", zone).put("communityId", communityId)

    companion object {
        private fun JSONArray.words() = List(length()) { get(it) as String }

        /** Fails when a part of it is missing or has another type. */
        fun read(json: JSONObject) = Content(json.getJSONArray("texts").words(), json.getLong("at"), json.get("audience") as String, if (json.has("choices")) json.getJSONArray("choices").words() else null,
            json.getInt("minutes"), json.getInt("shots"), 0, if (json.has("replyTo")) json.get("replyTo") as String else null, if (json.has("quote")) json.get("quote") as String else null,
            if (json.has("zone")) json.get("zone") as String else "", if (json.has("communityId")) json.get("communityId") as String else "")
    }
}

/** A draft as it was at one moment. Nothing in it changes any more. */
@Immutable
internal class Snapshot(val token: String, val content: Content, val stage: Stage, val attempt: String, val doubt: Boolean, val sent: Boolean, private val unsent: String,
                        private val scheduled: String, private val changed: Long, private val active: Int, private val replyTo: Post?, private val quote: Post?, private val source: String?, private val lent: Content?) {
    /**
     * What is stored. Something in [source] that this version doesn't know stays in it. Pictures are left out. They were
     * only lent, and X forgets them when the applet closes. How many there were stays. [base] is the version that the
     * person kept before this one, where this one only follows what they type.
     */
    fun json(base: String? = null): JSONObject = (source?.let(::JSONObject) ?: JSONObject()).put("token", token).put("stage", stage.name).put("changed", changed).put("active", active).put("at", content.at)
        .put("zone", content.zone).put("communityId", content.communityId)
        .put("audience", content.audience).put("attempt", attempt).put("doubt", doubt).put("sent", sent).put("lent", null).put("given", lent?.takeIf { doubt }?.json()).put("unsent", unsent).put("scheduled", scheduled)
        .put("texts", JSONArray(content.texts)).put("shots", content.lost + content.shots).put("replyTo", replyTo?.let(Draft::record)).put("quote", quote?.let(Draft::record))
        .put("poll", content.choices?.let { JSONObject().put("choices", JSONArray(it)).put("minutes", content.minutes) })
        .put("base", base?.let(::JSONObject))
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
    /** Where that stands. One that can't be read stays as it is, and another takes its place. Null when none is left to use. */
    private var mark: String? = null
    /** Every draft since the first one here was stored after its place had been set aside. */
    private var whole = false
    /** Nothing at all lay here before the first draft, so nothing hints at one that is missing. That is no proof. */
    var clear = false
        private set
    /** Some place gave no answer. It may hold anything, so it is asked again at the next reading. */
    var silent = false
        private set
    /** The count of places gave no answer, so no new place is taken until it does. */
    private var uncounted = false
    /** The shared document gave no answer. It may still hold an old copy of any draft. */
    private var hidden = false
    /** Drafts of the shared document that a silent place may hold a newer copy of. They show, and stay as they are until it answers. */
    private val doubted = HashMap<String, String>()
    /** The names of those. */
    val held: Set<String> get() = doubted.keys
    /** Those of them that turned out to be out of date. What was made of the older copy must not replace the newer one. */
    val outdated = HashSet<String>()
    /** Records that are here and can't be read. They stay as they are. */
    var broken = 0
        private set
    /** Whether these are certainly all. An earlier version set no places aside, so one of its drafts may lie past a gap. */
    var sure = false
        private set
    /** Something here gave no answer or can't be read, be it a draft or the count of them. */
    var marred = false
        private set
    var loaded = false
        private set

    suspend fun all(): List<String> = lock.withLock { if (silent) loaded = false; load(); texts.values.toList() }

    /** What lies here at this moment, read anew. Null when some place gives no answer, since that may be a draft too. */
    suspend fun count(): Tally? = lock.withLock {
        loaded = false
        try { load() } catch (_: ClientFailure) { return null }
        if (silent) null else Tally(texts.keys.toSet(), broken, sure, revisions.toMap())
    }

    /** The drafts by name, how many more can't be read, whether that is certainly all, and the revision of every document here. */
    data class Tally(val tokens: Set<String>, val broken: Int, val sure: Boolean, val revisions: Map<String, String>)

    /** Stores [text] for the draft [token], or takes the draft away. Calls are answered in turn, and true means it is stored. */
    suspend fun put(token: String, text: String?): Boolean = lock.withLock { place(token, text) }

    /** The person closed the draft [token] without a change, so it no longer opens by itself. All else that is stored of it stays. */
    suspend fun rest(token: String): Boolean = lock.withLock {
        val text = texts[token] ?: return false
        place(token, JSONObject(text).put("stage", Stage.KEPT.name).toString())
    }

    private suspend fun place(token: String, text: String?): Boolean {
        try {
            if (uncounted || token in doubted) loaded = false
            load()
            if (token in reserved || token in doubted || token in outdated) return false
            if (texts[token] == text) return true
            val also = hidden || shared.any { it.optString("token") == token }
            val old = places[token]
            if (text != null || old != null || also) {
                val place = old ?: free.firstOrNull() ?: size
                // An older copy lies in the shared document, so a note says first that this draft is gone. Whatever ends
                // the applet from here on, that copy does not come back.
                val note = text == null && also
                val value = text ?: if (note) JSONObject().put(GONE, token).toString() else "{}"
                // Nothing is known to be in a new place. Should there be something after all, it is not written over but read.
                if (place == size && !reserve(place + 1)) return false
                write("$owner-$place", value)
                if (place == size) size++
                free.remove(place)
                if (text != null || note) places[token] = place else { places.remove(token); free += place }
            }
            if (also && !locked) {
                val rest = shared.filter { it.optString("token") != token }
                // The note or the newer copy counts already, so the draft is stored or gone even where this fails.
                try {
                    write(owner, JSONObject().put("drafts", JSONArray(rest)).toString())
                    shared = rest
                    places[token]?.takeIf { text == null }?.let { place -> write("$owner-$place", "{}"); places.remove(token); free += place }
                } catch (_: ClientFailure) { loaded = false }
            }
            if (text != null) texts[token] = text else texts.remove(token)
            return true
        } catch (_: ClientFailure) {
            // Something else may have been stored there, so the next one starts from what is there now.
            loaded = false
            return false
        }
    }

    /** Takes away every draft here, and those that can't be read, as long as all is still as in [seen]. True once none is left. */
    suspend fun erase(seen: Map<String, String>): Boolean = lock.withLock {
        try {
            loaded = false
            load()
            if (silent || revisions != seen) return false
            for (key in seen.keys) if (MARKS.none { key == "$owner-$it" }) write(key, "{}")
            loaded = false
            load()
            texts.isEmpty() && broken == 0
        } catch (_: ClientFailure) { loaded = false; false }
    }

    /**
     * Stores that places up to [next] are in use before one of them is. So a later reading knows how far to look, whatever
     * lies in between. The number never goes down, also not when all drafts are removed. False when no further place can
     * be set aside, because the number would be one that a reading doesn't take, or nowhere is left to store it.
     */
    private suspend fun reserve(next: Int): Boolean {
        if (next <= (top ?: 0)) return true
        val key = mark
        if (next > MOST || key == null) return false
        write(key, JSONObject().put("size", next).put("whole", whole).put("clear", clear).toString())
        top = next
        return true
    }

    /**
     * Finds the count of places. A damaged one is passed over for the next, and is never written again. One that gives no
     * answer is not taken for one that isn't there, so then only a later one that is there counts.
     */
    private suspend fun counted(): JSONObject? {
        for (name in MARKS) {
            val key = "$owner-$name"
            val asked = look(key)
            if (asked.isFailure) { marred = true; silent = true; uncounted = true; continue }
            val stored = asked.getOrThrow()
            if (stored == null && uncounted) return null
            if (stored != null) revisions[key] = stored.revision
            val said = stored?.value?.let(::parsed)
            if (stored == null || said != null && (said.opt("size") as? Int) in 0..MOST && said.opt("whole") is Boolean) { mark = key; uncounted = false; return said }
            marred = true
        }
        return null
    }

    private suspend fun load() {
        if (loaded) return
        val shown = HashMap(doubted)
        texts.clear(); places.clear(); free.clear(); reserved.clear(); doubted.clear(); revisions.clear(); size = 0; broken = 0; locked = false; silent = false; uncounted = false; hidden = false; sure = false; marred = false; mark = null
        val said = counted()
        top = said?.getInt("size")
        val found = stored(top ?: 0)
        val old = look(owner)
        val raw = old.getOrNull()?.also { revisions[owner] = it.revision }?.value
        // Many long drafts take a while to go through, which no frame waits for. The lock is held until that is done.
        withContext(Dispatchers.Default) { sort(found, raw) }
        shown.forEach { (token, text) -> if (token !in doubted && texts[token] != text) outdated += token }
        if (old.isFailure) { hidden = true; locked = true; silent = true; marred = true }
        // Without a count nobody knows what an earlier version left, also where nothing is found. A draft past the count came from one.
        clear = if (said == null) !marred && found.isEmpty() && raw == null else said.opt("clear") == true
        whole = said != null && said.getBoolean("whole") && size <= top!!
        size = maxOf(size, top ?: 0)
        sure = whole && !silent && !marred
        if (broken > 0 || silent) marred = true
        loaded = true
    }

    /** Tells the drafts in [found] and in the [older] shared document from what is gone, damaged or claimed twice. */
    private fun sort(found: List<Pair<Int, String?>>, older: String?) {
        val gone = HashSet<String>()
        var nameless = false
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
            else if (stored == null || !readable(stored)) { broken++; if (token == null) nameless = true else reserved += token }
            else if (token!! in places) { broken++; reserved += token }
            else { texts[token] = raw; places[token] = place }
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
        // A place that gave no answer, or whose text no longer says which draft it is, may hold a newer copy or say that the
        // draft is gone. The words show all the same.
        if (silent || nameless) for (draft in shared) draft.getString("token").let { token -> if (token !in apart) texts[token]?.let { doubted[token] = it } }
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

    private companion object {
        const val COLLECTION = "drafts"
        const val GONE = "gone"
        const val GROUP = 16
        /** The highest count that is stored and that is taken for one. */
        const val MOST = 4_096
        const val DOUBTS = 4
        val MARKS = listOf("top", "top-1")
    }
}

/**
 * What one account is writing, kept on this phone while it is typed, so a restart loses no words. X's own drafts are
 * X's. Here stay the open one, those X cannot keep, and those whose sending did not work out.
 */
@Stable
class Drafts(private val session: Session, private val account: Account, private val life: CoroutineScope, private val keeps: (Post) -> Boolean, private val tell: (String) -> Unit) {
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

    /** An earlier version was at work here, so it may have left some of those. */
    var hinted by mutableStateOf(false)
        private set

    /** Some draft storage here can't be read, be it a draft or the count of them. */
    var marred by mutableStateOf(false)
        private set

    /** Some of it only gave no answer, so it may help to [start] again. */
    var silent by mutableStateOf(false)
        private set

    /** One change on its way to the phone's storage. Without a [snapshot] the draft is taken away. */
    private class Change(val owner: String, val run: Int, val draft: Draft, var snapshot: Snapshot?) { val answer = CompletableDeferred<Boolean>() }
    /** Those that wait, in the order they were made. A newer snapshot takes the place of one of the same draft that nothing was stored of yet. */
    private val waiting = ArrayDeque<Change>()
    private var storing: Change? = null
    private var writer: Job? = null
    /** Goes up whenever another account comes, so that what an earlier one stored is not told to the next. */
    private var run = 0

    /** Reads what was left, and writes nothing. Gives back the one that was still open. */
    suspend fun start(): Draft? {
        val id = account.self?.id ?: return null
        if (owner == id && !unread && !silent) return null
        owner = id
        val now = run
        val mine = records.getOrPut(id) { Records(session, ownerKey(id)) }
        // What the same person wrote before somebody else came may still be on its way.
        drain(id)
        var stored: List<String>? = null
        for (wait in listOf(300L, 1_500L, 0L)) {
            stored = try { mine.all() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { delay(wait); null }
            if (stored != null) break
        }
        val read = stored?.let { all -> withContext(Dispatchers.Default) { all.mapNotNull { runCatching { Draft.read(JSONObject(it), it) }.getOrNull() } } }
        // Somebody else may have signed in meanwhile. From here on nothing waits, so all of it shows at once.
        if (owner != id || run != now) return null
        if (account.self?.id != id) { owner = ""; return null }
        unread = read == null
        broken = mine.broken
        marred = mine.marred
        silent = mine.silent
        sure = read == null || mine.sure
        hinted = !sure && !mine.clear
        if (read == null) { tell("Couldn’t open the drafts on this phone"); return null }
        // An older copy showed while its own place gave no answer. The newer one takes its place. What the person changed in the older one goes on as a draft of its own.
        for (old in list.filter { it.token in mine.outdated }) {
            val changed = old.touched && !old.empty
            old.past = true
            list.remove(old)
            mine.outdated -= old.token
            if (changed) keep(old.copy(), Stage.KEPT)
        }
        for (one in list) one.held = one.token in mine.held
        val found = read.filter { one -> one.token !in deleted && list.none { it.token == one.token } }.sortedByDescending { it.changed }
        found.forEach { left(it, id); it.woke = it.stage == Stage.OPEN; it.held = it.token in mine.held }
        list.addAll(found)
        // An older copy is never opened by itself.
        val open = found.firstOrNull { it.stage == Stage.OPEN && !it.held }
        found.forEach { if (it !== open && it.stage == Stage.OPEN) it.stage = Stage.KEPT }
        return open
    }

    /** [draft] as an earlier run left it. */
    private fun left(draft: Draft, id: String) {
        draft.owner = id
        if (draft.stage == Stage.SENDING || draft.stage == Stage.FAILED || draft.stage == Stage.UNSURE) draft.loose = draft.attempt
        // The applet ended while X was answering, so nobody knows whether it went out. That no record of it is found proves
        // nothing, since a record can be lost. One that was only on its way to X's drafts can be saved twice without harm.
        if (draft.stage == Stage.SENDING) draft.stage = if (draft.attempt.startsWith("keep ")) Stage.KEPT else Stage.UNSURE
        // An earlier version also called it failed when no clear answer came. Only a record that says so makes it that again, see [ended].
        if (draft.stage == Stage.FAILED && !draft.attempt.startsWith("keep ")) draft.stage = Stage.UNSURE
        if (draft.stage == Stage.UNSURE) draft.doubt = true
    }

    /** The person took every word out of a saved draft and did not delete it. What they had kept stands in the list again, and is stored as that. */
    fun revert(draft: Draft) {
        if (draft.fixed || draft.going || draft.owner != owner) return
        val again = draft.before() ?: return
        val at = list.indexOfFirst { it.token == draft.token }
        draft.past = true
        if (at >= 0) list[at] = again else list.add(0, again)
        store(again, again.snapshot(keeps))
    }

    /**
     * Stores the draft as it is now, after everything that was asked for earlier. The answer is whether that is stored.
     * One that the person has not changed is stored already, and only what is shown here follows [stage]. While nothing
     * is in it, what they had kept is stored in its place, and one that was never kept goes.
     */
    fun keep(draft: Draft, stage: Stage): Deferred<Boolean> {
        if (draft.going || draft.past) return CompletableDeferred(false)
        if (!draft.touched) { draft.stage = stage; if (stage == Stage.KEPT) rest(); return CompletableDeferred(true) }
        if (draft.held) return CompletableDeferred(false)
        val before = if (draft.empty) draft.before() else null
        if (draft.empty && draft.saved && before == null) { draft.stage = stage; return CompletableDeferred(true) }
        if (stage == Stage.OPEN && draft.empty && before == null) return if (draft.asked == null && draft.owner.isEmpty()) CompletableDeferred(true) else clear(draft)
        draft.own()
        draft.stage = stage
        val now = listOf(draft.content(), stage, draft.attempt, draft.doubt, draft.sent, draft.lent, listOfNotNull(draft.replyTo, draft.quote).map { !it.bare && keeps(it) })
        val last = draft.answer
        // Nothing is new since it was last given to be stored, and that has not failed.
        if (last != null && draft.asked == now && !(last.isCompleted && !draft.kept)) return last
        draft.changed = System.currentTimeMillis()
        if (list.firstOrNull() !== draft) { list.removeAll { it.token == draft.token }; list.add(0, draft) }
        return store(draft, (before ?: draft).snapshot(keeps)).also { draft.asked = now; draft.answer = it }
    }

    /** Stores of each draft that was open when the applet ended, and is closed now, that it no longer opens by itself. */
    fun rest() {
        val records = records[owner] ?: return
        for (draft in list) if (draft.woke && draft.stage == Stage.KEPT && !draft.fixed && !draft.touched) {
            draft.woke = false
            life.launch {
                drain(draft.owner)
                // One that is opened or changed again by now is stored with that.
                if (draft.stage == Stage.KEPT && !draft.touched && !draft.going && !draft.past && !records.rest(draft.token)) draft.woke = true
            }
        }
    }

    /** It leaves the list only once it is gone from this phone. The answer is whether it is. Until then nothing of it is stored again. */
    fun remove(draft: Draft): Deferred<Boolean> {
        if (draft.past || draft.hold.isNotEmpty()) return CompletableDeferred(false)
        draft.going(true)
        return clear(draft).also { if (it.isCompleted) draft.going(false) }
    }

    /** What is stored of it goes. The person may write on in it. */
    private fun clear(draft: Draft): Deferred<Boolean> { draft.asked = null; draft.answer = null; return store(draft, null) }

    /** Waits until everything [id] asked for is stored, or has failed. */
    private suspend fun drain(id: String) { while (true) (waiting.lastOrNull { it.owner == id } ?: storing?.takeIf { it.owner == id } ?: return).answer.await() }

    /** What of the person's is stored here now. Null when that can't be read. */
    internal suspend fun count(): Records.Tally? { drain(owner); return records[owner]?.count() }

    /** The person removes everything they were writing here, as long as it still is what [seen] says. True once it is gone. */
    internal suspend fun erase(seen: Records.Tally): Boolean = (records[owner]?.erase(seen.revisions) == true).also { if (it) { list.clear(); broken = 0; marred = false } }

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
            if (outcome == Outcome.DONE) { draft.stage = Stage.KEPT; draft.doubt = false; draft.lent = null; draft.sent = attempt.startsWith("send ") }
            else if (outcome == Outcome.FAILED && draft.stage == Stage.UNSURE && !draft.thread) { draft.stage = Stage.FAILED; draft.doubt = false; draft.lent = null }
        }
        return false
    }

    /** Told once the person's own change to a draft is stored, or the draft is gone, with the write that it was last tried with. */
    var resolved: (String) -> Unit = {}

    /** Another account is signed in. What the last one asked for is still stored under their own name. */
    fun forget() { run++; owner = ""; unread = false; broken = 0; marred = false; silent = false; sure = true; hinted = false; list.clear() }

    private fun store(draft: Draft, snapshot: Snapshot?): Deferred<Boolean> {
        if (draft.owner.isEmpty()) draft.owner = owner
        if (draft.owner != owner || records[owner] == null) return CompletableDeferred(false)
        val last = waiting.lastOrNull { it.draft === draft && it.owner == owner }
        if (last?.snapshot != null && snapshot != null) { last.snapshot = snapshot; return last.answer }
        val change = Change(owner, run, draft, snapshot)
        waiting += change
        if (writer?.isActive != true) writer = life.launch { write() }
        return change.answer
    }

    /** Stores one change after the other. It belongs to nobody's account, so it goes on when another one comes. */
    private suspend fun write() {
        while (true) {
            val change = waiting.removeFirstOrNull() ?: return
            storing = change
            val token = change.draft.token
            val snapshot = change.snapshot
            // Known only now, since the change before this one may have been the person's own save.
            val before = change.draft.base
            val own = snapshot != null && (snapshot.stage == Stage.KEPT || before == null && snapshot.doubt)
            var text: String? = null
            val stored = try {
                text = snapshot?.let { withContext(Dispatchers.Default) { it.json(before.takeIf { !own }).toString() } }
                records.getValue(change.owner).put(token, text)
            } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
            storing = null
            if (stored && (own || snapshot == null)) change.draft.base = text
            if (stored) if (snapshot == null) deleted += token else deleted -= token
            // The answer comes last, when all of this already holds.
            if (owner == change.owner && run == change.run && account.self?.id == change.owner) told(change, snapshot, stored)
            change.answer.complete(stored)
        }
    }

    private fun told(change: Change, snapshot: Snapshot?, stored: Boolean) {
        val draft = change.draft
        if (stored) draft.loose?.let { draft.loose = null; resolved(it) }
        if (snapshot == null) {
            if (!stored) { draft.going(false); tell("The draft couldn’t be deleted. It’s still on this phone.") }
            // The person may have gone on writing in it.
            else if (waiting.none { it.draft.token == draft.token }) list.removeAll { it.token == draft.token }
            return
        }
        draft.kept = stored
        // Its own place stopped answering, so what lies there may be newer than this.
        if (!stored) records[owner]?.let { if (draft.token in it.held) { draft.held = true; silent = true; marred = true } }
        if (stored && snapshot.stage == Stage.KEPT && draft.stage == Stage.KEPT) draft.clean(snapshot.content)
        // It counts as changed until it is stored, so the next look at it tries again.
        if (!stored) draft.own()
        if (!stored && !draft.failing) tell("Your draft couldn’t be saved on this phone")
        draft.failing = !stored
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
