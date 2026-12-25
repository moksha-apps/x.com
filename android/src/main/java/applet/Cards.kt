package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

// What a post carries besides its words and pictures.

private val Corners = RoundedCornerShape(12.dp)

/** The words to show: X's translation when there is one, until the reader asks for the author's own. */
@Composable
fun spoken(live: Live, post: Post): Words {
    val translation = post.translation ?: return post.words
    return if (live.feeds.mark(post).original) post.words else translation.words
}

/** The words [spoken] gives are not all of them. */
@Composable
fun clipped(live: Live, post: Post): Boolean {
    val translation = post.translation ?: return post.more
    return if (live.feeds.mark(post).original) post.more else translation.more
}

@Composable
fun Translated(live: Live, post: Post, translation: Translation) {
    val mark = live.feeds.mark(post)
    val language = remember(translation) { Locale.forLanguageTag(translation.from).displayLanguage.takeIf { it != translation.from } }
    FlowRow(Modifier.padding(end = 12.dp).fillMaxWidth().clickable(role = Role.Button) { mark.original = !mark.original }.semantics(mergeDescendants = true) { }.padding(vertical = 4.dp),
        Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (!mark.original) {
            Icon(Icons.Grok, colors.quiet, size = 14.dp)
            Label(if (language == null) "Translated" else "Translated from $language", size = 14, color = colors.quiet)
        }
        Label(if (mark.original) "Show translation" else "Show original", size = 14, color = colors.link)
    }
}

/** Choices to press for someone who can still vote, and the results for everyone else. */
@Composable
fun PollBox(app: App, live: Live, post: Post, poll: Ballot, from: Place, modifier: Modifier) {
    val mark = live.feeds.mark(post)
    val over = poll.final || poll.ends in 1..System.currentTimeMillis()
    val counts = poll.choices.mapIndexed { index, choice -> choice.count + if (mark.vote == index + 1 && poll.chosen != mark.vote) 1 else 0 }
    val total = counts.sum()
    val open = !over && mark.vote == 0 && post.author.id != live.account.self?.id
    // The bars grow for a vote made here, and simply stand there otherwise.
    val growth = remember(post.id) { Animatable(if (open) 0f else 1f) }
    LaunchedEffect(open) { if (open) growth.snapTo(0f) else growth.animateTo(1f, Motion.page()) }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        poll.choices.forEachIndexed { index, choice ->
            if (open) Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(CircleShape).border(1.dp, colors.accent, CircleShape)
                .clickable(onClickLabel = "Vote", role = Role.RadioButton) { app.vote(post, index + 1, from) }.padding(horizontal = 16.dp, vertical = 6.dp), Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) { Portrait(choice); Label(choice.label, size = 15, color = colors.link, weight = FontWeight.Bold, lines = 2) }
            } else {
                val share = if (total > 0) counts[index].toFloat() / total else 0f
                val leads = total > 0 && counts[index] == counts.max()
                val bar = if (leads) colors.accent.copy(.4f) else colors.line.copy(.6f)
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).drawBehind {
                    drawRoundRect(bar, size = Size((size.width * share * growth.value).coerceAtLeast(6.dp.toPx()), size.height), cornerRadius = CornerRadius(6.dp.toPx()))
                }.semantics(mergeDescendants = true) { if (mark.vote == index + 1) stateDescription = "Your vote" }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Portrait(choice)
                    val weight = if (leads) FontWeight.Bold else FontWeight.Normal
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Label(choice.label, Modifier.weight(1f, false), 15, colors.strong, weight, 2)
                        if (mark.vote == index + 1) Icon(Icons.Check, colors.strong, Modifier.padding(start = 6.dp), 16.dp)
                    }
                    Label("${(share * 100).roundToInt()}%", Modifier.padding(start = 8.dp), 15, colors.strong, weight)
                }
            }
        }
        Label("${NumberFormat.getIntegerInstance().format(total)} ${if (total == 1L) "vote" else "votes"} · ${if (over) "Final results" else left(poll.ends)}", size = 14, color = colors.quiet)
    }
}

@Composable
private fun Portrait(choice: Ballot.Choice) {
    if (choice.image.isNotEmpty()) Picture(choice.image, 96, Modifier.padding(end = 8.dp).size(32.dp), RoundedCornerShape(6.dp))
}

/** "6 days left", and below a day "5 hours 12 minutes left". */
private fun left(ends: Long): String {
    fun say(count: Long, unit: String) = "$count $unit${if (count == 1L) "" else "s"}"
    val minutes = ((ends - System.currentTimeMillis()) / 60_000).coerceAtLeast(1)
    val hours = minutes / 60
    return when {
        hours >= 24 -> say(hours / 24, "day")
        hours > 0 -> say(hours, "hour") + if (minutes % 60 > 0) " " + say(minutes % 60, "minute") else ""
        else -> say(minutes, "minute")
    } + " left"
}

@Composable
fun ArticleCard(article: Cover, modifier: Modifier, open: () -> Unit) =
    Column(modifier.fillMaxWidth().clip(Corners).border(1.dp, colors.divider, Corners).clickable(onClickLabel = "Read article", onClick = open)) {
        if (article.image.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(2.5f)) { Picture(article.image, constraints.maxWidth, Modifier.fillMaxSize()) }
        Column(Modifier.padding(12.dp)) {
            Label(article.title, size = 17, color = colors.strong, weight = FontWeight.Bold, lines = 3)
            if (article.preview.isNotEmpty()) Label(article.preview, Modifier.padding(top = 4.dp), 16, height = 21f, lines = 4)
        }
    }

/** A large picture with the page's title on it, or a small one beside the title. */
@Composable
fun LinkCard(card: Card, modifier: Modifier, open: () -> Unit) {
    if (card.large && card.image.isNotEmpty()) Column(modifier.clickable(remember { MutableInteractionSource() }, null, onClick = open)) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(card.ratio.coerceIn(1f, 2.6f)).clip(Corners).border(1.dp, colors.divider, Corners)) {
            Picture(card.image, constraints.maxWidth, Modifier.fillMaxSize())
            if (card.title.isNotEmpty()) Label(card.title, Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(.72f), RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp), 14, Color.White, lines = 1)
        }
        if (card.site.isNotEmpty()) Label("From ${card.site}", Modifier.padding(top = 4.dp), 13, colors.quiet, lines = 1)
    } else Row(modifier.fillMaxWidth().heightIn(min = 88.dp).height(IntrinsicSize.Min).clip(Corners).border(1.dp, colors.divider, Corners).clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(88.dp).fillMaxHeight().background(colors.field), Alignment.Center) {
            if (card.image.isNotEmpty()) Picture(card.image, 240, Modifier.fillMaxSize()) else Icon(Icons.Link, colors.quiet)
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (card.site.isNotEmpty()) Label(card.site, size = 14, color = colors.quiet, lines = 1)
            if (card.title.isNotEmpty()) Label(card.title, size = 15, color = colors.strong, lines = 2)
        }
    }
}

/** Where a video leads, below the video itself. */
@Composable
fun LinkLine(card: Card, modifier: Modifier, open: () -> Unit) =
    Column(modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 6.dp)) {
        if (card.title.isNotEmpty()) Label(card.title, size = 15, color = colors.strong, lines = 2)
        if (card.site.isNotEmpty()) Label("From ${card.site}", size = 13, color = colors.quiet, lines = 1)
    }

@Composable
fun QuoteCard(app: App, post: Post, modifier: Modifier) =
    Column(modifier.fillMaxWidth().clip(Corners).border(1.dp, colors.divider, Corners).clickable(onClickLabel = "Open quoted post") { app.post(post) }) {
        val media = post.media.firstOrNull()
        val beside = media != null && post.text.isNotEmpty()
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(post.author.avatar, 20.dp, square = post.author.square)
                Byline(post, Modifier.padding(start = 6.dp).weight(1f), small = true)
            }
            if (post.bare) Unread(Modifier)
            if (post.text.isNotEmpty()) Row(Modifier.padding(top = 4.dp)) {
                if (media != null) Glimpse(post, media, Modifier.padding(top = 4.dp, end = 10.dp).size(92.dp).clip(RoundedCornerShape(8.dp)))
                Linked(post.words, 16, 21f, lines = 5)
            }
        }
        if (media != null && !beside) Glimpse(post, media, Modifier.fillMaxWidth().aspectRatio((if (media.height > 0) media.width.toFloat() / media.height else 1.6f).coerceIn(1.1f, 2.4f)))
        val image = post.article?.image ?: post.card?.takeIf { it.large }?.image.orEmpty()
        if (media == null && image.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(2.5f)) { Picture(image, constraints.maxWidth, Modifier.fillMaxSize()) }
        (post.article?.title ?: post.card?.title)?.takeIf { it.isNotEmpty() }?.let { Label(it, Modifier.padding(12.dp), 15, colors.strong, FontWeight.Bold, 2) }
    }

/** Stands for a post that this phone only knows the address of. */
@Composable
fun Unread(modifier: Modifier) = Label("Open the post to read it", modifier.padding(vertical = 4.dp), 15, colors.quiet)

/** The first picture of a quoted post. */
@Composable
private fun Glimpse(post: Post, media: Media, modifier: Modifier) = BoxWithConstraints(modifier.background(colors.field), Alignment.Center) {
    if (post.sensitive) Label("Sensitive content", Modifier.padding(6.dp), 13, colors.quiet)
    else {
        Picture(media.image, constraints.maxWidth, Modifier.fillMaxSize(), label = media.alt)
        if (media.type != "photo") Icon(Icons.Play, Color.White, Modifier.background(colors.accent, CircleShape).padding(9.dp), 16.dp, "Video")
    }
}

/** What readers added. X's own page takes the reader's opinion of it. */
@Composable
fun NoteCard(app: App, note: Note, modifier: Modifier, whole: Boolean) {
    Column(modifier.fillMaxWidth().clip(Corners).border(1.dp, colors.divider, Corners)) {
        Row(Modifier.fillMaxWidth().background(colors.field).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Communities, colors.accent, size = 18.dp)
            Label("Readers added context they thought people might want to know", Modifier.padding(start = 10.dp), 14, colors.strong, FontWeight.Bold)
        }
        Linked(note.words, 15, 20f, Modifier.padding(12.dp), open = app::link)
        if (whole && note.id.isNotEmpty()) {
            Divider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Do you find this helpful?", Modifier.weight(1f), 15)
                Pill("Rate it", quiet = true) { app.note(note.id) }
            }
        }
    }
    if (whole) Label("Context is written by people who use X, and appears when rated helpful by others.", modifier, 13, colors.quiet)
}
