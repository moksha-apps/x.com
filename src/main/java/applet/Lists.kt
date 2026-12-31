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
import kotlinx.coroutines.flow.first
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
    private var said = 0L
    /** How many people are on it, in words, as far as a page of it or a row said so. */
    var people by mutableStateOf("")
        private set

    /** What X said at [at]. X keeps old answers and shows them again, so only the newest counts. Without a number the last one stays. */
    fun take(at: Long, follows: Boolean, pinned: Boolean? = null, people: String = ""): Roll {
        if (at < said) return this
        said = at
        this.follows = follows
        if (pinned != null) this.pinned = pinned
        if (people.isNotEmpty()) this.people = people
        return this
    }
}

/** What the reader did to Lists here. X's own pages keep old answers. */
@Stable
class Rolls {
    private val all = object : LinkedHashMap<String, Roll>(16, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Roll>) = size > 300
    }
    /** Counts the changes after which the reader's own Lists have to be read again. */
    var changes by mutableIntStateOf(0)
    /** The same for the communities the reader joined or left. */
    var joins by mutableIntStateOf(0)

    operator fun get(id: String) = all.getOrPut(id) { Roll() }

    /** Somebody else is signed in, who stands differently to every one of them. */
    fun forget() { all.clear(); changes++; joins++ }
}

fun App.followList(id: String, name: String, on: Boolean) = onSite(Site.list(id), name,
    if (on) "To follow this list, press Follow on this page." else "To stop following this list, press Following on this page.") { live?.let { it.rolls.changes++ } }

fun App.pinList(name: String, on: Boolean) {
    val self = live?.account?.self ?: return
    named(self.author) { handle -> onSite(Site.lists(handle), "Lists", "Look for “${name.points(40)}” in this list, then press the pin next to it to ${if (on) "pin" else "unpin"} it.") { live?.let { it.rolls.changes++ } } }
}

/** Puts [person] on one of the reader's Lists, or takes them off. X shows them all on one page. */
fun App.enlist(id: String, name: String, person: Author, on: Boolean) = onSite(Site.listing(person.id), "Lists",
    "Look for “${name.points(40)}” in this window. Press it to ${if (on) "add" else "take off"} @${person.handle}, then press Save.") { live?.let { it.rolls[id].changes++; it.rolls.changes++ } }

/** X's own form for a new List. */
fun App.newList() = onSite(Site.newList, "New list", "Name your list here, then press Next. The applet shows it once X has made it.") { live?.let { it.rolls.changes++ } }

@Composable
fun Cover(url: String, size: Dp, modifier: Modifier = Modifier) = with(LocalDensity.current) { Picture(url, (size * 2).roundToPx(), modifier.size(size), corner(size / 4)) }

/** The shapes of a few Lists. */
@Composable
fun CoverBones(modifier: Modifier = Modifier, stood: Boolean = false) = Bones(modifier, 8, false, 48.dp, square = true, gap = 11.dp, stood = stood)

/** One List, with what the reader can do about it at once: follow it, or pin one they already have. */
@Composable
fun ListRow(app: App, live: Live, data: JSONObject, plain: Boolean = false) {
    val id = data.optString("id")
    val name = data.optString("name")
    val roll = remember(id, live) { live.rolls[id] }
    val people = data.optString("members").replace(" Members", " people").replace(" members", " people").replace("1 Member", "1 person")
    remember(data) { roll.take(data.optLong("at"), data.optBoolean("following"), data.optBoolean("pinned"), people) }
    val own = data.owned(live)
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open list") { app.list(id) }.padding(start = 16.dp, end = 4.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(data.optString("cover"), 48.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
            val handle = data.optJSONObject("owner")?.optString("handle").orEmpty()
            Label(joined(if (own || handle.isEmpty()) "" else "By @$handle", people, if (data.optBoolean("private")) "Private" else ""), Modifier.padding(top = 1.dp), 13.5, colors.quiet, lines = 2)
        }
        if (plain) Spacer(Modifier.width(12.dp))
        else if (own || roll.follows) Tap(Icons.Pin, if (roll.pinned) "Unpin $name" else "Pin $name", tint = if (roll.pinned) colors.accent else colors.quiet) { app.pinList(name, !roll.pinned) }
        else Pill("Follow", Modifier.padding(start = 10.dp, end = 12.dp).semantics { contentDescription = "Follow $name" }, quiet = true, height = 44.dp) { app.followList(id, name, true) }
    }
    Divider()
}

private fun JSONObject.owned(live: Live) = optJSONObject("owner")?.optString("id").orEmpty().let { it.isNotEmpty() && it == live.account.self?.id }

/** The Lists of one account. The reader's own page also suggests new ones, as X does. */
@Stable
class ListsScreen(private val handle: String, private val own: Boolean, private val id: String) : Screen {
    override val key = "lists:${handle.lowercase()}"
    override val place = Site.lists(handle)
    // The bar says nothing about anybody, so it stands at once. The rows wait behind it.
    override fun personal(feeds: Feeds?) = false
    private var section: Section? = null
    private val pager = PagerState { 1 }
    private var read = -1

    override suspend fun top(app: App) { app.live?.let { section?.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    private fun section(app: App, live: Live) = section ?: (if (own) Section("Lists", place, NONE, WHY, action = "New list", art = Art.BANDS, head = { Head(app, live) }, covers = true, groups = listOf(MINE, OTHERS, MORE),
        // A list followed here stays where it is until the page is read again.
        group = { row -> row.data?.takeIf { row.kind == "list" }?.let { if (it.owned(live)) MINE else if (it.optBoolean("following")) OTHERS else MORE } }) { app.newList() }
        else Section("Lists", place, "@$handle hasn’t made any lists", "When they do, they’ll show up here.", art = Art.BANDS, covers = true)).also { section = it }

    /** X suggests lists even to someone who has none, so the invitation stands above them. */
    @Composable
    private fun Head(app: App, live: Live) {
        val rows = live.feeds.follow(place.list).rows
        if (rows.isNotEmpty() && rows.none { it.kind == "list" && (it.data?.owned(live) == true || it.data?.optBoolean("following") == true) }) Blank(NONE, WHY, action = "New list", art = Art.BANDS) { app.newList() }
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
            if (!own || live.feeds.clash(id, handle)) return@TopBar
            Tap(Icons.Search, "Search lists") { app.open(SearchScreen(opened = 4)) }
            Tap(Icons.Plus, "New list") { app.newList() }
        }
        // The bar answers the tap, over the shapes of the rows. Lists that were read before are made in the next frame, which is
        // the last one before the page moves. Others wait until it stands, so neither takes frames from the other.
        var settled by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (live.feeds.follow(place.list).rows.isEmpty()) { snapshotFlow { app.visits.still }.first { it }; section(app, live).stood = true }
            withFrameNanos { settled = true }
        }
        if (settled) Theirs(app, live, id, handle, place) { Veil(Modifier.fillMaxSize(), { CoverBones() }) { Column(Modifier.fillMaxSize()) { Sections(app, live, pager) { listOf(section(app, live)) } } } }
        else CoverBones(Modifier.weight(1f))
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
class ListedScreen(private val handle: String, private val id: String) : Screen {
    override val key = "listed:${handle.lowercase()}"
    override val place = Site.listsOn(handle)
    // The bar says nothing about anybody, so it stands at once. The rows wait behind it.
    override fun personal(feeds: Feeds?) = false
    private val section = Section("Lists", place, "You’re not on any lists", "When someone puts you on a public list, it shows up here.", art = Art.BANDS, covers = true)
    private val pager = PagerState { 1 }
    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Lists you’re on")
        Theirs(app, live, id, handle, place) { Veil(Modifier.fillMaxSize(), { CoverBones() }) { Column(Modifier.fillMaxSize()) { Sections(app, live, pager) { listOf(section) } } } }
    }
}

/** The Lists X suggests. */
@Stable
class MoreListsScreen : Screen {
    override val key = "lists more"
    override val place = Site.moreLists
    // The bar says nothing about anybody, so it stands at once. The rows wait behind it.
    override fun personal(feeds: Feeds?) = false
    private val section = Section("Lists", place, "Nothing to suggest yet", "Follow more people, and X will find lists for you.", art = Art.BANDS, covers = true)
    private val pager = PagerState { 1 }
    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Worth a look")
        Veil(Modifier.weight(1f), { CoverBones() }) { Column(Modifier.fillMaxSize()) { Sections(app, live, pager) { listOf(section) } } }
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
        Overdue(app, info.value == null && !late, 15_000) { late = true }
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
                item("new") { Line("New list", glyph = Icons.Plus) { app.newList() }; Divider() }
                if (lists.isEmpty()) item("none") { Blank("No lists yet", "Make one, and you can put @${person.handle} on it.", art = Art.BANDS) }
                items(lists, { it.optString("id") }, { "list" }) { list -> Mine(app, live, list) }
            }
            late -> Failed(app, place) { late = false; app.scope.launch { live.web.again(place) } }
            else -> Bones(people = 46.dp, square = true, gap = 12.dp)
        }
    }

    @Composable
    private fun Mine(app: App, live: Live, list: JSONObject) {
        val id = list.optString("id")
        val name = list.optString("name")
        val on = list.optBoolean("member")
        Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { app.enlist(id, name, person, it) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(list.optString("cover"), 46.dp)
            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(name, Modifier.weight(1f, false), 15, colors.strong, FontWeight.Medium, 1)
                    if (list.optBoolean("private")) Icon(Icons.Lock, colors.quiet, Modifier.padding(start = 5.dp), 14.dp, "Private")
                }
                val count = list.optInt("count")
                Label((if (count == 1) "1 person" else "$count people") + if (list.optBoolean("private")) " · Private" else "", size = 13, color = colors.quiet)
            }
            Tick(on)
        }
        Divider()
    }
}
