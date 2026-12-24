package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What X tells about where an account comes from. */
@Stable
class AboutScreen(private val handle: String, private val own: Boolean) : Screen {
    private val name = handle.lowercase()
    override val key = "about:$name"
    override val place = Site.profile(handle, "/about")

    override fun close(live: Live) = live.feeds.drop(key)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, if (own) "About your account" else "About this account")
        val info = remember(live, live.account.self?.id) { live.feeds.info(key) }
        val author = remember(info.value) { info.value?.let { Read.author(it.getJSONObject("author")) } } ?: remember(live) { live.feeds.person(handle) }
        val scope = rememberCoroutineScope()
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(info.value == null, late) { if (info.value == null && !late) { delay(15_000); late = true } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = BarHeight).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(author?.avatar.orEmpty(), 96.dp, Modifier.padding(top = 28.dp), author?.square == true, 80.dp)
            Row(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(author?.name ?: "@$handle", Modifier.weight(1f, false).semantics { heading() }, 17, colors.strong, FontWeight.Bold, 2)
                if (author != null) Seals(author)
            }
            Label("@${author?.handle ?: handle}", size = 15, color = colors.quiet)
            Spacer(Modifier.height(40.dp))
            val facts = info.value
            when {
                facts != null -> {
                    fun month(key: String) = facts.optLong(key).let { if (it > 0) date("MMMMyyyy", it) else "" }
                    Line(Icons.Calendar, "Date joined", month("joined"))
                    Line(Icons.Location, "Account based in", facts.optString("based"), if (facts.optBoolean("exact", true)) "" else "X says this may not be accurate")
                    val changes = facts.optInt("changes")
                    if (changes > 0) Line(Icons.Edit, "$changes username ${if (changes == 1) "change" else "changes"}", month("changed").let { if (it.isEmpty()) "" else "Last on $it" })
                    if (month("since").isNotEmpty()) Line(Icons.SealLine, "Verified", "Since ${month("since")}")
                    val affiliate = facts.optString("affiliate")
                    if (affiliate.isNotEmpty()) Line(Icons.Work, "Affiliated with", "@$affiliate") { app.person(affiliate) }
                    Line(Icons.Globe, "Connected via", facts.optString("source"))
                }
                late -> Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { late = false; scope.launch { live.web.again(place) } }
                else -> Ring(Modifier.padding(top = 24.dp))
            }
        }
    }
}

@Composable
private fun Line(glyph: Glyph, title: String, value: String, note: String = "", open: (() -> Unit)? = null) {
    if (value.isEmpty()) return
    Row(Modifier.fillMaxWidth().then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open)).semantics(mergeDescendants = true) { }.heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, colors.strong, size = 22.dp)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Label(title, size = 16, color = colors.strong)
            Label(value, Modifier.padding(top = 1.dp), 14, if (open == null) colors.quiet else colors.link)
            if (note.isNotEmpty()) Label(note, size = 13, color = colors.quiet)
        }
    }
}
