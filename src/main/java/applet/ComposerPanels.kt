package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// The pages that open over the composer: GIFs, the people in a photo, and what a photo shows.

/** What X says about the words that were typed into one of its own searches. The last answer stays until the next is here. */
@Composable
private fun searched(live: Live, screen: ComposerScreen, what: String, key: String, words: String): JSONObject? {
    val info = remember(live) { live.feeds.info(key) }
    LaunchedEffect(words) {
        delay(250)
        live.web.at(screen.place) { live.actions.compose(what, JSONObject().put("index", screen.draft.parts.indexOf(screen.draft.part)).put("text", words)) }
    }
    return info.value
}

/** X's own search for GIFs and people is left, or it would lie over its composer. */
private fun leave(app: App, live: Live, screen: ComposerScreen) {
    app.scope.launch { live.web.at(screen.place) { live.actions.compose("leave") } }
}

@Composable
internal fun GifPanel(app: App, live: Live, screen: ComposerScreen) {
    var words by remember { mutableStateOf("") }
    val found = searched(live, screen, "gifs", "gifs", words.trim())
    val gifs = remember(found) { found?.optJSONArray("gifs").items { it.optString("source") to it.optDouble("ratio", 1.0).toFloat() } }
    var chosen by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (!chosen) leave(app, live, screen) } }
    GifPage(words, gifs, { words = it }, { screen.panel = "" }) { source, ratio ->
        // Only the first tap counts, since the page takes a moment to go.
        if (chosen) return@GifPage
        chosen = true
        val part = screen.draft.part
        val shot = Upload("gif", null, source, ratio)
        part.shots += shot
        screen.panel = ""
        app.scope.launch { screen.place(app, live, part, shot, "gif", JSONObject().put("text", source)) }
    }
}

private val MOODS = listOf("Trending" to "", "Agree" to "agree", "Applause" to "applause", "Tired" to "tired", "Thank you" to "thank you")

/** X's GIFs, by their address and shape, for the [words] that were typed or one of a few moods. */
@Composable
internal fun GifPage(words: String, gifs: List<Pair<String, Float>>, type: (String) -> Unit, close: () -> Unit, again: (() -> Unit)? = null, choose: (String, Float) -> Unit) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(gifs.isEmpty(), words) { late = false; if (gifs.isEmpty()) { delay(10_000); late = true } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Tap(Icons.Close, "Close", action = close)
            SearchField(words, "Search GIFs", Modifier.weight(1f), 60, change = type)
        }
        Chips(Modifier.padding(top = 4.dp, bottom = 10.dp)) { for ((name, asked) in MOODS) Chip(name, words.trim() == asked) { type(asked) } }
        when {
            gifs.isNotEmpty() -> LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp), verticalItemSpacing = 4.dp, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(gifs, { it.first }) { (source, ratio) ->
                    Picture(source, 500, Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.4f, 3f)).clickable(role = Role.Button, onClickLabel = "Add this GIF") { choose(source, ratio) }, label = "GIF")
                }
            }
            again != null -> Blank("Couldn’t search", "Check the connection, then try again.", action = "Try again", art = Art.HILLS, run = again)
            late -> Blank("No GIFs", "X found none, or didn’t answer. Try another word.", art = Art.STILL)
            else -> Row(Modifier.padding(4.dp), Arrangement.spacedBy(4.dp)) {
                for (heights in listOf(listOf(130, 180, 110), listOf(170, 110, 160))) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { for (height in heights) Spacer(Modifier.fillMaxWidth().height(height.dp).background(colors.bones)) }
            }
        }
    }
}

/** Who is in the photos. X offers only people who can be tagged, so nobody here refuses it. */
@Composable
internal fun TagPanel(app: App, live: Live, screen: ComposerScreen) {
    var words by remember { mutableStateOf("") }
    val part = screen.draft.part
    val focus = remember { FocusRequester() }
    // One change at a time, because X takes a name back by its place in the row.
    var busy by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(Unit) { onDispose { leave(app, live, screen) } }
    fun change(author: Author) {
        if (busy.isNotEmpty()) return
        busy = author.handle
        app.scope.launch {
            val on = part.tagged.any { it.handle == author.handle }
            val done = live.web.at(screen.place) {
                val at = part.tagged.indexOfFirst { it.handle == author.handle }
                if (on) at >= 0 && live.actions.compose("untag", JSONObject().put("index", at)) else live.actions.compose("tag", JSONObject().put("text", author.handle))
            } == true
            if (!done) app.tell("X didn’t change who is tagged") else if (on) part.tagged.removeAll { it.handle == author.handle } else { part.tagged += author; words = "" }
            busy = ""
        }
    }
    TopBar(app, "Tag people", close = true, leave = { screen.panel = "" }) { SaveButton("Done", busy.isNotEmpty(), true) { screen.panel = "" } }
    SearchField(words, "Search people", Modifier.padding(horizontal = 16.dp, vertical = 10.dp).focusRequester(focus), 50) { words = it }
    AnimatedVisibility(part.tagged.isNotEmpty(), enter = Motion.unfold, exit = Motion.fold) {
        Chips(Modifier.padding(bottom = 10.dp)) {
            for (author in part.tagged) key(author.handle) { Chosen(author.name, busy != author.handle) { change(author) } }
        }
    }
    val found = searched(live, screen, "people", "tagging", words.trim())
    val people = remember(found) { found?.takeIf { it.optString("words").isNotBlank() }?.optJSONArray("people").items(Read::author).distinctBy { it.handle } }
    var late by remember { mutableStateOf(false) }
    val none = words.isNotBlank() && people.isEmpty()
    LaunchedEffect(none, words) { late = false; if (none) { delay(5_000); late = true } }
    Divider()
    when {
        none && late -> Blank("No one found", "X offers only people who allow photo tags.", art = Art.STILL)
        none -> Bones(count = 5, pictures = false, people = 40.dp)
        words.isBlank() && part.tagged.isEmpty() -> Label("Type a name. X offers only people who allow photo tags.", Modifier.padding(16.dp), 13.5, colors.quiet)
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(if (words.isBlank()) part.tagged.toList() else people, { it.handle }) { author ->
                Column(Modifier.animateItem()) {
                    val on = part.tagged.any { it.handle == author.handle }
                    PersonLine(author, end = { if (busy == author.handle) Ring(size = 22.dp) else Tick(on) }) { change(author) }
                    Divider()
                }
            }
        }
    }
}

/** Something that was chosen, and goes again with a tap. */
@Composable
internal fun Chosen(text: String, enabled: Boolean = true, remove: () -> Unit) = Box(Modifier.heightIn(min = 44.dp).clip(corner(18.dp)).clickable(enabled, "Remove", Role.Button, onClick = remove), Alignment.Center) {
    Row(Modifier.clip(corner(18.dp)).background(colors.action).heightIn(min = 36.dp).padding(start = 12.dp, end = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Label(text, Modifier.widthIn(max = 200.dp), 13.5, colors.onAction, FontWeight.Bold, 1)
        Icon(Icons.Close, colors.onAction, size = 15.dp)
    }
}

private const val ALT_MAX = 1_000

/** What a photo or GIF shows, for people who can't see it. */
@Composable
internal fun AltPanel(app: App, screen: ComposerScreen, shot: Upload, close: () -> Unit) {
    var words by remember { mutableStateOf(shot.alt) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val leave = {
        if (words.trim() == shot.alt) close()
        else app.ask("Discard this description?", "What you wrote for this picture isn’t saved yet.", "Discard") { close() }
    }
    screen.Guard(leave)
    TopBar(app, if (shot.kind == "gif") "Describe GIF" else "Describe photo", close = true, leave = leave) { SaveButton("Save", false, words.trim() != shot.alt) { shot.alt = words.trim(); close() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val size = Modifier.fillMaxWidth().height(260.dp)
        if (shot.picture != null) Image(photoPreview(shot), null, size.background(colors.field), contentScale = ContentScale.Fit)
        else Picture(shot.url, 700, size)
        Column(Modifier.padding(16.dp)) {
            Field(words, "What does it show?", Modifier.focusRequester(focus), ALT_MAX, 12, name = "Description", count = ALT_MAX, tall = true) { words = it }
            Label("Read aloud to people who can’t see the ${if (shot.kind == "gif") "GIF" else "photo"}.", Modifier.padding(top = 8.dp), 13, colors.quiet)
        }
    }
}
