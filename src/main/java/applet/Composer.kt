package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Writing a post, a reply, a quote or a thread. The words are kept on this phone while they are typed. X's own composer
 * sends them, and adds what only X can add.
 */
@Stable
class ComposerScreen(val draft: Draft) : Screen {
    override val key = "composer"
    override val address get() = draft.place.takeIf { draft.free }
    override val bare = true
    override val alone = true
    override val rises = true

    internal val scroll = ScrollState(0)
    private var asking by mutableStateOf(false)
    private var done = false
    /** The one save that this page waits for. Back takes it away, and the words can be changed again. */
    private var saving by mutableStateOf<Any?>(null)
    /** What is happening to the draft, for as long as nothing in it can be changed. */
    internal val busy get() = if (draft.going) "Deleting" else if (draft.hold.isNotEmpty()) draft.hold else if (saving != null) "Saving" else ""
    /** The words had the keyboard, so they get it back after something else was open. */
    internal var typing by mutableStateOf(true)
    /** Its words have the cursor now. */
    internal var held = false
    internal var timing by mutableStateOf<DraftSchedule?>(null)

    internal fun schedule(app: App) {
        if (editable(app) && draft.timeable) {
            typing = false
            timing = DraftSchedule(draft)
        }
    }

    /** Recheck a choice when its sheet closes, after a possible change of account or draft. */
    internal fun editable(app: App): Boolean {
        val account = app.live?.account ?: return false
        val owner = account.self?.id ?: return false
        return app.visits.top === this && account.open && !done && busy.isEmpty() && draft.free &&
            (draft.owner.isEmpty() || draft.owner == owner)
    }

    override fun back(): Boolean {
        if (done) return false
        if (timing != null) { timing = null; return true }
        if (draft.going || draft.hold.isNotEmpty()) return true
        if (saving != null) { saving = null; return true }
        if (draft.empty && !draft.saved || !draft.touched || draft.fixed) return false
        asking = true
        return true
    }

    override fun hold(live: Live) { if (!done && busy.isEmpty() && draft.touched && !draft.fixed) live.drafts.keep(draft, Stage.OPEN) }

    /** An empty one that was never saved leaves nothing behind. One that was only looked at waits among the drafts, and what is stored of it stays as it is. */
    override fun close(live: Live) {
        if (done || busy.isNotEmpty() || draft.past) return
        if (!draft.touched) { if (draft.stage == Stage.OPEN) draft.stage = Stage.KEPT; live.drafts.rest() } else if (draft.empty) { if (draft.saved) live.drafts.revert(draft) else live.discard(draft) }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = LocalFocusManager.current
        // A saved address can acquire a preview when the reader opens the post and returns.
        // Do not copy a private response into the draft, even for a single frame.
        LaunchedEffect(live, draft) {
            val target = draft.replyTo ?: draft.quote ?: return@LaunchedEffect
            val mark = live.feeds.mark(target)
            snapshotFlow {
                val current = draft.replyTo ?: draft.quote
                val owner = live.account.self?.id
                mark.post?.takeIf { post ->
                    live.account.here && owner != null && (draft.owner.isEmpty() || draft.owner == owner) &&
                        current?.bare == true && current.id == post.id && !post.bare && live.feeds.keeps(post)
                }
            }.collect { post -> if (post != null) draft.fill(post) }
        }
        // The words of a post that X keeps from somebody now stay out of what is stored. Its address is enough to answer it.
        LaunchedEffect(live) {
            listOfNotNull(draft.replyTo, draft.quote).forEach { live.feeds.mark(it) }
            snapshotFlow { listOfNotNull(draft.replyTo, draft.quote).filter { !it.bare && !live.feeds.keeps(it) } }.collect { shut -> for (post in shut) draft.fill(Read.post(Draft.address(post.id, post.at, post.author.handle))); hold(live) }
        }
        // A draft that was only opened again is stored already, so nothing is written before the first change.
        LaunchedEffect(live) { snapshotFlow { draft.content() }.collect { hold(live) } }
        // Closed right after a start, the page is gone before the keyboard it asked for comes up.
        val keys = LocalSoftwareKeyboardController.current
        DisposableEffect(keys) { onDispose { keys?.hide() } }
        LaunchedEffect(asking) { if (asking) { asking = false; focus.clearFocus(); leaving(app, live) } }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            val plan = timing
            if (plan != null && draft.free) SchedulePage(app, this@ComposerScreen, plan)
            else ComposerPage(app, live, this@ComposerScreen)
        }
    }

    /** Opens the drafts once it is settled what becomes of this one. */
    internal fun queue(app: App, live: Live) {
        val go = { app.open(UnsentScreen()) }
        if (draft.empty && !draft.saved || !draft.touched || draft.fixed) { app.back(); go() } else leaving(app, live, go)
    }

    private fun leaving(app: App, live: Live, then: () -> Unit = {}) = app.show {
        if (draft.empty) {
            SheetTitle("Delete this draft?")
            Label("You took everything out of it. What was saved before is still on this phone.", Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 18.dp), 14, colors.quiet)
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
                Wide("Keep what was saved") { app.hide(); if (draft.empty) { app.leave(this@ComposerScreen); then() } }
                Harm("Delete draft") { app.sure { app.hide(); app.scope.launch { if (drop(app, live)) then() } } }
            }
            return@show
        }
        SheetTitle("Save post?")
        Label("Drafts stay on this phone, separate for each account.", Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 18.dp), 14, colors.quiet)
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            Wide("Save draft") { app.sure { app.hide(); app.scope.launch { if (save(app, live)) then() } } }
            Harm("Discard") { app.sure { app.hide(); app.scope.launch { if (drop(app, live)) then() } } }
        }
    }

    /** The page stays until all of it is stored, and stays open when that fails. Meanwhile nothing in it can be changed. */
    private suspend fun save(app: App, live: Live): Boolean {
        if (busy.isNotEmpty() || done) return false
        val mine = Any()
        saving = mine
        draft.anew()
        try {
            val all = draft.content()
            val stored = live.drafts.keep(draft, Stage.KEPT).await()
            // The person went back to writing, so this page is theirs again and what they write next is stored as before.
            if (saving !== mine) return false
            if (!stored || draft.stage != Stage.KEPT || draft.content() != all) {
                draft.stage = Stage.OPEN
                app.tell("Your draft couldn’t be saved on this phone. It’s still open here.")
                return false
            }
            done = true
            app.leave(this)
            app.tell("Draft saved", "Open drafts") { app.unsent() }
            return true
        } finally { if (saving === mine) saving = null }
    }

    /** The page stays until the draft is really gone. */
    private suspend fun drop(app: App, live: Live): Boolean {
        if (busy.isNotEmpty() || done) return false
        if (!live.discard(draft).await()) return false
        done = true
        app.leave(this)
        return true
    }

    /** X's composer, with the words copied. [adding] is what the reader wants to add there. */
    internal fun send(app: App, adding: String = "") {
        if (draft.timeable && draft.at > 0 && !canSchedule(draft.at, draft.zone)) {
            schedule(app)
            app.tell("That time is no longer available. Choose another.")
        } else app.postOnX(draft, adding) { over(app) }
    }

    /** It is on X, and gone from this phone. */
    internal fun over(app: App) { done = true; app.leave(this) }

    /** X confirmed that it went out, so it can only go. */
    internal fun remove(app: App, live: Live) = app.ask("Delete this draft?", "It’s only on this phone, so this can’t be undone.", "Delete") { app.scope.launch { drop(app, live) } }

    /** A post for a community is written on that community's page, because only that says for certain where it goes. */
    internal fun into(app: App, id: String, name: String) {
        if (app.stopped(draft) { over(app) }) return
        app.lend(draft, { over(app) }) { given, missed, shown, after ->
            app.onSite(Site.community(id), name, if (given.isBlank()) "Write your post for this community here." else "Your words are copied. Paste them into a new post here.", missed, shown, after)
        }
    }

    /** Goes on with the words of an older copy in a draft of its own. */
    internal fun fork(app: App, live: Live) {
        val next = draft.copy()
        // It waits among the drafts until the first change, so it is there also when this page does not give way.
        if (next.owner.isEmpty()) live.drafts.keep(next, Stage.KEPT)
        app.swap(this, ComposerScreen(next))
    }
}
