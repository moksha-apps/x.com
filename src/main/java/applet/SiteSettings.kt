package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

// X's own settings, drawn from the switches and choices its pages show. Nothing is listed that X did not show.

/** What a control is called here, by X's words on it. [ask] is said before it is turned on. */
private class Wording(words: String, val label: String, val detail: String = "", val ask: Asked? = null) {
    val pattern = Regex(words, RegexOption.IGNORE_CASE)
}

/** [answer] is the button of the question X asks at the same moment. */
private class Asked(val title: String, val text: String, val yes: String, val answer: String)

private val wordings = listOf(
    Wording("^protect your posts", "Protect posts", "Only people you approve can see them",
        Asked("Protect your posts?", "New followers will need your approval. Current followers stay.", "Protect", "Protect")),
    Wording("^protect your videos", "Protect videos", "Videos can’t be downloaded"),
    Wording("^photo tagging", "Let people tag me in photos"),
    Wording("^anyone can tag you", "Anyone"),
    Wording("^only people you follow can tag you", "People you follow"),
    Wording("^mark media you post", "Mark my media as sensitive"),
    Wording("^add location information", "Add location to my posts"),
    Wording("^display media that may contain", "Always show sensitive media", "When off, X warns you first"),
    Wording("^let people who have your email", "Find me by my email"),
    Wording("^let people who have your phone", "Find me by my phone number"),
    Wording("^manage contacts", "Remove contacts already sent"),
    Wording("^personalized ads", "Ads based on what I do"),
    Wording("^personalize based on your inferred identity|^inferred identity", "Guess my identity across devices"),
    Wording("^personalize based on places|^location information|^places you.ve been", "Use the places I’ve been"),
    Wording("^allow additional information sharing|^data sharing with business", "Share with business partners"),
    Wording("^allow your .*(train|fine-tun)", "Let Grok learn from my posts and chats"),
    Wording("^quality filter", "Hide low-quality notifications", "Leaves out copied and automatic posts"),
    Wording("^muted notifications", "Hide from certain people"),
    Wording("^you don.t follow", "People you don’t follow"),
    Wording("^who don.t follow you", "People who don’t follow you"),
    Wording("^with a new account", "New accounts"),
    Wording("^who have a default profile photo", "Accounts with the default picture"),
    Wording("^who haven.t confirmed their email", "Accounts with no confirmed email"),
    Wording("^who haven.t confirmed their phone", "Accounts with no confirmed phone"),
    Wording("^email notifications$", "Email me"),
    Wording("^show read receipts", "Show when I’ve read messages"),
    Wording("^filter low-quality messages", "Hide low-quality requests"),
    Wording("^enable audio and video calling", "Allow calls"),
    Wording("^always relay calls", "Hide my network address", "Calls go through X, and quality can drop"),
    Wording("^people in your address book", "People in my contacts"),
    Wording("^verified users", "Verified accounts"),
    Wording("^no one$", "Nobody"),
    Wording("^show content in this location", "Show what’s happening near me"),
    Wording("^explore locations", "Places I follow"),
    Wording("^personaliz.*(trends|based on your location and who you follow)|^trends for you", "Trends based on who I follow"),
    Wording("^allow followers to see which spaces", "Show followers what I’m listening to"),
)

private fun wording(words: String) = wordings.find { it.pattern.containsMatchIn(words) }

/** What the reader can still open on X when a page did not come. */
private val names = mapOf(
    "/settings/audience_and_tagging" to "Who sees your posts", "/settings/ads_preferences" to "Ads", "/settings/account/personalization" to "What X learns about you",
    "/settings/data_sharing_with_business_partners" to "Business partners", "/settings/location_information" to "Places you’ve been", "/settings/grok_settings" to "Grok",
    "/settings/sports" to "Sport",
)

/** One of X's own switches or choices as its page shows it now. */
@Immutable
private class SiteChoice(json: JSONObject) {
    val id: String = json.optString("id")
    val words: String = json.optString("label")
    val head: String = json.optString("head")
    val radio = json.optBoolean("radio")
    val on = json.optBoolean("on")
    val shut = json.optBoolean("shut")
}

/** The choices of one or more pages of X under one [title]. Each of [parts] is the address of one of them. */
@Stable
class SitePage(private val title: String, private vararg val parts: String, private val note: String = "",
               private val before: (@Composable ColumnScope.(App, Live) -> Unit)? = null, private val after: (@Composable ColumnScope.(App, Live) -> Unit)? = null) : Screen {
    override val key = "settings:${parts[0]}"
    override val place = Place(parts[0])
    private val scroll = ScrollState(0)
    /** What the reader chose and X has not shown yet, by the name of the control. */
    private val wished = mutableStateMapOf<String, Boolean>()
    private val missed = mutableStateListOf<String>()
    private var tries by mutableIntStateOf(0)

    override suspend fun top(app: App) = scroll.animateScrollTo(0, Motion.page())

    @Composable
    override fun Draw(app: App, live: Live) {
        val infos = remember(live, live.account.self?.id) { parts.map { it to live.feeds.info("choices:$it") } }
        LaunchedEffect(infos, tries) {
            for ((path, info) in infos) if (info.value == null) {
                val came = live.web.at(Place(path)) { withTimeoutOrNull(6_000) { snapshotFlow { info.value }.first { it != null } } }
                if (came == null) missed += path
            }
        }
        val waiting = infos.any { (path, info) -> info.value == null && path !in missed }
        val nothing = infos.all { (_, info) -> info.value == null }
        SettingsBody(app, title, scroll) {
            if (note.isNotEmpty()) Label(note, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), 14, colors.quiet, height = 21f)
            before?.invoke(this, app, live)
            AnimatedContent(when { nothing && waiting -> 0; nothing -> 1; else -> 2 }, transitionSpec = { Motion.swap }, label = "settings") { stage ->
                Column {
                    when (stage) {
                        0 -> Waiting()
                        1 -> Missing(app)
                        else -> for ((path, info) in infos) {
                            val value = info.value
                            if (value != null) Part(app, live, path, value)
                            else if (path in missed) Line(names[path] ?: title, detail = "Opens x.com", out = true) { app.reveal(Place(path), names[path] ?: title) }
                        }
                    }
                }
            }
            after?.invoke(this, app, live)
            if (!nothing) { Divider(); Line("More on x.com", glyph = Icons.Globe, out = true) { app.reveal(place, title) } }
        }
    }

    @Composable
    private fun Missing(app: App) = Blank("These settings are on x.com", "X’s own page has them. It couldn’t be read here just now.", action = "Open x.com", art = Art.HILLS, glyph = Icons.Expand,
        more = { Pill("Try again", quiet = true, height = 46.dp) { missed.clear(); tries++ } }) { app.reveal(place, title) }

    @Composable
    private fun Part(app: App, live: Live, path: String, value: JSONObject) {
        val rows = remember(value) { value.optJSONArray("rows").items { it }.map(::SiteChoice) }
        val links = remember(value) { value.optJSONArray("links").items { it } }
        LaunchedEffect(value) { for (row in rows) if (wished[row.id] == row.on) wished.remove(row.id) }
        var head = ""
        for (row in rows) {
            if (row.head != head) { head = row.head; if (head.isNotEmpty() && !head.equals(title, true)) Eyebrow(head) }
            val called = wording(row.words)
            val label = called?.label ?: row.words
            // Choosing one of a group takes the mark from the others at once.
            val on = wished[row.id] ?: (row.on && (!row.radio || rows.none { it.radio && it.head == row.head && it.id != row.id && wished[it.id] == true }))
            Column(Modifier.graphicsLayer { alpha = if (row.shut) .5f else 1f }) {
                if (row.radio) Option(label, on, detail = called?.detail.orEmpty()) { if (!on && !row.shut) change(app, live, path, row, label, true) }
                else Switched(label, called?.detail.orEmpty(), on) { next ->
                    val ask = called?.ask
                    when {
                        row.shut -> app.tell("X doesn’t let you change this now")
                        next && ask != null -> app.ask(ask.title, ask.text, ask.yes) { change(app, live, path, row, label, true, ask.answer) }
                        else -> change(app, live, path, row, label, next)
                    }
                }
            }
            Divider()
        }
        for (link in links) {
            val to = link.optString("to")
            val label = wording(link.optString("label"))?.label ?: link.optString("label")
            if (to in parts) continue
            val read = link.optBoolean("read")
            Line(label, detail = link.optString("detail"), out = !read) { if (read) app.open(SitePage(label, to)) else app.reveal(Place(to), label) }
            Divider()
        }
    }

    private fun change(app: App, live: Live, path: String, row: SiteChoice, label: String, on: Boolean, answer: String = "") {
        val target = "choice $path ${row.id}"
        live.actions.wish("setChoice $target", on, {}, { wished[row.id] = it }, { next ->
            live.web.at(Place(path)) {
                if (live.actions.seen(target) == 0) Outcome.FAILED
                else live.actions.submit("setChoice", target, JSONObject().put("id", row.id).put("on", next).apply { if (answer.isNotEmpty() && next) put("answer", answer) })
            } ?: Outcome.FAILED
        }) { result, _ ->
            // X's page says what holds now.
            if (result == Outcome.UNSURE) live.web.again(Place(path))
            wished.remove(row.id)
            if (result == Outcome.FAILED) app.tell("Couldn’t change “$label”")
            else app.tell("Not confirmed by X", "Check on X") { app.reveal(Place(path), title) }
        }
    }
}

/** Rows shaped like the settings that are on their way. */
@Composable
internal fun Waiting(knobs: Boolean = true) = Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }) {
    repeat(5) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Spacer(Modifier.fillMaxWidth(if (it % 2 == 0) .52f else .38f).height(12.dp).background(colors.bones, corner(6.dp)))
            if (knobs) Spacer(Modifier.size(46.dp, 26.dp).background(colors.bones, corner(13.dp)))
        }
        Divider()
    }
}
