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
import androidx.compose.ui.text.buildAnnotatedString
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

fun Color.argb() = toArgb()

@Immutable
class Author(val id: String, val name: String, val handle: String, val avatar: String, val verified: String,
             val square: Boolean, val badge: String, val locked: Boolean, val following: Boolean)

/** Text with links in it. */
@Immutable
class Words(val text: String, val spans: List<Span>) {
    private var styled: AnnotatedString? = null
    private var styledFor = Color.Unspecified

    /** The text with its links coloured. Kept, because a list asks for it again on every return to a row. */
    fun styled(link: Color): AnnotatedString {
        styled?.takeIf { styledFor == link }?.let { return it }
        return buildAnnotatedString {
            append(text)
            for (span in spans) {
                if (span.start < 0 || span.end > text.length || span.start >= span.end) continue
                addStyle(when (span.kind) {
                    "bold" -> SpanStyle(fontWeight = FontWeight.Bold)
                    "italic" -> SpanStyle(fontStyle = FontStyle.Italic)
                    else -> SpanStyle(link)
                }, span.start, span.end)
            }
        }.also { styled = it; styledFor = link }
    }

    fun linkAt(offset: Int) = spans.find { it.to.isNotEmpty() && offset >= it.start && offset < it.end }
}

@Immutable
class Media(val type: String, val image: String, val width: Int, val height: Int, val alt: String, val video: String, val ms: Long, val films: List<Reel>)

/** One size of a video. [size] is its shorter side. */
@Immutable
class Reel(val url: String, val size: Int)

@Immutable
class Card(val title: String, val site: String, val url: String, val image: String, val large: Boolean)

@Immutable
class Span(val start: Int, val end: Int, val kind: String, val to: String)

@Immutable
class Counts(val reply: Long, val repost: Long, val like: Long, val quote: Long, val bookmark: Long, val view: Long)

/** A post as the website sent it. What the reader changes since then lives in [Mark]. */
@Immutable
class Post(val id: String, val author: Author, val at: Long, val words: Words, val more: Boolean,
           val counts: Counts, val liked: Boolean?, val reposted: Boolean?, val saved: Boolean?, val media: List<Media>,
           val quote: Post?, val quoteGone: Boolean, val card: Card?, val replyTo: String, val repostedBy: String,
           val context: String, val pinned: Boolean, val ad: Boolean, val sensitive: Boolean, val note: String, val noReplies: Boolean,
           val quieted: Boolean, val kept: Boolean, val audience: String) {
    val text get() = words.text
}

@Immutable
class Entry(val key: String, val kind: String, val post: Post?, val above: Boolean, val below: Boolean, val group: String, val data: JSONObject? = null,
            val person: Person? = null)

/**
 * What the reader sees on a post's buttons. One post can be in several lists, and all of them share this.
 * While [busy] a button shows what was asked for, and new data from the website does not replace it.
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
    /** Counts likes made here, so the burst plays for a tap and never while scrolling. */
    var burst by mutableStateOf(0)
    var busy by mutableStateOf(emptySet<String>())
    /** The reader is not interested, so a note stands in its place. */
    var hidden by mutableStateOf(false)
    var deleted by mutableStateOf(false)
    var quieted by mutableStateOf(false)
    var kept by mutableStateOf(false)
    /** Who can reply, in X's words. Empty when X uses a name this version does not know. */
    var audience by mutableStateOf(EVERYONE)

    fun said(on: Boolean) { saved = on; known = true }

    fun take(post: Post) {
        if ("setLiked" !in busy) { post.liked?.let { liked = it }; likes = post.counts.like }
        if ("setSaved" !in busy) { post.saved?.let(::said); saves = post.counts.bookmark }
        if ("setReposted" !in busy) { post.reposted?.let { reposted = it }; reposts = post.counts.repost + post.counts.quote }
        if ("setConversationMuted" !in busy) quieted = post.quieted
        if ("setPinned" !in busy) kept = post.kept
        if ("setAudience" !in busy) audience = audience(post.audience)
    }
}

object Read {
    fun rows(records: List<Pair<String, String>>): List<Entry> = records.mapNotNull { (id, json) ->
        val record = JSONObject(json)
        val value = record.optJSONObject("value") ?: record
        val kind = value.optString("kind")
        val data = value.optJSONObject("data")
        Entry(id, kind, value.optJSONObject("post")?.let(::post), value.optBoolean("above"), value.optBoolean("below"), value.optString("group"),
            data, if (kind == "person") data?.let(::person) else null)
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
                it.optJSONArray("films").items { film -> Reel(film.optString("url"), film.optInt("size")) }) },
            quote = quote?.takeIf { it.has("id") }?.let(::post), quoteGone = quote?.optBoolean("gone") == true,
            card = json.optJSONObject("card")?.let { Card(it.optString("title"), it.optString("site"), it.optString("url"), it.optString("image"), it.optBoolean("large")) },
            replyTo = json.optString("replyTo"), repostedBy = json.optString("repostedBy"), context = json.optString("context"), pinned = json.optBoolean("pinned"),
            ad = json.optBoolean("ad"), sensitive = json.optBoolean("sensitive"), note = json.optString("note"),
            noReplies = json.optBoolean("noReplies"),
            quieted = json.optBoolean("quieted"), kept = json.optBoolean("kept"), audience = json.optString("audience"))
    }

    fun author(json: JSONObject) = Author(json.optString("id"), json.optString("name"), json.optString("handle"), json.optString("avatar"),
        json.optString("verified"), json.optBoolean("square"), json.optString("badge"), json.optBoolean("locked"), json.optBoolean("following"))

    fun words(json: JSONObject?) = Words(json?.optString("text").orEmpty(),
        json?.optJSONArray("spans").items { Span(it.optInt("start"), it.optInt("end"), it.optString("kind"), it.optString("to")) })

    fun person(json: JSONObject) = Person(author(json.getJSONObject("author")), words(json.optJSONObject("bio")), json.optLong("at"),
        json.flag("follows"), json.flag("requested"), json.optBoolean("back"), json.flag("muting"), json.flag("blocking"), json.optBoolean("blocked"))

    private fun JSONObject.flag(name: String): Boolean? = if (isNull(name)) null else optBoolean(name)
}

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

/** Day, month and hour in the order the reader's own language uses. */
fun date(parts: String, at: Long): String {
    val locale = Locale.getDefault()
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, parts), locale).format(Date(at))
}
