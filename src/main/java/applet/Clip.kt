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
    /** X lets anybody have the file, so a copy may lie on the phone. */
    val saves = !gif && !media.downloadBlocked && media.video.isNotEmpty() && post.anyone && post.author.open && !post.sensitive

    /** The video after this one: in the same post, or else in the list that [from] shows. */
    fun next(live: Live, from: Place?): Clip? {
        post.media.withIndex().firstOrNull { (at, it) -> at > index && it.plays }?.let { return Clip(post, it.index) }
        val rows = live.feeds.follow(from?.list ?: return null).rows
        val here = rows.indexOfFirst { it.post?.id == post.id }
        if (here < 0) return null
        return rows.drop(here + 1).firstNotNullOfOrNull { row ->
            row.post?.takeIf { !it.sensitive && !it.ad && live.feeds.mark(it).let { mark -> !mark.hidden && !mark.deleted } }
                ?.let { post -> post.media.indexOfFirst { it.plays }.takeIf { it >= 0 }?.let { Clip(post, it) } }
        }
    }

    private val Media.plays get() = type == "video" && video.isNotEmpty()
}
