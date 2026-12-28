package applet

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
 * Writing a post, a reply, a quote or a thread. Picked files stay on the phone until they are needed, and then X holds
 * them by their place in the thread. A draft keeps the words, never the files, which are only lent for a few minutes.
 */
@Stable
class ComposerScreen(val draft: Draft, first: String = "") : Screen {
    override val key = "composer"
    override val place = draft.place
    override val bare = true
    override val alone = true
    override val rises = true

    /** What is open over the composer: "gifs", "people", "time", "edit" or "alt". */
    var panel by mutableStateOf(first)
    var shot by mutableStateOf<Upload?>(null)
    internal val scroll = ScrollState(0)
    private var asking by mutableStateOf(false)
    /** X's composer is open for this draft, and holds nothing from before. */
    internal var open by mutableStateOf(false)
        private set
    private var done = false
    /** The words had the keyboard, so they get it back after something else was open. */
    internal var typing = true
    /** Files are being opened or are on their way to X. */
    internal var attaching by mutableStateOf(false)
        private set
    /** The reader is on X itself with this draft. */
    private var visiting = false
    /** What a page over the composer does about Back when it holds something unsaved. */
    private var guard: (() -> Unit)? = null

    override fun back(): Boolean {
        if (attaching) return true
        if (panel.isNotEmpty()) { guard?.invoke() ?: run { panel = "" }; return true }
        if (done || draft.empty) return false
        asking = true
        return true
    }

    @Composable
    internal fun Guard(leave: () -> Unit) {
        val now by rememberUpdatedState(leave)
        DisposableEffect(Unit) {
            val mine = { now() }
            guard = mine
            onDispose { if (guard === mine) guard = null }
        }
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
        LaunchedEffect(live) { hurry(app, live) }
        LaunchedEffect(live) {
            if (draft.bereft) { draft.bereft = false; app.tell("X let go of your pictures. Choose them again.") }
            (draft.replyTo ?: draft.quote)?.takeIf { it.bare }?.let { live.other(it.id, draft) }?.let(draft::fill)
        }
        LaunchedEffect(live) { snapshotFlow { draft.json().toString() }.collectLatest { delay(400); if (!done) live.drafts.keep(draft, Stage.OPEN) } }
        // Sent right after a start, the page is gone before the keyboard it asked for comes up.
        val keys = LocalSoftwareKeyboardController.current
        DisposableEffect(keys) { onDispose { keys?.hide() } }
        LaunchedEffect(asking) { if (asking) { asking = false; focus.clearFocus(); leaving(app, live) } }
        AnimatedContent(panel, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(), { Motion.over(targetState.isNotEmpty()) }, label = "composer") { over ->
            Column(Modifier.fillMaxSize()) {
                val close = { panel = "" }
                when (over) {
                    "gifs" -> GifPanel(app, live, this@ComposerScreen)
                    "people" -> TagPanel(app, live, this@ComposerScreen)
                    "time" -> TimePanel(app, draft.at, draft.scheduled.isEmpty(), live.feeds.info("scheduled").value?.optJSONArray("posts")?.length(), { queue(app, live, 1) }, close) { at -> draft.at = at; panel = "" }
                    "edit" -> shot?.let { PhotoEditor(app, this@ComposerScreen, it, close) }
                    "alt" -> shot?.let { AltPanel(app, this@ComposerScreen, it, close) }
                    else -> ComposerPage(app, live, this@ComposerScreen)
                }
            }
        }
    }

    /** Follows X's composer: whether it is open, and how the pictures are doing there. */
    private suspend fun settle(app: App, live: Live) {
        val info = live.feeds.info("composer")
        // A picture may be placed after X's last word about it.
        snapshotFlow { info.value to draft.parts.sumOf { part -> part.shots.count { it.placed } } }.collect { (now) ->
            val here = now?.optBoolean("open") == true && now.optString("at") == place.path
            if (!here || visiting) return@collect
            val media = now.media()
            if (!open) {
                val shots = draft.parts.map { part -> part.shots.filter { it.placed }.map { it.tile } }
                // X keeps what was not sent. Pictures of another draft must not go out with this one.
                val other = media.map { post -> post.map { it.id } }.dropLastWhile { it.isEmpty() } != shots.dropLastWhile { it.isEmpty() }
                val leftover = other || draft.at == 0L && now.optBoolean("scheduled")
                if (leftover && draft.unsent.isEmpty() && draft.scheduled.isEmpty()) {
                    if (shots.any { it.isNotEmpty() }) { letGo(live); app.tell("X let go of your pictures. Choose them again.") }
                    live.web.again(place)
                    if (live.feeds.info("composer").value?.media()?.any { it.isNotEmpty() } == true) return@collect
                }
                open = true
            }
            val tiles = media.flatten().associateBy { it.id }
            for (shot in draft.parts.flatMap { it.shots }) tiles[shot.tile]?.let { shot.state = it.state; if (shot.kind == "video" && it.photo) shot.kind = "photo" }
        }
    }

    private fun letGo(live: Live) = draft.parts.forEach { releasePending(live, it); it.shots.clear(); it.tagged.clear() }

    /** Picked files are only lent for a few minutes. Before that time is over X gets them, so none has to be chosen twice. */
    private suspend fun hurry(app: App, live: Live) {
        while (true) {
            delay(5_000)
            val ends = draft.parts.flatMap { it.shots }.mapNotNull { it.pending?.expiresMs }.minOrNull() ?: continue
            val left = ends - SystemClock.elapsedRealtime()
            // An open editor gets most of what is left.
            val soon = left < if (panel == "edit" || panel == "alt") 15_000 else 60_000
            if (left > 0 && soon && !attaching && app.visits.top === this) { if (panel == "edit") panel = ""; attach(app, live) }
        }
    }

    internal suspend fun ready(app: App, live: Live): Boolean {
        val there = open || withTimeoutOrNull(12_000) { snapshotFlow { open }.first { it } } == true
        if (!there) { app.tell("X isn’t ready yet. Try again in a moment."); app.scope.launch { live.web.again(place) } }
        return there
    }

    // Leaving

    /** Opens the drafts, or the posts that wait for their time, once it is settled what becomes of this one. */
    internal fun queue(app: App, live: Live, tab: Int) {
        if (attaching) return
        val go = { app.open(UnsentScreen(tab)) }
        if (draft.empty) { panel = ""; app.back(); go() } else leaving(app, live, go)
    }

    private fun leaving(app: App, live: Live, then: () -> Unit = {}) {
        if (draft.scheduled.isNotEmpty()) return app.ask("Discard changes?", "The scheduled post stays as it was.", "Discard") { drop(app, live); then() }
        val pictures = draft.parts.any { it.shots.isNotEmpty() }
        app.show {
            SheetTitle("Keep this for later?")
            Label(when {
                !draft.stays -> "This one goes to your drafts on X${if (pictures) ", together with its pictures" else ""}."
                pictures -> "Drafts stay on this phone, separate for each account. The pictures aren’t kept."
                else -> "Drafts stay on this phone, separate for each account."
            }, Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 18.dp), 14, colors.quiet)
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
                Wide("Save draft") { app.hide(); save(app, live, then) }
                Harm("Throw away") { app.hide(); drop(app, live); then() }
            }
        }
    }

    private fun save(app: App, live: Live, then: () -> Unit) {
        val finish = { done = true; app.back(); app.shelve(draft); then() }
        if (draft.stays || !draft.pending) return finish()
        app.scope.launch { if (attach(app, live) && app.visits.top === this@ComposerScreen) finish() }
    }

    private fun drop(app: App, live: Live) { done = true; panel = ""; live.discard(draft); app.back() }

    // Sending

    internal fun send(app: App) {
        val live = app.live ?: return
        val owner = live.account.self?.id ?: return
        val destination = draft.destination(live.account.self)
        fun current() = !done && !attaching && app.visits.top === this && app.live === live && live.account.shown &&
            live.account.self?.id == owner && (draft.owner.isEmpty() || draft.owner == owner) && draft.fits
        if (!current()) return

        fun submit(end: Long) {
            if (!current() || !draft.ready) return
            if (draft.destination(live.account.self) != destination) return app.tell("Who sees this has changed. Look again before posting.")
            if (end != 0L && !validEnd(System.currentTimeMillis(), end)) return app.tell("The poll needs a later end. Try again.")
            done = true
            app.send(draft, end)
            app.back()
        }
        fun go(end: Long = 0L) { if (draft.pending) app.scope.launch { if (attach(app, live)) submit(end) } else submit(end) }

        val action = if (draft.at > 0) "Schedule" else if (draft.replyTo != null) "Reply" else "Post"
        val poll = draft.poll
        if (poll != null && poll.minutes != 1_440) {
            val end = pollEnd(System.currentTimeMillis(), poll.minutes)
            return app.ask("End the poll on ${date("EEEEdMMMMjmm", end)}?", "X ends polls on a quarter of an hour. This is the closest to what you chose.", action) { go(end) }
        }
        val missing = (if (app.reading.remindAlt) draft.undescribed() else null) ?: return go()
        app.ask("Describe your picture?", "A description lets people who can’t see it know what it shows.", "$action anyway", "Describe", {
            if (current() && draft.undescribed() === missing) { shot = missing; panel = "alt" }
        }) { if (panel.isEmpty()) go() }
    }

    // X's own page, for what only X can add

    /** Hands the draft to X's composer with everything in it, for a choice only X offers. The reader posts it there. */
    internal fun onward(app: App, live: Live, title: String) = app.ask("Finish this on x.com?", "X only lets you choose this on its own page. Your post is filled in there, and you send it from there.", "Continue") {
        app.scope.launch {
            if (attaching || !ready(app, live) || draft.pending && !attach(app, live)) return@launch
            val poll = draft.poll
            val end = if (poll != null && poll.minutes != 1_440) pollEnd(System.currentTimeMillis(), poll.minutes) else 0L
            if (visit(app, live, place, title) { live.prepare(draft, end).let { if (it.isNotEmpty()) app.tell("$it. Look it over before you post.") } }) sentThere(app, live)
        }
    }

    /** A post for a community is written on that community's page, because only that says for certain where it goes. */
    internal fun into(app: App, live: Live, id: String, name: String) = app.ask("Post in $name?", "This opens the community on x.com. Your words are copied, so you can paste them there.", "Copy and open") {
        app.scope.launch {
            val words = draft.parts.joinToString("\n\n") { it.text }.trim()
            if (words.isNotEmpty()) app.copyWords(words)
            if (visit(app, live, Site.community(id), "Post in $name") && words.isNotEmpty()) sentThere(app, live)
        }
    }

    /** Another page of X, away from its composer, which would lose the pictures. */
    internal fun aside(app: App, live: Live, to: Place, title: String) {
        val go = { app.scope.launch { letGo(live); visit(app, live, to, title) }; Unit }
        if (draft.parts.all { it.shots.isEmpty() }) go()
        else app.ask("Leave without the pictures?", "Your words stay here. X lets go of the pictures, so you choose them again.", "Continue") { go() }
    }

    /** True once the reader has been on X and is back at this draft. */
    private suspend fun visit(app: App, live: Live, to: Place, title: String, fill: (suspend () -> Unit)? = null): Boolean {
        visiting = true
        try {
            app.reveal(to, title, fill)
            withTimeoutOrNull(if (fill == null) 30_000 else 200_000) { snapshotFlow { app.away }.first { it } } ?: return false
            snapshotFlow { app.away }.first { !it }
        } finally { visiting = false }
        // X's composer starts anew, and holds nothing of this any more.
        open = false
        if (draft.parts.any { part -> part.shots.isNotEmpty() }) letGo(live)
        return app.visits.top === this && app.live === live && live.account.shown
    }

    private fun sentThere(app: App, live: Live) = app.decide("Did you post it on x.com?", "The applet can’t see what you did there. If it’s posted, this draft can go.", "Yes, remove the draft", "Not yet, keep it", {}) { drop(app, live) }

    // Pictures

    internal fun removePart(live: Live, index: Int) {
        releasePending(live, draft.parts[index])
        val held = draft.parts.any { piece -> piece.shots.any { it.placed } }
        draft.parts.removeAt(index)
        draft.active = (index - 1).coerceAtLeast(0)
        // X has the pictures by the place of their post, so its composer loses that post too.
        if (held) live.account.scope.launch { live.web.at(place) { live.actions.compose("remove", JSONObject().put("index", index)) } }
    }

    internal fun removeShot(app: App, live: Live, part: Piece, shot: Upload) {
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

    internal fun again(live: Live, shot: Upload) { live.account.scope.launch { live.web.at(place) { live.actions.compose("retry", JSONObject().put("tile", shot.tile)) } } }

    /** Only the page can name the people in a picture, so X gets the pictures first. */
    internal fun tag(app: App, live: Live) { app.scope.launch { if (!draft.pending || attach(app, live)) panel = "people" } }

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

    /** Brings every picked file to X's composer. True when X has them all. */
    private suspend fun attach(app: App, live: Live): Boolean {
        if (attaching) return false
        val owner = live.account.self?.id ?: return false
        attaching = true
        try {
            if (!ready(app, live)) return false
            for (part in draft.parts.toList()) for (upload in part.shots.toList()) {
                val grant = upload.pending ?: continue
                if (!live.account.prove() || !live.account.shown || live.account.self?.id != owner ||
                    app.visits.top !== this || upload !in part.shots || part !in draft.parts) return false
                if (SystemClock.elapsedRealtime() >= grant.expiresMs) {
                    app.tell("The phone took this file back. Remove it and choose it again.")
                    return false
                }
                upload.state = "busy"
                live.withPhoto(app, upload) { file ->
                    place(app, live, part, upload, "attach", JSONObject().put("files", JSONArray(listOf(file.handle))))
                }
                release(live, upload)
                if (!upload.placed) return false
            }
            return true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            app.tell("Your pictures didn’t all reach X. Check them before you post.")
            return false
        } finally {
            for (part in draft.parts) for (upload in part.shots) if (upload.pending != null) upload.state = "picked"
            attaching = false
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

    companion object { val TYPES = listOf("image/jpeg", "image/png", "image/webp", "image/gif", "video/mp4", "video/quicktime") }
}
