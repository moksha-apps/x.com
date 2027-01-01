package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.util.Calendar
import kotlinx.coroutines.*
import org.json.JSONObject

private val BannerHeight = 118.dp
private val FaceSize = 76.dp

/** A short-lived preview never supplies relationship state or an action target. */
@Immutable
internal class ProfilePreview(val id: String, val banner: String, val bio: String, val at: Long)

/** Match the header layout while the account is unverified, without drawing any part of a real profile. */
@Composable
internal fun WaitingProfile() = Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading profile" }) {
    Box(Modifier.fillMaxWidth().height(BannerHeight).background(colors.bones))
    Box(Modifier.padding(start = 16.dp).height(50.dp)) {
        Spacer(Modifier.offset(y = (-34).dp).requiredSize(FaceSize).background(colors.bones, CircleShape)
            .border(4.dp, colors.page, CircleShape))
    }
    Spacer(Modifier.padding(start = 16.dp, top = 12.dp).fillMaxWidth(.48f).height(22.dp).background(colors.bones, corner(4.dp)))
    Spacer(Modifier.padding(start = 16.dp, top = 8.dp).fillMaxWidth(.32f).height(14.dp).background(colors.bones, corner(4.dp)))
}

/** The lists of a profile, with the last part of their address on X. */
private enum class Part(val label: String, val path: String, val list: String) {
    POSTS("Posts", "", "posts"),
    AFFILIATES("Affiliates", "/affiliates", "affiliates"),
    REPLIES("Replies", "/with_replies", "replies"),
    MEDIA("Media", "/media", "media"),
    HIGHLIGHTS("Highlights", "", "posts"),
    REPOSTS("Reposts", "/reposts", "reposts")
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
    /** X can answer with little more than a name first. A number it has not sent is below zero, and is not zero. */
    val followers = json.count("followers")
    val following = json.count("following")
    val posts = json.count("posts")
    val whole = followers >= 0 && following >= 0 && posts >= 0

    private fun JSONObject.count(name: String) = if (isNull(name)) -1L else optLong(name)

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

/** Anyone's profile, the reader's own too. [start] is where on screen the face was that opened it. With an [id] it is that person's or nobody's. */
@Stable
class ProfileScreen(private val handle: String, private val start: Rect? = null, private val id: String = "", opened: String = "") : Screen {
    private val name = handle.lowercase()
    override val key = "profile:$name"
    /** Only a page X shows to anybody stays in sight. Who was blocked or muted, and the reader's own page, are the account's. */
    override fun personal(feeds: Feeds?) = feeds?.own(name, id) != false || feeds?.owner(name)?.clear != true
    private val made = HashMap<Part, Section>()
    private var parts by mutableStateOf(listOf(Part.POSTS, Part.REPLIES, Part.MEDIA, Part.REPOSTS))
    private val pager = PagerState(parts.indexOfFirst { it.path == opened }.coerceAtLeast(0)) { parts.size }

    internal fun showPart(path: String) {
        val at = parts.indexOfFirst { it.path == path }
        if (at >= 0) pager.requestScrollToPage(at)
    }
    private val fold = Fold()
    /** Where the face belongs in this page, which fills the screen once it has come in. */
    private var home: Rect? = null
    private var page: LayoutCoordinates? = null
    /** The ID of somebody they blocked whose posts the reader chose to see. Whoever has the handle next is asked about anew. */
    private var unveiled by mutableStateOf("")
    /** The rest of the header has been waited for long enough. */
    private var late by mutableStateOf(false)
    private var trying by mutableStateOf(false)
    override val place get() = place(parts[pager.settledPage.coerceAtMost(parts.lastIndex)])

    private fun place(part: Part) = Site.profile(handle, part.path, part.list)

    override fun close(live: Live) {
        for (part in Part.entries) live.feeds.forget("${part.list}:$name")
        live.feeds.closeProfile(name)
        live.feeds.drop("known:$name")
    }

    private fun section(app: App, live: Live, part: Part, own: Boolean) = made.getOrPut(part) {
        val link = fold.link(app.bars)
        val at = "@$handle"
        when (part) {
            Part.POSTS -> Section(part.label, place(part), if (own) "You haven’t posted yet" else "$at hasn’t posted", if (own) "The first one is the hardest." else "When they do, it’ll show up here.", link = link)
            Part.REPLIES -> Section(part.label, place(part), if (own) "No replies yet" else "$at hasn’t replied to anyone", if (own) "What you answer shows up here." else "When they do, it’ll show up here.", link = link)
            Part.MEDIA -> Section(part.label, place(part), "No photos or videos yet", if (own) "Those you post show up here." else "Those they post show up here.", grid = true, link = link)
            Part.REPOSTS -> Section(part.label, place(part), "No reposts yet", if (own) "What you repost shows up here." else "What they repost shows up here.", link = link)
            Part.AFFILIATES -> Section(part.label, place(part), "No affiliates yet", "Accounts that belong to $at show up here.", people = true, link = link)
            // X tells of these posts only on its own page.
            Part.HIGHLIGHTS -> Section(part.label, place(part), "", link = link, draw = { _, _, padding ->
                Message("Highlights are on X", if (own) "The posts you picked open on X’s own page." else "The posts $at picked open on X’s own page.", "Open highlights", padding) { highlights(app, live) }
            })
        }
    }

    /** Asks X again who has the handle, or goes to the one this person is known to have by now. */
    private fun retry(app: App, live: Live, scope: CoroutineScope) {
        val now = live.feeds.handle(id, handle)
        if (!now.equals(handle, true)) app.swap(this, ProfileScreen(now, id = id))
        else if (!trying) { trying = true; scope.launch { try { live.reload(place) } finally { trying = false } } }
    }

    /** X shows the tab only on some profiles, so it is looked for once more before it is opened. */
    private fun highlights(app: App, live: Live) {
        val owner = live.account.self?.id ?: return
        live.account.scope.launch {
            val available = live.actions.revision("selectTab", "highlights $name") == "1"
            if (app.live !== live || app.visits.top !== this@ProfileScreen || !live.account.still(owner)) return@launch
            if (available) app.reveal(Site.profile(handle, "/highlights"), "@$handle · Highlights")
            else app.tell("X no longer shows Highlights on this profile.")
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val scope = rememberCoroutineScope()
        val info = remember(live, live.account.self?.id) { live.feeds.info("profile:$name") }
        val read = remember(info.value) { info.value?.let(::Profile) }
        val self = live.account.self
        val own = live.feeds.own(handle, id)
        val other = live.feeds.clash(id, name)
        val author = if (other) null else remember(live, live.account.self?.id) { live.feeds }.owner(name)?.author ?: self?.takeIf { own }?.author
        // The handle can pass to somebody else, and what was read of the one before says nothing about them.
        val profile = read?.takeIf { it.person == null || it.person.author.id == author?.id }
        val bond = author?.let { remember(it.id, live) { live.feeds.bond(it) } }
        val offered = live.feeds.info("profileHighlights").value?.optString("handle") == name
        LaunchedEffect(author?.square, offered) {
            val next = Part.entries.filter { it != Part.AFFILIATES && it != Part.HIGHLIGHTS || it == Part.AFFILIATES && author?.square == true || it == Part.HIGHLIGHTS && offered }
            if (next != parts) {
                // A late Affiliates or Highlights tab must not move a reader from Media to Replies.
                val current = parts.getOrNull(pager.currentPage) ?: Part.POSTS
                parts = next
                pager.requestScrollToPage(next.indexOf(current).coerceAtLeast(0))
            }
        }
        val gone = !other && profile != null && profile.person == null
        val waits = !gone && !other && profile?.whole != true
        // A post can already identify a public profile. A name alone cannot.
        val identified = !other && !gone && id.isNotEmpty() && author?.id == id && bond?.clear == true && live.account.open
        val preview = if (identified && profile == null && !late && !info.failed) live.feeds.recentProfile(name, id) else null
        LaunchedEffect(waits) { if (!waits) late = false }
        Overdue(app, waits && !late && !trying, 20_000, live) { late = true }
        val head = @Composable {
            Header(app, live, author, bond, profile, own, identified, preview)
            if (waits) Rest(profile?.person != null || !preview?.bio.isNullOrEmpty(), (late || info.failed) && !trying) {
                late = false
                trying = true
                scope.launch { try { live.reload(place) } finally { trying = false } }
            }
        }
        Column(Modifier.fillMaxSize().onPlaced { page = it }.statusBarsPadding()) {
            TopBar(app, if (gone || other) "@$handle" else author?.name ?: "@$handle", if (profile == null || profile.posts < 0) "" else posts(profile.posts.toInt())) {
                if (author != null && (identified || profile?.person != null)) {
                    Tap(Icons.Search, "Search their posts") { app.open(SearchScreen(start = "from:${author.handle} ")) }
                    Tap(Icons.More, "Profile options", enabled = profile?.person != null) { app.show { PersonSheet(app, author, bond, own) } }
                }
            }
            Coming(!own && author != null && bond?.muting == true) {
                Box(Modifier.mine()) { Banner("You muted this account.", Icons.SoundOff, action = "Unmute") { author?.let { app.mute(it, false) } } }
            }
            val first = author?.name?.substringBefore(' ').orEmpty()
            val instead: (@Composable () -> Unit)? = when {
                other -> {{ Unsure(handle) { retry(app, live, scope) } }}
                gone && profile.state == "suspended" -> {{ Blank("X suspended this account", "Its posts can’t be opened.", art = Art.STILL) }}
                gone -> {{ Blank("No account called @$handle", "It may have been renamed, or never existed.", action = "Search instead", art = Art.STILL) { app.search(handle) } }}
                bond?.blocked == true && bond.blocking != true -> {{ Blank("This account blocked you", "You can see their public posts, but can’t reply or follow.", art = null) }}
                bond?.blocking == true && unveiled != bond.id -> {{ Blank("You blocked @$handle", "Tap Blocked to undo it. You can look at their posts without unblocking.", art = null, more = { Pill("Show posts", quiet = true, height = 46.dp) { unveiled = bond.id } }) }}
                bond?.shut == true && !own && bond.follows == false ->
                    if (bond.requested == true) {{ Blank("Waiting for $first", "You’ll get a notification if they say yes.", art = null) }}
                    else {{ Blank("Their posts are protected", "Only people they approve can see them.", art = null) }}
                own && profile?.person != null && profile.posts == 0L -> {{ Blank("You haven’t posted yet", "The first one is the hardest.", action = "Write a post") { app.compose() } }}
                else -> null
            }
            if (instead != null) {
                val pull = remember(live) { Pull(app, scope) { live.reload(place) } }
                Pulling(pull, Modifier.nestedScroll(pull).background(colors.page)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = NavHeight)) {
                        if (!gone && !other) Column { head() }
                        // All but an account that is gone is between the two of them, so each of these hides by itself too.
                        if (gone || other) instead() else Column(Modifier.mine()) { instead() }
                    }
                }
            } else {
                val sections = { parts.map { section(app, live, it, own) } }
                Folding(app, fold, pager, sections, { Column(Modifier.fillMaxWidth().background(colors.page)) { head() } }) { Sections(app, live, pager, sections = sections) }
            }
        }
    }

    @Composable
    private fun Header(app: App, live: Live, author: Author?, bond: Bond?, profile: Profile?, own: Boolean,
                       identified: Boolean, preview: ProfilePreview?) = Column(Modifier.fillMaxWidth().background(colors.page)) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val banner = profile?.banner ?: preview?.banner.orEmpty()
        Box(Modifier.fillMaxWidth().height(BannerHeight).background(colors.bones)) {
            if (banner.isNotEmpty()) {
                val touch = if (profile == null) Modifier.mine() else Modifier.clickable(onClickLabel = "Open") { app.picture(banner, "Header photo", 3f) }
                Picture(banner, width, Modifier.fillMaxSize().then(touch), label = "Header photo", back = colors.bones)
            }
        }
        // The face stands half in the banner, and the row is as high as what is left of it.
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp).heightIn(min = 50.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.align(Alignment.Top).layout { measurable, _ ->
                val size = (FaceSize + 8.dp).roundToPx()
                val face = measurable.measure(Constraints.fixed(size, size))
                layout(size, size - 34.dp.roundToPx()) { face.place(0, -34.dp.roundToPx()) }
            }.background(colors.page, corner(38.dp)).padding(4.dp)) { Face(app, author) }
            FlowRow(Modifier.mine().weight(1f).padding(start = 8.dp), Arrangement.spacedBy(8.dp, Alignment.End), itemVerticalAlignment = Alignment.CenterVertically) {
                if (author != null) Buttons(app, live, author, bond, profile, own, identified)
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(author?.name ?: "@$handle", Modifier.weight(1f, false).semantics { heading() }, 22, colors.strong, FontWeight.Bold, 2, height = 29f)
                if (author != null) Seals(author, 19.dp)
            }
            if (author != null) Label("@${author.handle}" + if (bond?.back == true && marked()) (if (bond.follows == true) " · You follow each other" else " · Follows you") else "", size = 14, color = colors.quiet, lines = 1)
            if (profile?.person != null) Facts(app, live, profile, bond, own)
            else if (!preview?.bio.isNullOrEmpty()) Label(preview.bio, Modifier.mine().padding(top = 8.dp), 15, colors.text, lines = 2)
        }
    }

    /** The face comes from where it was tapped, and goes back there. */
    @Composable
    private fun Face(app: App, author: Author?) {
        if (author == null) return Spacer(Modifier.size(FaceSize).background(colors.bones, CircleShape))
        val visits = app.visits
        Avatar(author.avatar, FaceSize, Modifier.onPlaced { face -> page?.takeIf { it.isAttached }?.let { home = it.localBoundingBoxOf(face, false) } }.graphicsLayer {
            val from = start ?: return@graphicsLayer
            val to = home ?: return@graphicsLayer
            val moving = visits.leaving === this@ProfileScreen || visits.leaving == null && visits.top === this@ProfileScreen
            val part = visits.cover.value
            if (!moving || part == 1f || fold.shift > 0f) return@graphicsLayer
            val scale = from.width / to.width + (1f - from.width / to.width) * part
            scaleX = scale
            scaleY = scale
            // The page itself comes in from the side, which the face leaves out.
            translationX = (from.center.x - to.center.x) * (1f - part) - Visits.aside(part) * visits.width
            translationY = (from.center.y - to.center.y) * (1f - part)
        }.clickable(remember { MutableInteractionSource() }, null, role = Role.Image) { app.picture(author.avatar, "Profile photo", 1f) }.semantics { contentDescription = "Profile photo" }, author.square, 44.dp)
    }

    @Composable
    private fun Buttons(app: App, live: Live, author: Author, bond: Bond?, profile: Profile?, own: Boolean, identified: Boolean) {
        val following = bond?.follows == true
        when {
            own -> Pill("Edit profile", quiet = true, height = 44.dp) { app.editProfile() }
            bond == null -> Unit
            profile?.person == null -> if (identified && (bond.stand() == Stand.NONE || following)) FollowButton(app, live, author, place)
            bond.blocking == true -> FollowButton(app, live, author, place)
            bond.blocked == true -> Unit
            else -> {
                if (following) Tap(Icons.Bell, "Alerts about @${author.handle}", tint = colors.accent) { app.alerts(author) }
                if (bond.shut == false || following) Tap(Icons.Chat, "Message", tint = colors.accent) { app.message(author) }
                FollowButton(app, live, author, place)
            }
        }
    }

    @Composable
    private fun Facts(app: App, live: Live, profile: Profile, bond: Bond?, own: Boolean) {
        val person = profile.person ?: return
        if (person.bio.text.isNotEmpty()) Linked(person.bio, 15.5, 23f, Modifier.padding(top = 8.dp), open = app::link)
        FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(14.dp)) {
            if (profile.work.isNotEmpty()) Fact(Icons.Work, profile.work)
            if (profile.place.isNotEmpty()) Fact(Icons.Location, profile.place)
            profile.site?.let { site -> Fact(Icons.Link, profile.siteName, colors.link) { app.link(site) } }
            if (profile.born.isNotEmpty()) Fact(Icons.Balloon, "Born ${profile.born}")
            if (profile.joined > 0) Fact(Icons.Calendar, "Joined ${date("yyyy", profile.joined)}") { app.about(person.author) }
        }
        FlowRow(Modifier, Arrangement.spacedBy(16.dp)) {
            Tally(profile.following, "following") { app.relations(person.author, "following") }
            Tally(profile.followers, if (profile.followers == 1L) "follower" else "followers") { app.relations(person.author, "followers") }
        }
        if (!own) Known(app, person.author)
    }

    /** Whom the reader knows among the followers. X adds it a moment later, so it opens softly. */
    @Composable
    private fun Known(app: App, author: Author) {
        val info = app.live?.feeds?.info("known:$name") ?: return
        val shown = remember { MutableTransitionState(info.value != null) }
        shown.targetState = info.value != null
        AnimatedVisibility(shown, enter = Motion.unfold, exit = Motion.fold) {
            val value = info.value ?: return@AnimatedVisibility
            val faces = remember(value) { value.optJSONArray("faces")?.let { all -> List(all.length()) { all.optString(it) } }.orEmpty() }
            Row(Modifier.mine().fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { app.relations(author, "known") }, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) { for (face in faces) Avatar(face, 28.dp, Modifier.border(2.dp, colors.page, CircleShape).padding(2.dp)) }
                Label(value.optString("text"), Modifier.padding(start = 10.dp).weight(1f), 13, colors.quiet, lines = 2)
            }
        }
    }

    /**
     * What stands below the header until X has sent all of it. [some] of the facts are there already, so only the numbers
     * are drawn as shapes. Otherwise the shapes are about as high as most people's facts. A wait that is [over] says so.
     */
    @Composable
    private fun Rest(some: Boolean, over: Boolean, again: () -> Unit) = Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) {
        if (over) Row(Modifier.heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Label(if (some) "X didn’t send the rest of this profile." else "X didn’t send this profile.", Modifier.weight(1f), 14, colors.quiet)
            Pill("Try again", quiet = true, height = 44.dp, action = again)
        } else Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }) {
            for ((width, top) in if (some) listOf(.55f to 10.dp) else listOf(.9f to 8.dp, .6f to 11.dp, .45f to 16.dp, .55f to 20.dp))
                Spacer(Modifier.padding(top = top).fillMaxWidth(width).height(12.dp).background(colors.bones, corner(4.dp)))
            Spacer(Modifier.height(14.dp))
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
            Row(Modifier.fillMaxWidth().padding(bottom = 3.dp), Arrangement.spacedBy(3.dp)) {
                // A wide picture is cut to a square, so it is loaded wider than it shows.
                for (shot in row) Square(app, live, shot, width * 3 / 2)
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        foot(app, live, listing, place)
    }
}

@Composable
private fun RowScope.Square(app: App, live: Live, shot: Shot, width: Int) {
    val film = shot.media.type != "photo"
    val spot = remember { Spot() }
    val hidden = shot.post.sensitive
    val name = if (hidden) "Sensitive content" else shot.media.alt.ifEmpty { if (film) "Video" else "Photo" }
    // A post that not everybody may read goes with the proof, here as in a list.
    Box(Modifier.weight(1f).aspectRatio(1f).then(if (live.feeds.open(shot.post)) Modifier else Modifier.mine()).spot(spot).clickable(onClickLabel = "Open") { if (film || hidden) app.post(shot.post) else app.media(shot.post, shot.index, spot.bounds) }.semantics { contentDescription = name }) {
        if (hidden) Box(Modifier.fillMaxSize().background(colors.field), Alignment.Center) { Label("Sensitive content", size = 13, color = colors.quiet) }
        else Picture(shot.media.image, width, Modifier.fillMaxSize(), again = !film)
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
private fun Fact(glyph: Glyph, text: String, tint: Color = colors.quiet, open: (() -> Unit)? = null) =
    Row((if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open)).heightIn(min = 26.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Icon(glyph, colors.quiet, size = 15.dp)
        Label(text, Modifier.weight(1f, false), 13.5, tint, lines = 1)
    }

@Composable
fun Tally(count: Long, word: String, open: () -> Unit) {
    // X may not have said how many yet. The word alone would say nothing.
    if (count < 0) return
    Row(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = open), verticalAlignment = Alignment.CenterVertically) {
        // Up to ten thousand every single one is worth telling.
        Label(if (count < 10_000) "${grouped(count.toInt())} " else "${short(count)} ", size = 14.5, color = colors.strong, weight = FontWeight.Bold)
        Label(word, size = 14.5, color = colors.text)
    }
}
