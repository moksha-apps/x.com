package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** What X says about one community. */
@Immutable
class Community(json: JSONObject) {
    val id: String = json.optString("id")
    val name: String = json.optString("name")
    val text: String = json.optString("text")
    val cover: String = json.optString("cover")
    val members = json.optLong("members")
    val adult = json.optBoolean("adult")
    val created = json.optLong("created")
    val owner: Author? = json.optJSONObject("owner")?.let(Read::author)
    val member = json.optBoolean("member")
    /** X lets the reader in at once. Otherwise they have to ask, or cannot. */
    val joinable = json.optBoolean("joinable")
    val asks = json.optBoolean("asks")
    val open = json.optBoolean("open")
    val leavable = json.optBoolean("leavable")
    val pinned = json.optBoolean("pinned")
    val at = json.optLong("at")
    val rules = json.optJSONArray("rules").items { it.optString("name") to it.optString("text") }
    val tags = json.optJSONArray("tags")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty()
}

/** One community: its posts, pictures and rules. */
@Stable
class CommunityScreen(private val id: String, private var join: Boolean = false) : Screen {
    override val key = "community:$id"
    private val fold = Fold()
    private var sections = emptyList<Section>()
    private val pager = PagerState { 4 }
    private val own = Site.community(id)
    override val place get() = sections.getOrNull(pager.settledPage)?.place ?: own

    override suspend fun top(app: App) { fold.shift = 0f; app.live?.let { sections.getOrNull(pager.currentPage)?.top(app, it) } }

    override fun close(live: Live) {
        for (section in sections) live.feeds.forget(section.place.list)
        live.feeds.drop(key)
    }

    private fun sections(app: App): List<Section> {
        val link = fold.link(app.bars)
        val (empty, detail) = "No posts yet" to "What its members post shows up here."
        val about = LazyListState()
        return listOf(
            Section("Top", own, empty, detail, pictures = true, link = link),
            Section("Latest", Site.community(id, "/latest", "community:latest"), empty, detail, pictures = true, link = link),
            Section("Media", Site.community(id, "/media", "community:media"), "No photos or videos yet", "They show up here once someone posts one.", grid = true, link = link),
            Section("About", own, "", scroll = about, link = link, draw = { app, live, padding -> About(app, live, about, padding) }))
    }

    @Composable
    private fun known(live: Live): Community? {
        val info = remember(live, live.account.self?.id) { live.feeds.info(key) }
        return remember(info.value) { info.value?.let(::Community) }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        if (sections.isEmpty()) sections = sections(app)
        val about = known(live)
        val roll = remember(live) { live.rolls[id] }
        remember(about) { about?.let { roll.take(it.at, it.member, it.pinned) } }
        LaunchedEffect(about != null) { if (join && about != null) { join = false; if (!roll.follows) enter(app, about) } }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, about?.name ?: "Community") {
                if (about != null) {
                    Tap(Icons.Search, "Search this community") { app.open(CommunitySearch(within = id, name = about.name)) }
                    Tap(Icons.More, "Community options") { app.show { Menu(app, about, roll) } }
                }
            }
            Folding(app, fold, pager, { sections }, { Header(app, about, roll) }) { Sections(app, live, pager) { sections } }
        }
        // X names who sees a post only in its own form, so a post for these members is finished there.
        if (about != null && roll.follows && pager.targetPage != 3) Fab(app, Icons.Edit, "Post in ${about.name}") { app.reveal(own, "Post in ${about.name}") }
    }

    @Composable
    private fun Header(app: App, about: Community?, roll: Roll) = Column(Modifier.fillMaxWidth().background(colors.page)) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(Modifier.fillMaxWidth().height(110.dp).background(colors.bones)) {
            if (!about?.cover.isNullOrEmpty()) Picture(about.cover, width, Modifier.fillMaxSize(), back = colors.bones)
        }
        if (about == null) return@Column Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).clearAndSetSemantics { contentDescription = "Loading" }) {
            for ((size, top) in listOf(.5f to 10.dp, .7f to 18.dp)) Spacer(Modifier.padding(top = top).fillMaxWidth(size).height(12.dp).background(colors.bones, corner(4.dp)))
            Spacer(Modifier.height(12.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(about.name, Modifier.semantics { heading() }, 22, colors.strong, FontWeight.Bold, 3, height = 30f)
                // X counts the reader in only when it is asked again.
                val count = about.members + (if (roll.follows) 1 else 0) - (if (about.member) 1 else 0)
                Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClickLabel = "Show its people") { app.open(CommunityPeople(about)) }, Alignment.CenterStart) {
                    Label(joined(members(count), if (about.open) "Anyone can join" else "People ask to join"), size = 14, color = colors.quiet)
                }
            }
            if (!roll.follows) {
                if (about.joinable || about.member) Pill("Join", height = 44.dp) { enter(app, about) }
                // X takes the reader's answer to the moderators in its own form.
                else if (about.asks) Pill("Ask to join", height = 44.dp) { app.reveal(own, about.name) }
            }
        }
    }

    private fun enter(app: App, about: Community) {
        if (about.asks) return app.reveal(own, about.name)
        if (!about.joinable && !about.member) return
        app.show {
            SheetTitle("Join ${about.name}?")
            val rules = about.rules.size
            Label("Your posts there are public." + if (rules == 0) "" else " By joining you agree to its ${if (rules == 1) "rule" else "$rules rules"}.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 15, colors.text)
            Wide("Join", Modifier.padding(horizontal = 16.dp)) { app.hide(); app.joinCommunity(id, about.name, true) }
            if (rules > 0) Box(Modifier.fillMaxWidth(), Alignment.Center) { Say("Read the rules") { app.hide(); app.scope.launch { pager.turn(3) } } }
        }
    }

    @Composable
    private fun Menu(app: App, about: Community, roll: Roll) {
        SheetTitle(about.name)
        if (roll.follows) {
            SheetRow(if (roll.pinned) "Unpin from Home" else "Pin to Home", Icons.Pin) { app.hide(); app.pinCommunity(id, about.name, !roll.pinned) }
            SheetRow("Notifications", Icons.Bell, detail = "On X’s own page") { app.reveal(own, "Notifications") }
        }
        SheetRow("Share", Icons.Share) { app.hide(); app.share(own) }
        if (roll.follows) SheetRow("Leave", Icons.SignOut, colors.danger) {
            if (about.member && !about.leavable) app.reveal(own, about.name)
            else app.ask("Leave ${about.name}?", "You can’t post there any more. What you already posted stays.", "Leave") {
                app.joinCommunity(id, about.name, false) { if (app.visits.top === this@CommunityScreen) app.back() }
            }
        }
        SheetRow("Report", Icons.Flag, colors.danger) { app.reveal(own, "Report community") }
    }

    @Composable
    private fun About(app: App, live: Live, scroll: LazyListState, padding: PaddingValues) {
        val about = known(live)
        LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
            if (about == null) return@LazyColumn item { Bones(count = 3, pictures = false) }
            item("facts") {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    if (about.text.isNotEmpty()) Label(about.text, Modifier.padding(bottom = 4.dp), 16, colors.text, height = 25f)
                    Label("Everyone can read it. Only members can post." + if (about.adult) " It may show adult content." else "", size = 13.5, color = colors.quiet)
                    if (about.created > 0) Label("Started ${date("MMMMyyyy", about.created)}", Modifier.padding(top = 2.dp), 13.5, colors.quiet)
                }
                if (about.tags.isNotEmpty()) Chips(Modifier.padding(bottom = 8.dp)) { for (tag in about.tags) "#${tag.removePrefix("#")}".let { Chip(it, false) { app.search(it) } } }
            }
            if (about.rules.isNotEmpty()) {
                item("rules") { Eyebrow("Rules") }
                itemsIndexed(about.rules, { index, _ -> "rule $index" }) { index, (name, text) -> Rule(index + 1, name, text) }
            }
            about.owner?.let { item("owner") { Eyebrow("Run by"); PersonLine(it) { app.person(it.handle) }; Divider() } }
        }
    }
}

@Composable
private fun Rule(number: Int, name: String, text: String) = Column {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp)) {
        Label("$number", Modifier.widthIn(min = 14.dp), 18, colors.accent, FontWeight.Bold, height = 22f)
        Column(Modifier.weight(1f)) {
            Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium, height = 22f)
            if (text.isNotEmpty()) Label(text, Modifier.padding(top = 2.dp), 13.5, colors.quiet)
        }
    }
    Divider()
}

/** Who is in a community, and who looks after it. */
@Stable
class CommunityPeople(private val about: Community) : Screen {
    override val key = "community people:${about.id}"
    private val sections = listOf(
        Section("Members", Site.community(about.id, "/members", "community:members"), "Nobody to show", "X shows no members of this community.", people = true),
        Section("Moderators", Site.community(about.id, "/moderators", "community:moderators"), "Nobody to show", "X shows no moderators of this community.", people = true))
    private val pager = PagerState { sections.size }
    override val place get() = sections[pager.settledPage].place
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }
    override fun close(live: Live) { for (section in sections) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, about.name)
        Sections(app, live, pager) { sections }
    }
}
