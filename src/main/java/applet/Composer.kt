package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.FailureCode
import computer.nirvana.moksha.runtime.FileFailure
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keep picked files local until Attach. X holds uploaded media by its thread position.
 * A draft keeps the words, never the temporary grants.
 */
@Stable
class ComposerScreen(val draft: Draft) : Screen {
    override val key = "composer"
    override val place = draft.place
    override val bare = true
    override val rises = true

    /** What is open over the composer: "gifs", "people", "time" or "alt". */
    var panel by mutableStateOf("")
    var shot by mutableStateOf<Upload?>(null)
    private var asking by mutableStateOf(false)
    /** X's composer is open for this draft, and holds nothing from before. */
    private var open by mutableStateOf(false)
    private var done = false
    private var typing = true
    private var attaching by mutableStateOf(false)

    override fun back(): Boolean {
        if (attaching) return true
        if (panel.isNotEmpty()) { panel = ""; return true }
        if (done || draft.empty) return false
        asking = true
        return true
    }

    /** An empty one leaves nothing behind. */
    override fun close(live: Live) {
        for (part in draft.parts) releasePending(live, part)
        if (!done && draft.empty) live.discard(draft)
    }

    private fun releasePending(live: Live, part: Piece) {
        for (upload in part.shots.filter { it.pending != null }) {
            part.shots.remove(upload)
            release(live, upload)
        }
    }

    private fun release(live: Live, upload: Upload) {
        val file = upload.pending ?: return
        upload.pending = null
        live.account.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { runCatching { live.session.release(file) } }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = LocalFocusManager.current
        LaunchedEffect(live) { settle(app, live) }
        LaunchedEffect(live) {
            if (draft.bereft) { draft.bereft = false; app.tell("X let go of your pictures. Choose them again.") }
            (draft.replyTo ?: draft.quote)?.takeIf { it.bare }?.let { live.other(it.id, draft) }?.let(draft::fill)
        }
        LaunchedEffect(live) { snapshotFlow { draft.json().toString() }.collectLatest { delay(400); if (!done) live.drafts.keep(draft, Stage.OPEN) } }
        // Sent right after a start, the page is gone before the keyboard it asked for comes up.
        val keys = LocalSoftwareKeyboardController.current
        DisposableEffect(keys) { onDispose { keys?.hide() } }
        LaunchedEffect(asking) { if (asking) { asking = false; focus.clearFocus(); leaving(app, live) } }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            when (panel) {
                "gifs" -> GifPanel(app, live, this@ComposerScreen)
                "people" -> TagPanel(app, live, this@ComposerScreen)
                "time" -> TimePanel(draft.at, draft.scheduled.isEmpty(), { panel = "" }) { at -> draft.at = at; panel = "" }
                "edit" -> shot?.let { PhotoEditor(it) { panel = "" } }
                "alt" -> shot?.let { AltPanel(it) { panel = "" } }
                else -> Page(app, live)
            }
        }
    }

    /** Follows X's composer: whether it is open, and how the pictures are doing there. */
    private suspend fun settle(app: App, live: Live) {
        val info = live.feeds.info("composer")
        // A picture may be placed after X's last word about it.
        snapshotFlow { info.value to draft.parts.sumOf { part -> part.shots.count { it.placed } } }.collect { (now) ->
            val here = now?.optBoolean("open") == true && now.optString("at") == place.path
            if (!here) return@collect
            val media = now.media()
            if (!open) {
                val shots = draft.parts.map { part -> part.shots.filter { it.placed }.map { it.tile } }
                // X keeps what was not sent. Pictures of another draft must not go out with this one.
                val other = media.map { post -> post.map { it.id } }.dropLastWhile { it.isEmpty() } != shots.dropLastWhile { it.isEmpty() }
                val leftover = other || draft.at == 0L && now.optBoolean("scheduled")
                if (leftover && draft.unsent.isEmpty() && draft.scheduled.isEmpty()) {
                    if (shots.any { it.isNotEmpty() }) { draft.parts.forEach { releasePending(live, it); it.shots.clear(); it.tagged.clear() }; app.tell("X let go of your pictures. Choose them again.") }
                    live.web.again(place)
                    if (live.feeds.info("composer").value?.media()?.any { it.isNotEmpty() } == true) return@collect
                }
                open = true
            }
            val tiles = media.flatten().associateBy { it.id }
            for (shot in draft.parts.flatMap { it.shots }) tiles[shot.tile]?.let { shot.state = it.state; if (shot.kind == "video" && it.photo) shot.kind = "photo" }
        }
    }

    private suspend fun ready(app: App, live: Live): Boolean {
        val there = open || withTimeoutOrNull(12_000) { snapshotFlow { open }.first { it } } == true
        if (!there) { app.tell("X isn’t ready yet. Try again in a moment."); app.scope.launch { live.web.again(place) } }
        return there
    }

    private fun leaving(app: App, live: Live) {
        if (draft.pending) return app.ask("Leave picked files?", "Unattached files and photo edits will be lost. You can still save your words.", "Remove files") {
            draft.parts.forEach { releasePending(live, it) }
            if (draft.empty) app.back() else leaving(app, live)
        }
        val said = if (draft.scheduled.isEmpty()) "You can save this to send later from your drafts." else "The scheduled post stays as it was."
        if (draft.scheduled.isNotEmpty()) return app.ask("Discard changes?", said, "Discard") { drop(app, live) }
        app.ask("Save post?", said, "Save", "Delete", { drop(app, live) }) { done = true; app.back(); app.shelve(draft) }
    }

    private fun drop(app: App, live: Live) { done = true; live.discard(draft); app.back() }

    private fun send(app: App) {
        val live = app.live ?: return
        val owner = live.account.self?.id ?: return
        val destination = draft.destination(live.account.self)
        fun current() = !done && app.visits.top === this && app.live === live && live.account.shown &&
            live.account.self?.id == owner && (draft.owner.isEmpty() || draft.owner == owner) && draft.ready
        if (!current()) return

        fun submit(end: Long = 0L) {
            if (!current()) return
            if (draft.destination(live.account.self) != destination) {
                app.tell("Review the new audience before posting.")
                return
            }
            if (end != 0L && !validEnd(System.currentTimeMillis(), end)) {
                app.tell("The poll needs a later end time. Review it again.")
                return
            }
            done = true
            app.send(draft, end)
            app.back()
        }

        val poll = draft.poll
        if (poll != null && poll.minutes != 1_440) {
            val end = pollEnd(System.currentTimeMillis(), poll.minutes)
            val time = date("EEEEdMMMyyyyjmm", end)
            val action = if (draft.replyTo == null) "Post" else "Reply"
            app.ask("End poll on $time?", "X offers quarter-hour endings. This is the closest available time.", action) { submit(end) }
            return
        }
        val missing = if (app.reading.remindAlt) draft.undescribed() else null
        if (missing == null) return submit()
        val action = if (draft.at > 0) "Schedule" else if (draft.replyTo != null) "Reply" else "Post"
        app.ask("Missing image description", "A description helps people who can’t see the image.", "$action anyway", "Describe", {
            if (current() && draft.undescribed() === missing) {
                shot = missing
                panel = "alt"
            }
        }) { if (panel.isEmpty()) submit() }
    }

    @Composable
    private fun ColumnScope.Page(app: App, live: Live) {
        val self = live.account.self
        val focus = LocalFocusManager.current
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Close, "Close") { app.back() }
            Spacer(Modifier.weight(1f))
            if (!attaching && draft.empty && draft.replyTo == null && draft.quote == null) Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button) { app.back(); app.unsent() }.padding(horizontal = 14.dp), Alignment.Center) {
                Label("Drafts", size = 15, color = colors.accent, weight = FontWeight.Bold)
            }
            if (draft.pending || attaching) Pill(if (attaching) "Preparing…" else "Attach to X", enabled = !attaching) {
                focus.clearFocus()
                attachPicked(app, live)
            } else Pill(if (draft.at > 0) "Schedule" else if (draft.replyTo != null) "Reply" else if (draft.thread) "Post all" else "Post", fill = colors.action, ink = colors.onAction, enabled = draft.ready, height = 36.dp) { focus.clearFocus(); send(app) }
        }
        Label(draft.destination(self), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), 14, colors.quiet)
        val current = draft.part
        val field = current.field
        val word = if (live.account.shown && !current.tooLong) current.word() else ""
        val people = offers(live, word)
        val topics = if (word.startsWith("#")) {
            val rows = live.feeds.follow(Site.forYou.list).rows
            remember(rows, word) {
                topicSuggestions(word, rows.asSequence().take(100).mapNotNull { it.post }
                    .filter { it.anyone && it.author.open && !it.ad && !it.sensitive && !live.feeds.unavailable(it.id) }
                    .flatMap { it.words.spans })
            }
        } else emptyList()
        fun select(value: String) {
            if (app.live === live && live.account.shown && current === draft.part && current.field == field) current.complete(word, value)
        }
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            if (draft.at > 0) Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Change the time") { focus.clearFocus(); panel = "time" }.padding(start = 56.dp, end = 12.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Calendar, colors.quiet, size = 16.dp)
                Label("Will send on ${date("EEEdMMMyyyyjmm", draft.at)}", Modifier.padding(start = 8.dp), 14, colors.quiet)
            }
            draft.replyTo?.let { Parent(app, it) }
            val requesters = remember { HashMap<Piece, FocusRequester>() }
            draft.parts.forEachIndexed { index, part ->
                key(part) {
                    val asked = requesters.getOrPut(part) { FocusRequester() }
                    LaunchedEffect(draft.part === part, app.sheet == null) { if (draft.part === part && typing && app.sheet == null) asked.requestFocus() }
                    PartRow(app, live, self, index, part, asked)
                }
            }
            draft.quote?.let { QuoteCard(app, it, Modifier.padding(start = 56.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) }
            Spacer(Modifier.fillMaxWidth().height(48.dp))
        }
        if (people.isNotEmpty() || topics.isNotEmpty()) {
            Divider()
            LazyColumn(Modifier.heightIn(max = 192.dp)) {
                items(people, { it.handle }) { author -> PersonLine(author) { select("@${author.handle}") } }
                items(topics, { it }) { topic ->
                    Label(topic, Modifier.fillMaxWidth().clickable(role = Role.Button) { select(topic) }
                        .padding(horizontal = 16.dp, vertical = 14.dp), 16, colors.link)
                }
            }
        } else Tools(app, live)
    }

    /** X offers people for a name that is typed into its own field. */
    @Composable
    private fun offers(live: Live, word: String): List<Author> {
        if (!word.startsWith("@")) return emptyList()
        val info = remember(live, word) { live.feeds.info("mention:$word") }
        DisposableEffect(live, word) { onDispose { live.feeds.drop("mention:$word") } }
        LaunchedEffect(live, word, open) {
            if (!open) return@LaunchedEffect
            delay(200)
            if (draft.parts.all { it.shots.isEmpty() }) live.web.at(place) {
                if (live.account.shown && draft.part.word() == word) live.actions.compose("mention", JSONObject().put("index", 0).put("text", word))
            }
        }
        return info.value?.optJSONArray("people").items(Read::author)
            .filter { Handle.matches(it.handle) }.distinctBy { it.handle.lowercase() }.take(8)
    }

    @Composable
    private fun Parent(app: App, post: Post) {
        val line = colors.line
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(line, Offset(31.dp.toPx(), 56.dp.toPx()), Size(2.dp.toPx(), size.height - 56.dp.toPx())) }.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
            Row {
                Avatar(post.author.avatar, 40.dp, square = post.author.square)
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Byline(post, Modifier.fillMaxWidth(), small = true)
                    if (post.bare) Unread(Modifier.clickable(role = Role.Button) { app.post(post) }) else Row {
                        Linked(post.words, 16, 21f, Modifier.weight(1f), lines = 12)
                        post.media.firstOrNull()?.let { Picture(it.image, with(LocalDensity.current) { 80.dp.roundToPx() }, Modifier.padding(start = 8.dp).size(80.dp), RoundedCornerShape(12.dp), it.alt.ifEmpty { "Picture" }) }
                    }
                }
            }
            Row(Modifier.padding(start = 48.dp, top = 10.dp, bottom = 10.dp)) {
                Label("Replying to ", size = 15, color = colors.quiet)
                Label("@${post.author.handle}", size = 15, color = colors.link, lines = 1)
            }
        }
    }

    @Composable
    private fun PartRow(app: App, live: Live, self: Self?, index: Int, part: Piece, asked: FocusRequester) {
        val line = colors.line
        val last = index == draft.parts.lastIndex
        val poll = if (index == 0) draft.poll else null
        val hint = when {
            poll != null -> "Ask a question..."
            index > 0 -> "Add another post"
            draft.replyTo != null -> "Post your reply"
            draft.quote != null || part.shots.isNotEmpty() -> "Add a comment..."
            else -> "What’s happening?"
        }
        Row(Modifier.fillMaxWidth().alpha(if (draft.part === part) 1f else .5f).drawBehind {
            if (!last) drawRect(line, Offset(31.dp.toPx(), 52.dp.toPx()), Size(2.dp.toPx(), size.height - 52.dp.toPx()))
        }.padding(start = 12.dp, top = 8.dp)) {
            Avatar(self?.avatar.orEmpty(), 40.dp)
            Column(Modifier.weight(1f).padding(start = 8.dp, end = 12.dp)) {
                val accent = colors.accent
                val over = colors.danger.copy(alpha = .25f)
                val paint = remember(accent, over) { Paint(accent, over) }
                BasicTextField(part.field, part::edit, Modifier.fillMaxWidth().heightIn(min = 44.dp).focusRequester(asked)
                    .onFocusChanged { if (it.isFocused) { typing = true; draft.active = draft.parts.indexOf(part).coerceAtLeast(0) } }.semantics { contentDescription = hint },
                    textStyle = style(18, colors.text, height = 24f), cursorBrush = SolidColor(accent), visualTransformation = paint,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { inner ->
                    Box(Modifier.padding(vertical = 9.dp)) {
                        if (part.text.isEmpty()) Label(hint, Modifier.clearAndSetSemantics { }, size = 18, color = colors.quiet, height = 24f)
                        inner()
                    }
                }
                FieldLimit(part)
                if (draft.thread && !attaching && part.shots.all { it.pending != null }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("Post ${index + 1} of ${draft.parts.size}", Modifier.weight(1f), 14, colors.quiet)
                        if (index > 0 && draft.parts[index - 1].shots.all { it.pending != null }) Pill("Move up", quiet = true) { draft.move(part, -1) }
                        if (!last && draft.parts[index + 1].shots.all { it.pending != null }) Pill("Move down", quiet = true) { draft.move(part, 1) }
                    }
                }
                Shots(app, live, index, part)
                if (poll != null) PollBox(app, poll) { draft.poll = null }
            }
            if (index > 0 && !attaching) Tap(Icons.Close, "Remove post ${index + 1}", tint = colors.quiet, size = 18.dp) { removePart(live, index) }
        }
    }

    private fun removePart(live: Live, index: Int) {
        releasePending(live, draft.parts[index])
        val held = draft.parts.any { piece -> piece.shots.any { it.placed } }
        draft.parts.removeAt(index)
        draft.active = (index - 1).coerceAtLeast(0)
        // X has the pictures by the place of their post, so its composer loses that post too.
        if (held) live.account.scope.launch { live.web.at(place) { live.actions.compose("remove", JSONObject().put("index", index)) } }
    }

    @Composable
    private fun Shots(app: App, live: Live, index: Int, part: Piece) {
        if (part.shots.isEmpty()) return
        val focus = LocalFocusManager.current
        val single = part.shots.size == 1
        if (part.shots.any { it.pending != null }) Label("Review the order, then attach within five minutes. Attach before tagging people.", size = 14, color = colors.quiet)
        Row(Modifier.padding(top = 4.dp).then(if (single) Modifier else Modifier.horizontalScroll(rememberScrollState())), Arrangement.spacedBy(8.dp)) {
            part.shots.forEach { shot -> key(shot) {
                val shape = RoundedCornerShape(12.dp)
                val size = if (single) Modifier.widthIn(max = 480.dp).fillMaxWidth().aspectRatio(shot.ratio.coerceIn(.6f, 2.6f)) else Modifier.size(200.dp * shot.ratio.coerceIn(.6f, 1.4f), 200.dp)
                val name = when (shot.kind) { "gif" -> "GIF"; "video" -> "Video"; else -> "Photo" }
                Column(Modifier.then(if (single) Modifier.fillMaxWidth() else Modifier)) {
                    Box(size.clip(shape).background(colors.field)) {
                        if (shot.picture != null) Image(photoPreview(shot), shot.alt.ifEmpty { name }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else if (shot.url.isNotEmpty()) Picture(shot.url, 700, Modifier.fillMaxSize(), label = shot.alt.ifEmpty { name })
                        else if (shot.state != "busy") Icon(if (shot.kind == "video") Icons.Play else Icons.Photo, colors.quiet, Modifier.align(Alignment.Center), 40.dp, name)
                        if (shot.kind == "gif") Tag("GIF", Modifier.align(Alignment.BottomStart))
                        Box(Modifier.align(Alignment.TopEnd).size(48.dp).clip(CircleShape).clickable(role = Role.Button) { removeShot(app, live, index, part, shot) }, Alignment.Center) {
                            Icon(Icons.Close, Color.White, Modifier.background(Color.Black.copy(.7f), CircleShape).padding(7.dp), 16.dp, "Remove $name")
                        }
                        if (!attaching && shot.kind != "video") Box(Modifier.align(Alignment.BottomEnd).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Describe this picture") { focus.clearFocus(); this@ComposerScreen.shot = shot; panel = "alt" }.padding(8.dp), Alignment.Center) {
                            Label(if (shot.alt.isEmpty()) "+ALT" else "ALT ✓", Modifier.background(Color.Black.copy(.7f), CircleShape).padding(horizontal = 11.dp, vertical = 5.dp), 12, Color.White, family = Mono)
                        }
                        if (shot.state == "busy") Box(Modifier.matchParentSize().background(Color.Black.copy(.35f)), Alignment.Center) { Ring() }
                        if (shot.state == "failed") Column(Modifier.matchParentSize().background(Color.Black.copy(.6f)), Arrangement.Center, Alignment.CenterHorizontally) {
                            Label("X couldn’t take this", size = 15, color = Color.White, weight = FontWeight.Bold)
                            Pill("Try again", fill = Color.White, ink = Color.Black) { live.account.scope.launch { live.web.at(place) { live.actions.compose("retry", JSONObject().put("tile", shot.tile)) } } }
                        }
                    }
                    if (!attaching && shot.pending != null) {
                        val at = part.shots.indexOf(shot)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (part.shots.getOrNull(at - 1)?.pending != null) Tap(Icons.Left, "Move earlier") { part.shift(shot, -1) }
                            if (shot.picture != null) Pill(if (shot.edit == Adjustment()) "Edit" else "Edited", quiet = true) {
                                focus.clearFocus()
                                this@ComposerScreen.shot = shot
                                panel = "edit"
                            }
                            if (part.shots.getOrNull(at + 1)?.pending != null) Tap(Icons.Right, "Move later") { part.shift(shot, 1) }
                        }
                    }
                }
            } }
        }
        if (!attaching && part.shots.all { it.placed } && part.shots.any { it.kind != "gif" }) Row(Modifier.clickable(role = Role.Button) { focus.clearFocus(); panel = "people" }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Person, colors.accent, size = 18.dp)
            Label(if (part.tagged.isEmpty()) "Tag people" else part.tagged.joinToString { "@${it.handle}" }, Modifier.padding(start = 6.dp), 14, colors.accent, lines = 1)
        }
    }

    private fun removeShot(app: App, live: Live, index: Int, part: Piece, shot: Upload) {
        if (attaching) return
        if (shot.pending != null) {
            part.shots.remove(shot)
            release(live, shot)
            return
        }
        if (!shot.placed) return
        app.scope.launch {
            if (shot !in part.shots) return@launch
            part.shots.remove(shot)
            if (part.shots.isEmpty()) part.tagged.clear()
            // Without its answer nobody knows what X still holds, so sending checks the pictures again.
            if (live.web.at(place) { live.actions.compose("detach", JSONObject().put("tile", shot.tile)) } != true) app.tell("X still holds this picture. Close the draft and start again.")
        }
    }

    /** The website's composer must be open first, because a picked file is lent only to the page that is open then. */
    fun pick(app: App, live: Live) {
        if (attaching) return
        val owner = live.account.self?.id ?: return
        val part = draft.part
        attaching = true
        app.scope.launch {
            try {
                if (!ready(app, live)) return@launch
                val files = live.session.pickFiles(TYPES, multiple = true)
                val unused = files.toMutableList()
                try {
                    if (!live.account.prove() || !live.account.shown || live.account.self?.id != owner ||
                        app.visits.top !== this@ComposerScreen || part !in draft.parts) return@launch
                    val room = (SHOTS_MAX - part.shots.size).coerceAtLeast(0)
                    if (files.size > room) app.tell("A post can have $SHOTS_MAX photos or videos")
                    for (file in files.take(room)) {
                        val picture = try { live.session.preview(file, 1024, 1024).asImageBitmap() }
                            catch (_: ClientFailure) { null } catch (_: FileFailure) { null }
                        if (!live.account.shown || live.account.self?.id != owner || app.visits.top !== this@ComposerScreen) break
                        part.shots += Upload(if (picture == null) "video" else "photo", picture, "", picture?.let { it.width.toFloat() / it.height } ?: 1.6f)
                            .apply { pending = file; state = "picked" }
                        unused.remove(file)
                    }
                } finally { withContext(NonCancellable) { unused.forEach { runCatching { live.session.release(it) } } } }
            } catch (failure: FileFailure) {
                if (failure.code != FailureCode.cancelled) app.tell("Couldn’t open your photos")
            } catch (_: ClientFailure) { app.tell("Couldn’t open your photos") }
            finally { attaching = false }
        }
    }

    private fun attachPicked(app: App, live: Live) {
        if (attaching) return
        val owner = live.account.self?.id ?: return
        attaching = true
        app.scope.launch {
            try {
                for (part in draft.parts.toList()) for (upload in part.shots.toList()) {
                    val grant = upload.pending ?: continue
                    if (!live.account.prove() || !live.account.shown || live.account.self?.id != owner ||
                        app.visits.top !== this@ComposerScreen || upload !in part.shots || part !in draft.parts) return@launch
                    if (android.os.SystemClock.elapsedRealtime() >= grant.expiresMs) {
                        app.tell("The file expired. Remove it and choose it again.")
                        return@launch
                    }
                    upload.state = "busy"
                    live.withPhoto(app, upload) { file ->
                        place(app, live, part, upload, "attach", JSONObject().put("files", JSONArray(listOf(file.handle))))
                    }
                    release(live, upload)
                    if (!upload.placed) return@launch
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                app.tell("Attachment interrupted. Check the draft on X before continuing.")
            } finally {
                for (part in draft.parts) for (upload in part.shots) if (upload.pending != null) upload.state = "picked"
                attaching = false
            }
        }
    }

    /** Puts a picture or GIF into X's composer. */
    suspend fun place(app: App, live: Live, part: Piece, shot: Upload, how: String, args: JSONObject) {
        val taken = live.web.at(place) {
            // X needs the post of a thread before it can hold a picture for it.
            if (draft.thread && !live.arrange(draft)) return@at ""
            val index = draft.parts.indexOf(part)
            if (index < 0 || shot !in part.shots || app.visits.top !== this@ComposerScreen) return@at ""
            val known = draft.parts.flatMap { it.shots }.map { it.tile }
            if (!live.actions.compose(how, args.put("index", index))) return@at ""
            val info = live.feeds.info("composer")
            withTimeoutOrNull(3_000) { snapshotFlow { info.value?.media()?.getOrNull(index)?.lastOrNull { it.id !in known }?.id }.filterNotNull().first() }
        }
        if (!taken.isNullOrEmpty()) shot.tile = taken
        else { part.shots.remove(shot); app.tell(if (shot.kind == "gif") "X didn’t take this GIF" else "X didn’t take this file. It can be 16 MB at most.") }
    }

    @Composable
    private fun Tools(app: App, live: Live) {
        val focus = LocalFocusManager.current
        val keys = LocalSoftwareKeyboardController.current
        val part = draft.part
        if (draft.open) {
            Divider()
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { keys?.hide(); app.show { AudienceSheet(app, draft.audience) { draft.audience = it } } }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Globe, colors.accent, size = 18.dp)
                Label(audienceLine(draft.audience), Modifier.padding(start = 8.dp), 15, colors.accent, FontWeight.Bold, 1)
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val gif = part.shots.any { it.kind == "gif" }
            val polling = draft.poll != null
            Tool(Icons.Photo, "Photos and videos", !attaching && !polling && !gif && part.shots.size < SHOTS_MAX) { focus.clearFocus(); pick(app, live) }
            Tool(Icons.Gif, "GIF", !attaching && !polling && part.shots.isEmpty()) { focus.clearFocus(); app.scope.launch { if (ready(app, live)) panel = "gifs" } }
            if (draft.replyTo == null && draft.quote == null) {
                Tool(Icons.Poll, "Poll", !attaching && !polling && draft.at == 0L && !draft.thread && part.shots.isEmpty()) { draft.poll = Poll() }
                Tool(Icons.Clock, "Schedule", !attaching && !polling && !draft.thread) { focus.clearFocus(); panel = "time" }
            }
            Spacer(Modifier.weight(1f))
            Counter(part.text)
            if (draft.quote == null && draft.scheduled.isEmpty()) {
                Spacer(Modifier.width(8.dp))
                // Always at the end, so that X's pictures keep their posts.
                val more = !attaching && !part.empty && draft.poll == null && draft.at == 0L && draft.parts.size < THREAD_MAX
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(more, role = Role.Button) { draft.parts += Piece(); draft.active = draft.parts.lastIndex }, Alignment.Center) {
                    Icon(Icons.Plus, colors.onAction, Modifier.alpha(if (more) 1f else .5f).background(colors.accent, CircleShape).padding(5.dp), 16.dp, "Add a post")
                }
            }
        }
    }

    @Composable
    private fun Tool(glyph: Glyph, name: String, enabled: Boolean, action: () -> Unit) =
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, colors.accent, Modifier.alpha(if (enabled) 1f else .4f), 21.dp, name) }

    companion object { val TYPES = listOf("image/jpeg", "image/png", "image/webp", "image/gif", "video/mp4", "video/quicktime") }
}

@Composable
internal fun FieldLimit(part: Piece) {
    if (part.tooLong || part.text.length > FIELD_MAX) {
        val warning = if (part.text.length > FIELD_MAX) "Shorten this draft." else "Edit skipped. Try a shorter edit."
        Label("$warning Each field holds 4,000 text units. Some emoji count twice.",
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp), 14, colors.danger)
    }
}

private val Handle = Regex("[A-Za-z0-9_]{1,15}")
private val Topic = Regex("""#[\p{L}\p{M}\p{N}_]{1,49}""")
private val Marked = Regex("""(?<![\p{L}\p{M}\p{N}_@#/])(?:@[A-Za-z0-9_]{1,15}|#[\p{L}\p{M}\p{N}_]{0,49})""")

internal fun topicSuggestions(word: String, spans: Sequence<Span>): List<String> =
    spans.filter { it.kind == "tag" && it.to.startsWith(word, true) && Topic.matches(it.to) }
        .map { it.to }.distinctBy { it.lowercase() }.take(8).toList()

/** Only offer a replacement at the end of a token, outside email addresses and links. */
internal fun Piece.word(): String {
    val end = field.selection.end
    if (!field.selection.collapsed || end == 0 || text.getOrNull(end)?.let { it.isLetterOrDigit() || it == '_' } == true) return ""
    val before = text.take(end)
    val token = before.takeLastWhile { !it.isWhitespace() }
    if ("://" in token || token.startsWith("www.", true)) return ""
    return Marked.findAll(token).lastOrNull()?.takeIf { it.range.last == token.lastIndex }?.value.orEmpty()
}

internal fun Piece.complete(expected: String, value: String) {
    if (expected.isEmpty() || word() != expected || expected.first() != value.firstOrNull()) return
    val end = field.selection.end
    val start = end - expected.length
    val insert = if (end == text.length) "$value " else value
    edit(TextFieldValue(text.replaceRange(start, end, insert), TextRange(start + insert.length)))
}

/** Colours names, tags and links while they are typed, and marks what is too much. */
class Paint(private val accent: Color, private val over: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val words = text.text
        val shown = AnnotatedString.Builder(words).apply {
            for (range in Marked.findAll(words).map { it.range } + words.links()) addStyle(SpanStyle(accent), range.first, range.last + 1)
            if (words.length > POST_MAX / 2 && words.weight() > POST_MAX) addStyle(SpanStyle(background = over), words.limit(), words.length)
        }.toAnnotatedString()
        return TransformedText(shown, OffsetMapping.Identity)
    }
    override fun equals(other: Any?) = other is Paint && other.accent == accent && other.over == over
    override fun hashCode() = accent.hashCode()
}

/** The first place where the text is too long. */
private fun String.limit(): Int {
    var low = 0
    var high = length
    while (low < high) { val middle = (low + high + 1) / 2; if (take(middle).weight() <= POST_MAX) low = middle else high = middle - 1 }
    return low
}

/** The ring that fills while typing. Near the end it says how much is left. */
@Composable
fun Counter(text: String) {
    val used = remember(text) { text.weight() }
    val left = POST_MAX - used
    val rest = colors.line
    val fill = if (left <= 20) colors.warning else colors.accent
    Box(Modifier.size(32.dp).semantics { contentDescription = if (left >= 0) "$left characters left" else "${-left} characters too many" }, Alignment.Center) {
        if (left > -10) Spacer(Modifier.size(if (left <= 20) 30.dp else 20.dp).drawBehind {
            val stroke = Stroke(2.dp.toPx())
            drawCircle(rest, size.minDimension / 2 - stroke.width / 2, style = stroke)
            val tint = if (left < 0) Color.Transparent else fill
            drawArc(tint, -90f, 360f * (used.toFloat() / POST_MAX).coerceIn(0f, 1f), false, Offset(stroke.width / 2, stroke.width / 2), Size(size.width - stroke.width, size.height - stroke.width), style = stroke)
        })
        if (left <= 20) Label("$left", Modifier.clearAndSetSemantics { }, 12, if (left < 0) colors.danger else colors.quiet, lines = 1)
    }
}

const val EVERYONE = "Everyone"
val Audiences = listOf(EVERYONE, "Verified accounts", "Accounts you follow", "Only accounts you mention", "Accounts you follow & who they follow")

fun audienceLine(who: String) = when (who) {
    EVERYONE -> "Everyone can reply"
    "Only accounts you mention" -> "Only accounts you mention can reply"
    else -> "${who.replace("&", "and")} can reply"
}

@Composable
fun AudienceSheet(app: App, now: String, choose: (String) -> Unit) {
    SheetTitle("Who can reply?")
    Label("Pick who can reply to this post. Anyone mentioned can always reply.", Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp), 15, colors.quiet)
    for (who in Audiences) Option(who.replace("&", "and"), now == who) { app.hide(); choose(who) }
}

@Composable
fun PersonLine(author: Author, choose: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = choose).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(author.avatar, 40.dp, square = author.square)
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Label(author.name, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, 1); Seals(author) }
            Label("@${author.handle}", size = 15, color = colors.quiet, lines = 1)
        }
    }
