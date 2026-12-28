package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// X's communities: posts from the reader's own, posts by topic, a search, and joining or leaving one.

/** [left] runs once X has confirmed that the reader is out. */
fun App.joinCommunity(id: String, name: String, on: Boolean, left: () -> Unit = {}) {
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
    }, { if (it == Outcome.DONE) { live.rolls.joins++; if (!on) { tell("You left $name"); left() } } }) { result, held ->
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

fun members(count: Long) = "${grouped(count.toInt())} ${if (count == 1L) "member" else "members"}"

/** One community. [joining] offers the reader a way in, and [mine] is one they are already in. */
@Composable
fun CommunityRow(app: App, data: JSONObject, joining: Boolean = false, mine: Boolean = false) {
    val (id, name) = data.optString("id") to data.optString("name")
    val roll = app.live?.rolls?.get(id)
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open community") { app.community(id) }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Cover(data.optString("cover"), 48.dp)
            Column(Modifier.weight(1f)) {
                Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
                Label(joined(members(data.optLong("members")), if (mine) "" else data.optString("topic")), Modifier.padding(top = 1.dp), 13.5, colors.quiet, lines = 2)
            }
            // Joining means agreeing to rules that only the community's own page has.
            if (joining && roll != null) if (data.optBoolean("member") || roll.follows) Label("Joined", size = 14, color = colors.quiet) else Pill("Join", Modifier.semantics { contentDescription = "Join $name" }, height = 44.dp) { app.community(id, join = true) }
        }
        Divider()
    }
}

/** The reader's own communities with their posts, and others by topic. */
@Stable
class CommunitiesScreen(private val handle: String) : Screen {
    override val key = "communities"
    private val home = Section("Yours", Site.communities(handle), "No posts yet", "What people post in your communities shows up here.", head = { Mine() })
    /** X has no page for someone in no community: it sends them to Explore. */
    private val none = Section("Yours", home.place, "", draw = { app, _, padding ->
        Message("You’re not in a community yet", "Find one to join, and its posts show up here.", "Explore communities", padding, art = Art.FLOWER) { app.scope.launch { pager.turn(1) } }
    })
    private val explored = HashMap<String, Section>()
    private var topic by mutableStateOf("")
    private val pager = PagerState { 2 }
    private var app: App? = null
    private var read = -1
    private var all by mutableStateOf(false)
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
            if (top && read != joins) { delay(400); read = joins; app.scope.launch { live.reload(home.place) } }
        }
        FoldingSections(app, live, pager, sections) {
            TopBar(app, "Communities", edge = false) { Tap(Icons.Search, "Search communities") { app.open(CommunitySearch()) } }
        }
    }

    /** The reader's own communities. More than a few stay folded, so that the posts below are in reach. */
    @Composable
    private fun Mine() {
        val app = app ?: return
        val live = app.live ?: return
        val info = remember(live) { live.feeds.info("communities") }
        val mine = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        Column(Modifier.animateContentSize(Motion.quick())) {
            for (one in if (all) mine else mine.take(FEW)) key(one.optString("id")) { CommunityRow(app, one, mine = true) }
            if (mine.size > FEW && !all) Line("Show all ${mine.size}", glyph = Icons.Down, leads = false) { all = true }
        }
    }

    private val slide = ScrollState(0)

    /** X's topics. An open one stands first, with the topics it has inside. */
    @Composable
    private fun Topics() {
        val live = app?.live ?: return
        val info = remember(live) { live.feeds.info("community topics") }
        val all = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        val whole = all.find { it.optString("id") == topic || it.optJSONArray("parts").items { part -> part.optString("id") }.contains(topic) }
        LaunchedEffect(whole) { slide.scrollTo(0) }
        if (all.isEmpty()) return
        Row(Modifier.fillMaxWidth().horizontalScroll(slide).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (whole == null) for (one in all) Topic(one)
            else {
                Chip("All", false, glyph = Icons.Left) { topic = "" }
                Topic(whole)
                for (part in whole.optJSONArray("parts").items { it }) Topic(part)
            }
        }
        Divider()
    }

    @Composable
    private fun Topic(one: JSONObject) = one.optString("id").let { id -> Chip(one.optString("name"), id == topic) { topic = id } }

    private companion object { const val FEW = 4 }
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
        val empty = "Nothing for “$words”"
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
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (asked.isEmpty()) focus.requestFocus() }
        LaunchedEffect(typed) {
            val words = typed.trim()
            if (words.isNotEmpty()) delay(500)
            if (words != asked) search(live, words)
        }
        val hint = if (within.isEmpty()) "Search communities" else "Search $name"
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { app.back() }
            SearchField(typed, hint, Modifier.padding(start = 4.dp).weight(1f).focusRequester(focus), WORDS_MAX) { typed = it }
        }
        Divider()
        if (sections.isEmpty()) Blank(if (within.isEmpty()) "Find a community" else "Search this community", if (within.isEmpty()) "Search by name, or for words in people’s posts." else "Look for words in its posts.", art = null)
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
            found.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), scroll, padding) { items(found, { it.optString("id") }) { CommunityRow(app, it, joining = true) } }
            info.value != null -> Message("Nothing for “$words”", "Try another name.", padding = padding)
            late -> Failure(app, place, padding = padding) { late = false; live.account.scope.launch { live.web.again(place) } }
            else -> Bones(Modifier.padding(padding), 8, false, 48.dp, square = true)
        }
    }
}
