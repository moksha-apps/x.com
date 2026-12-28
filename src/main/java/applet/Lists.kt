package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// X's Lists of accounts: the reader's own, someone else's, the ones X suggests, and which of them a person is on.

/** How the reader stands to one List or community. Every row and page of it shares this. */
@Stable
class Roll {
    var follows by mutableStateOf(false)
        internal set
    var pinned by mutableStateOf(false)
        internal set
    /** Counts the changes made here to its people or its words. A page that has seen fewer is old. */
    var changes by mutableIntStateOf(0)
    private var pending = 0
    private var changed = 0L

    /** What X said at [at]. An answer from before the last change here does not count. */
    fun take(at: Long, follows: Boolean, pinned: Boolean? = null): Roll {
        if (pending > 0 || at < changed) return this
        this.follows = follows
        if (pinned != null) this.pinned = pinned
        return this
    }

    internal fun busy(now: Boolean) {
        pending += if (now) 1 else -1
        changed = System.currentTimeMillis()
    }
}

/** What the reader did to Lists here. X's own pages keep old answers. */
@Stable
class Rolls {
    private val all = HashMap<String, Roll>()
    /** Whether a person is on a List, by both their numbers, as chosen here. */
    val members = mutableStateMapOf<String, Boolean>()
    /** Counts the changes after which the reader's own Lists have to be read again. */
    var changes by mutableIntStateOf(0)
    /** The same for the communities the reader joined or left. */
    var joins by mutableIntStateOf(0)

    operator fun get(id: String) = all.getOrPut(id) { Roll() }
}

fun App.followList(id: String, name: String, on: Boolean) {
    val live = live ?: return
    val roll = live.rolls[id]
    // X pins a List by itself once it is followed.
    val show = { now: Boolean -> roll.follows = now; roll.pinned = now }
    live.actions.wish("list follow $id", on, roll::busy, show, { next ->
        live.actions.web.at(Site.list(id)) {
            when (live.actions.seen("listfollow $id")) {
                0 -> null
                if (next) 2 else 1 -> Outcome.DONE
                else -> live.actions.submit("setListFollowed", "list follow $id", JSONObject().put("id", id).put("on", next))
            }
        } ?: Outcome.FAILED
    }, { if (it == Outcome.DONE) live.rolls.changes++ }) { result, held ->
        show(held)
        unproven(result, "Couldn’t ${if (held) "unfollow" else "follow"} $name", Site.list(id), name)
    }
}

fun App.pinList(id: String, name: String, on: Boolean) {
    val live = live ?: return
    val roll = live.rolls[id]
    val mine = Site.lists(live.account.self?.handle ?: return)
    live.actions.wish("list pin $id", on, roll::busy, { roll.pinned = it }, { next ->
        live.actions.web.at(mine) {
            when (live.actions.seen("listpin $id")) {
                0 -> null
                if (next) 2 else 1 -> Outcome.DONE
                else -> live.actions.submit("setListPinned", "list pin $id", JSONObject().put("id", id).put("on", next))
            }
        } ?: Outcome.FAILED
    }, { if (it == Outcome.DONE) tell(if (on) "$name is on your Home timeline" else "$name is off your Home timeline") }) { result, held ->
        roll.pinned = held
        unproven(result, "Couldn’t ${if (held) "unpin" else "pin"} $name", mine, "Lists")
    }
}

/** Puts [person] on the reader's List [id], or takes them off. */
fun App.enlist(id: String, name: String, person: Author, on: Boolean) {
    val live = live ?: return
    val both = "$id/${person.id}"
    live.actions.wish("list member $both", on, { }, { live.rolls.members[both] = it }, { next ->
        live.actions.web.at(Site.listing(person.id)) {
            when (live.actions.seen("member $both")) {
                0 -> null
                if (next) 2 else 1 -> Outcome.DONE
                else -> live.actions.submit("setListMember", "list member $both", JSONObject().put("id", id).put("user", person.id).put("on", next))
            }
        } ?: Outcome.FAILED
    }, { if (it == Outcome.DONE) live.rolls[id].changes++ }) { result, held ->
        live.rolls.members[both] = held
        unproven(result, "Couldn’t ${if (held) "remove @${person.handle} from" else "add @${person.handle} to"} $name", Site.listing(person.id), "Lists")
    }
}

/** Says how a change ended that X did not confirm. */
internal fun App.unproven(result: Outcome, failed: String, place: Place, title: String) =
    if (result == Outcome.FAILED) tell(failed) else tell("Not confirmed by X", "Check on X") { reveal(place, title) }

@Composable
fun Cover(url: String, size: Dp, modifier: Modifier = Modifier) = with(LocalDensity.current) { Picture(url, (size * 2).roundToPx(), modifier.size(size), corner(size / 4)) }

/** One List, with what the reader can do about it at once: follow it, or pin one they already have. */
@Composable
fun ListRow(app: App, live: Live, data: JSONObject) {
    val id = data.optString("id")
    val name = data.optString("name")
    val roll = remember(id, live) { live.rolls[id] }
    remember(data) { roll.take(data.optLong("at"), data.optBoolean("following"), data.optBoolean("pinned")) }
    val own = data.owned(live)
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open list") { app.list(id) }.padding(start = 16.dp, end = 4.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(data.optString("cover"), 48.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
            val handle = data.optJSONObject("owner")?.optString("handle").orEmpty()
            val people = data.optString("members").replace(" Members", " people").replace(" members", " people").replace("1 Member", "1 person")
            Label(joined(if (own || handle.isEmpty()) "" else "By @$handle", people, if (data.optBoolean("private")) "Private" else ""), Modifier.padding(top = 1.dp), 13.5, colors.quiet, lines = 2)
        }
        if (own || roll.follows) Tap(Icons.Pin, if (roll.pinned) "Unpin $name" else "Pin $name", tint = if (roll.pinned) colors.accent else colors.quiet) { app.pinList(id, name, !roll.pinned) }
        else Pill("Follow", Modifier.padding(start = 10.dp, end = 12.dp).semantics { contentDescription = "Follow $name" }, quiet = true, height = 44.dp) { app.followList(id, name, true) }
    }
    Divider()
}

private fun JSONObject.owned(live: Live) = optJSONObject("owner")?.optString("id").orEmpty().let { it.isNotEmpty() && it == live.account.self?.id }

/** The Lists of one account. The reader's own page also suggests new ones, as X does. */
@Stable
class ListsScreen(private val handle: String, private val own: Boolean) : Screen {
    override val key = "lists:${handle.lowercase()}"
    override val place = Site.lists(handle)
    private var section: Section? = null
    private val pager = PagerState { 1 }
    private var read = -1

    override suspend fun top(app: App) { app.live?.let { section?.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    private fun section(app: App, live: Live) = section ?: (if (own) Section("Lists", place, NONE, WHY, action = "New list", art = Art.BANDS, head = { Head(app, live) }, groups = listOf(MINE, OTHERS, MORE),
        // A list followed here stays where it is until the page is read again.
        group = { row -> row.data?.takeIf { row.kind == "list" }?.let { if (it.owned(live)) MINE else if (it.optBoolean("following")) OTHERS else MORE } }) { app.open(ListForm(null)) }
        else Section("Lists", place, "@$handle hasn’t made any lists", "When they do, they’ll show up here.", art = Art.BANDS)).also { section = it }

    /** X suggests lists even to someone who has none, so the invitation stands above them. */
    @Composable
    private fun Head(app: App, live: Live) {
        val rows = live.feeds.follow(place.list).rows
        if (rows.isNotEmpty() && rows.none { it.kind == "list" && (it.data?.owned(live) == true || it.data?.optBoolean("following") == true) }) Blank(NONE, WHY, action = "New list", art = Art.BANDS) { app.open(ListForm(null)) }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // X does not add a List that was made or followed a moment ago to a page it has already read.
        val changes = live.rolls.changes
        val top = app.visits.top === this@ListsScreen
        LaunchedEffect(changes, top) {
            if (read < 0) read = changes
            if (own && top && read != changes) { delay(400); read = changes; live.reload(place) }
        }
        TopBar(app, "Lists", if (own) "" else "@$handle") {
            if (!own) return@TopBar
            Tap(Icons.Search, "Search lists") { app.open(SearchScreen(opened = 4)) }
            Tap(Icons.Plus, "New list") { app.open(ListForm(null)) }
        }
        Sections(app, live, pager) { listOf(section(app, live)) }
    }

    private companion object {
        const val MINE = "Yours"
        const val OTHERS = "You follow"
        const val MORE = "Worth a look"
        const val NONE = "Make a list"
        const val WHY = "A list is a small timeline of people you choose. It can be private."
    }
}

/** The Lists that other people put this account on. */
@Stable
class ListedScreen(handle: String) : Screen {
    override val key = "listed:${handle.lowercase()}"
    override val place = Site.listsOn(handle)
    private val section = Section("Lists", place, "You’re not on any lists", "When someone puts you on a public list, it shows up here.", art = Art.BANDS)
    private val pager = PagerState { 1 }
    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Lists you’re on")
        Sections(app, live, pager) { listOf(section) }
    }
}

/** The Lists X suggests. */
@Stable
class MoreListsScreen : Screen {
    override val key = "lists more"
    override val place = Site.moreLists
    private val section = Section("Lists", place, "Nothing to suggest yet", "Follow more people, and X will find lists for you.", art = Art.BANDS)
    private val pager = PagerState { 1 }
    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Worth a look")
        Sections(app, live, pager) { listOf(section) }
    }
}

/** The reader's own Lists, with a mark at those that [person] is on. A tap changes it at once. */
@Stable
class EnlistScreen(private val person: Author) : Screen {
    override val key = "enlist:${person.id}"
    override val place = Site.listing(person.id)
    override val bare = true
    override val rises = true
    private val scroll = LazyListState()
    private var read = -1

    override fun close(live: Live) = live.feeds.drop("member:${person.id}")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val info = remember(live) { live.feeds.info("member:${person.id}") }
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        val changes = live.rolls.changes
        val top = app.visits.top === this@EnlistScreen
        LaunchedEffect(changes, top) {
            if (read < 0) read = changes
            if (top && read != changes) { read = changes; live.web.again(place) }
        }
        TopBar(app, "@${person.handle} in your lists", close = true)
        val lists = remember(info.value) { info.value?.optJSONArray("lists").items { it } }
        when {
            info.value != null -> LazyColumn(Modifier.fillMaxSize(), scroll, WindowInsets.navigationBars.asPaddingValues()) {
                item("new") { Line("New list", glyph = Icons.Plus) { app.open(ListForm(null)) }; Divider() }
                if (lists.isEmpty()) item("none") { Blank("No lists yet", "Make one, and you can put @${person.handle} on it.", art = Art.BANDS) }
                items(lists, { it.optString("id") }) { list -> Mine(app, live, list) }
            }
            late -> Failed(app, place) { late = false; app.scope.launch { live.web.again(place) } }
            else -> Bones(people = 46.dp, square = true)
        }
    }

    @Composable
    private fun Mine(app: App, live: Live, list: JSONObject) {
        val id = list.optString("id")
        val name = list.optString("name")
        val on = live.rolls.members["$id/${person.id}"] ?: list.optBoolean("member")
        Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { app.enlist(id, name, person, it) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(list.optString("cover"), 46.dp)
            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(name, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Medium, 1)
                    if (list.optBoolean("private")) Icon(Icons.Lock, colors.quiet, Modifier.padding(start = 5.dp), 14.dp, "Private")
                }
                val count = list.optInt("count") + (if (on) 1 else 0) - (if (list.optBoolean("member")) 1 else 0)
                Label((if (count == 1) "1 person" else "$count people") + if (list.optBoolean("private")) " · Private" else "", size = 13, color = colors.quiet)
            }
            Tick(on)
        }
        Divider()
    }
}
