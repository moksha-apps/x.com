package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Whom and what the reader does not want to see.

/** Everyone the reader blocked, or everyone they muted. A row's button undoes it, and then offers it again. */
@Stable
class PeopleSetting(private val blocked: Boolean) : Screen {
    override val place = if (blocked) Site.blocked else Site.muted
    override val key = "settings:${place.list}"
    private val sections = if (blocked) listOf(
        Section("All", place, "Nobody is blocked", "Block someone from their profile or a post.", art = Art.STILL, people = true),
        // X keeps a list from a file apart, and only its own page shows it.
        Section("Imported", place, "", draw = { app, _, _ -> Blank("Kept on x.com", "People you blocked from a file are listed on X’s own page.", action = "Open x.com", glyph = Icons.Expand) { app.reveal(Place("/settings/blocked/imported"), "Imported blocks") } }))
    else listOf(Section("Muted accounts", place, "Nobody is muted", "Mute someone from their profile or a post. They won’t be told.", art = Art.STILL, people = true))
    private val pager = PagerState { sections.size }

    override suspend fun top(app: App) { app.live?.let { sections[0].top(app, it) } }
    override fun close(live: Live) {
        val listing = live.feeds.follow(place.list)
        if (listing.known && !listing.more && listing.problem.isEmpty()) live.feeds.count(place.list, listing.rows.count { it.person != null })
        live.feeds.forget(place.list)
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, if (blocked) "Blocked accounts" else "Muted accounts", edge = !blocked)
        val end: @Composable (Author) -> Unit = { author ->
            val bond = remember(author.id, live) { live.feeds.bond(author) }
            val on = if (blocked) bond.blocking else bond.muting
            val word = if (blocked) (if (on) "Unblock" else "Block") else if (on) "Unmute" else "Mute"
            Pill(word, Modifier.padding(start = 12.dp).semantics { contentDescription = "$word @${author.handle}" }, quiet = true) {
                if (blocked) app.block(author, !on) else app.mute(author, !on)
            }
        }
        CompositionLocalProvider(LocalEnd provides end) { Sections(app, live, pager) { sections } }
    }
}

/** The muted words. X's own pages add one, change it or take it off. */
@Stable
class MutedWordsScreen : Screen {
    override val key = "settings:words"
    override val place = Site.mutedWords
    private val scroll = LazyListState()

    override suspend fun top(app: App) = scroll.glide()
    override fun close(live: Live) {
        live.feeds.info("words").value?.let { live.feeds.count("words", it.optJSONArray("all")?.length() ?: 0) }
        live.feeds.drop("words")
    }

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize()) {
        val info = remember(live, live.account.self?.id) { live.feeds.info("words") }
        val scope = rememberCoroutineScope()
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        val words = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, "Muted words")
            AnimatedContent(when { info.value == null -> if (late) 0 else 1; words.isEmpty() -> 2; else -> 3 }, transitionSpec = { Motion.swap }, label = "words") { stage ->
                when (stage) {
                    0 -> Failed(app, place) { late = false; scope.launch { live.web.again(place) } }
                    1 -> Waiting(false)
                    2 -> Blank("No muted words", "Posts and alerts with a muted word stay out of your way.", action = "Mute a word", art = Art.STILL) { add(app, live) }
                    else -> LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + 84.dp)) {
                        items(words, { it.optString("id") }, { "word" }) { word -> Word(app, live, word, settling()) }
                    }
                }
            }
        }
        if (words.isNotEmpty()) Fab(app, Icons.Plus, "Mute a word") { add(app, live) }
    }

    @Composable
    private fun Word(app: App, live: Live, word: JSONObject, modifier: Modifier) = Column(modifier) {
        val name = word.optString("word")
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClickLabel = "Change on x.com") { remove(app, live, word.optString("id"), name) }
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium)
                Label("${where(word)} · ${until(word.optLong("until"))}", Modifier.padding(top = 1.dp), 13, colors.quiet)
            }
            Tap(Icons.Close, "Unmute $name", tint = colors.quiet, size = 19.dp) { remove(app, live, word.optString("id"), name) }
        }
        Divider()
    }

    private fun add(app: App, live: Live) = app.onSite(Site.newMutedWord, "Mute a word", "Type the word here and press Save.") { again(app, live) }

    private fun remove(app: App, live: Live, id: String, name: String) {
        val own = runCatching { Site.mutedWord(id) }.getOrNull()
        app.onSite(own ?: place, "Muted word", if (own == null) "Look for “${name.points(40)}” in this list and press the button next to it." else "To stop muting “${name.points(40)}”, press Unmute word.") { again(app, live) }
    }

    private fun again(app: App, live: Live) { app.scope.launch { live.web.again(place) } }

    private fun where(word: JSONObject) = when {
        word.optBoolean("home") && word.optBoolean("alerts") -> "Home and notifications"
        word.optBoolean("alerts") -> "Notifications"
        else -> "Home"
    } + if (word.optBoolean("alerts") && word.optBoolean("strangers")) " · People you don’t follow" else ""

    private fun until(at: Long): String {
        val left = at - System.currentTimeMillis()
        return when {
            at == 0L -> "Until you remove it"
            left <= 0 -> "Ended"
            left < 3_600_000 -> "Less than an hour left"
            left < 86_400_000 -> (left / 3_600_000).let { if (it == 1L) "1 hour left" else "$it hours left" }
            else -> ((left + 43_200_000) / 86_400_000).let { if (it == 1L) "1 day left" else "$it days left" }
        }
    }
}
