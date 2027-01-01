package applet

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

fun Color.argb() = toArgb()

@Immutable
class Author(val id: String, val name: String, val handle: String, val avatar: String, val verified: String,
             val square: Boolean, val badge: String, locked: Boolean, following: Boolean?, open: Boolean = false,
             /** What X left out of the name, picture and seals. One that it sent as empty is not in here. */
             val gaps: Set<String> = emptySet(),
             /** When X was asked for the answer that gave each part, if they did not all come with one. */
             val stated: Map<String, Long>? = null,
             /** What this one answer says of their privacy and of the reader. Whether that still holds, only their [Bond] knows. */
             val word: Word = Word(shut = if (locked) true else if (open) false else null, follows = following)) {
    /** When X was asked for the answer that gave this [part], if the whole was asked for at [at]. An empty one was given too. */
    fun stated(part: String, at: Long) = if (part in gaps) -1L else stated?.get(part) ?: at

    /**
     * X sometimes names someone before it sends the rest, and then even their picture is missing. So each part is what the
     * latest question that brought a word of it got. This was asked for at [at], and [old] at [then].
     */
    fun with(old: Author, at: Long, then: Long): Author {
        val times = PARTS.associateWith { maxOf(stated(it, at), old.stated(it, then)) }
        fun <T> last(part: String, from: Author.() -> T) = if (old.stated(part, then) > stated(part, at)) old.from() else from()
        val new = if (at >= then) this else old
        return Author(id, last("name") { name }, new.handle, last("avatar") { avatar }, last("verified") { verified }, last("square") { square }, last("badge") { badge },
            false, null, gaps = times.filterValues { it < 0 }.keys, stated = times.filterValues { it >= 0 }, word = new.word)
    }

    companion object { val PARTS = listOf("name", "avatar", "verified", "square", "badge") }
}

/** Text with links in it. */
@Immutable
class Words(val text: String, val spans: List<Span>) {
    private var styled: AnnotatedString? = null
    private var styledFor: Any? = null

    /** The text with its links coloured. Kept, because a list asks for it again on every return to a row. */
    fun styled(link: Color, underline: Boolean = false, tail: String = ""): AnnotatedString {
        val look = Triple(link, underline, tail)
        styled?.takeIf { styledFor == look }?.let { return it }
        return buildAnnotatedString {
            append(text)
            for (span in spans) {
                if (span.start < 0 || span.end > text.length || span.start >= span.end) continue
                addStyle(when (span.kind) {
                    "bold" -> SpanStyle(fontWeight = FontWeight.Bold)
                    "italic" -> SpanStyle(fontStyle = FontStyle.Italic)
                    else -> SpanStyle(link, textDecoration = if (underline) TextDecoration.Underline else null)
                }, span.start, span.end)
            }
            if (tail.isNotEmpty()) withStyle(SpanStyle(link)) { append(if (text.endsWith("…")) " $tail" else "… $tail") }
        }.also { styled = it; styledFor = look }
    }

    fun linkAt(offset: Int) = spans.find { it.to.isNotEmpty() && offset >= it.start && offset < it.end }
}

@Immutable
class Media(val type: String, val image: String, val width: Int, val height: Int, val alt: String, val video: String, val ms: Long, val films: List<Reel>, val downloadBlocked: Boolean = false,
            /** Lists what else X has of a video, such as its captions. */
            val stream: String = "")

/** One size of a video. [size] is its shorter side. */
@Immutable
class Reel(val url: String, val size: Int)

@Immutable
class Card(val title: String, val site: String, val url: String, val image: String, val large: Boolean, val ratio: Float)

/** [chosen] is the reader's own choice, counted from 1. It is 0 before they vote. */
@Immutable
class Ballot(val choices: List<Choice>, val ends: Long, val final: Boolean, val chosen: Int) {
    @Immutable
    class Choice(val label: String, val count: Long, val image: String)
}

/** The front of an article: what a post shows of it. */
@Immutable
class Cover(val title: String, val image: String, val preview: String)

/** What readers added to a post. [id] names it on X. */
@Immutable
class Note(val id: String, val words: Words)

/** A post in the reader's language. [from] is the code of the language it was written in. */
@Immutable
class Translation(val from: String, val words: Words, val more: Boolean)

@Immutable
class Span(val start: Int, val end: Int, val kind: String, val to: String)

@Immutable
class Counts(val reply: Long, val repost: Long, val like: Long, val quote: Long, val bookmark: Long, val view: Long)

/** A post as the website sent it. What the reader changes since then lives in [Mark]. */
@Immutable
class Post(val id: String, val author: Author, val at: Long, val words: Words, val more: Boolean,
           val counts: Counts, val liked: Boolean?, val reposted: Boolean?, val saved: Boolean?, val media: List<Media>,
           val quote: Post?, val quoteGone: Boolean, val card: Card?, val poll: Ballot?, val article: Cover?, val translation: Translation?, val replyTo: String, val repostedBy: String,
           val context: String, val contextOf: String, val pinned: Boolean, val ad: Boolean, val sensitive: Boolean, val note: Note?, val explained: Boolean, val noReplies: Boolean,
           val quieted: Boolean, val kept: Boolean, val audience: String,
           /** Nothing that X says about the post keeps anybody from reading it. */ val anyone: Boolean, /** When X was asked for it, in ms. */ val asked: Long,
           val edited: Boolean = false, val editableUntil: Long = 0L,
           val parent: String = "", val thread: String = "", val threadExcluded: Boolean = false,
           val ai: Boolean = false,
           /** The same as [anyone], but for the post itself, whoever reposted it here. */ val free: Boolean = anyone,
           /** Whom it answers, by their ID if X gave that. */ val replyToId: String = "",
           /** Why the quote is gone, "deleted" or "limited", where X says so. */ val quoteWhy: String = "") {
    val text get() = words.text
    /** Only its address is known here. */
    val bare get() = text.isEmpty() && media.isEmpty() && author.name.isEmpty()
}

@Immutable
class Entry(val key: String, val kind: String, val post: Post?, val above: Boolean, val below: Boolean, val group: String, val data: JSONObject? = null,
            val person: Person? = null, /** The key or group of the rows it stands in for. */ val instead: String = "",
            /** Whom X described along with the row, such as who reposted the post. */ val people: List<Author> = emptyList(),
            /** Posts that X sent for this place as well and that do not show. */ val posts: List<Post> = emptyList())

/**
 * What the reader sees on a post's buttons. One post can be in several lists, and all of them share this.
 * While [busy] a button shows what was asked for, and new data from the website does not replace it. Neither does what X was asked for before that ended.
 */
@Stable
class Mark {
    var liked by mutableStateOf(false)
    var likes by mutableStateOf(0L)
    var saved by mutableStateOf(false)
    /** X has said whether this post is saved, so [saved] is not only a first guess. */
    var known by mutableStateOf(false)
        private set
    var saves by mutableStateOf(0L)
    var reposted by mutableStateOf(false)
    var reposts by mutableStateOf(0L)
    var replies by mutableStateOf(0L)
    /** Counts likes made here, so the burst plays for a tap and never while scrolling. */
    var burst by mutableStateOf(0)
    var busy by mutableStateOf(emptySet<String>())
        private set
    /** When the last write of each command ended. */
    private val ended = HashMap<String, Long>()
    /** When X was asked for what it said before that. */
    private val heard = HashSet<Long>()
    /** The newest that X said while something was [busy]. */
    private var held: Post? = null
    /** The post by the newest answer, whichever list, quote or article it came in. */
    var post by mutableStateOf<Post?>(null)
        private set
    /** When the latest question was asked that X has answered. It never goes back, also not with the clock of the phone. */
    private var latest = 0L
    /** Whether anybody may read it by that answer. Null before X was asked. */
    var free by mutableStateOf<Boolean?>(null)
        private set
    /** Its pictures and videos that may leave the applet by that answer. */
    var files: Set<String> = emptySet()
        private set
    var quieted by mutableStateOf(false)
    var kept by mutableStateOf(false)
    /** Who can reply, in X's words. Empty when X uses a name this version does not know. */
    var audience by mutableStateOf(EVERYONE)
    /** The choice the reader made in the post's poll, or 0. */
    var vote by mutableStateOf(0)
    /** The reader wants the author's own words and not X's translation. */
    var original by mutableStateOf(false)

    fun said(on: Boolean) { saved = on; known = true }

    internal fun selected(action: PostToggle) = when (action) {
        PostToggle.LIKE -> liked
        PostToggle.BOOKMARK -> saved
        PostToggle.REPOST -> reposted
    }

    /** All copies of the post share this pending state and count. Never queue a second press while the first is open. */
    internal fun start(action: PostToggle, on: Boolean): Boolean {
        if (action.command in busy) return false
        busy(action.command, true)
        if (action == PostToggle.LIKE && on && !liked) burst++
        change(action, on)
        return true
    }

    private fun change(action: PostToggle, on: Boolean) {
        if (selected(action) == on) return
        val by = if (on) 1 else -1
        when (action) {
            PostToggle.LIKE -> { liked = on; likes = (likes + by).coerceAtLeast(0) }
            PostToggle.BOOKMARK -> { saved = on; saves = (saves + by).coerceAtLeast(0) }
            PostToggle.REPOST -> { reposted = on; reposts = (reposts + by).coerceAtLeast(0) }
        }
    }

    /** Uncertain presses keep the last verified state. A late timeline cannot replace the settled result. */
    internal fun finish(action: PostToggle, before: Boolean, result: Outcome) {
        if (result != Outcome.DONE) change(action, before)
        if (action == PostToggle.BOOKMARK && result == Outcome.DONE) known = true
        busy(action.command, false, changed = result != Outcome.FAILED)
    }

    /**
     * Takes what X says of the post itself. Only the answer to the latest question counts. Of two to the same question both
     * have to allow a thing, and so they do when the clock was set back, since then nobody can tell which one is newer.
     */
    fun hear(post: Post) {
        val last = this.post
        val even = last != null && (post.asked == latest || latest > System.currentTimeMillis())
        if (last != null && post.asked < latest && !even) return
        latest = maxOf(latest, post.asked)
        this.post = post
        free = post.free && (!even || free == true)
        files = post.own().let { if (even) it intersect files else it }
        take(post)
    }

    /** When it is over and nothing [changed] on X, what X said in the meantime holds. */
    fun busy(command: String, on: Boolean, changed: Boolean = true) {
        busy = if (on) busy + command else busy - command
        if (on) return
        if (changed) ended[command] = System.currentTimeMillis()
        held?.let { if (busy.isEmpty()) held = null; take(it) }
    }

    /** Whether X said while this was [busy] that it is on. */
    fun told(command: String): Boolean? = held?.takeIf { newer(command, it) }?.let {
        when (command) {
            PostToggle.LIKE.command -> it.liked
            PostToggle.BOOKMARK.command -> it.saved
            PostToggle.REPOST.command -> it.reposted
            else -> null
        }
    }

    /** Before X is asked for a change, the count starts from what X said in the meantime. The button stays as the reader left it. */
    fun recount(command: String) {
        val on = told(command) ?: return
        val counts = held?.counts ?: return
        fun from(count: Long, now: Boolean) = (count + (if (now) 1 else 0) - if (on) 1 else 0).coerceAtLeast(0)
        when (command) {
            "setLiked" -> likes = from(counts.like, liked)
            "setSaved" -> saves = from(counts.bookmark, saved)
            PostToggle.REPOST.command -> reposts = from(counts.repost + counts.quote, reposted)
        }
    }

    /** Whether X was asked for [post] after the last write of this [command] ended. */
    private fun newer(command: String, post: Post): Boolean {
        val end = ended[command] ?: return true
        // An end that is still to come was noted before the clock was set back. Then only what was not heard before counts.
        val now = System.currentTimeMillis()
        return post.asked > end || end > now && post.asked <= now && post.asked !in heard
    }

    fun take(post: Post) {
        if (busy.isNotEmpty()) held = post
        fun free(command: String) = command !in busy && newer(command, post)
        replies = post.counts.reply
        if (free("setLiked")) { post.liked?.let { liked = it }; likes = post.counts.like }
        if (free("setSaved")) { post.saved?.let(::said); saves = post.counts.bookmark }
        if (free(PostToggle.REPOST.command)) {
            post.reposted?.let { reposted = it }
            reposts = post.counts.repost + post.counts.quote
        }
        quieted = post.quieted
        kept = post.kept
        audience = audience(post.audience)
        // Nobody can take a vote back, so an older answer does not either.
        post.poll?.let { if (it.chosen > 0) vote = it.chosen }
        heard += post.asked
    }
}

object Read {
    fun rows(records: List<Pair<String, JSONObject>>): List<Entry> = records.mapNotNull { (id, record) ->
        val value = record.optJSONObject("value") ?: record
        val kind = value.optString("kind")
        val data = value.optJSONObject("data")
        Entry(id, kind, value.optJSONObject("post")?.let(::post), value.optBoolean("above"), value.optBoolean("below"), value.optString("group"),
            data, if (kind == "person") data?.let(::person) else null, value.optString("instead"), value.optJSONArray("people").items(::author), value.optJSONArray("posts").items(::post))
    }

    fun post(json: JSONObject): Post {
        val counts = json.optJSONObject("counts") ?: JSONObject()
        val quote = json.optJSONObject("quote")
        return Post(
            id = json.getString("id"), author = author(json.getJSONObject("author")), at = json.optLong("at"),
            words = words(json),
            more = json.optBoolean("more"),
            counts = Counts(counts.optLong("reply"), counts.optLong("repost"), counts.optLong("like"), counts.optLong("quote"),
                counts.optLong("bookmark"), counts.optLong("view")),
            liked = json.flag("liked"), reposted = json.flag("reposted"), saved = json.flag("saved"),
            media = json.optJSONArray("media").items { Media(it.optString("type"), it.optString("image"), it.optInt("width"), it.optInt("height"),
                it.optString("alt"), it.optString("video"), it.optLong("ms"),
                it.optJSONArray("films").items { film -> Reel(film.optString("url"), film.optInt("size")) }, it.optBoolean("downloadBlocked") || !it.optBoolean("downloadable"), it.optString("stream")) },
            quote = quote?.takeIf { it.has("id") }?.let(::post), quoteGone = quote?.optBoolean("gone") == true, quoteWhy = quote?.optString("why").orEmpty(),
            card = json.optJSONObject("card")?.let { Card(it.optString("title"), it.optString("site"), it.optString("url"), it.optString("image"), it.optBoolean("large"),
                it.optDouble("ratio", 1.91).toFloat()) },
            poll = json.optJSONObject("poll")?.let { Ballot(it.optJSONArray("choices").items { one -> Ballot.Choice(one.optString("label"), one.optLong("count"), one.optString("image")) },
                it.optLong("ends"), it.optBoolean("final"), it.optInt("chosen")) },
            article = json.optJSONObject("article")?.let { Cover(it.optString("title"), it.optString("image"), it.optString("preview")) },
            translation = json.optJSONObject("translation")?.let { Translation(it.optString("from"), words(it), it.optBoolean("more")) },
            replyTo = json.optString("replyTo"), repostedBy = json.optString("repostedBy"), context = json.optString("context"), contextOf = json.optString("contextOf"), pinned = json.optBoolean("pinned"),
            ad = json.optBoolean("ad"), sensitive = json.optBoolean("sensitive"), note = json.optJSONObject("note")?.let { Note(it.optString("id"), words(it)) }, explained = json.optBoolean("explained"),
            noReplies = json.optBoolean("noReplies"),
            quieted = json.optBoolean("quieted"), kept = json.optBoolean("kept"), audience = json.optString("audience"), anyone = json.optBoolean("anyone"), free = json.optBoolean("free", json.optBoolean("anyone")), asked = json.optLong("asked"),
            ai = json.opt("ai") == true, edited = json.optBoolean("edited"), editableUntil = json.optLong("editableUntil"),
            parent = json.optString("parent"), thread = json.optString("thread"), threadExcluded = json.optBoolean("threadExcluded"), replyToId = json.optString("replyToId"))
    }

    /** Whether everything stored of a post has the type it is written with. [post] takes what comes near, and storing that again would change it. */
    fun sound(json: JSONObject): Boolean {
        fun part(name: String, fits: (JSONObject) -> Boolean) = json.opt(name).let { it == null || it is JSONObject && fits(it) }
        fun rows(name: String, fits: (JSONObject) -> Boolean) = json.opt(name).let { it == null || it is JSONArray && it.every { row -> row is JSONObject && fits(row) } }
        return json.word("id") != null && (json.opt("author") as? JSONObject)?.let(::known) == true && json.have<String>("text", "contextOf", "context") &&
            json.numbers("at") && json.have<Boolean>("more", "sensitive") &&
            rows("spans") { it.numbers("start", "end") && it.have<String>("kind", "to") } &&
            rows("media") { it.numbers("width", "height", "ms") && it.have<String>("type", "image", "alt") } &&
            part("counts") { it.numbers("like") } && part("card") { it.have<String>("title", "site", "url") }
    }

    /** The same for a person. */
    fun known(json: JSONObject) = json.have<String>("id", "name", "handle", "avatar", "verified", "badge") && json.have<Boolean>("square", "locked", "open") && (!json.has("following") || json.have<Boolean>("following"))

    fun author(json: JSONObject) = author(json, Word(shut(json), json.flag("following"), json.flag("requested"), json.flag("back"), json.flag("muting"), json.flag("blocking"), json.flag("blocked"), at = json.optLong("asked")))

    private fun shut(json: JSONObject) = if (json.optBoolean("locked")) true else if (json.optBoolean("open")) false else null

    private fun author(json: JSONObject, word: Word) = Author(json.optString("id"), json.optString("name"), json.optString("handle"), json.optString("avatar"),
        json.optString("verified"), json.optBoolean("square"), json.optString("badge"), false, null,
        gaps = json.optJSONArray("gaps")?.let { names -> (0 until names.length()).mapTo(HashSet()) { names.optString(it) } }.orEmpty(),
        stated = json.optJSONObject("stated")?.let { times -> times.keys().asSequence().associateWith { times.optLong(it) } }, word = word)

    private val FACTS = listOf("banner", "bio", "site", "place", "work", "born", "joined", "followers", "following", "posts", "media")

    /**
     * Makes each part of the profile [now] what the latest question that brought a word of it got, if [before] is about the
     * same person. A new page of X's knows nothing of the last one.
     */
    fun fill(now: JSONObject, before: JSONObject?) {
        val author = now.getJSONObject("author")
        val old = before?.optJSONObject("author") ?: return
        if (old.optString("id") != author.optString("id")) return
        for ((to, from, parts) in listOf(Triple(author, old, Author.PARTS), Triple(now, before, FACTS))) {
            fun times(json: JSONObject, at: Long): (String) -> Long {
                val gaps = json.optJSONArray("gaps")?.let { names -> List(names.length()) { names.optString(it) } }.orEmpty()
                val stated = json.optJSONObject("stated")
                return { if (it in gaps) -1L else stated?.optLong(it, at) ?: at }
            }
            val mine = times(to, now.optLong("at"))
            val theirs = times(from, before.optLong("at"))
            for (part in parts) if (theirs(part) > mine(part)) to.put(part, from.opt(part))
            val last = parts.associateWith { maxOf(mine(it), theirs(it)) }
            to.put("gaps", JSONArray(parts.filter { last.getValue(it) < 0 })).put("stated", JSONObject(last.filterValues { it >= 0 }))
        }
    }

    fun words(json: JSONObject?) = Words(json?.optString("text").orEmpty(),
        json?.optJSONArray("spans").items { Span(it.optInt("start"), it.optInt("end"), it.optString("kind"), it.optString("to")) })

    fun person(json: JSONObject): Person {
        val author = json.getJSONObject("author")
        val word = Word(shut(author), json.flag("follows"), json.flag("requested"), json.flag("back"), json.flag("muting"), json.flag("blocking"), json.flag("blocked"), full = true, at = json.optLong("at"))
        return Person(author(author, word), words(json.optJSONObject("bio")), json.optLong("at"))
    }

    private fun JSONObject.flag(name: String): Boolean? = if (isNull(name)) null else optBoolean(name)
}

/** Whether each of these is missing or of this type, and the same for whole numbers. */
internal inline fun <reified T> JSONObject.have(vararg names: String) = names.all { name -> opt(name).let { it == null || it is T } }
internal fun JSONObject.numbers(vararg names: String) = names.all { name -> opt(name).let { it == null || it is Int || it is Long } }
internal fun JSONArray.every(fits: (Any?) -> Boolean) = (0 until length()).all { fits(opt(it)) }

fun <T> JSONArray?.items(read: (JSONObject) -> T): List<T> = if (this == null) emptyList() else List(length()) { read(getJSONObject(it)) }

/** 987, 1,234, 12.3K, 4.5M, as the website writes them. */
fun short(count: Long): String {
    fun cut(unit: Long, mark: String): String {
        val tenths = count * 10 / unit
        return if (tenths % 10 == 0L || tenths >= 1000) "${tenths / 10}$mark" else "${tenths / 10}.${tenths % 10}$mark"
    }
    return when {
        count < 1_000 -> count.toString()
        count < 1_000_000 -> cut(1_000, "K")
        count < 1_000_000_000 -> cut(1_000_000, "M")
        else -> cut(1_000_000_000, "B")
    }
}

fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
    val seconds = ((now - at) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "${seconds}s"
        seconds < 3_600 -> "${seconds / 60}m"
        seconds < 86_400 -> "${seconds / 3_600}h"
        seconds < 604_800 -> "${seconds / 86_400}d"
        else -> date(if (now - at < 31_000_000_000) "dMMM" else "dMMMyyyy", at)
    }
}

fun moment(at: Long): String = date("jmm", at) + " · " + date("dMMMyyyy", at)

/** 0:42, the length of a video. */
fun length(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

/** They take long to make, and a list needs the same few again and again. */
private val formats = HashMap<Triple<Locale, java.util.TimeZone, String>, SimpleDateFormat>()

/** Day, month and hour in the order the reader's own language uses. */
fun date(parts: String, at: Long): String {
    val locale = Locale.getDefault()
    return synchronized(formats) {
        formats.getOrPut(Triple(locale, java.util.TimeZone.getDefault(), parts)) { SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, parts), locale) }.format(Date(at))
    }
}
