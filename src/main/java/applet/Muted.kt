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
    override fun close(live: Live) = live.feeds.forget(place.list)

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

/** The muted words, which can be taken off here and added with [MuteWordScreen]. */
@Stable
class MutedWordsScreen : Screen {
    override val key = "settings:words"
    override val place = Site.mutedWords
    private val scroll = LazyListState()
    /** Words taken off here that X still lists. */
    private val gone = mutableStateMapOf<String, Unit>()

    override suspend fun top(app: App) = scroll.animateScrollToItem(0)
    override fun close(live: Live) = live.feeds.drop("words")

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize()) {
        val info = remember(live, live.account.self?.id) { live.feeds.info("words") }
        val scope = rememberCoroutineScope()
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        // A word was added on the page above this one.
        LaunchedEffect(app.visits.top === this@MutedWordsScreen) { if (app.visits.top === this@MutedWordsScreen && live.feeds.changed.remove(WORDS)) live.web.again(place) }
        val words = remember(info.value) { info.value?.optJSONArray("all").items { it } }.filter { it.optString("id") !in gone }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, "Muted words")
            AnimatedContent(when { info.value == null -> if (late) 0 else 1; words.isEmpty() -> 2; else -> 3 }, transitionSpec = { Motion.swap }, label = "words") { stage ->
                when (stage) {
                    0 -> Failed(app, place) { late = false; scope.launch { live.web.again(place) } }
                    1 -> Waiting(false)
                    2 -> Blank("No muted words", "Posts and alerts with a muted word stay out of your way.", action = "Mute a word", art = Art.STILL) { app.open(MuteWordScreen()) }
                    else -> LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + 84.dp)) {
                        items(words, { it.optString("id") }) { word -> Word(app, live, word, Modifier.animateItem()) }
                    }
                }
            }
        }
        if (words.isNotEmpty()) Fab(app, Icons.Plus, "Mute a word") { app.open(MuteWordScreen()) }
    }

    @Composable
    private fun Word(app: App, live: Live, word: JSONObject, modifier: Modifier) = Column(modifier) {
        val name = word.optString("word")
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClickLabel = "Change on x.com") { app.reveal(runCatching { Site.mutedWord(word.optString("id")) }.getOrDefault(place), "Muted word") }
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium)
                Label("${where(word)} · ${until(word.optLong("until"))}", Modifier.padding(top = 1.dp), 13, colors.quiet)
            }
            Tap(Icons.Close, "Unmute $name", tint = colors.quiet, size = 19.dp) { remove(app, live, word.optString("id"), name) }
        }
        Divider()
    }

    private fun remove(app: App, live: Live, id: String, name: String) {
        gone[id] = Unit
        app.scope.launch {
            val result = live.web.at(place) {
                if (live.actions.seen("word $id") == 0) Outcome.FAILED else live.actions.submit("unmuteWord", "word $id", JSONObject().put("id", id))
            } ?: Outcome.FAILED
            when (result) {
                Outcome.DONE -> app.tell("“${name.points(40)}” is no longer muted")
                Outcome.UNSURE -> { live.web.again(place); gone.remove(id); app.tell("Not confirmed by X") }
                else -> { gone.remove(id); app.tell("Couldn’t unmute “${name.points(40)}”", "Open x.com") { app.reveal(place, "Muted words") } }
            }
        }
    }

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

private const val WORDS = "words"

/** How long a word stays muted, with X's words for it. */
private enum class Lasting(val label: String, val words: String) {
    ALWAYS("Until I remove it", "Forever"), DAY("24 hours", "24 hours from now"), WEEK("7 days", "7 days from now"), MONTH("30 days", "30 days from now")
}

/** Mutes a word through X's own form, which waits on the hidden website. */
@Stable
class MuteWordScreen : Screen {
    override val key = "settings:new word"
    override val place = Site.newMutedWord
    override val bare = true
    override val rises = true
    private var word by mutableStateOf("")
    private var home by mutableStateOf(true)
    private var alerts by mutableStateOf(true)
    private var strangers by mutableStateOf(false)
    private var span by mutableStateOf(Lasting.ALWAYS)
    private var saving by mutableStateOf(false)

    override fun back() = saving

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(app, "Mute a word", close = true) {
            if (saving) Box(Modifier.size(64.dp, 44.dp), Alignment.Center) { Ring(size = 22.dp) }
            else Pill("Save", Modifier.padding(end = 8.dp), enabled = word.isNotBlank() && (home || alerts), height = 44.dp) { save(app, live) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Field(word, "Word, phrase, @name or #tag", Modifier.padding(16.dp), 140, name = "Word to mute", enabled = !saving) { word = it }
            Divider()
            Switched("In Home", "", home) { if (!saving) home = it }
            Divider()
            Switched("In notifications", "", alerts) { if (!saving) alerts = it }
            Divider()
            AnimatedVisibility(alerts, enter = Motion.unfold, exit = Motion.fold) {
                Column(Modifier.selectableGroup()) {
                    Eyebrow("Notifications from")
                    Option("Anyone", !strangers) { if (!saving) strangers = false }
                    Divider()
                    Option("People you don’t follow", strangers) { if (!saving) strangers = true }
                    Divider()
                }
            }
            Eyebrow("For how long")
            Column(Modifier.selectableGroup()) { for (each in Lasting.entries) { Option(each.label, span == each) { if (!saving) span = each }; Divider() } }
            Spacer(Modifier.height(24.dp))
        }
    }

    private fun save(app: App, live: Live) {
        val said = word.trim()
        saving = true
        app.scope.launch {
            val picks = JSONArray()
            fun pick(label: String, on: Boolean) { picks.put(JSONObject().put("label", label).put("on", on)) }
            pick("Home timeline", home)
            pick("Notifications", alerts)
            if (alerts) pick(if (strangers) "From people you don.t follow" else "From anyone", true)
            pick(span.words, true)
            // X leaves its form by itself once it is saved.
            val result = live.web.at(place) {
                if (live.actions.seen("wordform new") == 0) Outcome.FAILED
                else live.actions.submit("muteWord", "mute word ${UUID.randomUUID()}", JSONObject().put("word", said).put("picks", picks)).also { live.web.lost() }
            } ?: Outcome.FAILED
            saving = false
            if (result == Outcome.FAILED) return@launch app.tell("Couldn’t mute this word", "Open x.com") { app.reveal(place, "Mute a word") }
            live.feeds.changed += WORDS
            app.tell(if (result == Outcome.UNSURE) "Not confirmed by X. Check the list." else "“${said.points(40)}” is muted")
            if (app.visits.top === this@MuteWordScreen) app.back()
        }
    }
}
