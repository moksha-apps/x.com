package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What the reader saved. */
@Stable
class HistoryScreen : Screen {
    override val key = "history"
    override val place = Site.bookmarks
    private val scroll = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember(live, live.account.self?.id) { live.feeds.follow(place.list) }
        val scope = rememberCoroutineScope()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
            TopBar(app, "History")
            Divider()
            when {
                listing.rows.isNotEmpty() -> Timeline(app, live, listing, scroll, place, PaddingValues(bottom = bottom))
                !listing.known -> Bones()
                listing.problem.isNotEmpty() -> Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { scope.launch { live.actions.refresh(listing, place) } }
                else -> Blank("Save posts for later", "Bookmark posts to easily find them again in the future.")
            }
        }
    }
}
