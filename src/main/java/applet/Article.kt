package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A long text with headings and pictures. X sends it with the page of the [post] that carries it. */
@Stable
class ArticleScreen(private val post: Post) : Screen {
    override val key = "article:${post.id}"
    override val place = Site.post(post.author.handle, post.id)
    override val bare = true
    private val scroll = LazyListState()
    private val cover = post.article?.image.orEmpty()
    /** The picture is still behind the clock. */
    override val tall by derivedStateOf { cover.isNotEmpty() && scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset < scroll.layoutInfo.viewportSize.width / 4 }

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
            value = withContext(Dispatchers.Default) { found.items(Read::post).associateBy { it.id } }
        }
        // Without a connection the website never answers at all.
        LaunchedEffect(listing, listing.known, listing.problem) { if (!listing.known && listing.problem.isEmpty()) { delay(20_000); listing.problem = "failed" } }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight + 24.dp)) {
                item("head", "head") { Head(app, live, about) }
                items(listing.rows, { it.key }, { it.data?.optString("type") }) { row -> row.data?.let { Part(app, it, posts, place) } }
                item("foot", "foot") {
                    when {
                        listing.rows.isNotEmpty() -> Unit
                        listing.problem.isNotEmpty() || listing.known -> Column {
                            Blank("This article didn’t load", "Try again, or read it on X.", action = "Try again") { listing.problem = ""; listing.known = false; scope.launch { live.web.again(place) } }
                            Pill("Open on X", Modifier.padding(start = 32.dp), quiet = true) { app.reveal(place, "Article") }
                        }
                        else -> Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
                    }
                }
            }
            if (!tall) Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(colors.page))
            Column(Modifier.align(Alignment.BottomCenter).background(colors.page).navigationBarsPadding()) {
                Divider()
                ActionBar(app, live, post, place, Modifier.padding(start = 16.dp, end = 4.dp, top = 3.dp, bottom = 3.dp))
            }
            val back = Modifier.statusBarsPadding().padding(4.dp)
            if (tall) Over(Icons.Back, "Back", back) { app.back() } else Over(Icons.Back, "Back", back, colors.field, colors.strong) { app.back() }
        }
    }

    @Composable
    private fun Head(app: App, live: Live, about: JSONObject?) = Column {
        if (cover.isEmpty()) Spacer(Modifier.statusBarsPadding().height(56.dp))
        else BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(2.5f).background(colors.field)) {
            Picture(cover, constraints.maxWidth, Modifier.fillMaxSize())
            // Keeps the clock readable on a pale picture.
            Spacer(Modifier.fillMaxWidth().height(64.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(.45f), Color.Transparent))))
        }
        Label(post.article?.title.orEmpty(), Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 24.dp).semantics { heading() }, 25, colors.strong, FontWeight.ExtraBold, align = TextAlign.Center, height = 32f)
        Row(Modifier.align(Alignment.CenterHorizontally).clickable(onClickLabel = "Open profile") { app.person(post.author.handle) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.author.avatar, 24.dp, square = post.author.square)
            Label(post.author.name, Modifier.padding(start = 8.dp).weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
            Seals(post.author)
        }
        val proof by live.account.proof.collectAsState()
        val owner = live.account.self?.id
        val author = post.author
        if (proof > 0 && live.account.shown && !owner.isNullOrBlank() && owner != author.id && post.article?.canFollow == true &&
            author.id.matches(Regex("[1-9][0-9]{0,19}")) && author.handle.matches(Regex("[a-zA-Z0-9_]{1,15}"))) {
            val bond = live.feeds.bond(author)
            if (!bond.blocking && !bond.blocked && !bond.follows && !bond.requested) {
                FollowButton(app, live, author, place, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp))
            }
        }
        val at = about?.optLong("at")?.takeIf { it > 0 } ?: post.at
        val minutes = about?.optInt("minutes") ?: 0
        Label("@${post.author.handle} · ${date("dMMM", at)}" + if (minutes > 0) " · $minutes min read" else "", Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp), 15, colors.quiet, align = TextAlign.Center)
    }
}

/** One paragraph, heading, picture or other part of an article. */
@Composable
private fun Part(app: App, part: JSONObject, posts: Map<String, Post>, place: Place) {
    val across = Modifier.padding(horizontal = 20.dp)
    val type = part.optString("type")
    val words = remember(part) { Read.words(part) }
    @Composable fun Text(modifier: Modifier) = Linked(words, 18, 27f, modifier, underline = true, open = app::link)
    when (type) {
        "title" -> Linked(words, 24, 30f, across.padding(top = 20.dp, bottom = 6.dp).semantics { heading() }, weight = FontWeight.ExtraBold, underline = true, open = app::link)
        "heading" -> Linked(words, 20, 26f, across.padding(top = 16.dp, bottom = 4.dp).semantics { heading() }, weight = FontWeight.Bold, underline = true, open = app::link)
        "bullet", "number" -> Row(across.padding(vertical = 5.dp).semantics(mergeDescendants = true) { }) {
            Label(if (type == "bullet") "•" else "${part.optInt("count")}.", Modifier.widthIn(min = 26.dp).padding(end = 8.dp), 18, height = 27f)
            Text(Modifier.weight(1f))
        }
        "quote" -> { val line = colors.line; Text(across.padding(vertical = 10.dp).drawBehind { drawRect(line, Offset.Zero, Size(3.dp.toPx(), size.height)) }.padding(start = 16.dp)) }
        "line" -> Divider(across.padding(vertical = 20.dp))
        "code" -> BasicText(words.text, across.padding(vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.field).horizontalScroll(rememberScrollState()).padding(14.dp),
            style = style(14, colors.text, height = 20f, family = Mono))
        "picture" -> {
            val image = part.optString("image")
            val ratio = part.optDouble("ratio", 1.5).toFloat()
            Column(across.padding(vertical = 10.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.5f, 4f)).clip(RoundedCornerShape(12.dp)).background(colors.field).clickable(onClickLabel = "Open") { app.picture(image, words.text, ratio) }) {
                    Picture(image, constraints.maxWidth, Modifier.fillMaxSize(), label = words.text.ifEmpty { "Picture" })
                }
                if (words.text.isNotEmpty()) Label(words.text, Modifier.padding(top = 6.dp), 14, colors.quiet)
            }
        }
        "post" -> {
            val id = part.optString("id")
            posts[id]?.let { QuoteCard(app, it, across.padding(vertical = 10.dp)) } ?: Elsewhere("View post", across) { app.open(PostScreen(id, "i", null)) }
        }
        "other" -> Elsewhere("See this part on X", across) { app.reveal(place, "Article") }
        else -> Text(across.padding(vertical = 8.dp))
    }
}

/** Stands for a part that is not here yet, or that only X can show. */
@Composable
private fun Elsewhere(text: String, modifier: Modifier, open: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.padding(vertical = 10.dp).fillMaxWidth().heightIn(min = 96.dp).clip(shape).border(1.dp, colors.divider, shape).clickable(role = Role.Button, onClick = open).padding(16.dp), Arrangement.Center, Alignment.CenterVertically) {
        Label(text, size = 15, color = colors.link)
    }
}
