package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Who quoted a post and who reposted it. */
@Stable
class EngagementsScreen(post: Post, reposts: Boolean) : Screen {
    override val key = "engagements:${post.id}"
    private val top = section("Quotes", post.counts.quote, Site.quotes(post.author.handle, post.id), "Posts that quote this one show here.")
    private val newest = section("Recent quotes", post.counts.quote, Site.newestQuotes(post.id), "Posts that quote this one show here.")
    private val people = section("Reposts", post.counts.repost, Site.reposts(post.author.handle, post.id), "People who repost this show here.", true)
    private var recent by mutableStateOf(false)
    private val parts get() = listOf(if (recent) newest else top, people)
    private val pager = PagerState(if (reposts) 1 else 0) { parts.size }
    override val place get() = parts[pager.settledPage].place

    /** X counts posts by people the reader cannot see, and then lists fewer or none. */
    private fun section(name: String, count: Long, place: Place, soon: String, people: Boolean = false) =
        if (count > 0) Section("$name ${short(count)}", place, "Nothing to show", "X counts these ${name.lowercase()} but doesn’t show them to you.", people = people)
        else Section(name, place, "No ${name.lowercase()} yet", soon, people = people)

    override fun close(live: Live) { for (part in listOf(top, newest, people)) live.feeds.forget(part.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Who shared it") {
            if (pager.settledPage == 0) Box(Modifier.padding(end = 12.dp)) { Chip(if (recent) "Recent" else "Top", false, opens = true) { app.show { Sort(app) } } }
        }
        Sections(app, live, pager, names = listOf(top.label, people.label)) { parts }
    }

    @Composable
    private fun ColumnScope.Sort(app: App) {
        SheetTitle("Sort quotes by")
        for ((label, on) in listOf("Top" to false, "Recent" to true)) Option(label, recent == on) { app.hide(); recent = on }
    }
}

/** Replies the author of a post has hidden. */
@Stable
class HiddenScreen(post: Post) : Screen {
    override val key = "hidden:${post.id}"
    override val place = Site.hidden(post.author.handle, post.id)
    private val parts = listOf(Section("Hidden", place, "No hidden replies", "Replies that @${post.author.handle} hides show here.",
        head = { Label("The author hid these. You can still read them.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13.5, colors.quiet) }))
    private val pager = PagerState { 1 }

    override fun close(live: Live) { live.feeds.forget(place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Hidden replies")
        Sections(app, live, pager) { parts }
    }
}
