package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What the reader saved and liked. */
@Stable
class HistoryScreen : Screen {
    override val key = "history"
    private var likes by mutableStateOf(false)
    override val place get() = if (likes) Site.likes else Site.bookmarks
    private val saved = LazyListState()
    private val liked = LazyListState()

    override suspend fun top(app: App) = (if (likes) liked else saved).animateScrollToItem(0)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "History")
        Row(Modifier.fillMaxWidth().height(TabsHeight).selectableGroup()) {
            Part("Bookmarks", Icons.Bookmark, !likes) { likes = false }
            Part("Likes", Icons.Heart, likes) { likes = true }
        }
        Divider()
        if (likes) Posts(app, live, Site.likes, liked, "No likes yet", "Tap the heart on any post to show it some love. When you do, it’ll show up here.")
        else Posts(app, live, Site.bookmarks, saved, "Save posts for later", "Bookmark posts to easily find them again in the future.")
    }
}

/** Only the open tab shows its name. */
@Composable
private fun RowScope.Part(label: String, glyph: Glyph, chosen: Boolean, choose: () -> Unit) =
    Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = choose)
        .semantics { selected = chosen; contentDescription = label }, Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(glyph, if (chosen) colors.strong else colors.quiet, size = 21.dp)
            if (chosen) Label(label, Modifier.padding(start = 8.dp).clearAndSetSemantics { }, 16, colors.strong, FontWeight.Bold)
        }
        if (chosen) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(colors.strong))
    }

/** One of the website's own lists, with what to say when it is empty or did not load. */
@Composable
private fun Posts(app: App, live: Live, place: Place, scroll: LazyListState, empty: String, detail: String) {
    val listing = remember(live, live.account.self?.id, place) { live.feeds.follow(place.list) }
    val scope = rememberCoroutineScope()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight
    when {
        listing.rows.isNotEmpty() -> Timeline(app, live, listing, scroll, place, PaddingValues(bottom = bottom))
        !listing.known -> Bones()
        listing.problem.isNotEmpty() -> Blank("Something went wrong", "X did not answer in a way this app understands.", action = "Try again") { scope.launch { live.web.again(place) } }
        else -> Blank(empty, detail)
    }
}
