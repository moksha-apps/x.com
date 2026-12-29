package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Another person, how the reader stands to them, and what the reader can do about it.

/** Someone as X described them at [at]. Null is what X did not say. */
@Immutable
class Person(val author: Author, val bio: Words, val at: Long, val follows: Boolean?, val requested: Boolean?, val back: Boolean,
             val muting: Boolean?, val blocking: Boolean?, val blocked: Boolean?) {
    /** The bio without line breaks, for a row of two lines. Every letter keeps its place, so the links still fit. */
    val brief = Words(Regex("\\s*\\n\\s*").replace(bio.text) { " " + "\u200B".repeat(it.value.length - 1) }, bio.spans)
}

/** How the reader stands to one person. Every button and row for that person shares it. */
@Stable
class Bond {
    var follows by mutableStateOf(false)
        internal set
    /** The person approves followers and has not answered yet. */
    var requested by mutableStateOf(false)
        internal set
    /** This person follows the reader. */
    var back by mutableStateOf(false)
        private set
    var muting by mutableStateOf(false)
        internal set
    var blocking by mutableStateOf(false)
        internal set
    var blocked by mutableStateOf(false)
        private set
    /**
     * The newest answer leaves no doubt that nobody blocked or muted anybody. The words above keep what X said last, and
     * this doesn't: a block that is no longer mentioned is not known to be gone. X may never mention a mute, so that counts
     * as unknown only once X has spoken of it.
     */
    var clear by mutableStateOf(true)
        private set
    private var mutes = false
    private var said = 0L

    /** Who follows whom, as far as X has said. Empty when it has not. */
    fun words() = when { back && follows -> "You follow each other"; back -> "Follows you"; follows -> "Following"; else -> "" }

    /** How the reader stands to them, which is also what a press on the follow button is about. */
    fun stand() = when { blocking -> Stand.BLOCKED; requested -> Stand.REQUESTED; follows -> Stand.FOLLOWS; else -> Stand.NONE }

    /** A post says a little about its author, which counts only until X says more. */
    fun guess(author: Author) { if (said == 0L) author.following?.let { follows = it } }

    /** X keeps old answers and shows them again, so only the newest counts. */
    fun take(person: Person) {
        if (person.at < said) return
        said = person.at
        back = person.back
        blocked = person.blocked == true
        mutes = mutes || person.muting != null
        clear = person.blocking == false && person.blocked == false && (person.muting == false || person.muting == null && !mutes)
        person.follows?.let { follows = it }
        person.requested?.let { requested = it }
        person.muting?.let { muting = it }
        person.blocking?.let { blocking = it }
    }
}

enum class Stand { NONE, REQUESTED, FOLLOWS, BLOCKED }

/** What a tap on the follow button does, which showed how the reader [stood]. X's own page of the person has the button that does it. */
fun App.follow(author: Author, stood: Stand) {
    val live = live ?: return
    if (!live.account.open || live.feeds.bond(author).stand() != stood) return
    val name = "@${author.handle}"
    when {
        stood == Stand.BLOCKED -> block(author, false)
        stood == Stand.REQUESTED -> person(author, "Your request", "To take your request to $name back, press Pending on their page.")
        stood == Stand.FOLLOWS -> person(author, "Unfollow $name", "To unfollow, press Following on their page. X asks once more.")
        author.locked -> person(author, "Follow $name", "Press Follow on their page. $name approves followers, so this sends a request.")
        else -> person(author, "Follow $name", "Press Follow on their page.")
    }
}

fun App.mute(author: Author, on: Boolean) = person(author, "${if (on) "Mute" else "Unmute"} @${author.handle}",
    if (on) "Open the menu on their page, the three dots, and choose Mute. They aren’t told." else "Open the menu on their page, the three dots, and choose Unmute.")

fun App.block(author: Author, on: Boolean) = person(author, "${if (on) "Block" else "Unblock"} @${author.handle}",
    if (on) "Open the menu on their page, the three dots, and choose Block. They can’t reply, follow or message you after that." else "Press Blocked on their page. They can follow, reply to and message you again after that.")

fun App.report(author: Author) = person(author, "Report @${author.handle}", "Open the menu on their page, the three dots, and choose Report.")

/** Which alerts someone gets is kept by X and can only be chosen there. */
fun App.alerts(author: Author) = person(author, "Alerts about @${author.handle}", "Press the bell on their page and choose what you want to hear about.")

/** What to press shows only where X says that this very person has the page. The handle alone may be somebody else's by now. */
private fun App.person(author: Author, title: String, todo: String) =
    reveal(Site.profile(author.handle, list = "posts"), title, Handoff(todo, about = if (author.id.isEmpty()) "" else "?person=${author.id}") { })

/** Follow, or how the reader already stands to this person. The same everywhere. */
@Composable
fun FollowButton(app: App, live: Live, author: Author, from: Place, modifier: Modifier = Modifier, height: Dp = 44.dp, wide: Boolean = false) {
    val bond = remember(author.id, live) { live.feeds.bond(author) }
    val stood = bond.stand()
    val word = when {
        stood == Stand.BLOCKED -> "Blocked"
        stood == Stand.REQUESTED -> "Requested"
        stood == Stand.FOLLOWS -> "Following"
        author.locked -> "Ask to follow"
        else -> "Follow"
    }
    Pill(word, modifier.mine().semantics { contentDescription = "$word @${author.handle}" }, quiet = stood != Stand.NONE,
        height = height, wide = wide, tint = if (stood == Stand.BLOCKED) colors.danger else Color.Unspecified) { app.follow(author, stood) }
}

/** What stands at the end of a person's row in place of the follow button, where a page offers something else. */
val LocalEnd = staticCompositionLocalOf<(@Composable (Author) -> Unit)?> { null }

/** One person in a list. [from] is the website page that shows the same list. */
@Composable
fun PersonRow(app: App, live: Live, person: Person, from: Place) {
    val author = person.author
    val face = remember { Spot() }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open profile") { app.person(author.handle, face.bounds) }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
            Avatar(author.avatar, 44.dp, Modifier.spot(face), author.square)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(author.name, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Medium, 1)
                    Seals(author)
                }
                Label("@${author.handle}" + if (person.back && marked()) (if (live.feeds.bond(author).follows) " · You follow each other" else " · Follows you") else "", size = 13, color = colors.quiet, lines = 1)
                if (person.bio.text.isNotEmpty()) Linked(person.brief, 13.5, 19f, Modifier.padding(top = 3.dp), 2)
                if (stacked) PersonEnd(app, live, author, from)
            }
            if (!stacked) PersonEnd(app, live, author, from, Modifier.align(Alignment.CenterVertically))
        }
        Divider()
    }
}

@Composable
private fun PersonEnd(app: App, live: Live, author: Author, from: Place, modifier: Modifier = Modifier) {
    val end = LocalEnd.current
    if (end != null) end(author)
    else if (author.id != live.account.self?.id) FollowButton(app, live, author, from, modifier)
}

/** A person as one choice in a list. */
@Composable
fun PersonLine(author: Author, note: String = "", end: (@Composable () -> Unit)? = null, choose: (() -> Unit)?) =
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).then(if (choose == null) Modifier else Modifier.clickable(role = Role.Button, onClick = choose)).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Avatar(author.avatar, 40.dp, square = author.square)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Label(author.name, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Medium, 1); Seals(author) }
            Label(joined("@${author.handle}", note.ifEmpty { if (author.following == true) "Following" else "" }), size = 13, color = colors.quiet, lines = 1)
        }
        end?.invoke()
    }
