package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import kotlin.math.roundToInt

private val BannerHeight = 165.dp

/** What X says about one community. */
@Immutable
class Community(json: JSONObject) {
    val id: String = json.optString("id")
    val name: String = json.optString("name")
    val text: String = json.optString("text")
    val cover: String = json.optString("cover")
    val members = json.optLong("members")
    val faces = json.optJSONArray("faces")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty()
    val adult = json.optBoolean("adult")
    val created = json.optLong("created")
    val owner: String = json.optString("owner")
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
class CommunityScreen(private val id: String) : Screen {
    override val key = "community:$id"
    override val tall = true
    private val fold = Fold()
    private var link: FoldScroll? = null
    private var sections = emptyList<Section>()
    private val pager = PagerState { 4 }
    override val place get() = sections.getOrNull(pager.settledPage)?.place ?: Site.community(id)

    override suspend fun top(app: App) { fold.shift = 0f; app.live?.let { sections[pager.currentPage].top(app, it) } }

    override fun close(live: Live) {
        for (section in sections) live.feeds.forget(section.place.list)
        live.feeds.drop(key)
    }

    private fun sections(link: FoldScroll): List<Section> {
        val (empty, detail) = "No posts yet" to "Posts in this Community will show up here."
        val about = LazyListState()
        return listOf(
            Section("Top", Site.community(id), empty, detail, pictures = true, link = link),
            Section("Latest", Site.community(id, "/latest", "community:latest"), empty, detail, pictures = true, link = link),
            Section("Media", Site.community(id, "/media", "community:media"), "No photos or videos yet", "They will show up here once someone posts one.", grid = true, link = link),
            Section("About", Site.community(id), "", scroll = about, link = link, draw = { app, live, padding -> About(app, live, about, padding) }))
    }

    @Composable
    private fun known(live: Live): Community? {
        val info = remember(live, live.account.self?.id) { live.feeds.info(key) }
        return remember(info.value) { info.value?.let(::Community) }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val link = link ?: FoldScroll(fold, app.bars).also { link = it }
        if (sections.isEmpty()) sections = sections(link)
        val about = known(live)
        val roll = remember(live) { live.rolls[id] }
        remember(about) { about?.let { roll.take(it.at, it.member, it.pinned) } }
        // A list can only be further down while the header is out of sight.
        LaunchedEffect(Unit) {
            snapshotFlow { fold.shift < fold.range }.collect { open -> if (open) sections.forEachIndexed { index, section -> if (index != pager.currentPage) section.scroll.requestScrollToItem(0) } }
        }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val drag = Modifier.nestedScroll(link).scrollable(rememberScrollableState { by -> -sections[pager.currentPage].scroll.dispatchRawDelta(-by) }, Orientation.Vertical)
        Layout({
            Column(Modifier.background(colors.page)) { Sections(app, live, pager) { sections } }
            Header(app, about, roll, drag)
            Strip(app, about, roll, status)
        }, Modifier.fillMaxSize().background(colors.page).clipToBounds()) { parts, limits ->
            val wide = Constraints.fixedWidth(limits.maxWidth)
            val header = parts[1].measure(wide)
            val strip = parts[2].measure(wide)
            fold.resize((header.height - strip.height).toFloat())
            val body = parts[0].measure(Constraints.fixed(limits.maxWidth, (limits.maxHeight - strip.height).coerceAtLeast(0)))
            layout(limits.maxWidth, limits.maxHeight) {
                val top = header.height - fold.shift.roundToInt()
                body.placeWithLayer(0, top)
                header.placeWithLayer(0, top - header.height)
                strip.place(0, 0)
            }
        }
    }

    @Composable
    private fun Header(app: App, about: Community?, roll: Roll, drag: Modifier) = Column(Modifier.fillMaxWidth().background(colors.page).then(if (fold.closed) Modifier.clearAndSetSemantics { } else Modifier).then(drag)) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(Modifier.fillMaxWidth().height(BannerHeight).background(colors.line)) {
            if (!about?.cover.isNullOrEmpty()) Picture(about.cover, width, Modifier.fillMaxSize(), back = colors.line)
            Spacer(Modifier.fillMaxWidth().height(100.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(.45f), Color.Transparent))))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 6.dp).heightIn(min = 116.dp)) {
            if (about == null) return@Column Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }) {
                for ((size, top) in listOf(.7f to 6.dp, .35f to 22.dp, .85f to 26.dp)) Spacer(Modifier.padding(top = top).fillMaxWidth(size).height(14.dp).background(colors.field, CircleShape))
            }
            Label(about.name, Modifier.semantics { heading() }, 24, colors.strong, FontWeight.ExtraBold, 3)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // X counts the reader in only when it is asked again.
                val count = about.members + (if (roll.follows) 1 else 0) - (if (about.member) 1 else 0)
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Show members", role = Role.Button) { app.open(CommunityPeople(about)) }, verticalAlignment = Alignment.CenterVertically) {
                    Faces(about.faces, 24.dp, Modifier.padding(end = 8.dp))
                    Label(members(count), size = 15, color = colors.quiet, lines = 1)
                }
                Joining(app, about, roll)
            }
            if (about.text.isNotEmpty()) Label(about.text, Modifier.padding(top = 2.dp, bottom = 8.dp), 15, colors.text, lines = 3)
        }
    }

    @Composable
    private fun Joining(app: App, about: Community, roll: Roll) = when {
        roll.follows -> Pill("Joined", quiet = true, height = 36.dp) {
            if (about.member && !about.leavable) app.reveal(Site.community(id), about.name)
            else app.ask("Leave ${about.name}?", "You’ll lose access to the Community and will no longer be able to participate, but your previous posts will still be visible.", "Leave") { app.joinCommunity(id, about.name, false) }
        }
        about.joinable || about.member -> Pill("Join", height = 36.dp) { app.show { Rules(app, about) } }
        // X takes the reader's answer to the moderators in its own form.
        about.asks -> Pill("Ask to join", height = 36.dp) { app.reveal(Site.community(id), about.name) }
        else -> Unit
    }

    /** X shows a community's rules before it lets anyone in. */
    @Composable
    private fun Rules(app: App, about: Community) {
        SheetTitle("Join ${about.name}?")
        Label("Your posts here and your membership are visible to anyone. By joining you agree to follow these rules.", Modifier.padding(horizontal = 16.dp), 15, colors.quiet)
        Column(Modifier.padding(top = 8.dp)) { about.rules.forEachIndexed { index, (name, text) -> Rule(index + 1, name, text) } }
        Pill("Agree and join", Modifier.fillMaxWidth().padding(16.dp), height = 46.dp, wide = true) { app.hide(); app.joinCommunity(id, about.name, true) }
    }

    @Composable
    private fun Strip(app: App, about: Community?, roll: Roll, status: Dp) = Box(Modifier.fillMaxWidth().height(status + BarHeight)) {
        val low = with(LocalDensity.current) { (BannerHeight - status - BarHeight).toPx() }
        val passed by remember(low) { derivedStateOf { fold.shift > low * 1.5f } }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = (fold.shift / low).coerceIn(0f, 1f) }.background(colors.line)) {
            if (!about?.cover.isNullOrEmpty()) Picture(about.cover, 24, Modifier.fillMaxSize(), back = colors.line)
            Spacer(Modifier.fillMaxSize().background(Color.Black.copy(.5f)))
        }
        Row(Modifier.fillMaxSize().padding(top = status, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Over(Icons.Back, "Back") { app.back() }
            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                androidx.compose.animation.AnimatedVisibility(passed, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) { Label(about?.name.orEmpty(), size = 17, color = Color.White, weight = FontWeight.Bold, lines = 1) }
            }
            if (about != null) Over(Icons.Search, "Search this Community") { app.open(CommunitySearch(within = id, name = about.name)) }
            Over(Icons.Share, "Share Community") { app.share(Site.community(id)) }
            if (about != null) Over(Icons.Dots, "More") { app.show { Menu(app, about, roll) } }
        }
    }

    @Composable
    private fun Menu(app: App, about: Community, roll: Roll) {
        val own = Site.community(id)
        if (roll.follows) SheetRow(if (roll.pinned) "Unpin from Home" else "Pin to Home", Icons.Pin) { app.hide(); app.pinCommunity(id, about.name, !roll.pinned) }
        SheetRow("Members", Icons.Person) { app.open(CommunityPeople(about)) }
        if (roll.follows) {
            SheetRow("Post, invite or set notifications on X", Icons.Globe) { app.reveal(own, about.name) }
        }
        SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.address(own)) }
        SheetRow("Report Community", Icons.Flag) { app.reveal(own, "Report Community") }
    }

    @Composable
    private fun About(app: App, live: Live, scroll: LazyListState, padding: PaddingValues) {
        val about = known(live)
        LazyColumn(Modifier.fillMaxSize().nestedScroll(link!!), scroll, padding) {
            if (about == null) return@LazyColumn item { Bones(count = 3, pictures = false) }
            item("facts") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Label("Community info", Modifier.semantics { heading() }, 20, colors.strong, FontWeight.ExtraBold)
                    if (about.text.isNotEmpty()) Label(about.text, Modifier.padding(top = 10.dp, bottom = 6.dp), 15, colors.text)
                    Fact(Icons.Person, "Only members can post.")
                    Fact(Icons.Globe, "All Communities are publicly visible.")
                    if (!about.open) Fact(Icons.Lock, "People have to ask before they can join.")
                    if (about.adult) Fact(Icons.Flag, "It may show adult content.")
                    if (about.created > 0) Fact(Icons.Calendar, "Created ${date("MMMMdyyyy", about.created)}" + if (about.owner.isEmpty()) "" else " by @${about.owner}", if (about.owner.isEmpty()) null else ({ app.person(about.owner) }))
                    for (tag in about.tags) Fact(Icons.Search, "#${tag.removePrefix("#")}") { app.search("#${tag.removePrefix("#")}") }
                }
                Divider()
            }
            if (about.rules.isNotEmpty()) {
                item("rules") {
                    Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 4.dp)) {
                        Label("Rules", Modifier.semantics { heading() }, 20, colors.strong, FontWeight.ExtraBold)
                        Label("These are set and enforced by Community admins and are in addition to X’s rules.", Modifier.padding(top = 4.dp), 15, colors.quiet)
                    }
                }
                itemsIndexed(about.rules, { index, _ -> "rule $index" }) { index, (name, text) -> Rule(index + 1, name, text) }
            }
        }
    }
}

@Composable
private fun Fact(glyph: Glyph, text: String, open: (() -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open)), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, colors.quiet, size = 20.dp)
        Label(text, Modifier.padding(start = 12.dp), 15, colors.text)
    }

@Composable
private fun Rule(number: Int, name: String, text: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
    Box(Modifier.size(32.dp).background(colors.field, CircleShape), Alignment.Center) { Label("$number", size = 14, color = colors.strong, weight = FontWeight.Bold) }
    Column(Modifier.padding(start = 12.dp, top = 5.dp).weight(1f)) {
        Label(name, size = 15, color = colors.strong, weight = FontWeight.Bold)
        if (text.isNotEmpty()) Label(text, Modifier.padding(top = 2.dp), 14, colors.quiet)
    }
}

/** Who is in a community, and who looks after it. */
@Stable
class CommunityPeople(private val about: Community) : Screen {
    override val key = "community people:${about.id}"
    private val sections = listOf(
        Section("Members", Site.community(about.id, "/members", "community:members"), "Nobody to show", "X shows no members of this Community."),
        Section("Moderators", Site.community(about.id, "/moderators", "community:moderators"), "Nobody to show", "X shows no moderators of this Community."))
    private val pager = PagerState { sections.size }
    override val place get() = sections[pager.settledPage].place
    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }
    override fun close(live: Live) { for (section in sections) live.feeds.forget(section.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, about.name)
        Sections(app, live, pager) { sections }
    }
}
