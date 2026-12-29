package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

// What a post carries besides its words and pictures.

/** The words to show: X's translation when there is one, until the reader asks for the author's own. */
@Composable
fun spoken(mark: Mark, post: Post): Words {
    val translation = post.translation ?: return post.words
    return if (mark.original) post.words else translation.words
}

/** The words [spoken] gives are not all of them. */
@Composable
fun clipped(mark: Mark, post: Post): Boolean {
    val translation = post.translation ?: return post.more
    return if (mark.original) post.more else translation.more
}

@Composable
fun Translated(mark: Mark, translation: Translation) {
    val language = remember(translation) { Locale.forLanguageTag(translation.from).displayLanguage.takeIf { it != translation.from } }
    Row(Modifier.clickable(null, null, role = Role.Button) { mark.original = !mark.original }.semantics(mergeDescendants = true) { }.heightIn(min = 36.dp).padding(vertical = 6.dp),
        Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Icon(Icons.Translate, colors.link, size = 16.dp)
        Label(if (mark.original) "Show translation" else (if (language == null) "Translated" else "Translated from $language") + " · Show original", size = 13, color = colors.link, weight = FontWeight.Bold)
    }
}

/** Choices to press for someone who can still vote, and the results for everyone else. */
@Composable
fun PollBox(app: App, live: Live, post: Post, poll: Ballot, from: Place, modifier: Modifier) {
    val mark = live.feeds.mark(post)
    val known = marked()
    val over = poll.final || poll.ends in 1..System.currentTimeMillis()
    val counts = poll.choices.mapIndexed { index, choice -> choice.count + if (known && mark.vote == index + 1 && poll.chosen != mark.vote) 1 else 0 }
    val total = counts.sum()
    val open = !over && mark.vote == 0 && post.author.id != live.account.self?.id
    // The bars grow for a vote made here, and simply stand there otherwise.
    val growth = remember(post.id) { Animatable(if (open) 0f else 1f) }
    LaunchedEffect(open) { if (open) growth.snapTo(0f) else growth.animateTo(1f, Motion.page()) }
    // While it runs, choices to press or results already tell whether the reader voted. Afterwards only their own mark does.
    Column((if (over) modifier else modifier.mine()).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        poll.choices.forEachIndexed { index, choice ->
            if (open) Box(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(corner(24.dp)).background(colors.field).border(1.dp, colors.accent, corner(24.dp))
                .clickable(onClickLabel = "Vote", role = Role.RadioButton) { app.vote(post) }.padding(horizontal = 16.dp, vertical = 6.dp), Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) { Portrait(choice); Label(choice.label, size = 15, color = colors.link, weight = FontWeight.Bold, lines = 2) }
            } else {
                val share = if (total > 0) counts[index].toFloat() / total else 0f
                val leads = total > 0 && counts[index] == counts.max()
                val mine = known && mark.vote == index + 1
                val (track, bar) = colors.soft to if (mine) colors.key[1].copy(.5f) else if (leads) colors.accent.copy(.26f) else colors.line
                Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).clip(corner(6.dp)).drawBehind {
                    drawRect(track)
                    drawRect(bar, size = Size(size.width * share * growth.value, size.height))
                }.semantics(mergeDescendants = true) { if (mine) stateDescription = "Your vote" }.padding(horizontal = 13.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Portrait(choice)
                    val weight = if (mine || leads) FontWeight.Bold else FontWeight.Medium
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Label(choice.label, Modifier.weight(1f, false), 15, colors.strong, weight, 2)
                        if (mine) Icon(Icons.Check, colors.strong, Modifier.padding(start = 6.dp), 16.dp)
                    }
                    Label("${(share * 100).roundToInt()}%", Modifier.padding(start = 8.dp), 14.5, colors.strong, FontWeight.Bold)
                }
            }
        }
        Label("${NumberFormat.getIntegerInstance().format(total)} ${if (total == 1L) "vote" else "votes"} · ${if (over) "Final results" else left(poll.ends)}", size = 13, color = colors.quiet)
    }
}

@Composable
private fun Portrait(choice: Ballot.Choice) {
    if (choice.image.isNotEmpty()) Picture(choice.image, 96, Modifier.padding(end = 8.dp).size(32.dp), corner(6.dp))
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
    Column(modifier.fillMaxWidth().boxed().clickable(onClickLabel = "Read article", onClick = open)) {
        if (article.image.isNotEmpty()) Wideshot(article.image, 2.7f)
        Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
            Label("ARTICLE", size = 11, color = colors.danger, family = Mono, tracking = .08.em)
            Label(article.title, Modifier.padding(top = 4.dp), 17, colors.strong, FontWeight.Bold, 3, height = 22f)
            if (article.preview.isNotEmpty()) Label(article.preview, Modifier.padding(top = 3.dp), 14, colors.quiet, lines = 3)
        }
    }

@Composable
private fun Wideshot(url: String, ratio: Float) = BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(ratio)) { Picture(url, constraints.maxWidth, Modifier.fillMaxSize()) }

/** The page's picture with its site and title below it, or a small one beside them. */
@Composable
fun LinkCard(card: Card, modifier: Modifier, open: () -> Unit) {
    val large = card.large && card.image.isNotEmpty()
    val words: @Composable (Modifier) -> Unit = { room ->
        Column(room.padding(horizontal = 13.dp, vertical = 11.dp)) {
            if (card.site.isNotEmpty()) Label(card.site, size = 12.5, color = colors.quiet, lines = 1)
            if (card.title.isNotEmpty()) Label(card.title, Modifier.padding(top = 2.dp), 15, colors.strong, FontWeight.Bold, 2, height = 20f)
        }
    }
    if (large) Column(modifier.fillMaxWidth().boxed().clickable(onClickLabel = "Open link", onClick = open)) {
        Wideshot(card.image, card.ratio.coerceIn(1.4f, 2.6f))
        words(Modifier)
    } else Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).boxed().clickable(onClickLabel = "Open link", onClick = open), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(84.dp).fillMaxHeight().heightIn(min = 84.dp).background(colors.soft), Alignment.Center) {
            if (card.image.isNotEmpty()) Picture(card.image, 240, Modifier.fillMaxSize()) else Icon(Icons.Link, colors.quiet)
        }
        words(Modifier.weight(1f))
    }
}

/** Where a video leads, below the video itself. */
@Composable
fun LinkLine(card: Card, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open link", onClick = open).heightIn(min = 44.dp).padding(vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (card.title.isNotEmpty()) Label(card.title, size = 15, color = colors.strong, weight = FontWeight.Bold, lines = 2)
            if (card.site.isNotEmpty()) Label(card.site, size = 12.5, color = colors.quiet, lines = 1)
        }
        Icon(Icons.Right, colors.quiet, size = 18.dp)
    }

@Composable
fun QuoteCard(app: App?, post: Post, modifier: Modifier, pictures: Boolean = true) =
    Column(modifier.fillMaxWidth().boxed().then(if (app == null) Modifier else Modifier.clickable(onClickLabel = "Open quoted post") { app.post(post) })) {
        val media = post.media.firstOrNull()
        Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(post.author.avatar, 22.dp, square = post.author.square)
                Label(post.author.name, Modifier.padding(start = 8.dp).weight(1f, false), 14.5, colors.strong, FontWeight.Bold, 1)
                Seals(post.author, 14.dp)
                if (post.at > 0) Label(ago(post.at), Modifier.padding(start = 8.dp), 12.5, colors.quiet, lines = 1)
            }
            if (post.ai) MediaDisclosure()
            if (post.bare) Unread(Modifier)
            if (post.text.isNotEmpty()) Linked(post.words, 14.5, 21f, Modifier.padding(top = 5.dp), lines = 5)
        }
        if (media != null && pictures) Glimpse(post, media, Modifier.fillMaxWidth().aspectRatio((if (media.height > 0) media.width.toFloat() / media.height else 1.6f).coerceIn(1.4f, 2.4f)))
        val image = post.article?.image ?: post.card?.takeIf { it.large }?.image.orEmpty()
        if (media == null && image.isNotEmpty()) Wideshot(image, 2.5f)
        (post.article?.title ?: post.card?.title)?.takeIf { it.isNotEmpty() }?.let { Label(it, Modifier.padding(horizontal = 13.dp, vertical = 11.dp), 15, colors.strong, FontWeight.Bold, 2) }
    }

/** Stands for a post that this phone only knows the address of. */
@Composable
fun Unread(modifier: Modifier) = Label("Open the post to read it", modifier.padding(vertical = 4.dp), 15, colors.quiet)

/** The first picture of a quoted post. */
@Composable
private fun Glimpse(post: Post, media: Media, modifier: Modifier) = BoxWithConstraints(modifier.background(colors.soft), Alignment.Center) {
    if (post.sensitive) Label("Marked as sensitive", Modifier.padding(6.dp), 13, colors.quiet)
    else {
        Picture(media.image, constraints.maxWidth, Modifier.fillMaxSize(), label = media.alt, again = media.type == "photo")
        if (media.type != "photo") PlayMark(size = 44.dp)
    }
}

/** What readers added. It opens the note's own page. */
@Composable
fun NoteCard(app: App, note: Note, modifier: Modifier, opens: Boolean = true) =
    Column(modifier.fillMaxWidth().boxed(colors.soft).clickable(enabled = opens && note.id.isNotEmpty(), onClickLabel = "Open community note") { app.note(note) }.padding(horizontal = 13.dp, vertical = 11.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(Icons.Communities, colors.accent, size = 17.dp)
            Label("Readers added context", size = 13.5, color = colors.accent, weight = FontWeight.Bold)
        }
        Linked(note.words, 14.5, 21f, Modifier.padding(top = 5.dp), open = app::link)
    }
