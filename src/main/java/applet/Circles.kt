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
class RelationsScreen(private val id: String, private val title: String, private val handle: String, own: Boolean, opened: String) : Screen {
    private val name = handle.lowercase()
    override val key = "relations:$name"
    private val at = "@$handle"
    private val all = linkedMapOf(
        "followers" to Section("Followers", place("/followers", "followers"), if (own) "No followers yet" else "Nobody follows $at yet", if (own) "Whoever follows you shows up here." else "Whoever follows them shows up here.", people = true),
        "following" to Section("Following", place("/following", "following"), if (own) "You don’t follow anyone yet" else "$at doesn’t follow anyone yet", if (own) "Their posts show on your Home." else "Whom they follow shows up here.", people = true),
        "verified" to Section("Verified", place("/verified_followers", "verified"), "No verified followers yet", if (own) "Verified accounts that follow you show up here." else "Verified accounts that follow them show up here.", people = true),
        "known" to Section("You know", place("/followers_you_follow", "known"), "Nobody you know yet", "People you follow who follow $at show up here.", people = true),
        "affiliates" to Section("Affiliates", place("/affiliates", "affiliates"), "No affiliates yet", "Accounts that belong to $at show up here.", people = true)
    )
    private var shown by mutableStateOf(all.keys.filter { it != "affiliates" && !(own && it == "known") })
    private val pager = PagerState(shown.indexOf(opened).coerceAtLeast(0)) { shown.size }
    override val place get() = all.getValue(shown[pager.settledPage.coerceAtMost(shown.lastIndex)]).place

    private fun place(path: String, list: String) = Site.profile(handle, path, list)

    override fun close(live: Live) {
        for (circle in all.values) live.feeds.forget(circle.place.list)
        live.feeds.drop("tabs:$name")
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val tabs = remember(live) { live.feeds.info("tabs:$name") }
        LaunchedEffect(tabs.value) {
            val said = tabs.value?.optJSONArray("tabs") ?: return@LaunchedEffect
            val names = List(said.length()) { said.getString(it) }
            all.keys.filter { it in names }.takeIf { it.isNotEmpty() }?.let { shown = it }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(app, title) { Tap(Icons.PersonAdd, "Find people to follow") { app.suggestions() } }
            Theirs(app, live, id, handle, place) { Sections(app, live, pager) { shown.map(all::getValue) } }
        }
    }
}

/** People X thinks the reader may want to follow. */
@Stable
class SuggestionsScreen : Screen {
    override val heading get() = "Find people"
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
    override val heading get() = "New followers"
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
