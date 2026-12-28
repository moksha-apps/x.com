package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
    override val tall = true
    private val scroll = LazyListState()

    override suspend fun top(app: App) {
        app.bars.show()
        if (scroll.firstVisibleItemIndex > 8) scroll.scrollToItem(8)
        scroll.animateScrollToItem(0)
    }

    override fun close(live: Live) {
        live.feeds.forget(place.list)
        live.feeds.drop("list:$id")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val info = remember(live) { live.feeds.info("list:$id") }
        val about = remember(info.value) { info.value?.let(::Roster) }
        val listing = remember(live, live.account.self?.id) { live.feeds.follow(place.list) }
        val roll = remember(live) { live.rolls[id] }
        remember(about) { about?.let { roll.take(it.at, it.follows) } }
        val own = about?.owner?.id == live.account.self?.id && about != null
        val scope = rememberCoroutineScope()
        val pull = remember(live) { Pull(scope) { live.reload(place) } }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        var late by remember { mutableStateOf(false) }
        val top = app.visits.top === this
        LaunchedEffect(listing.known, late, top) { if (listing.known) late = false else if (!late && top) { delay(20_000); late = true } }
        LaunchedEffect(roll.changes, top) {
            if (read < 0 && !made) read = roll.changes
            if (top && read != roll.changes) { delay(400); read = roll.changes; app.scope.launch { live.reload(place) } }
        }
        LaunchedEffect(Unit) { app.bars.over(scroll) }
        Ahead(app, live, listing, place) { listing.rows.size - scroll.firstVisibleItemIndex < 20 }
        AutoPlay(app, scroll) { key -> listing.rows.find { it.key == key }?.post }
        // The name moves into the bar once it has left the page.
        val passed by remember { derivedStateOf { scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > height } }
        Box(Modifier.fillMaxSize().nestedScroll(pull)) {
            LazyColumn(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }, scroll, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight)) {
                item("about", "about") { About(app, about, roll, own) }
                when {
                    listing.rows.isNotEmpty() -> { posts(app, live, listing, listing.rows, place); foot(app, live, listing, place) }
                    listing.problem.isNotEmpty() || late && !listing.known -> item("problem") { Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { late = false; scope.launch { live.reload(place) } } }
                    !listing.known -> item("bones") { Bones() }
                    else -> item("empty") { Blank("Waiting for posts", "Posts from people in this List will show up here.", action = if (own) "Add people" else "") { app.open(RosterScreen(id, about?.name.orEmpty())) } }
                }
            }
            val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
            if (pulled) Ring(Modifier.align(Alignment.TopCenter).padding(top = status + 66.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }.background(colors.page, CircleShape).padding(6.dp))
            Strip(app, about, own, passed, status)
        }
    }

    private var height by mutableIntStateOf(400)
    private var read = -1

    @Composable
    private fun Strip(app: App, about: Roster?, own: Boolean, passed: Boolean, status: androidx.compose.ui.unit.Dp) = Box(Modifier.fillMaxWidth().height(status + BarHeight)) {
        AnimatedVisibility(passed, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
            Box(Modifier.fillMaxSize().background(colors.line)) {
                if (!about?.cover.isNullOrEmpty()) Picture(about.cover, 24, Modifier.fillMaxSize(), back = colors.line)
                Spacer(Modifier.fillMaxSize().background(Color.Black.copy(.5f)))
            }
        }
        Row(Modifier.fillMaxSize().padding(top = status, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Over(Icons.Back, "Back") { app.back() }
            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                androidx.compose.animation.AnimatedVisibility(passed, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) { Label(about?.name.orEmpty(), size = 17, color = Color.White, weight = FontWeight.Bold, lines = 1) }
            }
            if (about?.shareable == true) Over(Icons.Share, "Share List") { app.share(place) }
            if (about != null) Over(Icons.Dots, "More") { app.show { Menu(app, about, own) } }
        }
    }

    @Composable
    private fun Menu(app: App, about: Roster, own: Boolean) {
        val roll = app.live?.rolls?.get(id) ?: return
        if (own || roll.follows) SheetRow(if (roll.pinned) "Unpin from Home" else "Pin to Home", Icons.Pin) { app.hide(); app.pinList(id, about.name, !roll.pinned) }
        if (own) {
            SheetRow("Edit List", Icons.Edit) { app.open(ListForm(about)) }
            SheetRow("Manage members", Icons.PersonAdd) { app.open(RosterScreen(id, about.name)) }
        } else if (about.owner != null) {
            SheetRow("Open @${about.owner.handle}", Icons.Person) { app.person(about.owner.handle) }
            SheetRow("Report List", Icons.Flag) { app.reveal(place, "Report List") }
        }
        if (about.shareable) SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(place)) }
    }

    @Composable
    private fun About(app: App, about: Roster?, roll: Roll, own: Boolean) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(Modifier.fillMaxWidth().aspectRatio(2.78f).background(colors.line)) {
            if (!about?.cover.isNullOrEmpty()) Picture(about.cover, width, Modifier.fillMaxSize(), back = colors.line)
            Spacer(Modifier.fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(.35f), Color.Transparent))))
        }
        Column(Modifier.fillMaxWidth().onSizeChanged { height = it.height + 100 }.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 12.dp).heightIn(min = 170.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (about == null) return@Column Bars()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(about.name, Modifier.weight(1f, false).semantics { heading() }, 22, colors.strong, FontWeight.ExtraBold, 3, TextAlign.Center)
                if (about.hidden) Icon(Icons.Lock, colors.strong, Modifier.padding(start = 6.dp), 18.dp, "Private List")
            }
            if (about.text.isNotEmpty()) Label(about.text, Modifier.padding(top = 6.dp), 15, colors.text, align = TextAlign.Center)
            if (about.owner != null) Row(Modifier.padding(top = 2.dp).heightIn(min = 44.dp).clip(CircleShape).clickable(onClickLabel = "Open profile") { app.person(about.owner.handle) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(about.owner.avatar, 22.dp, square = about.owner.square)
                Label(about.owner.name, Modifier.padding(start = 5.dp).weight(1f, false), 15, colors.strong, FontWeight.Bold, 1)
                Seals(about.owner)
                Label(" @${about.owner.handle}", size = 15, color = colors.quiet, lines = 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val extra = if (own) 0 else (if (roll.follows) 1 else 0) - (if (about.follows) 1 else 0)
                Count(about.members, if (about.members == 1L) "Member" else "Members") { app.open(RosterPeople(about, 0)) }
                val followers = (about.followers + extra).coerceAtLeast(0)
                Count(followers, if (followers == 1L) "Follower" else "Followers") { app.open(RosterPeople(about, 1)) }
            }
            if (own) Pill("Edit List", quiet = true, height = 36.dp) { app.open(ListForm(about)) }
            else Pill(if (roll.follows) "Following" else "Follow", quiet = roll.follows, height = 36.dp) {
                if (roll.follows) app.ask("Unfollow this List?", "It leaves Your Lists, and its tab leaves Home if you pinned it.", "Unfollow") { app.followList(id, about.name, false) }
                else app.followList(id, about.name, true)
            }
        }
        Divider()
    }

    @Composable
    private fun Bars() {
        for ((width, top) in listOf(.5f to 6.dp, .8f to 16.dp, .6f to 16.dp, .4f to 16.dp)) Spacer(Modifier.padding(top = top).fillMaxWidth(width).height(14.dp).background(colors.field, CircleShape))
    }

    @Composable
    private fun Count(count: Long, word: String, open: () -> Unit) = Row(Modifier.heightIn(min = 44.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = open).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(short(count), size = 15, color = colors.strong, weight = FontWeight.Bold)
        Label(" $word", size = 15, color = colors.quiet)
    }
}

/** Who is on a List and who follows it. */
@Stable
class RosterPeople(private val about: Roster, opened: Int) : Screen {
    override val key = "list people:${about.id}"
    private val sections = listOf(
        Section("Members", Site.list(about.id, "/members", "members"), "No one’s here yet", "When people are added to this List, you’ll see them here."),
        Section("Followers", Site.list(about.id, "/subscribers", "subscribers"), "This List has no followers yet", "When someone follows it, they’ll show up here."))
    private val pager = PagerState(opened) { sections.size }
    override val place get() = sections[pager.settledPage].place
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }
    override fun close(live: Live) { for (section in sections) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, about.name) { if (about.owner?.id == live.account.self?.id) Tap(Icons.PersonAdd, "Manage members") { app.open(RosterScreen(about.id, about.name)) } }
        Sections(app, live, pager) { sections }
    }
}

/** The people on the reader's own List, whom X suggests for it, and a search for anyone else. */
@Stable
class RosterScreen(private val id: String, private val name: String) : Screen {
    override val key = "roster:$id"
    private val sections = listOf(
        Section("Members", Site.list(id, "/members", "members"), "No one’s here yet", "Search for people, or look at the suggestions."),
        Section("Suggested", Site.list(id, "/members/suggested", "suggested"), "Nobody to suggest yet", "Search for the people you want on this List."))
    private val pager = PagerState { sections.size }
    private var typed by mutableStateOf("")
    private var found by mutableStateOf<Section?>(null)
    private var read = -1
    override val place get() = (found ?: sections[pager.settledPage]).place

    override suspend fun top(app: App) { app.live?.let { (found ?: sections[pager.currentPage]).top(app, it) } }
    override fun back() = typed.isNotEmpty().also { typed = "" }
    override fun close(live: Live) { for (section in sections + listOfNotNull(found)) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        LaunchedEffect(typed) {
            val words = typed.trim()
            if (words.isNotEmpty()) delay(500)
            if (words == found?.label.orEmpty()) return@LaunchedEffect
            val old = found
            found = if (words.isEmpty()) null else Section(words, Site.search(words, "user", "people"), "No results for “$words”", "Try another name.")
            old?.let { live.feeds.forget(it.place.list) }
        }
        TopBar(app, "Manage members")
        Field(typed, "Search people", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), WORDS_MAX) { typed = it }
        val on = remember(live) { live.feeds.follow(sections[0].place.list) }
        val roll = remember(live) { live.rolls[id] }
        // A person removed on this very tab stays, so they can be put back.
        LaunchedEffect(pager.settledPage, found == null) {
            if (read < 0) read = roll.changes
            if (pager.settledPage == 0 && found == null && read != roll.changes) { read = roll.changes; app.scope.launch { live.reload(sections[0].place) } }
        }
        val held = remember(on.rows) { on.rows.mapNotNullTo(HashSet()) { it.person?.author?.id } }
        CompositionLocalProvider(LocalEnd provides { person ->
            val member = live.rolls.members["$id/${person.id}"] ?: (person.id in held)
            Pill(if (member) "Remove" else "Add", Modifier.padding(start = 12.dp), quiet = member, height = 32.dp) { app.enlist(id, name, person, !member) }
        }) {
            val search = found
            if (search == null) Sections(app, live, pager) { sections }
            else key(search.label) { Sections(app, live, remember { PagerState { 1 } }) { listOf(search) } }
        }
    }
}
