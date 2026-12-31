package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A long text with headings and pictures. X sends it with the page of the [post] that carries it. */
@Stable
class ArticleScreen(private val post: Post) : Screen {
    override val key = "article:${post.id}"
    override fun personal(feeds: Feeds?) = feeds?.open(post) != true
    override val place = Site.post(post.author.handle, post.id)
    override val bare = true
    private val scroll = LazyListState()
    private val cover = post.article?.image.orEmpty()

    override fun close(live: Live) {
        live.feeds.forget(key)
        live.feeds.drop(key)
        live.feeds.drop("embeds:${post.id}")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val listing = remember(live, live.account.self?.id) { live.feeds.follow(key) }
        val about = remember(live, live.account.self?.id) { live.feeds.info(key) }.value
        val shown = remember(live, live.account.self?.id) { live.feeds.info("embeds:${post.id}") }
        val posts by produceState(emptyMap<String, Post>(), shown.value) {
            val found = shown.value?.optJSONArray("posts") ?: return@produceState
            value = withContext(Dispatchers.Default) { found.items(Read::post).sortedBy { it.asked } }.onEach(live.feeds::take).associateBy { it.id }
        }
        // Without a connection the website never answers at all.
        Overdue(app, !listing.known && listing.problem.isEmpty(), 20_000, listing) { listing.problem = "failed" }
        val mark = remember(post.id, live) { live.feeds.mark(post) }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, "Article") {
                Save(app, live, post, mark, place, size = 22.dp, rest = colors.strong)
                Tap(Icons.Share, "Share") { app.sharing(post, place) }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), scroll, PaddingValues(bottom = 28.dp)) {
                item("head", "head") { Head(app, live, about) }
                items(listing.rows, { it.key }, { it.data?.optString("type") }) { row -> row.data?.let { Part(app, live.feeds, it, posts, place) } }
                item("foot", "foot") {
                    when {
                        listing.rows.isNotEmpty() -> Unit
                        listing.problem.isNotEmpty() || listing.known -> Column {
                            Blank("This article didn’t load", "Try again, or read it on X.", action = "Try again") { listing.problem = ""; listing.known = false; scope.launch { live.web.again(place) } }
                            Pill("Open on X", Modifier.padding(start = 32.dp), quiet = true) { app.reveal(place, "Article") }
                        }
                        else -> Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Bones(count = 3, pictures = false) }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(colors.card).navigationBarsPadding()) {
                Divider()
                ActionBar(app, live, post, place, Modifier.padding(start = 16.dp, end = 4.dp, top = 5.dp, bottom = 5.dp))
            }
        }
    }

    @Composable
    private fun Head(app: App, live: Live, about: JSONObject?) = Column {
        if (cover.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.78f).background(colors.field)) { Picture(cover, constraints.maxWidth, Modifier.fillMaxSize()) }
        Label(post.article?.title.orEmpty(), Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp).semantics { heading() }, 27, colors.strong, FontWeight.Bold, height = 32f, tracking = (-.01).em)
        val at = about?.optLong("at")?.takeIf { it > 0 } ?: post.at
        val minutes = about?.optInt("minutes") ?: 0
        val owner = live.account.self?.id
        val author = post.author
        val bond = live.feeds.bond(author)
        // A place for the button stays while X only leaves out how the two stand. Then it leads to their page and promises nothing.
        val stranger = bond.blocked != true && bond.stand().let { it == Stand.NONE || it == Stand.UNKNOWN }
        val follow: @Composable (Modifier) -> Unit = { modifier ->
            if (stranger && live.account.open && !owner.isNullOrBlank() && owner != author.id &&
                author.id.matches(Regex("[1-9][0-9]{0,19}")) && author.handle.matches(Regex("[a-zA-Z0-9_]{1,15}"))) FollowButton(app, live, author, place, modifier)
        }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = "Open profile") { app.person(author) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Avatar(author.avatar, 34.dp, square = author.square)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(author.name, Modifier.weight(1f, false), 14.5, colors.strong, FontWeight.Bold, 1)
                        Seals(author)
                    }
                    Label(date("dMMMM", at) + if (minutes > 0) " · $minutes ${if (minutes == 1) "minute" else "minutes"}" else "", size = 13, color = colors.quiet)
                }
            }
            if (!stacked) follow(Modifier)
        }
        if (stacked) follow(Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(10.dp))
    }
}

/** One paragraph, heading, picture or other part of an article. */
@Composable
private fun Part(app: App, feeds: Feeds, part: JSONObject, posts: Map<String, Post>, place: Place) {
    val across = Modifier.padding(horizontal = 20.dp)
    val type = part.optString("type")
    val words = remember(part) { Read.words(part) }
    @Composable fun Text(modifier: Modifier) = Linked(words, 17, 28f, modifier, underline = true, open = app::link)
    when (type) {
        "title" -> Linked(words, 24, 30f, across.padding(top = 20.dp, bottom = 6.dp).semantics { heading() }, weight = FontWeight.Bold, underline = true, open = app::link)
        "heading" -> Linked(words, 20, 26f, across.padding(top = 16.dp, bottom = 4.dp).semantics { heading() }, weight = FontWeight.Bold, underline = true, open = app::link)
        "bullet", "number" -> Row(across.padding(vertical = 5.dp).semantics(mergeDescendants = true) { }) {
            Label(if (type == "bullet") "•" else "${part.optInt("count")}.", Modifier.widthIn(min = 26.dp).padding(end = 8.dp), 17, height = 28f)
            Text(Modifier.weight(1f))
        }
        "quote" -> { val line = colors.line; Text(across.padding(vertical = 10.dp).drawBehind { drawRect(line, Offset.Zero, Size(3.dp.toPx(), size.height)) }.padding(start = 16.dp)) }
        "line" -> Divider(across.padding(vertical = 20.dp))
        "code" -> BasicText(words.text, across.padding(vertical = 10.dp).fillMaxWidth().clip(corner(12.dp)).background(colors.field).horizontalScroll(rememberScrollState()).padding(14.dp),
            style = style(14, colors.text, height = 20f, family = Mono))
        "picture" -> {
            val image = part.optString("image")
            val ratio = part.optDouble("ratio", 1.5).toFloat()
            Column(across.padding(vertical = 10.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.5f, 4f)).clip(corner(12.dp)).background(colors.field).clickable(onClickLabel = "Open") { app.picture(image, words.text, ratio) }) {
                    Picture(image, constraints.maxWidth, Modifier.fillMaxSize(), label = words.text.ifEmpty { "Picture" })
                }
                if (words.text.isNotEmpty()) Label(words.text, Modifier.padding(top = 6.dp), 14, colors.quiet)
            }
        }
        "post" -> {
            val id = part.optString("id")
            // Somebody else can have written it, so the article being public says nothing about it.
            posts[id]?.let { QuoteCard(app, it, (if (feeds.open(it)) Modifier else Modifier.mine()).then(across).padding(vertical = 10.dp)) } ?: Elsewhere("View post", across) { app.open(PostScreen(id, "i", null)) }
        }
        "other" -> Elsewhere("See this part on X", across) { app.reveal(place, "Article") }
        else -> Text(across.padding(vertical = 7.dp))
    }
}

/** Stands for a part that is not here yet, or that only X can show. */
@Composable
private fun Elsewhere(text: String, modifier: Modifier, open: () -> Unit) {
    val shape = corner(12.dp)
    Row(modifier.padding(vertical = 10.dp).fillMaxWidth().heightIn(min = 96.dp).clip(shape).border(1.dp, colors.divider, shape).clickable(role = Role.Button, onClick = open).padding(16.dp), Arrangement.Center, Alignment.CenterVertically) {
        Label(text, size = 15, color = colors.link)
    }
}
