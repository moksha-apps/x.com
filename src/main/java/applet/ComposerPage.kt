package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import org.json.JSONObject

// The composer as it is seen: the bar, the posts with their pictures, and the tools below them.

@Composable
internal fun ColumnScope.ComposerPage(app: App, live: Live, screen: ComposerScreen) {
    val draft = screen.draft
    val focus = LocalFocusManager.current
    ComposerBar(app, screen) { focus.clearFocus(); screen.queue(app, live, 0) }
    AnimatedVisibility(draft.at > 0, enter = Motion.unfold, exit = Motion.fold) {
        // The time stays readable while the row folds away.
        var at by remember { mutableLongStateOf(draft.at) }
        if (draft.at > 0) SideEffect { at = draft.at }
        Banner(date("EEEEdMMMMjmm", at), Icons.Clock, Modifier.clickable(role = Role.Button, onClickLabel = "Change the time") { focus.clearFocus(); screen.panel = "time" }, bold = true)
    }
    val offers = suggestions(live, screen)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(screen.scroll)) {
        draft.replyTo?.let { Parent(app, draft, it) }
        val requesters = remember { HashMap<Piece, FocusRequester>() }
        val scope = rememberCoroutineScope()
        val moves = remember(draft) { PartMoves(draft, scope) { app.tick() } }
        draft.parts.forEachIndexed { index, part ->
            key(part) {
                val asked = requesters.getOrPut(part) { FocusRequester() }
                LaunchedEffect(draft.part === part, app.sheet == null) { if (draft.part === part && screen.typing && app.sheet == null) asked.requestFocus() }
                PartRow(app, live, screen, index, part, asked, moves)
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
    Foot(app, live, screen)
}

private val ComposerScreen.grows get() = !attaching && draft.quote == null && draft.scheduled.isEmpty() && !draft.parts.last().empty && draft.poll == null && draft.at == 0L && draft.parts.size < THREAD_MAX
/** Always at the end, so that X's pictures keep their posts. */
private fun ComposerScreen.grow() { draft.parts += Piece(); draft.active = draft.parts.lastIndex }

@Composable
private fun ComposerBar(app: App, screen: ComposerScreen, drafts: () -> Unit) {
    val draft = screen.draft
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 6.dp, end = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Tap(Icons.Close, "Close") { app.back() }
        Spacer(Modifier.weight(1f))
        Say("Drafts", enabled = !screen.attaching, action = drafts)
        val word = if (screen.attaching) "Preparing…" else if (draft.at > 0) "Schedule" else if (draft.replyTo != null) "Reply" else if (draft.thread) "Post all" else "Post"
        val ready = draft.fits && !screen.attaching
        Pill(word, enabled = ready, height = 44.dp) { focus.clearFocus(); screen.send(app) }
    }
    Divider()
}

/** The post that is answered, above the reply. */
@Composable
private fun Parent(app: App, draft: Draft, post: Post) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)) {
        Byline(null, post)
        if (post.bare) Unread(Modifier.padding(top = 6.dp).clickable(role = Role.Button) { app.post(post) }) else Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(10.dp)) {
            Linked(post.words, 15.5, 23f, Modifier.weight(1f), lines = 12)
            post.media.firstOrNull()?.let { Picture(it.image, with(LocalDensity.current) { 80.dp.roundToPx() }, Modifier.size(80.dp), corner(12.dp), it.alt.ifEmpty { "Picture" }) }
        }
    }
    Divider()
    val group = if (draft.community.isEmpty()) "" else " in ${post.context.ifBlank { "a community" }}"
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Label("Replying to ", size = 13.5, color = colors.quiet)
        Label("@${post.author.handle}$group", size = 13.5, color = colors.accent, weight = FontWeight.Medium, lines = 2)
    }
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
    fun take(part: Piece) { held = part; lift = 0f; tick() }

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

    /** False when X already holds a picture on the way, which keeps its post where it is. */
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
private fun PartRow(app: App, live: Live, screen: ComposerScreen, index: Int, part: Piece, asked: FocusRequester, moves: PartMoves) {
    val draft = screen.draft
    val self = live.account.self
    val focus = LocalFocusManager.current
    val poll = if (index == 0) draft.poll else null
    val hint = when {
        poll != null -> "Ask a question"
        index > 0 -> "Add another post"
        draft.replyTo != null -> "Post your reply"
        draft.quote != null || part.shots.isNotEmpty() -> "Add a comment"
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
        val drags = draft.thread && !screen.attaching
        Avatar(self?.avatar.orEmpty(), 40.dp, Modifier.clip(CircleShape).clickable(role = Role.Button) { focus.clearFocus(); app.accounts() }.pointerInput(drags) {
            if (drags) detectDragGesturesAfterLongPress({ focus.clearFocus(); moves.take(part) }, { moves.drop() }, { moves.drop() }) { event, by -> event.consume(); moves.drag(by.y) }
        }.semantics {
            contentDescription = if (draft.thread) "$name, post ${index + 1} of ${draft.parts.size}" else name
            if (drags) customActions = listOf(CustomAccessibilityAction("Move up") { moves.move(part, -1) }, CustomAccessibilityAction("Move down") { moves.move(part, 1) })
        })
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    if (index == 0 && draft.replyTo == null) SeenLine(draft.seen(self)) {
                        focus.clearFocus()
                        app.show { SeenSheet(app, live, draft) { id, name -> screen.into(app, live, id, name) } }
                    }
                    val accent = colors.accent
                    val over = colors.danger.copy(alpha = .25f)
                    val paint = remember(accent, over) { Paint(accent, over) }
                    val size = if (index == 0) 18 else 17
                    BasicTextField(part.field, part::edit, Modifier.fillMaxWidth().heightIn(min = if (index == 0 && part.shots.isEmpty() && poll == null) 60.dp else 40.dp).focusRequester(asked)
                        .onFocusChanged { if (it.isFocused) { screen.typing = true; draft.active = draft.parts.indexOf(part).coerceAtLeast(0) } }.semantics { contentDescription = hint },
                        textStyle = style(size, colors.text, height = 27f), cursorBrush = SolidColor(accent), visualTransformation = paint,
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { inner ->
                        Box(Modifier.padding(vertical = 4.dp)) {
                            if (part.text.isEmpty()) Label(hint, Modifier.clearAndSetSemantics { }, size, colors.quiet, height = 27f)
                            inner()
                        }
                    }
                }
                if (index > 0 && !screen.attaching) Tap(Icons.Close, "Remove post ${index + 1}", tint = colors.quiet, size = 18.dp) { screen.removePart(live, index) }
            }
            FieldLimit(part, Modifier)
            TooLong(draft, part)
            Shots(app, live, screen, part)
            if (poll != null) PollBox(app, poll) { draft.poll = null }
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
    AnimatedVisibility(over > 0, enter = Motion.unfold, exit = Motion.fold) {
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
    val word = if (live.account.shown && !current.tooLong) current.word() else ""
    val people = offers(live, screen, word)
    val rows = live.feeds.follow(Site.forYou.list).rows
    val topics = if (!word.startsWith("#")) emptyList() else remember(rows, word) {
        topicSuggestions(word, rows.asSequence().take(100).mapNotNull { it.post }
            .filter { it.anyone && it.author.open && !it.ad && !it.sensitive && !live.feeds.unavailable(it.id) }
            .flatMap { it.words.spans })
    }
    fun select(value: String) { if (live.account.shown && current === screen.draft.part && current.field == field) current.complete(word, value) }
    return {
        if (people.isNotEmpty() || topics.isNotEmpty()) Divider()
        for (author in people) key(author.handle) { PersonLine(author) { select("@${author.handle}") }; Divider() }
        for (topic in topics) key(topic) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { select(topic) }.padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Icon(Icons.Topic, colors.quiet, size = 20.dp)
                Label(topic, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 1)
            }
            Divider()
        }
    }
}

/** X offers people for a name that is typed into its own field. The last ones stay until the next are here. */
@Composable
private fun offers(live: Live, screen: ComposerScreen, word: String): List<Author> {
    var last by remember { mutableStateOf(emptyList<Author>()) }
    if (!word.startsWith("@")) { if (last.isNotEmpty()) SideEffect { last = emptyList() }; return emptyList() }
    val draft = screen.draft
    val info = remember(live, word) { live.feeds.info("mention:$word") }
    DisposableEffect(live, word) { onDispose { live.feeds.drop("mention:$word") } }
    LaunchedEffect(live, word, screen.open) {
        if (!screen.open) return@LaunchedEffect
        delay(200)
        if (draft.parts.all { it.shots.isEmpty() }) live.web.at(screen.place) {
            if (live.account.shown && draft.part.word() == word) live.actions.compose("mention", JSONObject().put("index", 0).put("text", word))
        }
    }
    val value = info.value ?: return last.filter { it.handle.startsWith(word.drop(1), true) }
    val now = remember(value) { value.optJSONArray("people").items(Read::author).filter { Named.matches(it.handle) }.distinctBy { it.handle.lowercase() }.take(6) }
    SideEffect { last = now }
    return now
}

// Pictures

private val GAP = 6.dp
private val TILE = 170.dp

@Composable
private fun Shots(app: App, live: Live, screen: ComposerScreen, part: Piece) {
    if (part.shots.isEmpty()) return
    val focus = LocalFocusManager.current
    val single = part.shots.size == 1
    fun open(panel: String, shot: Upload) { focus.clearFocus(); screen.shot = shot; screen.panel = panel }
    BoxWithConstraints(Modifier.padding(top = 10.dp).fillMaxWidth()) {
        val cell = (maxWidth - GAP) / 2
        val rows = (part.shots.size + 1) / 2
        if (single) part.shots.first().let { shot -> key(shot) { Shot(app, live, screen, part, shot, Modifier.fillMaxWidth().aspectRatio(shot.ratio.coerceIn(.7f, 2.4f)), ::open) } }
        else Box(Modifier.fillMaxWidth().height(TILE * rows + GAP * (rows - 1))) {
            val step = with(LocalDensity.current) { Offset((cell + GAP).toPx(), (TILE + GAP).toPx()) }
            fun home(at: Int) = Offset(at % 2 * step.x, at / 2 * step.y)
            var held by remember { mutableStateOf<Upload?>(null) }
            var lift by remember { mutableStateOf(Offset.Zero) }
            part.shots.forEachIndexed { at, shot -> key(shot) {
                val on = held === shot
                val place = animateOffsetAsState(home(at) + if (on) lift else Offset.Zero, if (on) snap() else Motion.settle(), label = "place")
                val up = animateFloatAsState(if (on) 1.03f else 1f, Motion.quick(), label = "lift")
                val drags = !screen.attaching && shot.pending != null
                fun shift(by: Int) = part.shots.indexOf(shot).let { part.shift(shot, by); part.shots.indexOf(shot) != it }
                Shot(app, live, screen, part, shot, Modifier.offset { place.value.run { IntOffset(x.roundToInt(), y.roundToInt()) } }.zIndex(if (on) 1f else 0f).graphicsLayer { scaleX = up.value; scaleY = up.value }.size(cell, TILE)
                    .pointerInput(drags) {
                        if (drags) detectDragGesturesAfterLongPress({ focus.clearFocus(); app.tick(); lift = Offset.Zero; held = shot }, { held = null }, { held = null }) { event, by ->
                            event.consume()
                            lift += by
                            val now = part.shots.indexOf(shot)
                            val from = home(now) + lift
                            val to = ((from.y / step.y).roundToInt().coerceAtLeast(0) * 2 + (from.x / step.x).roundToInt().coerceIn(0, 1)).coerceIn(part.shots.indices)
                            while (part.shots.indexOf(shot) != to) if (!shift(if (to > part.shots.indexOf(shot)) 1 else -1)) break
                            lift = from - home(part.shots.indexOf(shot))
                        }
                    }.semantics { if (drags) customActions = listOf(CustomAccessibilityAction("Move earlier") { shift(-1) }, CustomAccessibilityAction("Move later") { shift(1) }) }, ::open)
            } }
        }
    }
    val first = part.shots.firstOrNull { it.pending != null && it.picture != null }
    if (!screen.attaching && part.shots.any { it.kind != "gif" }) FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(16.dp)) {
        Wine(Icons.PersonAdd, if (part.tagged.isEmpty()) "Tag people" else part.tagged.joinToString { "@${it.handle}" }) { focus.clearFocus(); screen.tag(app, live) }
        if (first != null) Wine(Icons.Crop, "Edit") { open("edit", first) }
    }
}

@Composable
private fun Wine(glyph: Glyph, text: String, action: () -> Unit) = Row(Modifier.heightIn(min = 44.dp).clip(corner(18.dp)).clickable(role = Role.Button, onClick = action), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Icon(glyph, colors.accent, size = 18.dp)
    Label(text, size = 14, color = colors.accent, weight = FontWeight.Bold, lines = 1)
}

private val Dark = Color(0xFF22100C)

@Composable
private fun Shot(app: App, live: Live, screen: ComposerScreen, part: Piece, shot: Upload, modifier: Modifier, open: (String, Upload) -> Unit) {
    val name = when (shot.kind) { "gif" -> "GIF"; "video" -> "Video"; else -> "Photo" }
    val editor = if (shot.pending != null && shot.picture != null) "edit" else if (shot.kind != "video") "alt" else ""
    Box(modifier.clip(corner(12.dp)).background(colors.field).clickable(!screen.attaching && editor.isNotEmpty(), if (editor == "edit") "Edit" else "Describe", Role.Button) { open(editor, shot) }) {
        if (shot.picture != null) Image(photoPreview(shot), shot.alt.ifEmpty { name }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (shot.url.isNotEmpty()) Picture(shot.url, 700, Modifier.fillMaxSize(), label = shot.alt.ifEmpty { name })
        else if (shot.state != "busy") Icon(if (shot.kind == "video") Icons.Play else Icons.Photo, colors.quiet, Modifier.align(Alignment.Center), 40.dp, name)
        val veil = animateFloatAsState(if (shot.state == "busy") 1f else 0f, Motion.quick(), label = "veil")
        if (shot.state == "busy" || veil.value > 0f) Box(Modifier.matchParentSize().graphicsLayer { alpha = veil.value }.background(Dark.copy(.4f)), Alignment.Center) { Ring() }
        if (shot.state == "failed") Column(Modifier.matchParentSize().background(Dark.copy(.7f)), Arrangement.Center, Alignment.CenterHorizontally) {
            Label("X couldn’t take this", size = 14, color = Color.White, weight = FontWeight.Bold)
            Say("Try again", color = Color.White) { screen.again(live, shot) }
        }
        if (!screen.attaching && shot.kind != "video" && shot.state != "failed") Box(Modifier.align(Alignment.BottomStart).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Describe this picture") { open("alt", shot) }.padding(6.dp), Alignment.BottomStart) {
            Row(Modifier.clip(corner(8.dp)).background(Dark.copy(.88f)).heightIn(min = 36.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                Icon(if (shot.alt.isEmpty()) Icons.Plus else Icons.Check, Color.White, size = 14.dp)
                Label(if (shot.kind == "gif") "GIF · ALT" else "ALT", size = 13, color = Color.White, weight = FontWeight.Bold, lines = 1)
            }
        }
        if (!screen.attaching) Box(Modifier.align(Alignment.TopEnd).size(44.dp).background(Dark.copy(.72f)).clickable(role = Role.Button) { screen.removeShot(app, live, part, shot) }, Alignment.Center) { Icon(Icons.Close, Color.White, size = 20.dp, label = "Remove $name") }
    }
}

// Tools

@Composable
private fun Foot(app: App, live: Live, screen: ComposerScreen) {
    val focus = LocalFocusManager.current
    val keys = LocalSoftwareKeyboardController.current
    val draft = screen.draft
    val part = draft.part
    AnimatedVisibility(draft.open, enter = Motion.unfold, exit = Motion.fold) {
        Column {
            Divider()
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button, onClickLabel = "Choose who can reply") { keys?.hide(); app.show { AudienceSheet(app, draft.audience) { draft.audience = it } } }.padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(Icons.Reply, colors.accent, size = 17.dp)
                Label(audienceLine(draft.audience), size = 14, color = colors.accent, weight = FontWeight.Bold)
            }
        }
    }
    Column(Modifier.background(colors.field)) {
        Divider()
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val gif = part.shots.any { it.kind == "gif" }
            val polling = draft.poll != null
            val free = !screen.attaching && !polling
            Tool(Icons.Photo, "Photos and videos", free && !gif && part.shots.size < SHOTS_MAX) { focus.clearFocus(); screen.pick(app, live) }
            Tool(Icons.Gif, "GIF", free && part.shots.isEmpty()) { focus.clearFocus(); app.scope.launch { if (screen.ready(app, live)) screen.panel = "gifs" } }
            if (draft.replyTo == null && draft.quote == null) {
                Tool(Icons.Poll, "Poll", free && draft.at == 0L && !draft.thread && part.shots.isEmpty()) { draft.poll = Poll() }
                Tool(Icons.Clock, "Schedule", free && !draft.thread) { focus.clearFocus(); screen.panel = "time" }
            }
            Tool(Icons.Dots, "More to add", !screen.attaching) { focus.clearFocus(); app.show { AddSheet(app, live, screen) } }
            Spacer(Modifier.weight(1f))
            Counter(part.text)
            if (draft.quote == null && draft.scheduled.isEmpty()) Tool(Icons.Plus, "Add another post", screen.grows && !part.empty, colors.accent, Modifier.padding(start = 2.dp)) { screen.grow() }
        }
    }
}

@Composable
private fun Tool(glyph: Glyph, name: String, enabled: Boolean, tint: Color = colors.strong, modifier: Modifier = Modifier, action: () -> Unit) {
    val level = animateFloatAsState(if (enabled) 1f else .35f, Motion.quick(), label = "tool")
    Box(modifier.size(44.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, tint, Modifier.graphicsLayer { alpha = level.value }, 22.dp, name) }
}

/** What X only offers on its own page, and two ways to go on somewhere else. */
@Composable
private fun AddSheet(app: App, live: Live, screen: ComposerScreen) {
    val draft = screen.draft
    SheetTitle("Add")
    fun on(title: String) { app.hide(); screen.onward(app, live, title) }
    if (draft.fits) {
        SheetRow("A place", Icons.Location, detail = "On x.com") { on("Add a place") }
        SheetRow("Say what this is", Icons.Tag, detail = "An ad, or made with AI. On x.com") { on("Say what this is") }
        if (draft.parts.any { it.shots.isNotEmpty() }) SheetRow("Mark media as sensitive", Icons.Hidden, detail = "On x.com") { on("Mark media as sensitive") }
    } else Label("Write something first to add a place or say what this is.", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13.5, colors.quiet)
    SheetRow("Help me write it", Icons.Grok, detail = "Uses Grok on x.com") {
        app.hide()
        val words = draft.part.text.trim()
        screen.aside(app, live, Site.grok(if (words.isEmpty()) "Help me write a post for X" else "Help me improve this post for X: $words"), "Grok")
    }
    SheetRow("Start a Space instead", Icons.Mic, detail = "On x.com") { app.hide(); screen.aside(app, live, Site.newSpace, "Start a Space") }
}
