package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// X's communities: posts from the reader's own, posts by topic, a search, and joining or leaving one.

fun App.joinCommunity(id: String, name: String, on: Boolean) {
    val live = live ?: return
    val roll = live.rolls[id]
    // X pins a community by itself once it is joined.
    val show = { now: Boolean -> roll.follows = now; roll.pinned = now }
    live.actions.wish("community join $id", on, roll::busy, show, { next ->
        live.actions.web.at(Site.community(id)) {
            when (live.actions.seen("communityjoin $id")) {
                0 -> null
                if (next) 2 else 1 -> Outcome.DONE
                else -> live.actions.submit("setCommunityJoined", "community join $id", JSONObject().put("id", id).put("on", next))
            }
        } ?: Outcome.FAILED
    }, { if (it == Outcome.DONE) live.rolls.joins++ }) { result, held ->
        show(held)
        unproven(result, "Couldn’t ${if (held) "leave" else "join"} $name", Site.community(id), name)
    }
}

fun App.pinCommunity(id: String, name: String, on: Boolean) {
    val live = live ?: return
    val roll = live.rolls[id]
    live.actions.wish("community pin $id", on, roll::busy, { roll.pinned = it }, { next ->
        live.actions.web.at(Site.community(id)) {
            when (live.actions.seen("communitypin $id")) {
                0 -> null
                if (next) 2 else 1 -> Outcome.DONE
                else -> live.actions.submit("setCommunityPinned", "community pin $id", JSONObject().put("id", id).put("on", next))
            }
        } ?: Outcome.FAILED
    }, { if (it == Outcome.DONE) tell(if (on) "$name is on your Home timeline" else "$name is off your Home timeline") }) { result, held ->
        roll.pinned = held
        unproven(result, "Couldn’t ${if (held) "unpin" else "pin"} $name", Site.community(id), name)
    }
}

fun members(count: Long) = "${short(count)} ${if (count == 1L) "member" else "members"}"

@Composable
fun CommunityRow(app: App, data: JSONObject) = Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open Community") { app.community(data.optString("id")) }) {
    val faces = remember(data) { data.optJSONArray("faces")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty() }
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(data.optString("cover"), 72.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Label(data.optString("name"), size = 16, color = colors.strong, weight = FontWeight.Bold, lines = 2)
            Label(listOf(members(data.optLong("members")), data.optString("topic")).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp), 14, colors.quiet, lines = 1)
            Faces(faces, 22.dp, Modifier.padding(top = 6.dp))
        }
    }
    Divider()
}

/** Posts from the reader's own communities, and from everyone's by topic. */
@Stable
class CommunitiesScreen(private val handle: String) : Screen {
    override val key = "communities"
    private val home = Section("Home", Site.communities(handle), "It’s quiet around here — for now", "Looks like your Communities don’t have any posts yet. When they do, you’ll see them here.", head = { Mine() })
    /** X has no page for someone in no community: it sends them to Explore. */
    private val none = Section("Home", home.place, "", draw = { app, _, padding ->
        val scope = rememberCoroutineScope()
        Message("You’re not in a Community yet", "Find one to join, and its posts show up here.", "Explore Communities", padding) { scope.launch { pager.animateScrollToPage(1) } }
    })
    private val explored = HashMap<String, Section>()
    private var topic by mutableStateOf("")
    private val pager = PagerState { 2 }
    private var app: App? = null
    private var read = -1
    private val sections get() = listOf(if (app?.live?.feeds?.info("communities")?.value?.optJSONArray("all")?.length() == 0) none else home, about(topic))
    override val place get() = sections[pager.settledPage].place

    private fun about(topic: String) = explored.getOrPut(topic) { Section("Explore", Site.communitiesAbout(handle, topic), "Nothing here for now", "Try another topic.", head = { Topics() }) }

    override suspend fun top(app: App) { app.live?.let { sections[pager.currentPage].top(app, it) } }
    override fun back() = (pager.currentPage == 1 && topic.isNotEmpty()).also { if (it) topic = "" }
    override fun close(live: Live) {
        for (section in explored.values + home) live.feeds.forget(section.place.list)
        live.feeds.drop("communities")
        live.feeds.drop("community topics")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        this.app = app
        val joins = live.rolls.joins
        val top = app.visits.top === this
        // X keeps what it read before a community was joined or left.
        LaunchedEffect(joins, top) {
            if (read < 0) read = joins
            if (top && read != joins) { delay(400); read = joins; live.reload(home.place) }
        }
        FoldingSections(app, live, pager, sections) {
            TopBar(app, "Communities") { Tap(Icons.Search, "Search Communities") { app.open(CommunitySearch()) } }
        }
    }

    /** The reader's own communities, side by side. */
    @Composable
    private fun Mine() {
        val live = app?.live ?: return
        val info = remember(live) { live.feeds.info("communities") }
        val mine = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        if (mine.isEmpty()) return
        LazyRow(Modifier.fillMaxWidth(), rememberLazyListState(), PaddingValues(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(mine, { it.optString("id") }) { one ->
                Column(Modifier.width(92.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open Community") { app?.community(one.optString("id")) }) {
                    Cover(one.optString("cover"), 92.dp)
                    Label(one.optString("name"), Modifier.padding(top = 6.dp), 14, colors.strong, FontWeight.Bold, 2)
                }
            }
        }
        Divider()
    }

    private val slide = androidx.compose.foundation.ScrollState(0)

    /** X's topics. An open one stands first, with the topics it has inside. */
    @Composable
    private fun Topics() {
        val live = app?.live ?: return
        val info = remember(live) { live.feeds.info("community topics") }
        val all = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        val whole = all.find { it.optString("id") == topic || it.optJSONArray("parts").items { part -> part.optString("id") }.contains(topic) }
        LaunchedEffect(whole) { slide.scrollTo(0) }
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).horizontalScroll(slide).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (whole == null) for (one in all) Chip(one, false)
            else {
                Tap(Icons.ArrowUp, "All topics", Modifier.width(40.dp)) { topic = "" }
                Chip(whole, whole.optString("id") == topic)
                for (part in whole.optJSONArray("parts").items { it }) Chip(part, part.optString("id") == topic)
            }
        }
    }

    @Composable
    private fun Chip(one: JSONObject, chosen: Boolean) = Box(Modifier.heightIn(min = 48.dp).selectable(chosen, remember { MutableInteractionSource() }, null, role = Role.Tab) { topic = one.optString("id") }, Alignment.Center) {
        Box(Modifier.heightIn(min = 36.dp).then(if (chosen) Modifier.background(colors.follow, CircleShape) else Modifier.border(1.dp, colors.line, CircleShape)).padding(horizontal = 16.dp, vertical = 7.dp), Alignment.Center) {
            Label(one.optString("name"), size = 15, color = if (chosen) colors.onFollow else colors.strong, weight = FontWeight.Bold, lines = 1)
        }
    }
}

/** Communities by name, and the posts in all of them. In [within], only the posts of that community. */
@Stable
class CommunitySearch(private val within: String = "", private val name: String = "") : Screen {
    override val key = "community search:$within"
    private var typed by mutableStateOf("")
    private var asked by mutableStateOf("")
    private var sections by mutableStateOf(emptyList<Section>())
    private var pager by mutableStateOf(PagerState { 1 })
    override val place get() = sections.getOrNull(pager.settledPage)?.place ?: if (within.isEmpty()) Site.explore else Site.community(within)

    override suspend fun top(app: App) { app.live?.let { sections.getOrNull(pager.currentPage)?.top(app, it) } }
    override fun back() = typed.isNotEmpty().also { typed = "" }
    override fun close(live: Live) = forget(live, asked, sections)

    private fun forget(live: Live, words: String, old: List<Section>) {
        for (section in old) live.feeds.forget(section.place.list)
        if (words.isNotEmpty()) live.feeds.drop("communities:$words")
    }

    private fun search(live: Live, words: String) {
        val old = asked to sections
        val empty = "No results for “$words”"
        asked = words
        sections = when {
            words.isEmpty() -> emptyList()
            within.isNotEmpty() -> listOf(Section(words, Site.inCommunity(within, words), empty, "Try other words.", pictures = true))
            else -> {
                val scroll = androidx.compose.foundation.lazy.LazyListState()
                listOf(Section("Communities", Site.communitySearch(words, "suggested"), empty, "Try another name.", scroll = scroll, draw = { app, live, padding -> Named(app, live, words, padding, scroll) }),
                    Section("Top", Site.communitySearch(words, "top"), empty, "Try other words.", pictures = true),
                    Section("Latest", Site.communitySearch(words, "latest"), empty, "Try other words.", pictures = true))
            }
        }
        if (pager.pageCount != sections.size && sections.isNotEmpty()) { val count = sections.size; pager = PagerState { count } }
        forget(live, old.first, old.second)
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding().imePadding()) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (asked.isEmpty()) focus.requestFocus() }
        LaunchedEffect(typed) {
            val words = typed.trim()
            if (words.isNotEmpty()) delay(500)
            if (words != asked) search(live, words)
        }
        val hint = if (within.isEmpty()) "Search Communities" else "Search $name"
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { app.back() }
            Field(typed, hint, Modifier.padding(start = 4.dp).weight(1f).focusRequester(focus), WORDS_MAX) { typed = it }
        }
        if (sections.isEmpty()) Label(if (within.isEmpty()) "Search for Communities by name, or for words in their posts" else "Search the posts in this Community", Modifier.fillMaxWidth().padding(32.dp), 15, colors.quiet, align = TextAlign.Center)
        // The pager may still ask for a tab in the moment after the words are cleared.
        else key(asked) { val shown = sections; Sections(app, live, pager) { shown } }
    }

    /** X answers with one list, without a next page. */
    @Composable
    private fun Named(app: App, live: Live, words: String, padding: PaddingValues, scroll: androidx.compose.foundation.lazy.LazyListState) {
        val info = remember(live, words) { live.feeds.info("communities:$words") }
        val found = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        var late by remember(words) { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        when {
            found.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), scroll, padding) { items(found, { it.optString("id") }) { CommunityRow(app, it) } }
            info.value != null -> Message("No results for “$words”", "Try another name.", padding = padding)
            late -> Message("Something went wrong", "X did not answer in a way this app understands.", "Try again", padding) { late = false; live.actions.scope.launch { live.web.again(place) } }
            else -> Bones(Modifier.padding(padding), 8, false)
        }
    }
}
