package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// Whom and what the reader does not want to see.

/** Everyone the reader blocked, or everyone they muted. A row's button undoes it, and then offers it again. */
@Stable
class PeopleSetting(private val blocked: Boolean) : Screen {
    override val place = if (blocked) Site.blocked else Site.muted
    override val key = "settings:${place.list}"
    private val sections = listOf(
        if (blocked) Section("Blocked accounts", place, "Block unwanted accounts", "When you block someone, they won’t be able to follow or message you, and you won’t see notifications from them.")
        else Section("Muted accounts", place, "Muted accounts", "Posts from muted accounts won’t show up in your Home timeline. Mute accounts directly from their profile or post."))
    private val pager = PagerState { 1 }

    override suspend fun top(app: App) { app.live?.let { sections[0].top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, sections[0].label)
        val end: @Composable (Author) -> Unit = { author ->
            val bond = remember(author.id, live) { live.feeds.bond(author) }
            val on = if (blocked) bond.blocking else bond.muting
            val word = if (blocked) (if (on) "Blocked" else "Block") else if (on) "Muted" else "Mute"
            Pill(word, Modifier.padding(start = 12.dp).semantics { contentDescription = "$word @${author.handle}" }, quiet = !on, fill = colors.danger, ink = colors.page, height = 32.dp) {
                if (blocked) app.block(author, !on) else app.mute(author, !on)
            }
        }
        CompositionLocalProvider(LocalEnd provides end) { Sections(app, live, pager) { sections } }
    }
}

/** The muted words. X's own form adds and changes them, and the list is read again after it. */
@Stable
class MutedWordsScreen : Screen {
    override val key = "settings:words"
    override val place = Site.mutedWords
    private val scroll = LazyListState()
    private var visited = false

    override suspend fun top(app: App) = scroll.animateScrollToItem(0)
    override fun close(live: Live) = live.feeds.drop("words")

    private fun visit(app: App, place: Place, title: String) { visited = true; app.reveal(place, title) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        val info = remember(live, live.account.self?.id) { live.feeds.info("words") }
        val scope = rememberCoroutineScope()
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        LaunchedEffect(app.away) { if (!app.away && visited) { visited = false; live.web.again(place) } }
        TopBar(app, "Muted words") { if (info.value != null) Tap(Icons.Plus, "Add muted word") { visit(app, Site.newMutedWord, "Add muted word") } }
        val words = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        when {
            info.value == null && late -> Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { late = false; scope.launch { live.web.again(place) } }
            info.value == null -> Ring(Modifier.fillMaxWidth().padding(top = 32.dp))
            words.isEmpty() -> Blank("No muted words", "When you mute words, you won’t get any new notifications for posts that include them or see posts with those words in your Home timeline.", action = "Add") { visit(app, Site.newMutedWord, "Add muted word") }
            else -> LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight)) {
                items(words, { it.optString("id") }) { word ->
                    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Change or unmute") { visit(app, runCatching { Site.mutedWord(word.optString("id")) }.getOrDefault(Site.mutedWords), "Muted word") }) {
                        Label(word.optString("word"), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), 16, colors.strong, FontWeight.Bold)
                        Label(where(word), Modifier.padding(horizontal = 16.dp), 14, colors.quiet)
                        Label(until(word.optLong("until")), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), 14, colors.quiet)
                        Divider()
                    }
                }
            }
        }
    }

    private fun where(word: JSONObject) = listOfNotNull(if (word.optBoolean("home")) "Home timeline" else null,
        if (!word.optBoolean("alerts")) null else if (word.optBoolean("strangers")) "Notifications from people you don’t follow" else "Notifications from anyone").joinToString(" · ")

    private fun until(at: Long) = when { at == 0L -> "Until you unmute it"; at <= System.currentTimeMillis() -> "Expired"; else -> "Until " + date("MMMdjm", at) }
}
