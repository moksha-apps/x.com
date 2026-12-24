package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier

/** Who quoted a post and who reposted it. */
@Stable
class EngagementsScreen(post: Post, reposts: Boolean) : Screen {
    override val key = "engagements:${post.id}"
    private val parts = listOf(
        Section(titled("Quotes", post.counts.quote), Site.quotes(post.author.handle, post.id), "No quotes yet", "Posts that quote this one will show up here."),
        Section(titled("Reposts", post.counts.repost), Site.reposts(post.author.handle, post.id), "No reposts yet", "People who repost this post will show up here.")
    )
    private val pager = PagerState(if (reposts) 1 else 0) { parts.size }
    override val place get() = parts[pager.settledPage].place

    private fun titled(name: String, count: Long) = if (count > 0) "$name ${short(count)}" else name

    override fun close(live: Live) { for (part in parts) live.feeds.forget(part.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "Post activity")
        Sections(app, live, pager) { parts }
    }
}
