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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Another person, how the reader stands to them, and what the reader can do about it.

/** Someone as X described them at [at]. What it said of their privacy and of the reader is in the [author]'s [Word], for their [Bond] alone. */
@Immutable
class Person(val author: Author, val bio: Words, val at: Long) {
    /** The bio without line breaks, for a row of two lines. Every letter keeps its place, so the links still fit. */
    val brief = Words(Regex("\\s*\\n\\s*").replace(bio.text) { " " + "\u200B".repeat(it.value.length - 1) }, bio.spans)
}

/**
 * What one answer of X's says of somebody. Null is what it left out. It is evidence for their [Bond] and never a verdict by
 * itself, because another answer may be newer.
 */
@Immutable
class Word(val shut: Boolean? = null, val follows: Boolean? = null, val requested: Boolean? = null, val back: Boolean? = null,
           val muting: Boolean? = null, val blocking: Boolean? = null, val blocked: Boolean? = null,
           /** The answer describes how the reader stands to them, so what it leaves out is left out on purpose. */
           val full: Boolean = false,
           /** When X was asked for it, in ms. 0 when that is not known, as for what an earlier run stored. */
           val at: Long = 0L)

/**
 * One thing that X says of a person. The answer to the latest question counts, in whatever order the answers are read, and
 * of two to the same question the yes. When a later answer leaves it out, a value in [fades] no longer counts as known.
 */
@Stable
private class Fact(private vararg val fades: Boolean) {
    private var told by mutableStateOf<Boolean?>(null)
    private var faded by mutableStateOf(false)
    var at = -1L
        private set
    private var silent = -1L
    val now: Boolean? get() = told.takeIf { !faded }
    /** X has spoken of it at least once. */
    val heard get() = told != null

    fun take(said: Boolean?, asked: Long, full: Boolean) {
        if (said == null) { if (full && asked > silent) silent = asked } else if (asked > at || asked == at && said) { told = said; at = asked }
        faded = told?.let { it in fades && silent > at } == true
    }
}

/**
 * All that is known of one account: its name and handle now, who may read it, and how the reader stands to it. There is one
 * for each ID, and whatever covers, labels, lists, plays or hands over asks it at that moment. Null is not known, which is
 * never the same as no.
 */
@Stable
class Bond(val id: String) {
    /** The person as X described them last. Null while only their handle is known. */
    var author by mutableStateOf<Author?>(null)
        private set
    /** Their handle now, in small letters. */
    var handle by mutableStateOf("")
        private set
    private var named = 0L
    private var bound = -1L
    // A no can go out of date without a word. That something keeps the two apart holds until X takes it back.
    private val shutting = Fact(false)
    private val mutes = Fact(false)
    private val blocks = Fact(false)
    private val bars = Fact(false)
    // Which way a follow would go is known only while the newest full answer says so.
    private val following = Fact(true, false)
    private val asking = Fact(true, false)
    private val returns = Fact(true, false)
    /** A pending follow never grants access to a private timeline. */
    internal var changing by mutableStateOf(false)
    internal fun followed(on: Boolean) {
        val at = System.currentTimeMillis()
        following.take(on, at, false)
        asking.take(false, at, false)
    }

    /** Only the people they approve can read them. */
    val shut get() = shutting.now
    val follows get() = following.now
    /** The person approves followers and has not answered yet. */
    val requested get() = asking.now?.let { it && !(following.now == true && following.at >= asking.at) }
    /** This person follows the reader. */
    val back get() = returns.now
    val muting get() = mutes.now
    val blocking get() = blocks.now
    val blocked get() = bars.now
    /** Anybody can read them, and nobody blocked or muted anybody. X may never mention a mute, so that is in doubt only once it has. */
    val clear get() = shut == false && blocking == false && blocked == false && (muting == false || !mutes.heard)
    /** X has said that one of them keeps the other away. */
    val apart get() = blocking == true || blocked == true || muting == true
    /** X has said lately that neither blocks the other. */
    val free get() = blocking == false && blocked == false

    /** Who follows whom, as far as X has said. Empty when it has not. */
    fun words() = when { back == true && follows == true -> "You follow each other"; back == true -> "Follows you"; follows == true -> "Following"; else -> "" }

    /** How the reader stands to them, which is also what a press on the follow button is about. */
    fun stand() = when { blocking == true -> Stand.BLOCKED; requested == true -> Stand.REQUESTED; follows == true -> Stand.FOLLOWS; follows == false && (requested != null || shut == false) -> Stand.NONE; else -> Stand.UNKNOWN }

    internal fun bind(handle: String, at: Long) { if (at >= bound) { this.handle = handle.lowercase(); bound = at } }

    /** Takes what X answered when it was asked at [at]. */
    internal fun take(author: Author, at: Long) {
        bind(author.handle, at)
        val held = this.author
        this.author = if (held == null) author else author.with(held, at, named)
        named = maxOf(named, at)
        take(author.word, at)
    }

    internal fun take(word: Word, at: Long) {
        // Every answer that names somebody says who may read them, unless X left that out. Only some say how the reader stands to them.
        shutting.take(word.shut, at, true)
        following.take(word.follows, at, word.full)
        asking.take(word.requested, at, word.full)
        returns.take(word.back, at, word.full)
        mutes.take(word.muting, at, word.full)
        blocks.take(word.blocking, at, word.full)
        bars.take(word.blocked, at, word.full)
    }

    /** Somebody who is only drawn here, of whom X has not been asked. */
    internal fun draw(author: Author) { if (this.author == null) { this.author = author; if (handle.isEmpty()) handle = author.handle.lowercase() } }
}

enum class Stand { /** X has not said whether the reader follows them, or has asked to. */ UNKNOWN, NONE, REQUESTED, FOLLOWS, BLOCKED }

/** A changed label or account invalidates the original press, including while a question is open. */
fun App.follow(author: Author, stood: Stand, from: Place) {
    val live = live ?: return
    val account = live.account
    val owner = account.self?.id ?: return
    val bond = live.feeds.bond(author)
    if (!account.open || author.id == owner || bond.changing || bond.stand() != stood) return
    val handle = author.handle
    if (!Site.profileName(handle) || live.feeds.clash(author.id, handle)) {
        hide()
        return unsure(author) { person(author) }
    }
    val name = "@${author.handle}"
    val page = visits.top
    if (stood == Stand.BLOCKED) return block(author, false)
    if (live.actions.followHeld(author.id)) {
        hide()
        return tell("An earlier change is still unconfirmed", "Review") { open(UnconfirmedScreen()) }
    }
    if (stood == Stand.REQUESTED) return person(author, "Your request", "To take your request to $name back, press Pending on their page.")
    if (stood == Stand.UNKNOWN || bond.shut == null) {
        hide()
        if (page.key != "profile:" + handle.lowercase()) person(author)
        else person(author, "$name on X", "The button on their page shows whether you follow $name.")
        return
    }
    val on = stood == Stand.NONE
    fun manual() {
        if (!on) person(author, "Unfollow $name", "Check the account, then press Following on their page.")
        else if (bond.shut == true) person(author, "Follow $name", "Press Follow on their page. $name approves followers, so this sends a request.")
        else person(author, "Follow $name", "Check the account, then press Follow on their page.")
    }
    val proof = account.proof.value
    fun current() = this.live === live && visits.top === page && account.self?.id == owner && !live.feeds.clash(author.id, handle)
    fun change() {
        if (!current() || !account.open || proof == 0L || account.proof.value != proof || bond.changing || bond.stand() != stood) return
        if (bond.shut != false || bond.blocked == true || author.id.isEmpty()) return manual()
        hide()
        bond.changing = true
        account.scope.launch {
            val outcome = try {
                live.actions.follow(author, on, from) {
                    current() && bond.shut == false && bond.blocking != true && bond.blocked != true && bond.requested != true
                }
            } finally { bond.changing = false }
            if (this@follow.live !== live || account.self?.id != owner) return@launch
            when (outcome) {
                Outcome.DONE -> {
                    bond.followed(on)
                    if (on) tell("Following $name", "Get alerts") { if (account.self?.id == owner && bond.follows == true) alerts(author) }
                    else tell("Unfollowed $name")
                }
                Outcome.FAILED -> if (current()) tell("Couldn’t verify the button for $name", "Check on X") {
                    if (current() && account.open && !bond.changing && bond.stand() == stood) manual()
                }
                Outcome.UNSURE -> tell("Not confirmed by X", "Review") { open(UnconfirmedScreen()) }
            }
        }
    }
    if (on) change() else ask("Unfollow $name?", "Their posts leave your Following timeline. " +
        if (bond.shut == true) "You’ll need their approval to follow again." else "You can still visit their profile.", "Unfollow") { change() }
}

fun App.mute(author: Author, on: Boolean) = person(author, "${if (on) "Mute" else "Unmute"} @${author.handle}",
    if (on) "Open the menu on their page, the three dots, and choose Mute. They aren’t told." else "Open the menu on their page, the three dots, and choose Unmute.")

fun App.block(author: Author, on: Boolean) = person(author, "${if (on) "Block" else "Unblock"} @${author.handle}",
    if (on) "Open the menu on their page, the three dots, and choose Block. They can’t reply, follow or message you after that." else "Press Blocked on their page. They can follow, reply to and message you again after that.")

fun App.report(author: Author) = person(author, "Report @${author.handle}", "Open the menu on their page, the three dots, and choose Report.")

fun App.reposts(author: Author) = person(author, "Turn off reposts from @${author.handle}", "Open the menu on their page, the three dots, and choose Turn off reposts.")

/** Which alerts someone gets is kept by X and can only be chosen there. */
fun App.alerts(author: Author) = person(author, "Alerts about @${author.handle}", "Press the bell on their page and choose what you want to hear about.")

/** What to press shows only where X says that this very person has the page. The handle alone may be somebody else's by now. */
private fun App.person(author: Author, title: String, todo: String) {
    val live = live ?: return
    val handle = live.feeds.handle(author.id, author.handle)
    val place = Site.profile(handle, list = "posts")
    val doubt = { unsure(author) { person(author, title, todo) } }
    // X has said already that somebody else is there, so nobody waits for the page to say it again.
    if (live.feeds.clash(author.id, handle)) return doubt()
    val about = if (author.id.isEmpty()) "" else "?person=${author.id}"
    reveal(place, title, Handoff(todo, about = about, other = doubt, instead = { reveal(place, title, guide(place, title) { doubt() }) }) { })
}

/** X did not show the person who was meant, and nobody else is opened in their place. */
internal fun App.unsure(again: () -> Unit) = tell("Couldn’t confirm this profile", "Try again", run = again)

/** The same, and X is asked once more who has the handle before [again] runs. */
private fun App.unsure(author: Author, again: () -> Unit) = unsure {
    val live = live ?: return@unsure
    val from = visits.top
    scope.launch {
        live.web.again(Site.profile(live.feeds.handle(author.id, author.handle), list = "posts"))
        withTimeoutOrNull(2_000) { snapshotFlow { live.feeds.clash(author.id, live.feeds.handle(author.id, author.handle)) }.first { !it } }
        if (visits.top === from) again()
    }
}

/** Runs [work] with the handle this person has now, unless somebody else has it. */
internal fun App.named(author: Author, work: (String) -> Unit) {
    val feeds = live?.feeds ?: return
    val handle = feeds.handle(author.id, author.handle)
    if (feeds.clash(author.id, handle)) unsure(author) { named(author, work) } else work(handle)
}

/** What a page shows about the person with this [id] under their [handle], for as long as nobody else has it. */
@Composable
internal fun Theirs(app: App, live: Live, id: String, handle: String, place: Place = Site.profile(handle), content: @Composable () -> Unit) =
    if (live.feeds.clash(id, handle)) Unsure(handle) { app.scope.launch { live.web.again(place) } } else content()

/** Stands where a profile would be when its handle is somebody else's by now. */
@Composable
internal fun Unsure(handle: String, again: () -> Unit) =
    Blank("Couldn’t confirm this profile", "@$handle may belong to somebody else now.", action = "Try again", art = Art.STILL, run = again)

/** Follow, or how the reader already stands to this person. The same everywhere. */
@Composable
fun FollowButton(app: App, live: Live, author: Author, from: Place, modifier: Modifier = Modifier, height: Dp = 44.dp, wide: Boolean = false) {
    val bond = remember(author.id, live) { live.feeds.bond(author) }
    val stood = bond.stand()
    val word = when {
        bond.changing -> "Updating…"
        stood == Stand.BLOCKED -> "Blocked"
        stood == Stand.REQUESTED -> "Requested"
        stood == Stand.UNKNOWN || bond.shut == null -> if (app.visits.top.key == "profile:" + author.handle.lowercase()) "See on X" else "View profile"
        stood == Stand.FOLLOWS -> "Following"
        bond.shut == true -> "Ask to follow"
        else -> "Follow"
    }
    Pill(word, modifier.mine().semantics { contentDescription = "$word @${author.handle}" }, quiet = stood != Stand.NONE,
        enabled = !bond.changing, height = height, wide = wide, tint = if (stood == Stand.BLOCKED) colors.danger else Color.Unspecified) { app.follow(author, stood, from) }
}

/** What stands at the end of a person's row in place of the follow button, where a page offers something else. */
val LocalEnd = staticCompositionLocalOf<(@Composable (Author) -> Unit)?> { null }

/** One person in a list. [from] is the website page that shows the same list. */
@Composable
fun PersonRow(app: App, live: Live, person: Person, from: Place) {
    val author = person.author
    val bond = remember(author.id, live) { live.feeds.bond(author) }
    val face = remember { Spot() }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open profile") { app.person(author, face.bounds) }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
            Avatar(author.avatar, 44.dp, Modifier.spot(face), author.square)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(author.name, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Medium, 1)
                    Seals(author)
                }
                Label(joined("@${author.handle}", if (marked() && bond.back == true) bond.words() else ""), size = 13, color = colors.quiet, lines = 1)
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
            Label(joined("@${author.handle}", note), size = 13, color = colors.quiet, lines = 1)
        }
        end?.invoke()
    }
