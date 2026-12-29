package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** The tabs of Home and their order on this phone. X's own page is where a topic or list gets a tab or loses it. */
@Stable
class TimelinesScreen : Screen {
    override val key = "timelines"
    private val rows = LazyListState()

    override suspend fun top(app: App) = rows.animateScrollToItem(0)

    private fun choose(app: App, live: Live) = app.onSite(Place("/home"), "Timelines", "Press the button at the end of the tabs to pin, unpin or move them.") { app.scope.launch { live.web.again(Place("/home")) } }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val source = live.feeds.info("tabs").value
        LaunchedEffect(source) {
            val names = source?.optJSONArray("pins") ?: return@LaunchedEffect
            app.pins.keep(List(names.length()) { names.getString(it) })
        }
        val order = app.pins.tabOrder
        val tabs = app.pins.tabs
        val moves = remember(app) { Reorder(rows) { order.change(app, it) } }
        LaunchedEffect(tabs) { if (moves.held == null) moves.order = tabs }
        TopBar(app, "Timelines")
        Label(if (tabs.isEmpty()) "Topics and lists you pin on X get a tab on Home." else "Drag to change the order on this phone. For you and Following stay first.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), 14.5, colors.quiet)
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
        LazyColumn(Modifier.fillMaxSize(), rows, PaddingValues(bottom = bottom)) {
            items(moves.order.ifEmpty { tabs }, { it }) { tab ->
                Column((if (moves.held == tab) Modifier else Modifier.animateItem()).lifted(moves, tab).background(colors.page)) {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Handle(moves, tab, tab)
                        Label(tab, Modifier.weight(1f).padding(horizontal = 6.dp), 15, colors.strong, FontWeight.Medium, 2)
                        Tap(Icons.Close, "Unpin $tab on X", tint = colors.quiet) { choose(app, live) }
                    }
                    Divider()
                }
            }
            if (order.preference.isNotEmpty()) item("reset") { Line("Use X’s order", detail = "Forget the order kept on this phone", leads = false) { order.change(app, emptyList()) } }
            item("site") { Line("Pin a topic or list", detail = "Opens x.com, for every place you use X", out = true) { choose(app, live) } }
        }
    }
}
