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
        "verified" to Section("Verified Followers", place("/verified_followers", "verified"), if (own) "No verified followers yet" else "$at doesn’t have any verified followers", if (own) quiet else "When someone verified follows them, they’ll be listed here.", people = true),
        "known" to Section("Followers you know", place("/followers_you_follow", "known"), "$at doesn’t have any followers you know yet", "When someone you know follows them, they’ll be listed here.", people = true),
        "followers" to Section("Followers", place("/followers", "followers"), "Looking for followers?", quiet, people = true),
        "following" to Section("Following", place("/following", "following"), if (own) "Be in the know" else "$at isn’t following anyone", if (own) "Following accounts is an easy way to curate your timeline and know what’s happening with the topics and people you’re interested in." else "Once they follow accounts, they’ll show up here.", people = true),
        "affiliates" to Section("Affiliates", place("/affiliates", "affiliates"), "No affiliates yet", people = true)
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
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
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
        Section("Suggested", Place("/i/connect_people?show_topics=false", "connect:people"), "Nobody to suggest yet", "Follow or like something, and X will find people for you.", people = true),
        Section("Creators", Place("/i/connect_people?is_creator_only=true", "connect:creators"), "Nobody to suggest yet", "Follow or like something, and X will find creators for you.", people = true),
        // X matches a phone's contacts only in its own app, and says on this page whether it has any.
        Section("You may know", Place("/i/connect_people?show_topics=false", "connect:people"), "", draw = { app, _, padding ->
            Message("X can look for people you know", "It uses contacts sent from your phone. They’d be stored by X, so it’s your choice.", "Choose in settings", padding, art = Art.FLOWER) { app.reveal(Place("/settings/contacts"), "Contacts") }
        })
    )
    private val pager = PagerState { circles.size }
    override val place get() = circles[pager.settledPage].place

    override fun close(live: Live) { for (circle in circles) live.feeds.forget(circle.place.list) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Find people")
        Sections(app, live, pager) { circles }
    }
}

/** Everyone who follows the reader, the newest first. */
@Stable
class NewFollowersScreen(handle: String) : Screen {
    override val key = "new followers"
    override val place = Site.profile(handle, "/followers", "followers")
    private val parts = listOf(Section("Followers", place, "No followers yet", "When someone follows you, they show here.", people = true))
    private val pager = PagerState { 1 }

    override suspend fun top(app: App) { app.live?.let { parts[0].top(app, it) } }
    override fun close(live: Live) = live.feeds.forget(place.list)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "New followers")
        Sections(app, live, pager) { parts }
    }
}
