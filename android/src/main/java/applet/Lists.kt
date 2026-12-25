package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
fun Cover(url: String, size: Dp, modifier: Modifier = Modifier) = with(LocalDensity.current) { Picture(url, (size * 2).roundToPx(), modifier.size(size), RoundedCornerShape(size / 4)) }

/** One List, with what the reader can do about it at once: follow it, or pin one they already have. */
@Composable
fun ListRow(app: App, live: Live, data: JSONObject) {
    val id = data.optString("id")
    val name = data.optString("name")
    val roll = remember(id, live) { live.rolls[id] }
    remember(data) { roll.take(data.optLong("at"), data.optBoolean("following"), data.optBoolean("pinned")) }
    val own = data.optJSONObject("owner")?.optString("id").orEmpty() == live.account.self?.id
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open List") { app.list(id) }) {
        val faces = remember(data) { data.optJSONArray("faces")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty() }
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(data.optString("cover"), 48.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
                    if (data.optBoolean("private")) Icon(Icons.Lock, colors.strong, Modifier.padding(start = 4.dp), 15.dp, "Private")
                    val members = data.optString("members")
                    if (members.isNotEmpty()) Label(" · $members", size = 15, color = colors.quiet, lines = 1)
                }
                val followers = data.optString("followers")
                val owner = data.optJSONObject("owner")
                if (followers.isNotEmpty()) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Faces(faces, 18.dp, Modifier.padding(end = 6.dp))
                    Label(followers, size = 14, color = colors.quiet, lines = 2)
                } else if (owner != null) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(owner.optString("avatar"), 18.dp, Modifier.padding(end = 6.dp))
                    Label("${owner.optString("name")} @${owner.optString("handle")}", size = 14, color = colors.quiet, lines = 1)
                }
            }
            if (own || roll.follows) Tap(Icons.Pin, if (roll.pinned) "Unpin $name" else "Pin $name", tint = if (roll.pinned) colors.accent else colors.quiet, size = 20.dp) { app.pinList(id, name, !roll.pinned) }
            else Box(Modifier.size(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { app.followList(id, name, true) }, Alignment.Center) {
                Box(Modifier.size(22.dp).background(colors.follow, CircleShape), Alignment.Center) { Icon(Icons.Plus, colors.onFollow, size = 15.dp, label = "Follow $name") }
            }
        }
        Divider()
    }
}

/** The Lists of one account. The reader's own page also suggests new ones, as X does. */
@Stable
class ListsScreen(private val handle: String, private val own: Boolean) : Screen {
    override val key = "lists:${handle.lowercase()}"
    override val place = Site.lists(handle)
    private val section = if (own) Section("Lists", place, "You haven’t created or followed any Lists", "When you do, they’ll show up here.")
        else Section("Lists", place, "@$handle hasn’t created any Lists", "When they do, they’ll show up here.")
    private val pager = PagerState { 1 }
    private var read = -1

    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize()) {
        // X does not add a List that was made or followed a moment ago to a page it has already read.
        val changes = live.rolls.changes
        val top = app.visits.top === this@ListsScreen
        LaunchedEffect(changes, top) {
            if (read < 0) read = changes
            if (own && top && read != changes) { delay(400); read = changes; live.reload(place) }
        }
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
            if (own) Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Back") { app.back() }
                SearchBox("", Modifier.padding(horizontal = 4.dp).weight(1f), "Search for Lists") { app.open(SearchScreen(opened = 4)) }
                Tap(Icons.Dots, "More") { app.show { SheetRow("Lists you’re on", Icons.Lists) { app.open(ListedScreen(handle)) } } }
            } else TopBar(app, "Lists by @$handle")
            Sections(app, live, pager) { listOf(section) }
        }
        if (own) Fab(app, Icons.Plus, "Create a List") { app.open(ListForm(null)) }
    }
}

/** The Lists that other people put this account on. */
@Stable
class ListedScreen(handle: String) : Screen {
    override val key = "listed:${handle.lowercase()}"
    override val place = Site.listsOn(handle)
    private val section = Section("Lists", place, "You haven’t been added to any Lists yet", "When someone adds you to a List, it’ll show up here.")
    private val pager = PagerState { 1 }
    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "Lists you’re on")
        Sections(app, live, pager) { listOf(section) }
    }
}

/** The Lists X suggests. */
@Stable
class MoreListsScreen : Screen {
    override val key = "lists more"
    override val place = Site.moreLists
    private val section = Section("Lists", place, "Nothing to suggest yet", "Follow more accounts, and X will find Lists for you.")
    private val pager = PagerState { 1 }
    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "Suggested Lists")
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
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        val info = remember(live) { live.feeds.info("member:${person.id}") }
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        val changes = live.rolls.changes
        val top = app.visits.top === this@EnlistScreen
        LaunchedEffect(changes, top) {
            if (read < 0) read = changes
            if (top && read != changes) { read = changes; live.web.again(place) }
        }
        TopBar(app, "Add/remove @${person.handle}")
        Divider()
        val lists = remember(info.value) { info.value?.optJSONArray("lists").items { it } }
        when {
            info.value != null -> LazyColumn(Modifier.fillMaxSize(), scroll, WindowInsets.navigationBars.asPaddingValues()) {
                item("new") {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { app.open(ListForm(null)) }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Plus, colors.link, size = 20.dp)
                        Label("Create a List", Modifier.padding(start = 12.dp), 16, colors.link)
                    }
                    Divider()
                }
                if (lists.isEmpty()) item("none") { Blank("You haven’t created any Lists yet", "Create one, and you can put @${person.handle} on it.") }
                items(lists, { it.optString("id") }) { list -> Mine(app, live, list) }
            }
            late -> Blank("Something went wrong", "X did not show your Lists.", action = "Try again") { late = false; app.scope.launch { live.web.again(place) } }
            else -> Box(Modifier.fillMaxWidth().padding(top = 40.dp), Alignment.Center) { Ring() }
        }
    }

    @Composable
    private fun Mine(app: App, live: Live, list: JSONObject) {
        val id = list.optString("id")
        val name = list.optString("name")
        val on = live.rolls.members["$id/${person.id}"] ?: list.optBoolean("member")
        Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { app.enlist(id, name, person, it) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(list.optString("cover"), 48.dp)
            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1)
                    if (list.optBoolean("private")) Icon(Icons.Lock, colors.strong, Modifier.padding(start = 4.dp), 15.dp, "Private")
                }
                val count = list.optInt("count") + (if (on) 1 else 0) - (if (list.optBoolean("member")) 1 else 0)
                Label(if (count == 1) "1 member" else "$count members", size = 15, color = colors.quiet)
            }
            Tick(on)
        }
        Divider()
    }
}
