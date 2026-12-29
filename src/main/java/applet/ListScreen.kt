package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** What X says about one List. */
@Immutable
class Roster(json: JSONObject) {
    val id: String = json.optString("id")
    val name: String = json.optString("name")
    val text: String = json.optString("text")
    val cover: String = json.optString("cover")
    val hidden = json.optBoolean("private")
    val shareable = !hidden && json.optBoolean("shareable")
    val members = json.optLong("members")
    val followers = json.optLong("followers")
    val follows = json.optBoolean("following")
    val at = json.optLong("at")
    val owner: Author? = json.optJSONObject("owner")?.let(Read::author)
}

/** The posts of the people on one List, below what the List is. */
@Stable
class ListScreen(private val id: String, private val made: Boolean = false) : Screen {
    override val key = "list:$id"
    override val place = Site.list(id)
    private val fold = Fold()
    private val pager = PagerState { 1 }
    private var section: Section? = null
    private var about by mutableStateOf<Roster?>(null)
    private var read = -1

    override suspend fun top(app: App) { fold.shift = 0f; app.live?.let { section?.top(app, it) } }

    override fun close(live: Live) {
        live.feeds.forget(place.list)
        live.feeds.drop(key)
    }

    private fun section(app: App, own: Boolean) = Section("Posts", place, "No posts yet", if (own) "What the people on this list post shows up here." else "What its people post shows up here.",
        action = if (own) "Add people" else "", scroll = section?.scroll ?: LazyListState(), link = fold.link(app.bars)) { app.open(RosterScreen(id, about?.name.orEmpty(), about?.members ?: 0)) }.also { section = it }

    @Composable
    override fun Draw(app: App, live: Live) {
        val info = remember(live) { live.feeds.info(key) }
        // While X's page is away, what it said last still stands.
        val about = remember(info.value) { info.value?.let(::Roster) ?: about }
        LaunchedEffect(about) { this@ListScreen.about = about }
        val roll = remember(live) { live.rolls[id] }
        remember(about) { about?.let { roll.take(it.at, it.follows) } }
        val own = about?.owner != null && about.owner.id == live.account.self?.id
        val top = app.visits.top === this
        LaunchedEffect(roll.changes, top) {
            if (read < 0 && !made) read = roll.changes
            if (top && read != roll.changes) { delay(400); read = roll.changes; app.scope.launch { live.reload(place) } }
        }
        val sections = remember(own) { listOf(section(app, own)) }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, about?.name ?: "List", about?.owner?.let { "@${it.handle}" }.orEmpty()) {
                if (about?.shareable == true) Tap(Icons.Share, "Share") { app.share(place) }
                if (about != null) Tap(Icons.More, "List options") { app.show { Menu(app, about, roll, own) } }
            }
            Folding(app, fold, pager, { sections }, { Header(app, about, roll, own) }) { Sections(app, live, pager) { sections } }
        }
    }

    @Composable
    private fun Menu(app: App, about: Roster, roll: Roll, own: Boolean) {
        SheetTitle(about.name)
        if (own || roll.follows) SheetRow(if (roll.pinned) "Unpin from Home" else "Pin to Home", Icons.Pin) { app.hide(); app.pinList(id, about.name, !roll.pinned) }
        SheetRow("People on it", Icons.Person) { app.open(people(about, own)) }
        if (own) SheetRow("Edit", Icons.Edit) { app.open(ListForm(about)) }
        if (about.shareable) SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(place)) }
        // X deletes a list from its form, which is where the question is asked.
        if (own) SheetRow("Delete list", Icons.Trash, colors.danger) { app.open(ListForm(about, deleting = true)) }
        else if (about.owner != null) {
            SheetRow("Open @${about.owner.handle}", Icons.Forward) { app.person(about.owner.handle) }
            SheetRow("Report list", Icons.Flag, colors.danger) { app.reveal(place, "Report list") }
        }
    }

    private fun people(about: Roster, own: Boolean) = if (own) RosterScreen(id, about.name, about.members) else RosterPeople(about, 0)

    @Composable
    private fun Header(app: App, about: Roster?, roll: Roll, own: Boolean) = Column(Modifier.fillMaxWidth().background(colors.page)) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(Modifier.fillMaxWidth().height(120.dp).background(colors.bones)) {
            if (!about?.cover.isNullOrEmpty()) Picture(about.cover, width, Modifier.fillMaxSize(), back = colors.bones)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (about == null) return@Column Waiting()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(about.name, Modifier.weight(1f, false).semantics { heading() }, 22, colors.strong, FontWeight.Bold, 3, height = 30f)
                if (about.hidden) Icon(Icons.Lock, colors.quiet, Modifier.padding(start = 6.dp), 18.dp, "Private")
            }
            if (about.text.isNotEmpty()) Label(about.text, Modifier.padding(top = 4.dp), 15, colors.text)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                val extra = if (own) 0 else (if (roll.follows) 1 else 0) - (if (about.follows) 1 else 0)
                FlowRow(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) {
                    Tally(about.members, if (about.members == 1L) "person" else "people") { app.open(people(about, own)) }
                    val followers = (about.followers + extra).coerceAtLeast(0)
                    if (!about.hidden) Tally(followers, if (followers == 1L) "follower" else "followers") { app.open(RosterPeople(about, 1)) }
                }
                if (own) Pill("Edit list", quiet = true, height = 44.dp) { app.open(ListForm(about)) }
                else Pill(if (roll.follows) "Following" else "Follow", quiet = roll.follows, height = 44.dp) {
                    if (roll.follows) app.ask("Unfollow this list?", "It leaves your lists, and its tab leaves Home if you pinned it.", "Unfollow") { app.followList(id, about.name, false) }
                    else app.followList(id, about.name, true)
                }
            }
        }
        Divider()
    }

    @Composable
    private fun Waiting() = Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }) {
        for ((width, top) in listOf(.4f to 8.dp, .8f to 14.dp, .3f to 24.dp)) Spacer(Modifier.padding(top = top).fillMaxWidth(width).height(12.dp).background(colors.bones, corner(4.dp)))
        Spacer(Modifier.height(16.dp))
    }
}

/** Who is on someone's List and who follows it. */
@Stable
class RosterPeople(private val about: Roster, opened: Int) : Screen {
    override val key = "list people:${about.id}"
    private val sections = listOf(
        Section("People", Site.list(about.id, "/members", "members"), "Nobody’s on it yet", "The people on this list show up here.", people = true),
        Section("Followers", Site.list(about.id, "/subscribers", "subscribers"), "Nobody follows it yet", "Whoever follows this list shows up here.", people = true))
    private val pager = PagerState(opened) { sections.size }
    override val place get() = sections[pager.settledPage].place
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }
    override fun close(live: Live) { for (section in sections) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, about.name)
        Sections(app, live, pager) { sections }
    }
}

/** The people on the reader's own List, whom X suggests for it, and a search for anyone else. A List that was just [made] starts with the suggestions. */
@Stable
class RosterScreen(private val id: String, private val name: String, private val members: Long = 0, private val made: Boolean = false) : Screen {
    override val key = "roster:$id"
    private val on = Section("People", Site.list(id, "/members", "members"), "Nobody’s on it yet", "Search for people, or look at the suggestions.", people = true)
    private val offered = Section("Suggested", Site.list(id, "/members/suggested", "suggested"), "Nobody to suggest yet", "Search for the people you want on this list.", people = true, art = Art.FLOWER,
        head = if (made) {{ Eyebrow("Suggested") }} else null)
    private val sections = if (made) listOf(offered) else listOf(on, offered)
    private val pager = PagerState { sections.size }
    private var typed by mutableStateOf("")
    private var found by mutableStateOf<Section?>(null)
    private var read = -1
    override val rises = made
    override val place get() = (found ?: sections[pager.settledPage]).place

    override suspend fun top(app: App) { app.live?.let { (found ?: sections[pager.currentPage]).top(app, it) } }
    override fun back() = typed.isNotEmpty().also { typed = "" }
    override fun close(live: Live) { for (section in listOfNotNull(on, offered, found)) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        LaunchedEffect(typed) {
            val words = typed.trim()
            if (words.isNotEmpty()) delay(500)
            if (words == found?.label.orEmpty()) return@LaunchedEffect
            val old = found
            found = if (words.isEmpty()) null else Section(words, Site.search(words, "user", "people"), "Nobody called “$words”", "Try another name.", people = true, art = Art.FLOWER)
            old?.let { live.feeds.forget(it.place.list) }
        }
        TopBar(app, if (made) "Add people" else name, close = made) { if (made) SaveButton("Done", false, true) { typed = ""; app.back() } }
        SearchField(typed, "Search people", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), WORDS_MAX) { typed = it }
        val listing = remember(live) { live.feeds.follow(on.place.list) }
        val roll = remember(live) { live.rolls[id] }
        val showing = found == null && sections[pager.settledPage] === on
        // A person removed on this very tab stays, so they can be put back.
        LaunchedEffect(showing) {
            if (read < 0) read = roll.changes
            if (showing && read != roll.changes) { read = roll.changes; app.scope.launch { live.reload(on.place) } }
        }
        val held = remember(listing.rows) { listing.rows.mapNotNullTo(HashSet()) { it.person?.author?.id } }
        val count = live.rolls.members.entries.sumOf { (both, now) -> if (!both.startsWith("$id/")) 0L else (if (now) 1L else 0L) - (if (both.substringAfter('/') in held) 1L else 0L) }
        val total = if (listing.known && !listing.more) held.size + count else members + count
        CompositionLocalProvider(LocalEnd provides { person ->
            val member = live.rolls.members["$id/${person.id}"] ?: (person.id in held)
            val label = if (!member) "Add" else if (showing) "Remove" else "Added"
            Pill(label, Modifier.semantics { contentDescription = if (label == "Added") "${person.name}, added. Tap to remove" else "$label ${person.name}" }, quiet = member, height = 44.dp) { app.enlist(id, name, person, !member) }
        }) {
            val search = found
            if (search != null) key(search.label) { Sections(app, live, remember { PagerState { 1 } }) { listOf(search) } }
            else if (made) Sections(app, live, pager) { sections }
            else Sections(app, live, pager, names = listOf(if (total == 1L) "1 person" else if (total > 0) "${short(total)} people" else "People", offered.label)) { sections }
        }
    }
}
