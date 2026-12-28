package applet

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.util.Calendar
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import org.json.JSONObject

private val BannerHeight = 165.dp

/** The lists of a profile, with the last part of their address on X. */
private enum class Part(val label: String, val glyph: Glyph, val path: String, val list: String) {
    POSTS("Posts", Icons.Posts, "", "posts"),
    REPLIES("Replies", Icons.Reply, "/with_replies", "replies"),
    REPOSTS("Reposts", Icons.Repost, "/reposts", "reposts"),
    MEDIA("Media", Icons.Photo, "/media", "media")
}

/** What a profile's header says. [person] is null when X shows nobody at this name, and [state] then tells why. */
@Immutable
class Profile(json: JSONObject) {
    val state: String = json.optString("state")
    val person: Person? = if (json.has("author")) Read.person(json) else null
    val banner: String = json.optString("banner")
    val site: Span? = json.optJSONObject("site")?.let { Span(0, 0, "link", it.optString("to")) }
    val siteName: String = json.optJSONObject("site")?.optString("text").orEmpty()
    val place: String = json.optString("place")
    val work: String = json.optString("work")
    val born: String = json.optJSONObject("born")?.let(::birthday).orEmpty()
    val joined: Long = json.optLong("joined")
    val followers: Long = json.optLong("followers")
    val following: Long = json.optLong("following")
    val posts: Long = json.optLong("posts")

    /** People choose which parts of the date they show. */
    private fun birthday(json: JSONObject): String {
        val day = json.optInt("day")
        val month = json.optInt("month")
        val year = json.optInt("year")
        val at = Calendar.getInstance().apply { clear(); set(if (year > 0) year else 2000, (month - 1).coerceAtLeast(0), day.coerceAtLeast(1)) }.timeInMillis
        return when {
            month > 0 && day > 0 -> date(if (year > 0) "MMMMdyyyy" else "MMMMd", at)
            year > 0 -> date("yyyy", at)
            else -> ""
        }
    }
}

/** How far the header has gone up. 0 is open, and at [range] only the bar and the tabs are left. */
@Stable
class Fold {
    var shift by mutableFloatStateOf(0f)
    var range = 0f
        private set
    /** The buttons under the name are out of sight. */
    val closed by derivedStateOf { shift > 0f && shift > range * .88f }

    /** The header grows as its facts arrive. A closed one stays closed. */
    fun resize(to: Float) {
        if (to == range) return
        val closed = range > 0f && shift >= range
        range = to
        if (closed || shift > to) shift = to
    }
}

/** The header goes up before the list moves, and comes back once the list is at its top. */
class FoldScroll(private val fold: Fold, private val bars: Bars) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (available.y < 0f) move(available.y, source) else Offset.Zero
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0f) move(available.y, source) else Offset.Zero

    private fun move(by: Float, source: NestedScrollSource): Offset {
        val to = (fold.shift - by).coerceIn(0f, fold.range)
        val used = Offset(0f, fold.shift - to)
        if (used.y == 0f) return Offset.Zero
        fold.shift = to
        bars.onPostScroll(used, Offset.Zero, source)
        return used
    }
}

/** Anyone's profile, the reader's own too. */
@Stable
class ProfileScreen(private val handle: String) : Screen {
    private val name = handle.lowercase()
    override val key = "profile:$name"
    override val tall = true
    private val pager = PagerState { Part.entries.size }
    private val lists = Part.entries.associateWith { LazyListState() }
    private val fold = Fold()
    /** The reader chose to see the posts of someone they blocked. */
    private var unveiled by mutableStateOf(false)
    override val place get() = place(Part.entries[pager.settledPage])

    private fun place(part: Part) = Site.profile(handle, part.path, part.list)

    override fun close(live: Live) {
        for (part in Part.entries) live.feeds.forget("${part.list}:$name")
        live.feeds.drop("profile:$name")
        live.feeds.drop("known:$name")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val info = remember(live, live.account.self?.id) { live.feeds.info("profile:$name") }
        val profile = remember(info.value) { info.value?.let(::Profile) }
        val self = live.account.self
        val own = self?.handle.equals(handle, true)
        val author = profile?.person?.author ?: remember(live) { live.feeds.person(handle) } ?: self?.takeIf { own }
            ?.let { Author(it.id, it.name, it.handle, it.avatar, "", false, "", false, false) }
        val bond = author?.let { remember(it.id, live) { live.feeds.bond(it) } }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val link = remember(app) { FoldScroll(fold, app.bars) }
        val pull = remember(live) { Pull(scope) { live.reload(place) } }
        val gone = profile != null && profile.person == null
        val veiled = bond?.blocking == true && !unveiled
        val shut = author?.locked == true && !own && bond?.follows == false && profile != null
        val open = !gone && !veiled && !shut
        // A list can only be further down while the header is closed.
        LaunchedEffect(open) {
            snapshotFlow { fold.shift < fold.range }.collect { opened ->
                for (part in Part.entries) if (opened && !(open && part.ordinal == pager.currentPage)) lists.getValue(part).requestScrollToItem(0)
            }
        }
        val drag = Modifier.scrollable(rememberScrollableState { by -> if (open) -lists.getValue(Part.entries[pager.currentPage]).dispatchRawDelta(-by) else 0f }, Orientation.Vertical)
        Layout({
            Box(Modifier.background(colors.page)) {
                when {
                    gone -> if (profile?.state == "suspended") Message("Account suspended", "X suspends accounts which violate the X Rules.")
                        else Message("This account doesn’t exist", "Try searching for another.")
                    veiled -> Message("@$handle is blocked", "Are you sure you want to view these posts? Viewing posts won’t unblock @$handle.", "View posts") { unveiled = true }
                    shut -> Message("These posts are protected", "Only approved followers can see @$handle’s posts. To request access, tap Follow.")
                    else -> HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page -> List(app, live, Part.entries[page], profile, own) }
                }
            }
            Header(app, live, author, bond, profile, own, gone, drag)
            if (open) Tabs(scope, drag) else Spacer(Modifier)
            Strip(app, live, author, bond, profile, own, status)
        }, Modifier.fillMaxSize().nestedScroll(pull).nestedScroll(link)) { parts, limits ->
            val wide = Constraints.fixedWidth(limits.maxWidth)
            val header = parts[1].measure(wide)
            val tabs = parts[2].measure(wide)
            val strip = parts[3].measure(wide)
            fold.resize((header.height - strip.height).toFloat())
            val body = parts[0].measure(Constraints.fixed(limits.maxWidth, (limits.maxHeight - strip.height - tabs.height).coerceAtLeast(0)))
            layout(limits.maxWidth, limits.maxHeight) {
                val top = header.height - fold.shift.roundToInt()
                body.placeWithLayer(0, top + tabs.height)
                header.placeWithLayer(0, top - header.height)
                tabs.placeWithLayer(0, top)
                strip.place(0, 0)
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = status + 66.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }, Alignment.TopCenter) {
            val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
            if (pulled) Ring(Modifier.background(colors.page, CircleShape).padding(6.dp))
        }
    }

    @Composable
    private fun List(app: App, live: Live, part: Part, profile: Profile?, own: Boolean) {
        val place = remember(part) { place(part) }
        val listing = remember(live, live.account.self?.id) { live.feeds.follow(place.list) }
        val scroll = lists.getValue(part)
        val scope = rememberCoroutineScope()
        val padding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight)
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(listing.known) { late = false; if (!listing.known) { delay(20_000); late = true } }
        when {
            listing.rows.isNotEmpty() -> if (part == Part.MEDIA) Grid(app, live, listing, scroll, place, padding) else Timeline(app, live, listing, scroll, place, padding)
            listing.problem.isNotEmpty() || late && !listing.known -> Message("Something went wrong", "X did not answer in a way this app understands.", "Try again") { late = false; scope.launch { live.web.again(place) } }
            !listing.known -> Column(Modifier.verticalScroll(rememberScrollState())) { Bones() }
            own -> Message(if (part == Part.MEDIA) "No photos or videos yet" else "No ${part.label.lowercase()} yet", "When you ${if (part == Part.REPOSTS) "repost something" else if (part == Part.REPLIES) "reply to someone" else "post"}, it’ll show up here.")
            else -> Message("@$handle hasn’t ${when (part) { Part.POSTS -> "posted"; Part.REPLIES -> "replied"; Part.REPOSTS -> "reposted"; Part.MEDIA -> "posted media" }}", "When they do, it’ll show up here.")
        }
    }

    @Composable
    private fun Header(app: App, live: Live, author: Author?, bond: Bond?, profile: Profile?, own: Boolean, gone: Boolean, drag: Modifier) = Box(Modifier.fillMaxWidth().background(colors.page).then(if (fold.closed) Modifier.clearAndSetSemantics { } else Modifier).then(drag)) {
        val width = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(Modifier.fillMaxWidth().height(BannerHeight).background(colors.line)) {
            val banner = profile?.banner.orEmpty()
            if (banner.isNotEmpty()) Picture(banner, width, Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { app.picture(banner, "Header photo", 3f) }, label = "Header photo", back = colors.line)
            Spacer(Modifier.fillMaxWidth().height(100.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(.45f), Color.Transparent))))
        }
        val square = author?.square == true
        val ring = colors.page
        Box(Modifier.padding(start = 9.dp, top = 149.dp).size(88.dp).graphicsLayer {
            val scale = 1f - .35f * (fold.shift / (BannerHeight.toPx() * .5f)).coerceIn(0f, 1f)
            scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(.5f, 1f)
        }.background(ring, if (square) RoundedCornerShape(14.dp) else CircleShape), Alignment.Center) {
            if (author != null) Avatar(author.avatar, 80.dp, Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Image) { app.picture(author.avatar, "Profile photo", 1f) }.semantics { contentDescription = "Profile photo" }, square, 40.dp)
            else Spacer(Modifier.size(80.dp).background(colors.field, CircleShape))
        }
        Column(Modifier.fillMaxWidth().padding(top = BannerHeight, start = 12.dp, end = 12.dp)) {
            Row(Modifier.fillMaxWidth().height(73.dp).padding(top = 7.dp), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.Top) {
                if (own || gone || author == null) return@Row
                if (bond?.muting == true) Ringed(Icons.SoundOff, "Unmute @$handle", colors.danger) { app.mute(author, false) }
                if (bond?.blocking == true) FollowButton(app, live, author, place, height = 40.dp)
                else Ringed(Icons.Share, "Share profile") { app.share(Site.profile(handle)) }
            }
            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(author?.name ?: "@$handle", Modifier.weight(1f, false).semantics { heading() }, 22, colors.strong, FontWeight.ExtraBold, 2)
                if (author != null) Seals(author, 20.dp)
            }
            if (author != null && !gone) Row(Modifier.padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("@${author.handle}", Modifier.weight(1f, false), 15, colors.quiet, lines = 1)
                if (bond?.back == true) FollowsYou(Modifier.padding(start = 6.dp))
            }
            if (gone) return@Column Spacer(Modifier.height(4.dp))
            if (profile?.person == null) Waiting() else {
                Facts(app, live, profile, bond, own)
                if (profile.person.blocked) Label("@$handle blocked you. You can see their public posts, but not follow or message them.", Modifier.padding(top = 12.dp), 15, colors.quiet)
            }
            if (bond?.blocking == true) return@Column Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
                if (own) {
                    Pill("Share", Modifier.weight(1f), quiet = true, height = 40.dp, wide = true) { app.share(Site.profile(handle)) }
                    Pill("Edit profile", Modifier.weight(1f), quiet = true, height = 40.dp, wide = true) { app.editProfile() }
                } else if (author != null) {
                    Pill("Message", Modifier.weight(1f), quiet = true, height = 40.dp, wide = true) { app.message(author) }
                    if (profile?.person?.blocked != true) FollowButton(app, live, author, place, Modifier.weight(1f), 40.dp, wide = true)
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Facts(app: App, live: Live, profile: Profile, bond: Bond?, own: Boolean) {
        val person = profile.person ?: return
        if (person.bio.text.isNotEmpty()) Linked(person.bio, 15, 21f, Modifier.padding(top = 16.dp), open = app::link)
        FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(14.dp)) {
            val offered = live.feeds.info("profileHighlights").value?.optString("handle")
            if (offered == name && live.account.shown && bond?.blocking != true && !person.blocked &&
                (own || !person.author.locked || bond?.follows == true)) {
                Fact(Icons.Globe, "Highlights on X", colors.link, more = true) {
                    val owner = live.account.self?.id ?: return@Fact
                    live.account.scope.launch {
                        val available = live.actions.revision("selectTab", "highlights $name") == "1"
                        if (app.live !== live || app.visits.top !== this@ProfileScreen ||
                            !live.account.shown || live.account.self?.id != owner) return@launch
                        if (available) app.reveal(Site.profile(handle, "/highlights"), "@$handle · Highlights")
                        else app.tell("X no longer shows Highlights on this profile.")
                    }
                }
            }
            if (profile.work.isNotEmpty()) Fact(Icons.Work, profile.work)
            if (profile.place.isNotEmpty()) Fact(Icons.Location, profile.place)
            profile.site?.let { site -> Fact(Icons.Link, profile.siteName, colors.link, open = { app.link(site) }) }
            if (profile.born.isNotEmpty()) Fact(Icons.Balloon, "Born ${profile.born}")
            if (profile.joined > 0) Fact(Icons.Calendar, "Joined ${date("MMMMyyyy", profile.joined)}", more = true) { app.about(handle) }
        }
        // X counts the reader in only when it is asked again, so a follow made here is added until then.
        val extra = if (own || bond == null) 0 else (if (bond.follows) 1 else 0) - (if (person.follows == true) 1 else 0)
        FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(12.dp)) {
            Tally(profile.following, "Following") { app.relations(person.author, "following") }
            val followers = (profile.followers + extra).coerceAtLeast(0)
            Tally(followers, if (followers == 1L) "Follower" else "Followers") { app.relations(person.author, "followers") }
        }
        if (!own) Known(app, person.author)
    }

    /** Whom the reader knows among the followers. X adds it a moment later, so it opens softly. */
    @Composable
    private fun Known(app: App, author: Author) {
        val info = app.live?.feeds?.info("known:$name") ?: return
        val shown = remember { androidx.compose.animation.core.MutableTransitionState(info.value != null) }
        shown.targetState = info.value != null
        AnimatedVisibility(shown, enter = expandVertically(Motion.rise()) + fadeIn(Motion.rise()), exit = fadeOut()) {
            val value = info.value ?: return@AnimatedVisibility
            val faces = remember(value) { value.optJSONArray("faces")?.let { all -> kotlin.collections.List(all.length()) { all.optString(it) } }.orEmpty() }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { app.relations(author, "known") }, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy((-10).dp)) { for (face in faces) Avatar(face, 32.dp, Modifier.border(2.dp, colors.page, CircleShape).padding(2.dp)) }
                Label(value.optString("text"), Modifier.padding(start = 12.dp).weight(1f), 14, colors.quiet, lines = 2)
            }
        }
    }

    /** The shapes of the facts until they are known, about as high as most people's. */
    @Composable
    private fun Waiting() = Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }) {
        for ((width, top) in listOf(.7f to 20.dp, .85f to 21.dp, .4f to 21.dp, .5f to 21.dp))
            Spacer(Modifier.padding(top = top).fillMaxWidth(width).height(13.dp).background(colors.field, RoundedCornerShape(4.dp)))
        Spacer(Modifier.height(9.dp))
    }

    /** What stays at the top: Back, and once the header is gone the name and the follow button over the darkened banner. */
    @Composable
    private fun Strip(app: App, live: Live, author: Author?, bond: Bond?, profile: Profile?, own: Boolean, status: Dp) {
        val low = with(LocalDensity.current) { (BannerHeight - status - BarHeight).toPx() }
        val named = with(LocalDensity.current) { (275.dp - status - BarHeight).toPx() }
        val passed by remember(named) { derivedStateOf { fold.shift > named } }
        Box(Modifier.fillMaxWidth().height(status + BarHeight)) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (fold.shift / low).coerceIn(0f, 1f) }.background(colors.line)) {
                // A few pixels stretched wide are as good as a blur, and cost nothing.
                if (!profile?.banner.isNullOrEmpty()) Picture(profile!!.banner, 24, Modifier.fillMaxSize(), back = colors.line)
                Spacer(Modifier.fillMaxSize().background(Color.Black.copy(.5f)))
            }
            Row(Modifier.fillMaxSize().padding(top = status, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Over(Icons.Back, "Back") { app.back() }
                Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    androidx.compose.animation.AnimatedVisibility(passed, enter = fadeIn(Motion.quick()) + slideInVertically(Motion.quick()) { it / 2 }, exit = fadeOut(Motion.quick()) + slideOutVertically(Motion.quick()) { it / 2 }) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) { Label(author?.name ?: "@$handle", Modifier.weight(1f, false), 17, Color.White, FontWeight.Bold, 1) }
                            if (profile?.person != null) Label("${short(profile.posts)} ${if (profile.posts == 1L) "post" else "posts"}", size = 13, color = Color.White.copy(.85f), lines = 1)
                        }
                    }
                }
                if (author != null && profile?.person != null) Over(Icons.Search, "Search @${author.handle}’s posts") { app.open(SearchScreen(start = "from:${author.handle} ")) }
                if (author != null && profile?.person != null) Over(Icons.Dots, "More") { app.show { PersonSheet(app, author, bond, own) } }
                AnimatedVisibility(fold.closed && !own && author != null && bond?.follows == false && !bond.requested && !bond.blocking && profile?.person?.blocked == false, enter = fadeIn(Motion.quick()) + expandHorizontally(Motion.quick()), exit = fadeOut(Motion.quick()) + shrinkHorizontally(Motion.quick())) {
                    Pill("Follow", Modifier.padding(start = 4.dp), fill = Color.White, ink = Color.Black, height = 38.dp) { author?.let { app.follow(it, place) } }
                }
            }
        }
    }

    /** Only the open tab shows its name. */
    @Composable
    private fun Tabs(scope: CoroutineScope, drag: Modifier) {
        val edge = colors.divider
        val mark = colors.strong
        Row(Modifier.fillMaxWidth().height(TabsHeight).background(colors.page).then(drag).drawBehind {
            drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f))
            val width = size.width / Part.entries.size
            drawRect(mark, Offset((pager.currentPage + pager.currentPageOffsetFraction) * width, size.height - 2.dp.toPx()), Size(width, 2.dp.toPx()))
        }.selectableGroup()) {
            for (part in Part.entries) {
                val chosen = pager.currentPage == part.ordinal
                Row(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) {
                    scope.launch { if (chosen) lists.getValue(part).animateScrollToItem(0) else pager.turn(part.ordinal) }
                }.semantics { selected = chosen; contentDescription = part.label }, Arrangement.Center, Alignment.CenterVertically) {
                    Icon(part.glyph, if (chosen) colors.strong else colors.quiet, size = 21.dp)
                    if (chosen) Label(part.label, Modifier.padding(start = 7.dp).clearAndSetSemantics { }, 15, colors.strong, FontWeight.Bold, 1)
                }
            }
        }
    }
}

/** A picture or video of a post, by its place in the post. */
private class Shot(val post: Post, val index: Int, val media: Media)

/** The pictures alone, three in a row. */
@Composable
fun Grid(app: App, live: Live, listing: Listing, scroll: LazyListState, place: Place, padding: PaddingValues) {
    val rows = remember(listing.rows) { listing.rows.mapNotNull { it.post }.flatMap { post -> post.media.mapIndexed { index, media -> Shot(post, index, media) } }.chunked(3) }
    val count by rememberUpdatedState(rows.size)
    Ahead(app, live, listing, place) { count - scroll.firstVisibleItemIndex < 10 }
    val width = with(LocalDensity.current) { (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp / 3).roundToPx() }
    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
        items(rows, { "${it[0].post.id} ${it[0].index}" }, { "shots" }) { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), Arrangement.spacedBy(2.dp)) {
                // A wide picture is cut to a square, so it is loaded wider than it shows.
                for (shot in row) Square(app, shot, width * 3 / 2)
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        foot(app, live, listing, place)
    }
}

@Composable
private fun RowScope.Square(app: App, shot: Shot, width: Int) {
    val film = shot.media.type != "photo"
    val spot = remember { Spot() }
    val hidden = shot.post.sensitive
    val name = if (hidden) "Sensitive content" else shot.media.alt.ifEmpty { if (film) "Video" else "Photo" }
    Box(Modifier.weight(1f).aspectRatio(1f).spot(spot).clickable(onClickLabel = "Open") { if (film || hidden) app.post(shot.post) else app.media(shot.post, shot.index, spot.bounds) }.semantics { contentDescription = name }) {
        if (hidden) Box(Modifier.fillMaxSize().background(colors.field), Alignment.Center) { Label("Sensitive content", size = 13, color = colors.quiet) }
        else Picture(shot.media.image, width, Modifier.fillMaxSize())
        if (film && shot.media.type == "gif") Tag("GIF", Modifier.align(Alignment.BottomStart).padding(5.dp))
        else if (film) Tag(length(shot.media.ms), Modifier.align(Alignment.BottomStart).padding(5.dp))
    }
}

/** A round button that floats over a picture, or in other colours over text. */
@Composable
fun Over(glyph: Glyph, label: String, modifier: Modifier = Modifier, fill: Color = Color.Black.copy(.5f), ink: Color = Color.White, action: () -> Unit) =
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = action), Alignment.Center) {
        Box(Modifier.size(38.dp).background(fill, CircleShape), Alignment.Center) { Icon(glyph, ink, size = 20.dp, label = label) }
    }

@Composable
private fun Ringed(glyph: Glyph, label: String, tint: Color = colors.strong, action: () -> Unit) =
    Box(Modifier.size(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = action), Alignment.Center) {
        Box(Modifier.size(40.dp).border(1.dp, if (tint == colors.danger) tint else colors.line, CircleShape), Alignment.Center) { Icon(glyph, tint, size = 19.dp, label = label) }
    }

@Composable
fun FollowsYou(modifier: Modifier = Modifier) =
    Label("Follows you", modifier.background(colors.field, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp), 12, colors.quiet, lines = 1)

@Composable
private fun Fact(glyph: Glyph, text: String, tint: Color = colors.quiet, more: Boolean = false, open: (() -> Unit)? = null) =
    Row(Modifier.heightIn(min = 32.dp).then(if (open == null) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = open)), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, tint, size = 16.dp)
        Label(text, Modifier.padding(start = 3.dp).weight(1f, false), 15, tint, lines = 1)
        if (more) Icon(Icons.Right, tint, size = 16.dp)
    }

@Composable
private fun Tally(count: Long, word: String, open: () -> Unit) =
    Row(Modifier.heightIn(min = 40.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = open), verticalAlignment = Alignment.CenterVertically) {
        Label(short(count), size = 15, color = colors.strong, weight = FontWeight.Bold)
        Label(" $word", size = 15, color = colors.quiet)
    }
