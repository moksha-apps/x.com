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
    override val address = draft.place
    override val bare = true
    override val alone = true
    override val rises = true

    internal val scroll = ScrollState(0)
    private var asking by mutableStateOf(false)
    private var done = false
    private var saving = false
    /** The words had the keyboard, so they get it back after something else was open. */
    internal var typing = true

    override fun back(): Boolean {
        if (done || draft.empty || !draft.touched) return false
        asking = true
        return true
    }

    override fun hold(live: Live) { if (!done && draft.touched) live.drafts.keep(draft, Stage.OPEN) }

    /** An empty one leaves nothing behind. One that was only looked at waits among the drafts, and what is stored of it stays as it is. */
    override fun close(live: Live) {
        if (done) return
        if (!draft.touched) { if (draft.stage == Stage.OPEN) draft.stage = Stage.KEPT } else if (draft.empty) live.discard(draft)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = LocalFocusManager.current
        LaunchedEffect(live) {
            (draft.replyTo ?: draft.quote)?.takeIf { it.bare }?.let { live.feeds.post(it.id) }?.let(draft::fill)
        }
        // A draft that was only opened again is stored already, so nothing is written before the first change.
        LaunchedEffect(live) { snapshotFlow { draft.content() }.collect { hold(live) } }
        // Closed right after a start, the page is gone before the keyboard it asked for comes up.
        val keys = LocalSoftwareKeyboardController.current
        DisposableEffect(keys) { onDispose { keys?.hide() } }
        LaunchedEffect(asking) { if (asking) { asking = false; focus.clearFocus(); leaving(app, live) } }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) { ComposerPage(app, live, this@ComposerScreen) }
    }

    /** Opens the drafts once it is settled what becomes of this one. */
    internal fun queue(app: App, live: Live) {
        val go = { app.open(UnsentScreen()) }
        if (draft.empty || !draft.touched) { app.back(); go() } else leaving(app, live, go)
    }

    private fun leaving(app: App, live: Live, then: () -> Unit = {}) = app.show {
        SheetTitle("Keep this for later?")
        Label("Drafts stay on this phone, separate for each account.", Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 18.dp), 14, colors.quiet)
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            Wide("Save draft") { app.hide(); app.scope.launch { if (save(app, live)) then() } }
            Harm("Throw away") { app.hide(); app.scope.launch { if (drop(app, live)) then() } }
        }
    }

    /** The page stays until all of it is stored, and stays open when that fails. */
    private suspend fun save(app: App, live: Live): Boolean {
        if (saving || done) return false
        saving = true
        try {
            var last: Content
            do {
                last = draft.content()
                if (!live.drafts.keep(draft, Stage.KEPT).await()) {
                    draft.stage = Stage.OPEN
                    app.tell("Your draft couldn’t be saved on this phone. It’s still open here.")
                    return false
                }
                // What was typed meanwhile is stored too.
            } while (draft.content() != last)
            if (app.visits.top !== this || app.sheet != null || app.question != null) return false
            done = true
            app.back()
            app.tell("Draft saved", "Open drafts") { app.unsent() }
            return true
        } finally { saving = false }
    }

    /** The page stays until the draft is really gone. */
    private suspend fun drop(app: App, live: Live): Boolean {
        done = true
        val gone = live.discard(draft).await()
        if (!gone) done = false else if (app.visits.top === this) app.back()
        return gone
    }

    /** X's composer, with the words copied. [adding] is what the reader wants to add there. */
    internal fun send(app: App, adding: String = "") = app.postOnX(draft, adding) { done = true; if (app.visits.top === this) app.back() }

    /** A post for a community is written on that community's page, because only that says for certain where it goes. */
    internal fun into(app: App, id: String, name: String) {
        val words = draft.parts.joinToString("\n\n") { it.text }.trim()
        val live = app.live ?: return
        val owner = live.account.self?.id
        app.scope.launch {
            // Stored first, so nothing that happens on X can lose it.
            if (!draft.empty && !live.drafts.keep(draft, Stage.OPEN).await()) return@launch
            if (!live.account.still(owner)) return@launch app.tell("X couldn’t confirm your account. Your draft is still here.")
            if (words.isNotEmpty()) app.copyWords(words)
            app.onSite(Site.community(id), name, if (words.isEmpty()) "Write your post for this community here." else "Your words are copied. Paste them into a new post here.")
        }
    }
}
