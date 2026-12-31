package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

/** Live audio. X lists Spaces nowhere, so they are gathered from the newest posts that hold one. Listening and hosting need X's own page. */
@Stable
class SpacesScreen : Screen {
    override val heading get() = "Spaces"
    override val key = "spaces"
    private var app: App? = null
    private val section = Section("Spaces", Site.spaces, "No Spaces right now", "Live rooms show up here once someone posts about one.", head = { Rooms() })
    private val pager = PagerState { 1 }
    override val place get() = section.place
    override suspend fun top(app: App) { app.live?.let { section.top(app, it) } }
    override fun close(live: Live) { live.feeds.forget(section.place.list); live.feeds.drop("spaces") }

    @Composable
    override fun Draw(app: App, live: Live) = Box(Modifier.fillMaxSize()) {
        this@SpacesScreen.app = app
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, "Spaces")
            Sections(app, live, pager) { listOf(section) }
        }
        Fab(app, Icons.Mic, "Start a Space", worded = true) { app.reveal(Site.newSpace, "Start a Space") }
    }

    @Composable
    private fun Rooms() {
        val app = app ?: return
        val live = app.live ?: return
        val info = remember(live) { live.feeds.info("spaces") }
        val all = remember(info.value) { info.value?.optJSONArray("all").items { it } }
        val on = all.filter { it.optString("state") == "live" }.sortedByDescending { it.optLong("listening") }
        val planned = all.filter { it.optString("state") == "planned" }.sortedBy { it.optLong("at") }
        Column {
            if (on.isNotEmpty()) Eyebrow("Happening now")
            for (one in on) key(one.optString("id")) { Room(one) { app.space(one) } }
            if (planned.isNotEmpty()) Eyebrow("Coming up")
            for (one in planned) key(one.optString("id")) { Planned(one) { app.space(one) } }
            if (live.feeds.follow(section.place.list).rows.isNotEmpty()) Eyebrow("Posts about Spaces")
        }
    }

    @Composable
    private fun Room(data: JSONObject, open: () -> Unit) {
        val others = data.optInt("others")
        val host = data.optString("host") + if (others > 0) " and $others ${if (others == 1) "other" else "others"}" else ""
        val heard = data.optLong("listening")
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth().clip(corner(14.dp)).background(colors.soft).border(1.dp, colors.line, corner(14.dp)).clickable(onClickLabel = "Listen on X", onClick = open).padding(16.dp)) {
            Label("LIVE", size = 11, color = colors.danger, family = Mono, tracking = .08.em)
            Label(data.optString("name"), Modifier.padding(vertical = 5.dp), 18, colors.strong, FontWeight.Bold, 3)
            Label(joined(host, if (heard > 0) "${short(heard)} listening" else ""), size = 14, color = colors.quiet, lines = 2)
        }
    }

    @Composable
    private fun Planned(data: JSONObject, open: () -> Unit) {
        val name = data.optString("name")
        val remind = @Composable { Pill("Remind me", Modifier.semantics { contentDescription = "Remind me of $name, on X" }, quiet = true, height = 44.dp, action = open) }
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open on X", onClick = open).heightIn(min = 60.dp).padding(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Calendar, colors.accent, size = 22.dp)
            Column(Modifier.weight(1f)) {
                Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
                Label(joined(starting(data.optLong("at")), data.optString("host")), size = 13.5, color = colors.quiet, lines = 2)
                if (stacked) remind()
            }
            if (!stacked) remind()
        }
        Divider()
    }
}

private fun App.space(data: JSONObject) = reveal(Site.space(data.optString("id")), data.optString("name"))

/** As in "Tomorrow, 19:00". */
private fun starting(at: Long): String {
    if (at <= 0) return ""
    val today = LocalDate.now()
    val day = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return (if (day == today) "Today" else if (day == today.plusDays(1)) "Tomorrow" else date("EEEdMMM", at)) + ", " + date("jmm", at)
}
