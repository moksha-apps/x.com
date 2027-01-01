package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

// The composer as it is seen: the bar, the posts with their pictures, and the tools below them.

@Composable
internal fun ColumnScope.ComposerPage(app: App, live: Live, screen: ComposerScreen) {
    val draft = screen.draft
    val focus = LocalFocusManager.current
    ComposerBar(app, screen) { focus.clearFocus(); screen.queue(app, live) }
    // While it is stored or deleted nothing in it can be changed.
    Column(Modifier.weight(1f).sealed(false) { screen.busy.isNotEmpty() }) { if (draft.fixed) Fixed(app, live, screen) else Typing(app.touches, { if (screen.busy.isEmpty()) draft to draft.edition else null }) { Written(app, live, screen) } }
}

@Composable
private fun ColumnScope.Written(app: App, live: Live, screen: ComposerScreen) {
    val draft = screen.draft
    val focus = LocalFocusManager.current
    Coming(draft.at > 0) {
        // The time stays readable while the row folds away.
        var words by remember { mutableStateOf(plannedTime(draft.at, draft.zone)) }
        if (draft.at > 0) {
            val current = remember(draft.at, draft.zone) { plannedTime(draft.at, draft.zone) }
            SideEffect { words = current }
        }
        Banner(words, Icons.Clock, Modifier.clickable(draft.free && draft.timeable, role = Role.Button, onClickLabel = "Change time") {
            focus.clearFocus()
            screen.schedule(app)
        }, bold = true)
    }
    if (draft.sent) Banner("X confirmed this was posted.", Icons.Info, action = "Delete") { screen.remove(app, live) }
    else if (draft.doubt && draft.hold.isEmpty()) Banner("This may already be on X. Check before you post it again.", Icons.Warning, action = "Check") { focus.clearFocus(); app.stopped(draft) { screen.over(app) } }
    if (draft.lost > 0) Lost(app, screen)
    val offers = suggestions(live, screen)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(screen.scroll)) {
        draft.replyTo?.let { Parent(app, it) }
        // A keyboard that went away while the words still had the cursor was put away by the reader, so it stays away.
        val writing = writing()
        LaunchedEffect(writing) { snapshotFlow { writing() }.drop(1).collect { if (screen.held) screen.typing = it } }
        val scope = rememberCoroutineScope()
        val moves = remember(draft) { PartMoves(draft, scope) { app.tick() } }
        draft.parts.forEachIndexed { index, part ->
            key(part) {
                PartRow(app, live, screen, index, part, moves)
                if (draft.part === part) Column(Modifier.animateContentSize(Motion.quick())) { offers() }
            }
        }
        draft.quote?.let { QuoteCard(app, it, Modifier.padding(start = 68.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) }
        if (draft.thread && screen.grows) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { screen.grow() }.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Avatar(live.account.self?.avatar.orEmpty(), 40.dp, Modifier.alpha(.5f))
            Label("Add another post", size = 17, color = colors.quiet)
        }
        Spacer(Modifier.height(32.dp))
    }
    Foot(app, screen)
}

/** An older copy, to read and to copy. What is stored may be newer, so nothing in this one can be changed. */
@Composable
private fun ColumnScope.Fixed(app: App, live: Live, screen: ComposerScreen) {
    val draft = screen.draft
    Banner(if (draft.past) "This is an older copy. The newer one is in Drafts." else "This is an older copy. A newer one may be on this phone, but it can’t be read right now.", Icons.Warning, action = "Edit a copy") { screen.fork(app, live) }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(screen.scroll)) {
        draft.replyTo?.let { Parent(app, it) }
        for (part in draft.parts) Label(part.text.ifBlank { "No text" }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), 17, if (part.text.isBlank()) colors.quiet else colors.text, height = 27f)
        draft.poll?.let { poll -> Label("Poll: ${poll.choices.filter(String::isNotBlank).joinToString(" · ")}", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet) }
        draft.quote?.let { QuoteCard(app, it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        Spacer(Modifier.height(32.dp))
    }
}

/** Says that pictures are missing, and stays until they are added again or given up. */
@Composable
private fun Lost(app: App, screen: ComposerScreen) = Column(Modifier.fillMaxWidth().background(colors.unread).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
    val focus = LocalFocusManager.current
    val draft = screen.draft
    Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(11.dp)) {
        Icon(Icons.Photo, colors.danger, size = 19.dp)
        Label(draft.lostWords(), Modifier.weight(1f), 14, colors.strong)
    }
    FlowRow(Modifier.padding(start = 24.dp), Arrangement.spacedBy(4.dp)) {
        Say("Add again") { focus.clearFocus(); app.addFiles(draft) { screen.over(app) } }
        Say("Carry on without") { draft.lost = 0 }
    }
}

private val ComposerScreen.grows get() = draft.quote == null && draft.scheduled.isEmpty() && draft.communityId.isEmpty() && !draft.parts.last().empty && draft.poll == null && draft.at == 0L && draft.parts.size < THREAD_MAX
private fun ComposerScreen.grow() { draft.parts += Piece(); draft.active = draft.parts.lastIndex; typing = true }

@Composable
private fun ComposerBar(app: App, screen: ComposerScreen, drafts: () -> Unit) {
    val draft = screen.draft
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 6.dp, end = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        val busy = screen.busy
        Tap(Icons.Close, if (busy == "Saving") "Go on writing" else "Close", enabled = busy != "Deleting") { app.back() }
        Spacer(Modifier.weight(1f))
        if (busy.isNotEmpty()) {
            Label(busy, Modifier.padding(end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, 15, colors.quiet, lines = 1)
            Ring(size = 20.dp)
            return@Row
        }
        Say("Drafts", action = drafts)
        val word = if (draft.replyTo != null) "Reply" else if (draft.thread) "Post all" else if (draft.at > 0) "Schedule" else "Post"
        Pill(word, enabled = draft.fits && draft.free, height = 44.dp) { focus.clearFocus(); screen.send(app) }
    }
    Divider()
}

/** The post that is answered, above the reply. */
@Composable
private fun Parent(app: App, post: Post) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)) {
        // Without its words there is nothing to choose for it yet.
        Byline(null, post, menu = if (post.bare) null else ({ focus.clearFocus(); app.options(post, Site.post(post.author.handle.ifEmpty { "i" }, post.id)) }))
        if (post.bare) Unread(Modifier.padding(top = 6.dp).clickable(role = Role.Button) { app.post(post) }) else Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(10.dp)) {
            Linked(post.words, 15.5, 23f, Modifier.weight(1f), lines = 12)
            post.media.firstOrNull()?.let { Picture(it.image, with(LocalDensity.current) { 80.dp.roundToPx() }, Modifier.size(80.dp), corner(12.dp), it.alt.ifEmpty { "Picture" }) }
        }
    }
    Divider()
}

/** Moves the posts of a thread with a finger that holds a face. The posts it passes make room. */
@Stable
private class PartMoves(private val draft: Draft, private val scope: CoroutineScope, private val tick: () -> Unit) {
    var held by mutableStateOf<Piece?>(null)
        private set
    private var lift by mutableFloatStateOf(0f)
    val heights = HashMap<Piece, Int>()
    private val slides = HashMap<Piece, Animatable<Float, AnimationVector1D>>()

    fun slide(part: Piece) = slides.getOrPut(part) { Animatable(0f) }
    fun shift(part: Piece) = if (held === part) lift else slide(part).value
    private var began = -1
    fun take(part: Piece) { held = part; lift = 0f; began = draft.parts.indexOf(part); tick() }

    fun drag(by: Float) {
        val part = held ?: return
        lift += by
        val step = if (lift > 0) 1 else -1
        val next = draft.parts.getOrNull(draft.parts.indexOf(part) + step) ?: return
        val far = heights[next] ?: return
        if (lift * step < far / 2f) return
        if (move(part, step)) lift -= step * far
    }

    fun drop() {
        val part = held ?: return
        val from = lift
        held = null
        scope.launch { slide(part).run { snapTo(from); animateTo(0f, Motion.settle()) } }
    }

    /** The finger was cut off, so the post goes back to where it was. */
    fun stop() {
        val part = held ?: return
        while (true) { val at = draft.parts.indexOf(part); if (at < 0 || at == began || !move(part, if (at > began) -1 else 1)) break }
        drop()
    }

    /** False when the post stays where it is. */
    fun move(part: Piece, by: Int): Boolean {
        val from = draft.parts.indexOf(part)
        val other = draft.parts.getOrNull(from + by) ?: return false
        draft.move(part, by)
        if (draft.parts.indexOf(part) == from) return false
        val high = (heights[part] ?: 0).toFloat()
        scope.launch { slide(other).run { snapTo(value + by * high); animateTo(0f, Motion.settle()) } }
        return true
    }
}

@Composable
private fun PartRow(app: App, live: Live, screen: ComposerScreen, index: Int, part: Piece, moves: PartMoves) {
    val draft = screen.draft
    val self = live.account.self
    val focus = LocalFocusManager.current
    val poll = if (index == 0) draft.poll else null
    val hint = when {
        poll != null -> "Ask a question"
        index > 0 -> "Add another post"
        draft.replyTo != null -> "Post your reply"
        draft.quote != null || part.shots.isNotEmpty() -> "Add a comment…"
        else -> "What’s happening?"
    }
    val last = index == draft.parts.lastIndex
    val lines = colors.line
    val lifted = animateFloatAsState(if (moves.held === part) 1f else 0f, Motion.quick(), label = "lift")
    val page = colors.page
    Row(Modifier.fillMaxWidth().onSizeChanged { moves.heights[part] = it.height }.zIndex(if (moves.held === part) 1f else 0f)
        .graphicsLayer { translationY = moves.shift(part); shadowElevation = 6.dp.toPx() * lifted.value }.background(page)
        .drawBehind { if (!last) drawLine(lines, Offset(36.dp.toPx(), 60.dp.toPx()), Offset(36.dp.toPx(), size.height), 1.5f.dp.toPx()) }
        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp)) {
        val name = self?.let { "Posting as ${it.handle}" } ?: "Your account"
        val drags = draft.thread
        Avatar(self?.avatar.orEmpty(), 40.dp, Modifier.clip(CircleShape).clickable(role = Role.Button) { focus.clearFocus(); app.accounts() }.pointerInput(drags) {
            if (drags) detectDragGesturesAfterLongPress({ focus.clearFocus(); moves.take(part) }, { moves.drop() }, { moves.stop() }) { event, by -> event.consume(); moves.drag(by.y) }
        }.semantics {
            contentDescription = if (draft.thread) "$name, post ${index + 1} of ${draft.parts.size}" else name
            if (drags) customActions = listOf(CustomAccessibilityAction("Move up") { moves.move(part, -1) }, CustomAccessibilityAction("Move down") { moves.move(part, 1) })
        })
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    if (index == 0) SeenLine(draft.seen(live.feeds.self())) {
                        focus.clearFocus()
                        if (!app.stopped(draft) { screen.over(app) }) app.show { SeenSheet(app, live, draft) { id, name -> screen.into(app, id, name) } }
                    }
                    val accent = colors.accent
                    val over = colors.danger.copy(alpha = .25f)
                    val paint = remember(accent, over) { Paint(accent, over) }
                    val size = if (index == 0) 18 else 17
                    BasicTextField(part.field, part::edit, Modifier.fillMaxWidth().heightIn(min = if (index == 0 && part.shots.isEmpty() && poll == null) 60.dp else 40.dp)
                        .eager(app, draft.part === part && screen.busy.isEmpty() && screen.typing, anew = true)
                        .onFocusChanged { if (draft.part === part) screen.held = it.isFocused; if (it.isFocused) { screen.typing = true; draft.active = draft.parts.indexOf(part).coerceAtLeast(0) } }.semantics { contentDescription = hint },
                        textStyle = style(size, colors.text, height = 27f), cursorBrush = SolidColor(accent), visualTransformation = paint,
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { inner ->
                        Box(Modifier.padding(vertical = 4.dp)) {
                            if (part.text.isEmpty()) Label(hint, Modifier.clearAndSetSemantics { }, size, colors.quiet, height = 27f)
                            inner()
                        }
                    }
                }
                if (index > 0) Tap(Icons.Close, "Remove post ${index + 1}", tint = colors.quiet, size = 18.dp) { draft.parts.removeAt(index); draft.active = (index - 1).coerceAtLeast(0) }
            }
            FieldLimit(part, Modifier)
            TooLong(draft, part)
            if (poll != null && !draft.free && screen.busy.isEmpty()) {
                Label((poll.choices.filter(String::isNotBlank) + span(poll.minutes)).joinToString(" · "),
                    Modifier.padding(vertical = 12.dp), 14, colors.quiet)
            } else if (poll != null) key(poll) {
                PollBox(app, poll, screen) {
                    focus.clearFocus()
                    fun remove() { if (screen.editable(app) && draft.poll === poll) draft.poll = null }
                    if (poll.choices.any(String::isNotBlank)) app.ask("Remove poll?", "This removes the choices and leaves your post text in place.", "Remove", run = ::remove)
                    else remove()
                }
            }
        }
    }
}

@Composable
private fun SeenLine(who: String, open: () -> Unit) = Row(Modifier.heightIn(min = 44.dp).clip(corner(18.dp)).clickable(role = Role.Button, onClickLabel = "Choose who can see this", onClick = open).padding(end = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Icon(Icons.Globe, colors.accent, size = 16.dp)
    Label(who, Modifier.weight(1f, false), 14, colors.accent, FontWeight.Bold, 1)
    Icon(Icons.Down, colors.accent, size = 15.dp)
}

/** Says by how much a post is too long, in the same number as the counter, and offers the way out. */
@Composable
private fun TooLong(draft: Draft, part: Piece) {
    val over = remember(part.text) { part.text.weight() - POST_MAX }
    Coming(over > 0) {
        // The last number stays while the message folds away.
        var many by remember { mutableIntStateOf(over) }
        if (over > 0) SideEffect { many = over }
        Column(Modifier.padding(top = 6.dp, bottom = 4.dp)) {
            val count = "$many ${if (many == 1) "character" else "characters"} too many. "
            Label(count + if (draft.splits) "Shorten it, or split it into a thread." else "Shorten it to post.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 13.5, colors.danger)
            if (draft.splits) Pill("Split into a thread", Modifier.padding(top = 6.dp), quiet = true, height = 40.dp) { draft.split() }
        }
    }
}

// Names and topics

/** What fits the name or topic that is being typed, as rows below the words. */
@Composable
private fun suggestions(live: Live, screen: ComposerScreen): @Composable () -> Unit {
    val current = screen.draft.part
    val field = current.field
    val word = if (live.account.open && !current.tooLong) current.word() else ""
    val rows = live.feeds.follow(Site.forYou.list).rows
    // These come from what this phone has already seen. X is asked only when the reader presses the row for it, and only about this name or topic.
    val fitting = if (word.length < 2 || !word.startsWith("@")) emptyList() else remember(rows, word) {
        val start = word.drop(1)
        val near = rows.asSequence().take(200).mapNotNull { it.post }.filter { it.anyone && !it.ad }.map { it.author }
        (near + live.feeds.met().asSequence()).filter { Named.matches(it.handle) }
            .filter { author -> author.handle.startsWith(start, true) || author.name.split(' ').any { it.startsWith(start, true) } }
            .sortedByDescending { it.handle.startsWith(start, true) }.toList()
    }
    // Who fits a name is found once. Who may be offered can change while the list is up.
    val people = fitting.asSequence().filter(live.feeds::offers).distinctBy { it.handle.lowercase() }.take(6).toList()
    val topics = if (!word.startsWith("#")) emptyList() else remember(rows, word) {
        topicSuggestions(word, rows.asSequence().take(100).mapNotNull { it.post }
            .filter { it.anyone && live.feeds.public(it) && !it.ad && !it.sensitive }
            .flatMap { it.words.spans })
    }
    var asked by remember(live, live.account.self?.id) { mutableStateOf("") }
    var state by remember(live, live.account.self?.id) { mutableStateOf(Looking.NO) }
    val info = if (asked.isEmpty()) null else remember(live, live.account.self?.id, asked) { live.feeds.info("suggest:$asked") }
    DisposableEffect(live, asked) { onDispose { if (asked.isNotEmpty()) live.feeds.drop("suggest:$asked") } }
    LaunchedEffect(live, live.account.self?.id, asked, state) {
        if (asked.isEmpty() || state != Looking.NOW) return@LaunchedEffect
        val came = live.web.at(Site.explore) { live.actions.view("suggest", "suggest $asked", JSONObject().put("words", asked)) } == true &&
            withTimeoutOrNull(3_000) { snapshotFlow { info?.value }.first { it != null } } != null
        state = if (came) Looking.DONE else Looking.FAILED
    }
    val answer = if (asked == word) info?.value else null
    val others = if (!word.startsWith("@")) emptyList() else remember(answer) { answer?.optJSONArray("people").items(Read::author).filter { Named.matches(it.handle) } }
        .filter { found -> !live.feeds.clash(found.id, found.handle) && people.none { it.handle.equals(found.handle, true) } }.take(8)
    val more = if (!word.startsWith("#")) emptyList() else remember(answer, topics) {
        answer?.optJSONArray("words")?.let { list -> List(list.length()) { list.optString(it) } }.orEmpty()
            .filter { found -> Topic.matches(found) && topics.none { it.equals(found, true) } }
    }
    fun select(value: String) { if (live.account.open && current === screen.draft.part && current.field == field) current.complete(word, value) }
    return {
        if (word.length > 1 || people.isNotEmpty() || topics.isNotEmpty()) Divider()
        for (author in people + others) key(author.handle) { PersonLine(author, live.feeds.bond(author).words()) { if (!live.feeds.clash(author.id, author.handle)) select("@${author.handle}") }; Divider() }
        for (topic in topics + more) key(topic) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { select(topic) }.padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Icon(Icons.Topic, colors.quiet, size = 20.dp)
                Label(topic, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 1)
            }
            Divider()
        }
        val mine = asked == word
        if (word.length > 1 && !(mine && state == Looking.DONE && others.size + more.size > 0)) {
            when {
                mine && state == Looking.NOW -> Line("Asking X about $word", glyph = Icons.Search, leads = false, open = null)
                mine && state == Looking.DONE -> Line("X has nothing more for $word", glyph = Icons.Search, leads = false, open = null)
                else -> Line(if (mine) "X didn’t answer. Try again" else "Find $word on X", detail = "Sends only this ${if (word.startsWith("@")) "name" else "topic"}, not your post", glyph = Icons.Search, leads = false) { asked = word; state = Looking.NOW }
            }
            Divider()
        }
    }
}

private enum class Looking { NO, NOW, DONE, FAILED }

// Tools

@Composable
private fun Foot(app: App, screen: ComposerScreen) {
    val focus = LocalFocusManager.current
    val draft = screen.draft
    val part = draft.part
    Coming(draft.free) {
        Column {
            Divider()
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button, onClickLabel = if (draft.open) "Choose who can reply" else "Check reply rules") {
                focus.clearFocus()
                app.show { ReplyRules(app, screen) }
            }.padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(Icons.Reply, colors.accent, size = 17.dp)
                Label(if (draft.open) audienceLine(draft.audience) else "Who can reply?", size = 14, color = colors.accent, weight = FontWeight.Bold)
            }
        }
    }
    Column(Modifier.background(colors.field)) {
        Divider()
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            fun on(adding: String) { focus.clearFocus(); screen.send(app, adding) }
            // Keep the toolbar tied to the current draft until an earlier visit has been resolved.
            if (draft.free) {
                val noPoll = draft.poll == null
                Tool(Icons.Photo, "Photos and videos", noPoll) { focus.clearFocus(); app.addFiles(draft) { screen.over(app) } }
                Tool(Icons.Gif, "GIF, on X", noPoll) { on("Pick your GIF there.") }
                if (draft.quote == null) {
                    Tool(Icons.Poll, "Add a poll", noPoll && !draft.thread && draft.at == 0L && draft.scheduled.isEmpty() && part.shots.isEmpty() && draft.lost == 0) {
                        if (screen.editable(app) && draft.poll == null) {
                            focus.clearFocus()
                            draft.poll = Poll()
                        }
                    }
                    Tool(Icons.Clock, "Schedule", draft.timeable) { focus.clearFocus(); screen.schedule(app) }
                }
                Tool(Icons.Dots, "More to add") { focus.clearFocus(); app.show { AddSheet(app, screen) } }
            }
            Spacer(Modifier.weight(1f))
            Counter(part.text)
            if (draft.quote == null && draft.scheduled.isEmpty()) Tool(Icons.Plus, "Add another post", screen.grows && !part.empty, colors.accent, Modifier.padding(start = 2.dp)) { screen.grow() }
        }
    }
}

@Composable
private fun Tool(glyph: Glyph, name: String, enabled: Boolean = true, tint: Color = colors.strong, modifier: Modifier = Modifier, action: () -> Unit) {
    val level = animateFloatAsState(if (enabled) 1f else .35f, Motion.quick(), label = "tool")
    Box(modifier.size(44.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, tint, Modifier.graphicsLayer { alpha = level.value }, 22.dp, name) }
}

/** What X only offers on its own page, and two ways to go on somewhere else. */
@Composable
private fun AddSheet(app: App, screen: ComposerScreen) {
    SheetTitle("Add")
    fun on(adding: String) { app.hide(); screen.send(app, adding) }
    SheetRow("A place", Icons.Location, detail = "On x.com") { on("Add the place there.") }
    SheetRow("Say what this is", Icons.Tag, detail = "An ad, or made with AI. On x.com") { on("Say there that it is an ad or made with AI.") }
    SheetRow("Help me write it", Icons.Grok, detail = "Uses Grok on x.com") {
        val words = screen.draft.part.text.trim()
        app.askGrok(if (words.isEmpty()) "Help me write a post for X" else "Help me improve this post for X: $words")
    }
    SheetRow("Start a Space instead", Icons.Mic, detail = "On x.com") { app.onSite(Site.newSpace, "Start a Space", "Set up your Space on this page.") }
}
