package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What X tells about where an account comes from. */
@Stable
class AboutScreen(private val handle: String, private val own: Boolean, private val id: String) : Screen {
    private val name = handle.lowercase()
    override val key = "about:$name"
    override val place = Site.profile(handle, "/about")

    override fun close(live: Live) = live.feeds.drop(key)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, if (own) "About your account" else "About this account")
        val info = remember(live, live.account.self?.id) { live.feeds.info(key) }
        val author = remember(info.value) { info.value?.let { Read.author(it.getJSONObject("author")) } } ?: remember(live) { live.feeds.person(handle) }
        val scope = rememberCoroutineScope()
        var late by remember { mutableStateOf(false) }
        Overdue(app, info.value == null && !late, 15_000) { late = true }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavHeight).navigationBarsPadding()) {
            val facts = info.value
            when {
                live.feeds.clash(id, handle) -> Unsure(handle) { scope.launch { live.web.again(place) } }
                facts != null -> {
                    fun month(key: String) = facts.optLong(key).let { if (it > 0) date("MMMMyyyy", it) else "" }
                    Told("Joined", month("joined"))
                    Told("Account based in", facts.optString("based"), if (facts.optBoolean("exact", true)) "" else "X says this may not be accurate")
                    val changes = facts.optInt("changes")
                    Told("Username changes", "$changes", month("changed").let { if (changes == 0 || it.isEmpty()) "" else "Last in $it" })
                    Told("Verified", if (month("since").isNotEmpty()) "Since ${month("since")}" else if (author?.verified.isNullOrEmpty()) "No" else "Yes")
                    val affiliate = facts.optString("affiliate")
                    if (affiliate.isNotEmpty()) Line("Affiliated with", value = "@$affiliate") { app.person(affiliate) }
                    Told("Connected via", facts.optString("source"))
                    Label("X provides these. They can be wrong when someone travels or uses a proxy.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), 14.5, colors.quiet)
                }
                late -> Failed(app, place) { late = false; scope.launch { live.web.again(place) } }
                else -> Bones(Modifier.fillMaxWidth(), count = 4, people = 0.dp)
            }
        }
    }
}

@Composable
private fun Told(title: String, value: String, note: String = "") { if (value.isNotEmpty()) Line(title, detail = note, value = value, open = null) }
