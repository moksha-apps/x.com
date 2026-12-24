package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*

// Lists of people in tabs: the relationships of an account, and whom X suggests to follow.

/** Who follows an account and whom it follows. X decides which of the tabs an account has. */
@Stable
class RelationsScreen(private val author: Author, own: Boolean, opened: String) : Screen {
    private val name = author.handle.lowercase()
    override val key = "relations:$name"
    private val at = "@${author.handle}"
    private val quiet = "When someone follows this account, they’ll show up here. Posting and interacting with others helps boost followers."
    private val all = mapOf(
        "verified" to Section("Verified Followers", place("/verified_followers", "verified"), if (own) "No verified followers yet" else "$at doesn’t have any verified followers", if (own) quiet else "When someone verified follows them, they’ll be listed here."),
        "known" to Section("Followers you know", place("/followers_you_follow", "known"), "$at doesn’t have any followers you know yet", "When someone you know follows them, they’ll be listed here."),
        "followers" to Section("Followers", place("/followers", "followers"), "Looking for followers?", quiet),
        "following" to Section("Following", place("/following", "following"), if (own) "Be in the know" else "$at isn’t following anyone", if (own) "Following accounts is an easy way to curate your timeline and know what’s happening with the topics and people you’re interested in." else "Once they follow accounts, they’ll show up here."),
        "affiliates" to Section("Affiliates", place("/affiliates", "affiliates"), "No affiliates yet")
    )
    private var shown by mutableStateOf(all.filterKeys { it != "affiliates" && !(own && it == "known") }.keys.toList())
    private val pager = PagerState(shown.indexOf(opened).coerceAtLeast(0)) { shown.size }
    override val place get() = all.getValue(shown[pager.settledPage.coerceAtMost(shown.lastIndex)]).place

    private fun place(path: String, list: String) = Site.profile(author.handle, path, list)

    override fun close(live: Live) {
        for (circle in all.values) live.feeds.forget(circle.place.list)
        live.feeds.drop("tabs:$name")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val tabs = remember(live) { live.feeds.info("tabs:$name") }
        LaunchedEffect(tabs.value) {
            val said = tabs.value?.optJSONArray("tabs") ?: return@LaunchedEffect
            List(said.length()) { said.getString(it) }.filter { it in all }.takeIf { it.isNotEmpty() }?.let { shown = it }
        }
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
            TopBar(app, author.name) { Tap(Icons.PersonAdd, "Find people to follow") { app.suggestions() } }
            Sections(app, live, pager) { shown.map(all::getValue) }
        }
    }
}

/** People X thinks the reader may want to follow. */
@Stable
class SuggestionsScreen : Screen {
    override val key = "suggestions"
    private val circles = listOf(
        Section("Who to follow", Place("/i/connect_people?show_topics=false", "connect:people"), "Nobody to suggest yet", "Follow or like something, and X will find people for you."),
        Section("Creators for you", Place("/i/connect_people?is_creator_only=true", "connect:creators"), "Nobody to suggest yet", "Follow or like something, and X will find creators for you.")
    )
    private val pager = PagerState { circles.size }
    override val place get() = circles[pager.settledPage].place

    override fun close(live: Live) { for (circle in circles) live.feeds.forget(circle.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding()) {
        TopBar(app, "Follow")
        Sections(app, live, pager) { circles }
    }
}

