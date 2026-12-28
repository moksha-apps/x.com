package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The reactions X offers first. */
private val emojis = listOf("❤️", "👍", "🎉", "🔥", "🤠", "💯", "🤔", "😭", "😂", "👎", "😢", "😬")

internal fun Talk.rowIndex(key: String): Int? {
    if (key in gone) return null
    val at = items.indexOfLast { it.key == key }
    if (at < 0 || parcels.any { it.token == items[at].token }) return null
    return parcels.size + items.lastIndex - at
}

/** One conversation, newest message at the bottom. Opening it marks it as read, as it does on X. */
@Stable
class TalkScreen(override val place: Place, private val initialKey: String? = null) : Screen {
    override val key = place.path
    override val steady get() = true
    private val scroll = LazyListState()
    /** The message at the bottom of the screen, to return to once X has shown it again. */
    private var anchor: Pair<String, Int>? = initialKey?.let { it to 0 }

    override suspend fun top(app: App) = scroll.animateScrollToItem(0)
    // The messages come one frame after the screen, so that a tap is answered at once.
    private var drawn by mutableStateOf(false)

    // X's page lets go of the files as well when it leaves the conversation.
    override fun close(live: Live) = live.chats.talk(place.path).shots.clear()

    @Composable
    override fun Draw(app: App, live: Live) {
        val chats = live.chats
        if (chats.lock.isNotEmpty()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                TopBar(app, "Conversation")
                Locked(app, chats.lock)
            }
            return
        }
        val talk = remember(chats, place) { chats.talk(place.path) }
        val rows = remember(talk.items) { talk.items.asReversed() }
        val newest = rows.firstOrNull()?.key
        val last = remember(talk.items) { talk.items.lastOrNull { it.kind == "message" }?.takeIf { it.mine }?.key }
        val group = talk.name.isNotEmpty() && !PAIR.containsMatchIn(place.path)
        LaunchedEffect(Unit) { withFrameNanos { }; drawn = true }
        if (drawn && app.visits.top === this && live.account.shown) Follow(app, live, talk, newest)
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
        var height by remember { mutableIntStateOf(0) }
        val room = with(LocalDensity.current) { height.toDp() }
        Box(Modifier.fillMaxSize().padding(bottom = bottom).consumeWindowInsets(PaddingValues(bottom = bottom)).imePadding()) {
            if (drawn) LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(top = top + 72.dp, bottom = room + 4.dp), reverseLayout = true) {
                items(talk.parcels.asReversed(), { it.token }, { "parcel" }) { parcel -> Sent(app, talk, parcel) }
                items(rows, { it.key }, { it.kind }) { item ->
                    // One of the applet's own is drawn once, as the bubble above until X has sent it.
                    if (item.key !in talk.gone && talk.parcels.none { it.token == item.token }) when (item.kind) {
                        "message" -> Column(if (item.key == initialKey) Modifier.background(colors.unread) else Modifier) {
                            Message(app, chats, talk, item, item.key == last && talk.parcels.isEmpty(), group)
                        }
                        "head" -> Head(app, talk, item)
                        else -> Label(item.words.text, Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp), 13, colors.quiet, FontWeight.Medium, align = TextAlign.Center)
                    }
                }
                if (talk.known && !talk.whole) item("older") {
                    Box(Modifier.fillMaxWidth().height(56.dp), Alignment.Center) {
                        if (talk.older == "failed") Pill("Look for older messages", quiet = true) { talk.older = "" } else Ring()
                    }
                }
            }
            if (!talk.known) Waiting(app, live, talk)
            Column(Modifier.align(Alignment.BottomCenter).onSizeChanged { height = it.height }.background(colors.page)) {
                if (talk.field.text.isNotEmpty() || talk.shots.isNotEmpty())
                    Label("Sending as @" + live.account.self?.handle.orEmpty(), Modifier.padding(horizontal = 16.dp), 13, colors.quiet)
                ChatDraftBar(app, live, talk)
                Composer(app, talk, Modifier)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = top + 4.dp), verticalAlignment = Alignment.Top) {
            Round(Icons.Back, "Back") { app.back() }
            Column(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Conversation info", role = Role.Button) { app.info(talk) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(talk.avatar, 44.dp)
                Label(talk.name.ifEmpty { "Conversation" }, Modifier.offset(y = (-6).dp).padding(horizontal = 12.dp).shadow(3.dp, CircleShape).background(colors.card, CircleShape).padding(horizontal = 12.dp, vertical = 4.dp).semantics { heading() },
                    14, colors.strong, FontWeight.Bold, 1)
            }
            Round(Icons.Search, "Search messages and attachments") { app.open(ChatSearch(talk)) }
            Round(Icons.More, "Conversation info") { app.info(talk) }
        }
    }

    /** Keeps the newest message in view for a reader who is there, and asks X for older ones in time. */
    @Composable
    private fun Follow(app: App, live: Live, talk: Talk, newest: String?) {
        val chats = live.chats
        val low by remember { derivedStateOf { scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset < 40 } }
        val near by remember(talk) { derivedStateOf { scroll.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 12 } } }
        DisposableEffect(newest, talk.parcels.size) { if (low && anchor == null) scroll.requestScrollToItem(0); onDispose { } }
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
        LaunchedEffect(near, talk.known, talk.whole, talk.items.size, talk.older) {
            if (!near || !talk.known || talk.whole || talk.older == "failed" || live.account.covered) return@LaunchedEffect
            // Rows that came start this again.
            while (chats.view(place, "older")) delay(600)
            talk.older = "failed"
        }
        // X's page tells of a new message only while it shows the last ones itself.
        LaunchedEffect(low, talk.known) { if (low && talk.known) { delay(300); if (!talk.low) chats.view(place, "latest") } }
    }

    private companion object { val PAIR = Regex("/\\d+-\\d+$") }
}

@Composable
private fun BoxScope.Waiting(app: App, live: Live, talk: Talk) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(late) { if (!late) { delay(20_000); late = true } }
    Box(Modifier.align(Alignment.Center)) {
        when {
            live.chats.lock.isNotEmpty() -> Blank("Your chats are locked", "X protects them with your passcode. Enter it on X, and they show here.", action = "Unlock on X") { app.reveal(Site.chat, "Chat") }
            late -> Blank("This conversation didn’t load", "Check the connection, then try again.", action = "Try again") { late = false; app.scope.launch { live.web.again(talk.place) } }
            else -> Ring()
        }
    }
}

/** A round button that floats over the messages. */
@Composable
private fun Round(glyph: Glyph, label: String, action: () -> Unit) =
    Box(Modifier.size(48.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(colors.card).clickable(role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, colors.strong, size = 22.dp, label = label) }

/** What X tells about the other person above the first message. */
@Composable
private fun Head(app: App, talk: Talk, item: Item) = Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Label(item.words.text, size = 14, color = colors.quiet, align = TextAlign.Center)
    if (talk.handle.isNotEmpty()) Pill("View profile", Modifier.padding(top = 4.dp), quiet = true) { app.person(talk.handle) }
}

@Composable
private fun Message(app: App, chats: Chats, talk: Talk, item: Item, last: Boolean, group: Boolean) {
    val words = talk.edited[item.key]?.let { Words(it, emptyList()) } ?: item.words
    val reactions = talk.reactions(item)
    val note = when {
        item.state != "sent" && item.state != "pending" && item.state.isNotEmpty() -> "Not sent"
        item.key in talk.edited -> "Saving"
        last || item.line.startsWith("Edited") -> item.line
        else -> ""
    }
    Side(item.mine, Modifier.padding(bottom = if (reactions.isEmpty() || note.isNotEmpty()) 0.dp else 17.dp).semantics(mergeDescendants = true) { contentDescription = (if (item.mine) "You" else item.from) + ", " + item.at }) {
        if (group && !item.mine && item.from.isNotEmpty()) Label(item.from, Modifier.padding(start = 12.dp, bottom = 2.dp), 12, colors.quiet, lines = 1)
        if (item.quoteText.isNotEmpty() || item.quoteName.isNotEmpty()) Quoted(item.quoteName, item.quoteText)
        Box {
            Column(Modifier.clip(RoundedCornerShape(18.dp)).combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "Message options", onLongClick = { app.show { MessageSheet(app, talk, item.key) } }) { },
                horizontalAlignment = if (item.mine) Alignment.End else Alignment.Start) {
                for (part in item.parts) Attached(app, chats, talk, item, part)
                if (words.text.isNotEmpty()) Bubble(words, item.mine, app::link)
            }
            if (reactions.isNotEmpty()) Row(Modifier.align(Alignment.BottomEnd).offset((-8).dp, 17.dp).background(colors.page, CircleShape).padding(2.dp).background(if (item.mine) colors.action else colors.field, CircleShape)
                .clickable(onClickLabel = "Change your reaction", role = Role.Button) { app.show { MessageSheet(app, talk, item.key) } }.padding(horizontal = 8.dp, vertical = 3.dp)) {
                for (given in reactions) Label(if (given.count > 1) "${given.emoji} ${given.count}" else given.emoji, size = 13, color = if (item.mine) colors.onAction else colors.text, lines = 1)
            }
        }
        if (note.isNotEmpty()) Label(note, Modifier.padding(start = 4.dp, end = 4.dp, top = if (reactions.isEmpty()) 2.dp else 19.dp, bottom = 2.dp), 12, if (note == "Not sent") colors.danger else colors.quiet, lines = 1)
    }
}

/** A message of the reader that X has not shown yet. */
@Composable
private fun Sent(app: App, talk: Talk, parcel: Parcel) = Side(true, Modifier) {
    parcel.answers?.let { Quoted("Replied to ${if (it.mine) "You" else it.from}", it.words.text) }
    Box(if (parcel.state == Going.SENDING) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "What to do with it", role = Role.Button) { app.show { ParcelSheet(app, talk, parcel) } }) {
        Column(horizontalAlignment = Alignment.End) {
            for (shot in parcel.shots) Held(shot, Modifier.padding(bottom = 3.dp).width(240.dp).aspectRatio(shot.ratio.coerceIn(.6f, 2f)).clip(RoundedCornerShape(18.dp)))
            if (parcel.text.isNotEmpty()) Bubble(remember(parcel) { Words(parcel.text, emptyList()) }, true, null)
        }
    }
    val (text, color) = when (parcel.state) {
        Going.SENDING -> "Sending" to colors.quiet
        Going.FAILED -> "Not sent. Tap to try again" to colors.danger
        Going.UNSURE -> "Not confirmed by X. Tap to check" to colors.danger
    }
    Label(text, Modifier.padding(horizontal = 4.dp, vertical = 2.dp).semantics { liveRegion = LiveRegionMode.Polite }, 12, color, lines = 1)
}

@Composable
private fun Side(mine: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = minOf(LocalConfiguration.current.screenWidthDp * .78f, 480f).dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start, content = content)
    }

@Composable
private fun Bubble(words: Words, mine: Boolean, open: ((Span) -> Unit)?) {
    val ink = if (mine) colors.onAction else colors.text
    Linked(words, 16, 21f, Modifier.background(if (mine) colors.action else colors.field, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 7.dp), ink = ink, link = if (mine) ink else colors.link, underline = mine, open = open)
}

@Composable
private fun Quoted(name: String, text: String) = Column(Modifier.padding(bottom = 3.dp)) {
    Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Reply, colors.quiet, size = 13.dp)
        Label(name, Modifier.padding(start = 4.dp), 12, colors.quiet, FontWeight.Bold, 1)
    }
    if (text.isNotEmpty()) Label(text, Modifier.border(1.dp, colors.divider, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 7.dp), 14, colors.quiet, lines = 2)
}

@Composable
internal fun Attached(app: App, chats: Chats, talk: Talk, item: Item, part: Attachment) {
    val card = Modifier.padding(bottom = 3.dp).border(1.dp, colors.divider, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(colors.page)
    val hold = { app.show { MessageSheet(app, talk, item.key) } }
    when (part.kind) {
        "picture" -> Shot(app, chats, talk, item, part, hold)
        "post" -> Column(card.combinedClickable(onLongClick = hold, onClickLabel = "Open post") { app.link(part.to) }.widthIn(min = 200.dp).padding(bottom = 10.dp)) {
            if (part.image.isNotEmpty()) Picture(part.image, 700, Modifier.fillMaxWidth().aspectRatio(1.6f))
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(part.avatar, 20.dp)
                Label(part.name, Modifier.padding(start = 6.dp), 14, colors.strong, FontWeight.Bold, 1)
            }
            if (part.text.isNotEmpty()) Label(part.text, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), 15, colors.text, lines = 6)
        }
        "link" -> Column(card.combinedClickable(onLongClick = hold, onClickLabel = "Open link") { app.link(part.to) }.widthIn(min = 200.dp)) {
            if (part.image.isNotEmpty()) Picture(part.image, 700, Modifier.fillMaxWidth().aspectRatio(1.91f))
            Column(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.Center) {
                val address = remember(part.to) { part.to.substringAfter("://").removePrefix("www.").trimEnd('/') }
                val site = address.substringBefore('/')
                // Of a page without a title X tells only the site.
                val title = part.name.takeUnless { it == site } ?: address.takeIf { it != site }.orEmpty()
                Label(site, size = 13, color = colors.quiet, lines = 1)
                if (title.isNotEmpty()) Label(title, size = 15, color = colors.text, lines = 2)
            }
        }
        // A voice note, a file or anything newer plays only on X.
        else -> Row(card.combinedClickable(onLongClick = hold) { app.reveal(talk.place, talk.name) }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Globe, colors.quiet, size = 18.dp)
            Label(part.name.ifEmpty { "Attachment" } + " · Open on X", Modifier.padding(start = 8.dp), 15, colors.text, lines = 2)
        }
    }
}

/** A photo or GIF. X's page hands it over once it has decrypted it there. */
@Composable
private fun Shot(app: App, chats: Chats, talk: Talk, item: Item, part: Attachment, hold: () -> Unit) {
    var picture by remember(part.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(part.id, if (picture == null) chats.pictures else 0) { if (picture == null) picture = chats.picture(part.id) }
    LaunchedEffect(part.id) { delay(3_000); if (picture == null) chats.view(talk.place, "bring", item.key) }
    val modifier = Modifier.padding(bottom = 3.dp).width(240.dp).aspectRatio(part.ratio.coerceIn(.6f, 2f)).clip(RoundedCornerShape(18.dp)).background(colors.field)
        .combinedClickable(onLongClickLabel = "Message options", onLongClick = hold, onClickLabel = if (part.video) "Play on X" else "Open") {
            if (part.video) app.reveal(talk.place, talk.name) else picture?.let { app.open(ShotScreen(part.id, it, part.name)) }
        }.semantics { contentDescription = part.name.ifEmpty { if (part.video) "Video" else "Photo" } }
    Box(modifier, Alignment.Center) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Ring()
        if (part.video) Box(Modifier.size(48.dp).background(Color.Black.copy(.6f), CircleShape), Alignment.Center) { Icon(Icons.Play, Color.White) }
    }
}

/** The photo alone. It is in memory only, so nothing here saves or shares it. */
@Stable
class ShotScreen(id: String, private val picture: ImageBitmap, private val label: String) : Screen {
    override val key = "shot:$id"
    override val bare get() = true
    override val clear get() = true
    override val tall get() = true

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close") { app.back() }) {
        Image(picture, label.ifEmpty { "Photo" }, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Tap(Icons.Back, "Back", Modifier.statusBarsPadding().padding(4.dp), Color.White) { app.back() }
    }
}

@Composable
private fun MessageSheet(app: App, talk: Talk, key: String) {
    val item = currentMessage(app, talk, key) ?: return Label("Message unavailable", Modifier.padding(24.dp))
    SheetRow("Select messages", Icons.Check) { app.open(MessageSelection(talk, key)) }
    SheetRow("Message details", Icons.Info) { app.messageDetails(talk, key) }
    val mine = talk.reactions(item).filter { it.mine }.map { it.emoji }
    val settled = item.state == "sent"
    if (settled) for (row in emojis.chunked(6)) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.SpaceBetween) {
        for (emoji in row) Box(Modifier.size(48.dp).clip(CircleShape).background(colors.field).then(if (emoji in mine) Modifier.border(2.dp, colors.accent, CircleShape) else Modifier)
            .clickable(role = Role.Button) { app.hide(); app.react(talk, item, emoji) }.semantics { selected = emoji in mine }, Alignment.Center) { Label(emoji, size = 22) }
    }
    if (item.at.isNotEmpty()) Label(item.at, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 13, colors.quiet)
    if (settled && talk.open) SheetRow("Reply", Icons.Reply) { app.hide(); talk.endEdit(); talk.answers = item }
    if (settled && item.mine && item.words.text.isNotEmpty()) SheetRow("Edit message", Icons.Edit) { app.hide(); talk.edit(item) }
    val currentText = talk.edited[item.key] ?: item.words.text
    if (settled && currentText.isNotBlank()) SheetRow("Forward text", Icons.Share) {
        app.live?.let { app.passOn(it, null, currentText) }
    }
    if (currentText.isNotEmpty()) SheetRow("Copy", Icons.Copy) { app.hide(); app.copyWords(currentText) }
    SheetRow("Open on X", Icons.Globe) { app.reveal(talk.place, talk.name) }
    SheetRow("Delete for me", Icons.Trash, colors.danger) { app.delete(talk, item) }
}

@Composable
private fun ParcelSheet(app: App, talk: Talk, parcel: Parcel) {
    if (parcel.state == Going.FAILED && parcel.shots.isNotEmpty()) SheetRow("Write again", Icons.Edit) {
        app.hide()
        app.tell(if (talk.rewrite(parcel)) "Add the ${if (parcel.shots.size == 1) "photo or GIF" else "photos"} again" else "Finish the message you’re writing first")
    } else if (parcel.state == Going.FAILED) SheetRow("Try again", Icons.ArrowUp) {
        app.hide()
        if (parcel.state == Going.FAILED && parcel in talk.parcels && app.live?.canRead(talk) == true) app.deliver(talk, parcel)
    }
    // It may have arrived, so it is not offered again.
    else SheetRow("Check on X", Icons.Globe) { app.reveal(talk.place, talk.name) }
    if (parcel.state == Going.FAILED && parcel.shots.isEmpty()) SheetRow("Write again", Icons.Edit) {
        app.hide()
        if (!talk.rewrite(parcel)) app.tell("Finish the message you’re writing first")
    }
    if (parcel.text.isNotEmpty()) SheetRow("Copy", Icons.Copy) { app.hide(); app.copyWords(parcel.text) }
    SheetRow("Remove", Icons.Trash, colors.danger) { app.hide(); talk.parcels -= parcel }
}

/** A photo, video or GIF the reader has chosen. */
@Composable
private fun Held(shot: Upload, modifier: Modifier) = Box(modifier.background(colors.field).semantics { contentDescription = shot.kind }, Alignment.Center) {
    shot.picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        ?: if (shot.url.isNotEmpty()) Picture(shot.url, 500, Modifier.fillMaxSize()) else Icon(Icons.Play, colors.quiet)
}

/** What can go with a message. X keeps the rest, such as a voice note, on its own page. */
@Composable
private fun AddSheet(app: App, talk: Talk) {
    SaveChatText(app, talk)
    SheetRow("Photos and videos", Icons.Photo) { app.hide(); app.attach(talk) }
    SheetRow("GIF", Icons.Gif) { app.open(GifScreen(talk)) }
    SheetRow("Voice messages and more on X", Icons.Globe) { app.reveal(talk.place, talk.name) }
}

/** The field above the bottom bar, with what is being answered or edited above it. */
@Composable
private fun Composer(app: App, talk: Talk, modifier: Modifier) = Column(modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)) {
    if (!talk.open && talk.known) {
        Pill("You can’t write here. Open on X", Modifier.align(Alignment.CenterHorizontally), quiet = true) { app.reveal(talk.place, talk.name) }
        return@Column
    }
    val focus = remember { FocusRequester() }
    val (answers, edits) = talk.answers to talk.edits
    LaunchedEffect(answers, edits) { if (answers != null || edits != null) { delay(250); runCatching { focus.requestFocus() } } }
    Row(verticalAlignment = Alignment.Bottom) {
        if (edits == null) Tap(Icons.Plus, "Add a photo or GIF", tint = colors.strong) { app.show { AddSheet(app, talk) } }
        val shape = RoundedCornerShape(24.dp)
        // What was written stays out of sight until it is proven again who is signed in. Typing goes on meanwhile.
        val proof by app.live!!.account.proof.collectAsState()
        val hidden = proof == 0L && (answers != null || edits != null || talk.shots.isNotEmpty() || talk.field.text.isNotEmpty())
        Column(Modifier.weight(1f).shadow(3.dp, shape).clip(shape).background(colors.card).border(1.dp, colors.divider, shape).drawWithContent { if (!hidden) drawContent() }.unreachable(hidden)) {
            if (answers != null || edits != null) Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (edits != null) Icons.Edit else Icons.Reply, colors.quiet, size = 16.dp)
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Label(if (edits != null) "Edit message" else if (answers!!.mine) "Replying to yourself" else "Replying to ${answers.from}", size = 13, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                    if (answers != null) Label(answers.words.text.ifEmpty { "Attachment" }, size = 13, color = colors.quiet, lines = 1)
                }
                Tap(Icons.Close, "Cancel", tint = colors.quiet, size = 16.dp) { if (edits != null) talk.endEdit() else talk.answers = null }
            }
            if (talk.shots.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 10.dp), Arrangement.spacedBy(8.dp)) {
                for (shot in talk.shots) Box {
                    Held(shot, Modifier.height(88.dp).aspectRatio(shot.ratio.coerceIn(.6f, 1.8f)).clip(RoundedCornerShape(12.dp)))
                    if (shot.state == "ready") Box(Modifier.align(Alignment.TopEnd).size(48.dp).clip(CircleShape).clickable(role = Role.Button) { if (!hidden) app.detach(talk, shot) }, Alignment.Center) {
                        Icon(Icons.Close, Color.White, Modifier.background(Color.Black.copy(.7f), CircleShape).padding(7.dp), 16.dp, "Remove")
                    }
                    else Box(Modifier.matchParentSize().background(Color.Black.copy(.3f), RoundedCornerShape(12.dp)), Alignment.Center) { Ring() }
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                BasicTextField(talk.field, { if (it.text.length <= TEXT_MAX) talk.field = it }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Message" }, textStyle = style(16, colors.text, height = 21f),
                    maxLines = 6, cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { inner ->
                    Box(Modifier.heightIn(min = 46.dp).padding(horizontal = 14.dp, vertical = 12.dp), Alignment.CenterStart) {
                        if (talk.field.text.isEmpty()) Label("Message", Modifier.clearAndSetSemantics { }, 16, colors.quiet, lines = 1)
                        inner()
                    }
                }
                if ((talk.field.text.isNotBlank() || talk.shots.isNotEmpty()) && talk.shots.all { it.state == "ready" }) Box(Modifier.size(46.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { if (!hidden) app.send(talk) }, Alignment.Center) {
                    Box(Modifier.size(34.dp).background(colors.action, CircleShape), Alignment.Center) { Icon(if (edits != null) Icons.Check else Icons.ArrowUp, colors.onAction, size = 20.dp, label = if (edits != null) "Save" else "Send") }
                }
            }
        }
    }
}

/** What X's page can hand over in one piece. */
internal const val TEXT_MAX = 8_000
