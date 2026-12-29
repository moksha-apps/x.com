package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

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
    /** The words had the keyboard, so they get it back after something else was open. */
    internal var typing = true

    override fun back(): Boolean {
        if (done || draft.empty) return false
        asking = true
        return true
    }

    /** An empty one leaves nothing behind. */
    override fun close(live: Live) { if (!done && draft.empty) live.discard(draft) }

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = LocalFocusManager.current
        LaunchedEffect(live) {
            if (draft.bereft) { draft.bereft = false; app.tell("The pictures of this draft weren’t kept. Add them again on X.") }
            (draft.replyTo ?: draft.quote)?.takeIf { it.bare }?.let { live.feeds.post(it.id) }?.let(draft::fill)
        }
        LaunchedEffect(live) { snapshotFlow { draft.json().toString() }.collectLatest { delay(400); if (!done) live.drafts.keep(draft, Stage.OPEN) } }
        // Closed right after a start, the page is gone before the keyboard it asked for comes up.
        val keys = LocalSoftwareKeyboardController.current
        DisposableEffect(keys) { onDispose { keys?.hide() } }
        LaunchedEffect(asking) { if (asking) { asking = false; focus.clearFocus(); leaving(app, live) } }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) { ComposerPage(app, live, this@ComposerScreen) }
    }

    /** Opens the drafts once it is settled what becomes of this one. */
    internal fun queue(app: App, live: Live) {
        val go = { app.open(UnsentScreen()) }
        if (draft.empty) { app.back(); go() } else leaving(app, live, go)
    }

    private fun leaving(app: App, live: Live, then: () -> Unit = {}) = app.show {
        SheetTitle("Keep this for later?")
        Label("Drafts stay on this phone, separate for each account.", Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 18.dp), 14, colors.quiet)
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            Wide("Save draft") { app.hide(); done = true; app.back(); app.shelve(draft); then() }
            Harm("Throw away") { app.hide(); drop(app, live); then() }
        }
    }

    private fun drop(app: App, live: Live) { done = true; live.discard(draft); app.back() }

    /** X's composer, with the words copied. [adding] is what the reader wants to add there. */
    internal fun send(app: App, adding: String = "") = app.postOnX(draft, adding) { done = true; if (app.visits.top === this) app.back() }

    /** A post for a community is written on that community's page, because only that says for certain where it goes. */
    internal fun into(app: App, id: String, name: String) {
        val words = draft.parts.joinToString("\n\n") { it.text }.trim()
        if (words.isNotEmpty()) app.copyWords(words)
        app.onSite(Site.community(id), name, if (words.isEmpty()) "Write your post for this community here." else "Your words are copied. Paste them into a new post here.")
    }
}
