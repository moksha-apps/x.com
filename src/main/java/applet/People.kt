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
import kotlinx.coroutines.delay
import org.json.JSONObject

// Another person, how the reader stands to them, and what the reader can do about it.

/** Someone as X described them at [at]. Null is what X did not say. */
@Immutable
class Person(val author: Author, val bio: Words, val at: Long, val follows: Boolean?, val requested: Boolean?, val back: Boolean,
             val muting: Boolean?, val blocking: Boolean?, val blocked: Boolean) {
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
    private var known = false
    private var pending = 0
    private var changed = 0L

    /** A post says a little about its author, which counts only until X says more. */
    fun guess(author: Author) { if (!known && pending == 0) follows = author.following }

    /** X keeps old answers and shows them again, so only one from after the last change here counts. */
    fun take(person: Person) {
        if (pending > 0 || person.at < changed) return
        known = true
        back = person.back
        blocked = person.blocked
        person.follows?.let { follows = it }
        person.requested?.let { requested = it }
        person.muting?.let { muting = it }
        person.blocking?.let { blocking = it }
    }

    internal fun busy(now: Boolean) {
        known = true
        pending += if (now) 1 else -1
        changed = System.currentTimeMillis()
    }
}

/** What a tap on the follow button does. Everything but following is asked about first, as X does. */
fun App.follow(author: Author, from: Place) {
    val bond = live?.feeds?.bond(author) ?: return
    when {
        bond.blocking -> block(author, false)
        bond.requested -> ask("Take back your request?", "@${author.handle} will no longer see it.", "Take back") { follow(author, false, from) }
        bond.follows -> ask("Unfollow @${author.handle}?", "Their posts leave your Following timeline. You can still visit their profile" + if (author.locked) ", but not see their posts." else ".", "Unfollow") { follow(author, false, from) }
        else -> { tick(); follow(author, true, from) }
    }
}

private fun App.follow(author: Author, on: Boolean, from: Place) = change(author, "setFollowing", on, if (on) "follow" else "unfollow", { bond, now ->
    // Someone who approves followers gets a request first.
    bond.requested = now && author.locked && !bond.follows
    bond.follows = now && !bond.requested
}, { result ->
    if (on && result == Outcome.DONE && live?.feeds?.bond(author)?.follows == true) tell("Following @${author.handle}", "Get alerts") { reveal(Site.profile(author.handle), "Alerts about @${author.handle}") }
}) { next ->
    // The same button is in lists and on the profile. The page the reader is on is tried first.
    for (place in listOf(from, Site.profile(author.handle, list = "posts")).distinct()) {
        val result = web.at(place) {
            when (seen("follow ${author.id}/${author.handle}")) {
                0 -> null
                if (next) 2 else 1 -> Outcome.DONE
                else -> submit("setFollowing", "follow ${author.id}", named(author, next))
            }
        }
        if (result != null) return@change result
    }
    Outcome.FAILED
}

/** What was done is said once X has taken it. */
fun App.mute(author: Author, on: Boolean): Unit = change(author, "setMuted", on, if (on) "mute" else "unmute", { bond, now -> bond.muting = now }, { result ->
    if (result == Outcome.DONE) tell(if (on) "@${author.handle} muted. They aren’t told." else "@${author.handle} unmuted", "Undo") { mute(author, !on) }
}) { fromMenu("setMuted", author, it) }

fun App.block(author: Author, on: Boolean) {
    val name = "@${author.handle}"
    fun go() = change(author, "setBlocked", on, if (on) "block" else "unblock", { bond, now ->
        bond.blocking = now
        if (now) { bond.follows = false; bond.requested = false }
    }) { fromMenu("setBlocked", author, it) }
    if (on) ask("Block $name?", "They can see your public posts but can’t reply, follow or message you. You won’t see theirs.", "Block") { go() }
    else ask("Unblock $name?", if (author.locked) "They can follow, reply to and message you again. They approve their followers, so you would have to ask to follow them." else "They can follow, reply to and message you again.", "Unblock") { go() }
}

private fun App.change(author: Author, command: String, on: Boolean, word: String, show: (Bond, Boolean) -> Unit, done: (Outcome) -> Unit = {}, press: suspend Actions.(Boolean) -> Outcome) {
    val live = live ?: return
    val bond = live.feeds.bond(author)
    live.actions.wish("$command ${author.id}", on, bond::busy, { show(bond, it) }, { live.actions.press(it) }, done) { result, held ->
        if (result == Outcome.FAILED) { show(bond, held); tell("Couldn’t $word @${author.handle}") }
        else {
            // X's own button says whether it took. It has none for muting, so the last known state stands.
            val button = when (command) { "setFollowing" -> "follow"; "setBlocked" -> "block"; else -> "" }
            val place = Site.profile(author.handle, list = "posts")
            val now = if (button.isEmpty()) 0 else live.actions.web.at(place) { live.actions.seen("$button ${author.id}/${author.handle}") } ?: 0
            show(bond, if (now > 0) now == 2 else held)
            tell("Not confirmed by X", "Check on X") { reveal(Site.profile(author.handle), "@${author.handle}") }
        }
    }
}

/** X opens its report form only from its own menu. When that does not work, the reader is on the profile, next to that menu. */
fun App.report(author: Author) {
    val actions = live?.actions ?: return
    reveal(Site.profile(author.handle), "Report") {
        if (actions.seen("menu ${author.id}/${author.handle}") > 0) actions.view("openReport", "report ${author.id}", named(author, true))
    }
}

/** Mute and Block are in the menu of the person's profile. */
private suspend fun Actions.fromMenu(command: String, author: Author, on: Boolean): Outcome =
    web.at(Site.profile(author.handle, list = "posts")) {
        if (seen("menu ${author.id}/${author.handle}") == 0) null else submit(command, "$command ${author.id}", named(author, on))
    } ?: Outcome.FAILED

private fun named(author: Author, on: Boolean) = JSONObject().put("id", author.id).put("handle", author.handle).put("on", on)

/** What an area's `views` says about the page now. The website draws a moment after it has moved, so 0 is asked again. */
internal suspend fun Actions.seen(target: String): Int {
    repeat(20) {
        revision("loadMore", target).toIntOrNull()?.let { if (it > 0) return it }
        delay(120)
    }
    return 0
}

/** Follow, or how the reader already stands to this person. The same everywhere. */
@Composable
fun FollowButton(app: App, live: Live, author: Author, from: Place, modifier: Modifier = Modifier, height: Dp = 44.dp, wide: Boolean = false) {
    val bond = remember(author.id, live) { live.feeds.bond(author) }
    val word = when {
        bond.blocking -> "Blocked"
        bond.requested -> "Requested"
        bond.follows -> "Following"
        author.locked -> "Ask to follow"
        else -> "Follow"
    }
    Pill(word, modifier.semantics { contentDescription = "$word @${author.handle}" }, quiet = bond.blocking || bond.follows || bond.requested,
        height = height, wide = wide, tint = if (bond.blocking) colors.danger else Color.Unspecified) { app.follow(author, from) }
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
                Label("@${author.handle}" + if (person.back) " · Follows you" else "", size = 13, color = colors.quiet, lines = 1)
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
            Label(joined("@${author.handle}", note.ifEmpty { if (author.following) "Following" else "" }), size = 13, color = colors.quiet, lines = 1)
        }
        end?.invoke()
    }
