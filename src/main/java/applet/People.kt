package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
        bond.requested -> ask("Discard follow request?", "This will cancel your follow request, and @${author.handle} will no longer see it.", "Discard") { follow(author, false, from) }
        bond.follows -> ask("Unfollow ${author.name}?", "Their posts will no longer show up in your home timeline. You can still view their profile, unless their posts are protected.", "Unfollow") { follow(author, false, from) }
        else -> follow(author, true, from)
    }
}

private fun App.follow(author: Author, on: Boolean, from: Place) = change(author, "setFollowing", on, if (on) "follow" else "unfollow", { bond, now ->
    // Someone who approves followers gets a request first.
    bond.requested = now && author.locked && !bond.follows
    bond.follows = now && !bond.requested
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

fun App.mute(author: Author, on: Boolean) {
    fun go() {
        change(author, "setMuted", on, if (on) "mute" else "unmute", { bond, now -> bond.muting = now }) { fromMenu("setMuted", author, it) }
        tell(if (on) "You muted @${author.handle}" else "You unmuted @${author.handle}", "Undo") { mute(author, !on) }
    }
    if (!on) go()
    else ask("Mute @${author.handle}", "You won’t see posts from @${author.handle} or get notifications about them. They won’t know they’ve been muted.", "Yes, I’m sure") { go() }
}

fun App.block(author: Author, on: Boolean) {
    val name = "@${author.handle}"
    fun go() = change(author, "setBlocked", on, if (on) "block" else "unblock", { bond, now ->
        bond.blocking = now
        if (now) { bond.follows = false; bond.requested = false }
    }) { fromMenu("setBlocked", author, it) }
    if (on) ask("Block $name", "They will be able to see your public posts, but will no longer be able to engage with them. $name will also not be able to follow or message you, and you will not see notifications from them.", "Block") { go() }
    else ask("Unblock $name", if (author.locked) "They will be able to follow you and engage with your posts. They approve their followers, so you would have to ask to follow them again." else "They will be able to follow you and engage with your posts.", "Unblock") { go() }
}

private fun App.change(author: Author, command: String, on: Boolean, word: String, show: (Bond, Boolean) -> Unit, press: suspend Actions.(Boolean) -> Outcome) {
    val live = live ?: return
    val bond = live.feeds.bond(author)
    live.actions.wish("$command ${author.id}", on, bond::busy, { show(bond, it) }, { live.actions.press(it) }) { result, held ->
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
fun FollowButton(app: App, live: Live, author: Author, from: Place, modifier: Modifier = Modifier, height: Dp = 32.dp, wide: Boolean = false) {
    val bond = remember(author.id, live) { live.feeds.bond(author) }
    val word = when {
        bond.blocking -> "Blocked"
        bond.requested -> "Pending"
        bond.follows -> "Following"
        bond.back -> "Follow back"
        else -> "Follow"
    }
    Pill(word, modifier.semantics { contentDescription = "$word @${author.handle}" }, quiet = !bond.blocking && (bond.follows || bond.requested),
        fill = if (bond.blocking) colors.danger else colors.follow, ink = if (bond.blocking) colors.page else colors.onFollow, height = height, wide = wide) { app.follow(author, from) }
}

/** What stands at the end of a person's row in place of the follow button, where a page offers something else. */
val LocalEnd = staticCompositionLocalOf<(@Composable (Author) -> Unit)?> { null }

/** One person in a list. [from] is the website page that shows the same list. */
@Composable
fun PersonRow(app: App, live: Live, person: Person, from: Place) {
    val author = person.author
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open profile") { app.person(author.handle) }) {
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
            Avatar(author.avatar, 40.dp, Modifier.padding(top = 4.dp), author.square)
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label(author.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
                            Seals(author)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("@${author.handle}", Modifier.weight(1f, false), 15, colors.quiet, lines = 1)
                            if (person.back) FollowsYou(Modifier.padding(start = 6.dp))
                        }
                    }
                    val end = LocalEnd.current
                    if (end != null) end(author)
                    else if (author.id != live.account.self?.id) FollowButton(app, live, author, from, Modifier.padding(start = 12.dp))
                }
                if (person.bio.text.isNotEmpty()) Linked(person.brief, 15, 20f, Modifier.padding(top = 2.dp), 2)
            }
        }
        Divider()
    }
}
