package applet

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.animation.Crossfade
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The reactions X offers first. The first five are one tap away. */
private val emojis = listOf("❤️", "👍", "😂", "🤔", "👎", "🎉", "🔥", "🤠", "💯", "😭", "😢", "😬")

internal fun Talk.rowIndex(key: String): Int? {
    if (key in gone) return null
    val at = items.indexOfLast { it.key == key }
    if (at < 0 || parcels.any { it.token == items[at].token }) return null
    return parcels.size + items.lastIndex - at
}

/** One conversation, newest message at the bottom. Opening it marks it as read, as it does on X. */
@Stable
class TalkScreen(override val place: Place, private val initialKey: String? = null) : Screen {
    override val heading get() = "Chat"
    override val key = place.path
    override val steady get() = true
    override val bare get() = true
    private val scroll = LazyListState()
    /** The message at the bottom of the screen, to return to once X has shown it again. */
    private var anchor: Pair<String, Int>? = initialKey?.let { it to 0 }

    override suspend fun top(app: App) = scroll.glide()
    // The messages come one frame after the screen, so that a tap is answered at once.
    private var drawn by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val chats = live.chats
        val talk = remember(chats, place) { chats.talk(place.path) }
        val group = several(place.path)
        val asked = chats.requests.rows.any { it.path == talk.path }
        val focus = LocalFocusManager.current
        TopBar(app, talk.name.ifEmpty { "Chat" }, if (group) "Group" else if (talk.handle.isNotEmpty()) "@${talk.handle}" else "", leave = { focus.clearFocus(); app.back() }) {
            if (chats.lock.isEmpty()) {
                if (!asked) Tap(Icons.Phone, "Call in your browser") { focus.clearFocus(); app.inBrowser("Calling", place) }
                Tap(Icons.Info, "Chat details") { focus.clearFocus(); app.info(talk) }
            }
        }
        if (chats.lock.isNotEmpty()) return@Column Locked(app, chats.lock, Modifier.weight(1f).navigationBarsPadding())
        val rows = remember(talk.items) { talk.items.asReversed() }
        val newest = rows.firstOrNull()?.key
        val last = remember(talk.items) { talk.items.lastOrNull { it.kind == "message" }?.takeIf { it.mine }?.key }
        LaunchedEffect(Unit) { withFrameNanos { }; drawn = true }
        if (drawn && app.visits.top === this@TalkScreen && live.account.here) Follow(app, live, talk, newest)
        if (chats.stale && talk.known) Banner("New messages may be missing", Icons.Warning, action = "Try again") { app.scope.launch { live.web.again(talk.place) } }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (drawn) LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(vertical = 8.dp), reverseLayout = true, verticalArrangement = Arrangement.Top) {
                items(rows, { it.key }, { it.kind }) { item ->
                    Column(settling(!item.mine)) {
                        when (item.kind) {
                            "message" -> Column(if (item.key == initialKey) Modifier.background(colors.unread) else Modifier) {
                                Message(app, chats, talk, item, item.key == last, group)
                            }
                            "head" -> Head(app, talk, item)
                            else -> Label(item.words.text, Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp), 13, colors.quiet, align = TextAlign.Center)
                        }
                    }
                }
                if (talk.known && !talk.whole) item("older") {
                    Box(Modifier.fillMaxWidth().height(56.dp), Alignment.Center) {
                        if (talk.older == "failed") Pill("Look for older messages", quiet = true) { talk.older = "" } else Ring(size = 22.dp)
                    }
                }
            }
            if (!talk.known) Waiting(app, live, talk)
            else if (talk.empty && talk.items.isEmpty()) Label("No messages yet", Modifier.align(Alignment.Center).padding(32.dp), 15, colors.quiet, align = TextAlign.Center)
        }
        if (asked) return@Column Asking(app, live, talk)
        Column(Modifier.fillMaxWidth().background(colors.field)) {
            ChatDraftBar(app, live, talk)
            Composer(app, talk, Modifier.navigationBarsPadding())
        }
    }

    /** Keeps the newest message in view for a reader who is there, and asks X for older ones in time. */
    @Composable
    private fun Follow(app: App, live: Live, talk: Talk, newest: String?) {
        val chats = live.chats
        val low by remember { derivedStateOf { scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset < 40 } }
        val near by remember(talk) { derivedStateOf { scroll.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 12 } } }
        DisposableEffect(newest) { if (low && anchor == null) scroll.requestScrollToItem(0); onDispose { } }
        LaunchedEffect(talk, talk.known) {
            if (!talk.known) return@LaunchedEffect
            anchor?.let { (key, offset) ->
                val index = talk.rowIndex(key)
                if (index != null) scroll.scrollToItem(index, offset)
                else {
                    anchor = null
                    if (key == initialKey) app.tell("This message is no longer available")
                }
            }
            snapshotFlow { scroll.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String to scroll.firstVisibleItemScrollOffset }.collect { (key, offset) ->
                if (key != null) anchor = if (low) null else key to offset
            }
        }
        val front = facing(app)
        LaunchedEffect(front, near, talk.known, talk.whole, talk.items.size, talk.older) {
            if (!front || !near || !talk.known || talk.whole || talk.older == "failed" || live.account.covered) return@LaunchedEffect
            // Rows that came start this again.
            while (chats.view(place, "older")) delay(600)
            talk.older = "failed"
        }
        // X's page tells of a new message only while it shows the last ones itself.
        LaunchedEffect(front, low, talk.known) { if (front && low && talk.known) { delay(300); if (!talk.low) chats.view(place, "latest") } }
    }
}

@Composable
private fun BoxScope.Waiting(app: App, live: Live, talk: Talk) {
    var late by remember { mutableStateOf(false) }
    Overdue(app, !late, 20_000) { late = true }
    if (late) Blank("This chat didn’t load", "Check the connection, then try again.", Modifier.align(Alignment.CenterStart), action = "Try again", art = Art.HILLS) { late = false; app.scope.launch { live.web.again(talk.place) } }
    else Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).clearAndSetSemantics { }) {
        // Shaped like the messages that are about to come.
        for ((mine, wide) in listOf(false to .62f, true to .5f, false to .44f, true to .68f)) Side(mine, Modifier) { Spacer(Modifier.fillMaxWidth(wide).height(42.dp).background(colors.bones, corner(18.dp))) }
    }
}

/** Who the other person is, above the first message. The line under the name is X's. */
@Composable
private fun Head(app: App, talk: Talk, item: Item) = Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Face(talk.name, talk.avatar, 72.dp)
    if (talk.name.isNotEmpty()) Label(talk.name, Modifier.padding(top = 12.dp), 18, colors.strong, FontWeight.Bold, 2, TextAlign.Center)
    val about = item.words.text.lines().filter { it.isNotBlank() && it != talk.name && it != "@${talk.handle}" }.joinToString("\n")
    if (about.isNotEmpty()) Label(about, Modifier.padding(top = 3.dp), 13.5, colors.quiet, align = TextAlign.Center)
    if (talk.handle.isNotEmpty()) Say("View profile", Modifier.padding(top = 2.dp)) { app.person(talk) }
}

/** X takes the answer to a request on its own page, where the conversation then opens. */
@Composable
private fun Asking(app: App, live: Live, talk: Talk) = Column(Modifier.fillMaxWidth().background(colors.field)) {
    Divider()
    Column(Modifier.navigationBarsPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Harm("Delete", Modifier.weight(1f)) { app.onChat(talk, "Press Delete below the message.") }
            Wide("Accept", Modifier.weight(1f)) { app.onChat(talk, "Press Accept below the message.") }
        }
        Label("You confirm it on X’s own page.", Modifier.padding(top = 8.dp), 13, colors.quiet)
        val person = talk.person(live.account.self?.id)
        if (person != null) Say("Block or report", color = colors.danger) {
            app.show {
                SheetTitle(talk.name)
                SheetRow("Block @${person.handle}", Icons.Block, colors.danger) { app.block(person, true) }
                SheetRow("Report @${person.handle}", Icons.Flag, colors.danger, end = { Out() }) { app.report(person) }
            }
        }
    }
}

/** The other person of a conversation of two. X writes both of them in its address. */
internal fun Talk.person(self: String?): Author? {
    if (self == null || handle.isEmpty() || several(path)) return null
    val id = path.substringAfterLast('/').split('-').singleOrNull { it != self } ?: return null
    return Author(id, name, handle, avatar, "", false, "", false, false)
}

@Composable
private fun Message(app: App, chats: Chats, talk: Talk, item: Item, last: Boolean, group: Boolean) {
    val words = talk.edited[item.key]?.let { Words(it, emptyList()) } ?: item.words
    val reactions = item.reactions
    val note = when {
        item.state != "sent" && item.state != "pending" && item.state.isNotEmpty() -> "Not sent"
        item.key in talk.edited -> "Saving"
        last || item.line.startsWith("Edited") -> item.line
        else -> ""
    }
    val menu = { app.show { MessageSheet(app, talk, item.key) } }
    Side(item.mine, Modifier.semantics(mergeDescendants = true) { contentDescription = (if (item.mine) "You" else item.from) + ", " + item.at }) {
        if (group && !item.mine && item.from.isNotEmpty()) Label(item.from, Modifier.padding(bottom = 4.dp), 12.5, colors.quiet, FontWeight.Bold, 1)
        Column(horizontalAlignment = if (item.mine) Alignment.End else Alignment.Start) {
            Bubble(item.mine, Modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "Message options", onLongClick = menu) { }) {
                Quoted(item.quoteName, item.quoteText, item.mine)
                for (part in item.parts) Attached(app, chats, talk, item, part)
                if (words.text.isNotEmpty()) Said(words, item.mine, app::link)
            }
            // It overlaps the lower edge of the bubble.
            Coming(reactions.isNotEmpty(), Modifier.layout { it, limits -> val drawn = it.measure(limits); val up = 9.dp.roundToPx(); layout(drawn.width, (drawn.height - up).coerceAtLeast(0)) { drawn.place(0, -up) } },
                enter = expandVertically(Motion.quick()) + fadeIn(Motion.quick()) + scaleIn(Motion.bounce(), .4f), exit = shrinkVertically(Motion.quick()) + fadeOut(Motion.press()) + scaleOut(Motion.press(), .6f)) {
                val shown = kept(reactions.ifEmpty { null }).orEmpty()
                Row(Modifier.background(colors.page, corner(12.dp)).border(1.dp, colors.line, corner(12.dp)).clip(corner(12.dp))
                    .clickable(onClickLabel = "Change your reaction", role = Role.Button) { app.show { MessageSheet(app, talk, item.key) } }.padding(horizontal = 7.dp, vertical = 2.dp), Arrangement.spacedBy(6.dp)) {
                    for (given in shown) Label(if (given.count > 1) "${given.emoji} ${given.count}" else given.emoji, size = 12.5, color = if (given.mine) colors.accent else colors.text, weight = if (given.mine) FontWeight.Bold else FontWeight.Normal, lines = 1)
                }
            }
        }
        if (note.isNotEmpty()) Label(note, Modifier.padding(top = 3.dp), 12.5, if (note == "Not sent") colors.danger else colors.quiet, if (note == "Not sent") FontWeight.Bold else FontWeight.Normal, 1)
    }
}

/** The last thing that was there, for what still shows it while it goes. */
@Composable
internal fun <T : Any> kept(now: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (now != null) last[0] = now
    @Suppress("UNCHECKED_CAST") return last[0] as T?
}

@Composable
private fun Side(mine: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.5.dp), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = minOf(LocalConfiguration.current.screenWidthDp * .78f, 480f).dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start, content = content)
    }

@Composable
private fun Bubble(mine: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = corner(18.dp).let { shape ->
    Column(Modifier.clip(shape).background(if (mine) colors.action else colors.field).then(if (mine) Modifier else Modifier.border(1.dp, colors.line, shape)).then(modifier), content = content)
}

@Composable
private fun Said(words: Words, mine: Boolean, open: ((Span) -> Unit)?) {
    val ink = if (mine) colors.onAction else colors.text
    Linked(words, 15, 21.5f, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), ink = ink, link = if (mine) ink else colors.link, underline = mine, open = open)
}

/** The message that this one answers, inside its bubble. */
@Composable
private fun Quoted(name: String, text: String, mine: Boolean) {
    if (name.isEmpty() && text.isEmpty()) return
    val ink = if (mine) colors.onAction else colors.calm
    Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp).background(if (mine) Color.Black.copy(.16f) else colors.soft, corner(12.dp)).padding(horizontal = 9.dp, vertical = 6.dp)) {
        if (name.isNotEmpty()) Label(name, size = 12.5, color = ink, weight = FontWeight.Bold, lines = 1)
        if (text.isNotEmpty()) Label(text, size = 13, color = ink, lines = 2)
    }
}

@Composable
internal fun Attached(app: App, chats: Chats, talk: Talk, item: Item, part: Attachment, result: Boolean = false) {
    val shape = corner(12.dp)
    val card = Modifier.padding(6.dp).clip(shape).background(colors.page).border(1.dp, colors.line, shape)
    fun current(): Boolean {
        val live = app.live ?: return false
        return live.chats === chats && live.hasMessage(talk, item) && app.visits.top.place == talk.place
    }
    val hold = { if (current()) app.show { MessageSheet(app, talk, item.key) } }
    when (part.kind) {
        "picture" -> Shot(app, chats, talk, item, part, Modifier.padding(6.dp).width(240.dp).aspectRatio(part.ratio.coerceIn(.6f, 2f)).clip(shape), hold, result)
        "post" -> Column(card.combinedClickable(onLongClick = hold, onClickLabel = "Open post") { if (current()) app.link(part.to) }.widthIn(min = 200.dp).padding(bottom = 10.dp)) {
            if (part.image.isNotEmpty()) Picture(part.image, 700, Modifier.fillMaxWidth().aspectRatio(1.6f))
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(part.avatar, 20.dp)
                Label(part.name, Modifier.padding(start = 7.dp), 13.5, colors.strong, FontWeight.Bold, 1)
            }
            if (part.text.isNotEmpty()) Label(part.text, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), 14, colors.text, lines = 6)
        }
        "link" -> Column(card.combinedClickable(onLongClick = hold, onClickLabel = "Open link") { if (current()) app.link(part.to) }.widthIn(min = 200.dp)) {
            if (part.image.isNotEmpty()) Picture(part.image, 700, Modifier.fillMaxWidth().aspectRatio(1.91f))
            Column(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.Center) {
                val address = remember(part.to) { part.to.substringAfter("://").removePrefix("www.").trimEnd('/') }
                val site = address.substringBefore('/')
                // Of a page without a title X tells only the site.
                val title = part.name.takeUnless { it == site } ?: address.takeIf { it != site }.orEmpty()
                Label(site, size = 12.5, color = colors.quiet, lines = 1)
                if (title.isNotEmpty()) Label(title, size = 14, color = colors.text, weight = FontWeight.Medium, lines = 2)
            }
        }
        // A voice note, a file or anything newer plays only on X.
        else -> Row(card.combinedClickable(onLongClick = hold, onClickLabel = if (result) "Show in chat" else "Open on X") {
            if (current()) {
                if (result) app.open(TalkScreen(talk.place, item.key)) else app.reveal(talk.place, talk.name)
            }
        }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(Icons.File, colors.quiet, size = 20.dp)
            Label(part.name.ifEmpty { "Attachment" }, Modifier.weight(1f, false), 14, colors.text, FontWeight.Medium, 2)
            if (result) Icon(Icons.Right, colors.quiet, size = 18.dp) else Out()
        }
    }
}

/** As large as a picture is ever drawn, enlarged. */
private const val FULL = 4096

/** A photo or GIF, which opens out of its own place. X's page hands it over once it has decrypted it there. */
@Composable
internal fun Shot(app: App, chats: Chats, talk: Talk, item: Item, part: Attachment, modifier: Modifier,
                  hold: (() -> Unit)? = null, result: Boolean = false, ready: () -> Boolean = { true }) {
    val scope = rememberCoroutineScope()
    var opening by remember(chats, item, part) { mutableStateOf(false) }
    var picture by remember(chats, part.id) { mutableStateOf<ImageBitmap?>(null) }
    val spot = remember { Spot() }
    var room by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(chats, part.id, room == IntSize.Zero, if (picture == null) chats.pictures else 0) { if (picture == null && room != IntSize.Zero) picture = chats.picture(part.id, room.width, room.height) }
    Overdue(app, picture == null, 3_000, part.id) { chats.view(talk.place, "bring", item.key) }
    val action = if (!part.video) "Open" else if (result) "Show in chat" else "Play on X"
    Box(modifier.spot(spot).onSizeChanged { room = it }.background(colors.soft).combinedClickable(enabled = !opening,
        onLongClickLabel = if (hold == null) null else "Message options", onLongClick = hold, onClickLabel = action) {
        val live = app.live ?: return@combinedClickable
        val source = app.visits.top
        val proof = live.account.proof.value
        fun current() = ready() && app.visits.top === source && source.place == talk.place && app.sheet == null &&
            app.live === live && live.chats === chats && live.account.proof.value == proof && live.hasMessage(talk, item)
        if (opening || !current()) return@combinedClickable
        if (part.video) {
            if (result) app.open(TalkScreen(talk.place, item.key)) else app.reveal(talk.place, talk.name)
        } else {
            opening = true
            scope.launch {
                try {
                    val full = chats.picture(part.id, FULL, FULL) ?: picture
                    if (!current()) return@launch
                    if (full != null) app.picture(part.id, full, part.name, spot.bounds)
                    else app.tell("Photo isn’t available yet")
                } finally { opening = false }
            }
        }
    }.semantics { contentDescription = part.name.ifEmpty { if (part.video) "Video" else "Photo" } }, Alignment.Center) {
        Crossfade(picture, Modifier.fillMaxSize(), Motion.quick(), "photo") { shown ->
            if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(Icons.Photo, colors.quiet) }
        }
        if (opening) Ring() else if (part.video) PlayMark(size = 48.dp)
    }
}

@Composable
private fun MessageSheet(app: App, talk: Talk, key: String) {
    val item = currentMessage(app, talk, key) ?: return Label("This message is no longer here.", Modifier.padding(24.dp), 15, colors.quiet)
    val settled = item.state == "sent"
    if (settled) {
        val mine = item.reactions.filter { it.mine }.map { it.emoji }
        // One given already is always in sight, to take it back.
        var all by remember { mutableStateOf(emojis.drop(5).any { it in mine }) }
        Column(Modifier.animateContentSize(Motion.quick()).padding(horizontal = 10.dp).padding(bottom = 6.dp)) {
            for (row in (if (all) emojis else emojis.take(5)).chunked(6)) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                for (emoji in row) Box(Modifier.size(48.dp).clip(corner(24.dp)).background(if (emoji in mine) colors.unread else Color.Transparent).then(if (emoji in mine) Modifier.border(1.dp, colors.accent, corner(24.dp)) else Modifier)
                    .clickable(role = Role.Button) { app.onMessage(talk, item, "${if (emoji in mine) "take back" else "choose"} $emoji") }.semantics { selected = emoji in mine }, Alignment.Center) { Label(emoji, size = 22) }
                if (!all) Tap(Icons.Plus, "More reactions", Modifier.size(48.dp)) { all = true }
            }
        }
        Divider()
    }
    val text = talk.edited[item.key] ?: item.words.text
    if (settled && talk.open) SheetRow("Reply", Icons.Respond) { app.onMessage(talk, item, "press Reply") }
    if (settled && text.isNotBlank()) SheetRow("Forward", Icons.Forward) { app.live?.let { app.passOn(it, text) } }
    if (settled) SheetRow("Pin", Icons.Pin, end = { Out() }) { app.onMessage(talk, item, "press Pin") }
    if (settled && item.mine && item.words.text.isNotEmpty()) SheetRow("Edit", Icons.Edit) { app.onMessage(talk, item, "press Edit") }
    if (text.isNotEmpty()) SheetRow("Copy text", Icons.Copy) { app.hide(); app.copyWords(text) }
    SheetRow("Details", Icons.Info) { app.messageDetails(talk, key) }
    SheetRow("Select", Icons.Check) { app.hide(); app.open(MessageSelection(talk, key)) }
    SheetRow("Delete", Icons.Trash, colors.danger) { app.onMessage(talk, item, "press Delete") }
}

/** What can go with a message. X keeps the rest on its own page. */
@Composable
private fun AddSheet(app: App, talk: Talk) {
    SheetTitle("Add")
    SheetRow("GIF", Icons.Gif, end = { Out() }) { app.onChat(talk, "Press the button next to X’s own message field, then GIF.") }
    for ((label, glyph) in listOf("Photo or video" to Icons.Photo, "File" to Icons.Attach))
        SheetRow(label, glyph, detail = "In your browser") { app.inBrowser("Adding a photo, video or file", talk.place) }
    SaveChatText(app, talk)
}

/** The field at the foot of the page. What is typed goes out from X's own field. */
@Composable
private fun Composer(app: App, talk: Talk, modifier: Modifier) = Column(modifier.fillMaxWidth()) {
    if (!talk.open && talk.known) {
        Divider()
        Line("You can’t write here", detail = "X’s own page says why", glyph = Icons.Lock, out = true) { app.reveal(talk.place, talk.name) }
        return@Column
    }
    Column {
        Divider()
        Row(Modifier.padding(horizontal = 5.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
            Tap(Icons.Plus, "Add a photo, GIF or file", tint = colors.accent) { app.show { AddSheet(app, talk) } }
            val shape = corner(12.dp)
            BasicTextField(talk.field, { if (it.text.length <= TEXT_MAX) talk.field = it }, Modifier.weight(1f).semantics { contentDescription = "Message" }, textStyle = style(15, colors.text, height = 21f),
                maxLines = 6, cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { inner ->
                Box(Modifier.heightIn(min = 46.dp).background(colors.page, shape).border(1.dp, colors.line, shape).padding(horizontal = 13.dp, vertical = 12.dp), Alignment.CenterStart) {
                    if (talk.field.text.isEmpty()) Label("Message", Modifier.clearAndSetSemantics { }, 15, colors.quiet, lines = 1)
                    inner()
                }
            }
            AnimatedContent(if (talk.field.text.isNotBlank()) Icons.Send else Icons.Mic, transitionSpec = {
                (fadeIn(Motion.quick()) + scaleIn(Motion.bounce(), .6f)) togetherWith (fadeOut(Motion.press()) + scaleOut(Motion.press(), .6f))
            }, label = "send") { glyph ->
                if (glyph === Icons.Mic) Tap(glyph, "Record a voice message in your browser", tint = colors.accent) { app.inBrowser("Recording a voice message", talk.place) }
                else Tap(glyph, "Send on X", tint = colors.accent) { app.send(talk) }
            }
        }
    }
}

/** What X's page can hand over in one piece. */
internal const val TEXT_MAX = 8_000
