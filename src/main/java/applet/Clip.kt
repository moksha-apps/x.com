package applet

import androidx.compose.runtime.Immutable

/** One video of a post, at [index] among its pictures. */
@Immutable
class Clip(val post: Post, val index: Int) {
    val id = "${post.id}/$index"
    val media = post.media[index]
    val gif = media.type == "gif"
    /** So short that it plays again and again when nothing follows it. */
    val short = gif || media.ms in 1..60_000
    val ratio = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height else 16 / 9f

    /** This very video by the newest answer about its post. Null when X has something else in its place now, or shows it twice. */
    fun now(feeds: Feeds): Media? = (feeds.post(post.id) ?: post).takeIf { it.author.id == post.author.id }?.media
        ?.let { all -> all.getOrNull(index)?.takeIf { same(it) && all.count(::same) == 1 } }

    private fun same(other: Media) = other.type == media.type && other.image == media.image

    /** Anybody could have the file when the video was opened. What came of it since then is for [saves] to say. */
    private val savable = !gif && media.video.isNotEmpty() && !media.downloadBlocked && !post.sensitive

    /** The one to save, as sharp as X has it. Null when X changed what the post shows, which whoever presses is told. */
    fun file(feeds: Feeds): String? = now(feeds)?.let { it.films.maxByOrNull { film -> film.size }?.url ?: it.video }

    /** Whether to offer the video for saving. */
    fun offers(feeds: Feeds) = savable && feeds.public(post) && file(feeds).let { it == null || saves(feeds, it) }

    /** X lets anybody have the file at this [url], and it is still a file of this very video. */
    fun saves(feeds: Feeds, url: String): Boolean {
        val now = now(feeds) ?: return false
        // X signs the address of a file anew with each answer, after the question mark.
        return savable && feeds.lends(post, setOf(media.image)) && (now.films.map { it.url } + now.video).any { it.substringBefore('?') == url.substringBefore('?') }
    }

    /** The video after this one: in the same post, or else in the list that [from] shows. */
    fun next(live: Live, from: Place?): Clip? {
        post.media.withIndex().firstOrNull { (at, it) -> at > index && it.plays }?.let { return Clip(post, it.index) }
        val rows = live.feeds.follow(from?.list ?: return null).rows
        val here = rows.indexOfFirst { it.post?.id == post.id }
        if (here < 0) return null
        return rows.drop(here + 1).firstNotNullOfOrNull { row ->
            row.post?.takeIf { !it.sensitive && !it.ad }
                ?.let { post -> post.media.indexOfFirst { it.plays }.takeIf { it >= 0 }?.let { Clip(post, it) } }
        }
    }

    private val Media.plays get() = type == "video" && video.isNotEmpty()
}
