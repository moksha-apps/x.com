package applet

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.geometry.Rect
import java.net.URI
import java.net.URLDecoder

/*
 * Every way from one part of the applet into another. A part that gets its screen changes its own function here from
 * `reveal`, which shows X itself, to `open`. Callers stay as they are.
 */

// People
/** Opens this very person. [face] is where on screen their picture is now. */
fun App.person(author: Author, face: Rect? = null) = person(author.handle, author.id, face)
/**
 * Opens the person with this [id], under the handle they have now. Once somebody else has it, the page says so and shows
 * nobody. A typed name or a link has no ID, and then it is whoever has the handle now.
 */
fun App.person(came: String, id: String = "", face: Rect? = null) {
    val feeds = live?.feeds
    val handle = feeds?.handle(id, came) ?: came
    if (site { Site.profile(handle) } == null) return
    val page = ProfileScreen(handle, face, id)
    // The page of whoever has the handle now is open already.
    if (visits.top.key == page.key && feeds?.clash(id, handle) == true) unsure { person(came, id, face) } else open(page)
}
/** Opens the other person of a chat of two. */
internal fun App.person(talk: Talk) = person(talk.handle, talk.person(live?.account?.self?.id)?.id.orEmpty())
fun App.suggestions() = open(SuggestionsScreen())
fun App.message(author: Author) { live?.account?.self?.let { self -> site { Site.talk(self.id, author.id) }?.let { talk(it.path, author.name, author.avatar) } } }
/** [name] and [avatar] stand at the top until X shows its own. */
fun App.talk(path: String, name: String, avatar: String) { site { Site.talk(path) }?.let { live?.chats?.talk(path)?.introduce(name, avatar); open(TalkScreen(it)) } }

fun App.about(author: Author) { val handle = live?.feeds?.handle(author.id, author.handle) ?: return; open(AboutScreen(handle, live?.feeds?.own(handle, author.id) == true, author.id)) }
/** [part] is "verified", "known", "followers", "following" or "affiliates". */
fun App.relations(author: Author, part: String) { val handle = live?.feeds?.handle(author.id, author.handle) ?: return; open(RelationsScreen(author.id, author.name, handle, live?.feeds?.own(handle, author.id) == true, part)) }
/** A photo of a chat, which grows out of its bubble at [start]. */
fun App.picture(id: String, image: ImageBitmap, label: String, start: Rect?) =
    open(ViewerScreen(listOf(Frame("chat:$id", label.ifEmpty { "Photo" }, image.width.toFloat() / image.height, image = image)), 0, null, null, start))
/** [ratio] is how much wider than high the picture is. */
fun App.picture(url: String, label: String, ratio: Float) = open(ViewerScreen(listOf(Frame(url, label, ratio)), 0, null, null, null))
fun App.editProfile() = onSite(Place("/settings/profile"), "Edit profile", "Change your profile here, then press Save. A new photo or header needs your browser.")

// Discover
fun App.search(words: String) = open(SearchScreen(words))
fun App.story(id: String, name: String) { site { Site.story(id, "top") }?.let { open(StoryScreen(id, name)) } }

// Actions
fun App.options(post: Post, from: Place) = live?.let { live -> show { PostSheet(this@options, live, post, from) } }
fun App.reposting(post: Post, from: Place) {
    val live = live ?: return
    if (!live.account.open || PostToggle.REPOST.command in live.feeds.mark(post).busy) return
    show { RepostSheet(this@reposting, live, post, from) }
}
fun App.sharing(post: Post, from: Place) { val live = live ?: return; show { ShareSheet(this@sharing, live, post, from) } }
/** Who quoted and who reposted a post. It opens on the reposts when there are only those. */
fun App.engagements(post: Post, reposts: Boolean = post.counts.quote == 0L && post.counts.repost > 0) = open(EngagementsScreen(post, reposts))
fun App.hiddenReplies(post: Post) = open(HiddenScreen(post))

// Media
/** [start] is where the picture is on screen now. */
fun App.media(post: Post, index: Int, start: Rect? = null) = when {
    post.media[index].type == "photo" -> open(ViewerScreen(post.frames(), index, post, visits.top.place, start))
    else -> play(post, index, start)
}
/** [from] is the list whose next video follows. */
fun App.play(post: Post, index: Int, start: Rect? = null, from: Place? = visits.top.place) {
    val clip = Clip(post, index)
    // Home keeps posters across restarts, but never a temporary video address.
    val owner = if (clip.media.video.isEmpty()) {
        if (from?.list?.startsWith("home:") != true || clip.media.image.isBlank() ||
            post.author.id.isEmpty() || post.sensitive || post.ad || live?.feeds?.open(post) != true) return post(post)
        live?.account?.self?.id ?: return post(post)
    } else null
    // The one in the small window goes on in the player.
    if (small?.id == "${post.id}/$index") playback.pass()
    small = null
    open(PlayerScreen(clip, from, start, owner))
}

// Writing
fun App.compose() = open(ComposerScreen(Draft()))
fun App.reply(post: Post) = if (post.noReplies) tell("Only some people can reply to this post") else open(ComposerScreen(Draft(replyTo = post)))
fun App.quote(post: Post) = open(ComposerScreen(Draft(quote = post)))
fun App.unsent() = open(UnsentScreen())

// Feed
fun App.timelines() = open(TimelinesScreen())
fun App.article(post: Post) = open(ArticleScreen(post))
fun App.note(note: Note) = open(NoteScreen(note))
/** X asks the reader to link their account to Grok before it answers, so its own button on the post is the one to press. */
fun App.explain(post: Post) = show { GrokSheet { onSite(post, "Grok", "To ask Grok about this post, press Grok’s button on it.") } }

// Places
fun App.settings() = open(SettingsScreen())
fun App.list(id: String) { site { Site.list(id) }?.let { open(ListScreen(id)) } }
fun App.lists(came: String, id: String = "") {
    val live = live ?: return
    val handle = live.feeds.handle(id, came)
    if (site { Site.lists(handle) } == null) return
    val own = live.feeds.own(handle, id)
    open(ListsScreen(handle, own, if (own) live.account.self?.id.orEmpty() else id))
}
fun App.community(id: String) { site { Site.community(id) }?.let { open(CommunityScreen(id)) } }
fun App.communities() { live?.account?.self?.let { named(it.author) { handle -> open(CommunitiesScreen(handle)) } } }
/** The reader's Lists, to put this person on them or take them off. */
fun App.enlist(author: Author) = open(EnlistScreen(author))

// Links
fun App.link(span: Span) = when (span.kind) {
    "mention" -> person(span.to)
    "tag" -> search(span.to)
    else -> link(span.to)
}

fun App.link(address: String, source: Post? = null) {
    val inside = Site.inside(address)
    if (inside != null && route(inside)) return
    val url = inside?.toString() ?: address
    if (!webAddress(url)) return tell("This link is unavailable")
    when (reading.destination) {
        Destination.BROWSER -> external(url)
        Destination.APP -> embedded(url, source)
        Destination.ASK -> show {
            SheetTitle("Open link")
            SheetRow("Open in this app", Icons.Globe) { hide(); embedded(url, source) }
            SheetRow("Open in browser", Icons.Link) { hide(); external(url) }
        }
    }
}

/** The link below a group of rows. X names some of its own screens in a way only its app understands. */
fun App.more(address: String) = if (address.substringBefore('?') == "twitter://connect_people") suggestions() else link(address)

/** Match only a complete path on a checked host. Tracking parameters never change the person or post. */
private fun App.route(uri: URI): Boolean {
    val path = uri.path.removeSuffix("/")
    when (path) {
        "", "/home" -> choose(Tab.HOME)
        "/explore" -> choose(Tab.EXPLORE)
        "/notifications" -> choose(Tab.NOTIFICATIONS)
        "/i/grok" -> if (uri.rawQuery == null) choose(Tab.GROK) else return false
        "/i/chat", "/messages" -> if (uri.rawQuery == null) choose(Tab.CHAT) else return false
        "/i/chat/requests" -> open(RequestsScreen())
        "/i/connect_people" -> suggestions()
        "/i/lists/suggested" -> open(MoreListsScreen())
        "/i/communities" -> communities()
        "/i/history", "/i/bookmarks" -> open(OnXScreen(false))
        "/i/history/likes" -> open(OnXScreen(true))
        "/settings" -> settings()
        "/logout" -> signOut()
        "/compose/post" -> if (uri.rawQuery == null) compose() else return false
        "/search" -> {
            val params = uri.searchParameters() ?: return false
            val words = params["q"].orEmpty().trim()
            val tab = searchTabs.indexOf(params["f"].orEmpty())
            if (tab < 0 || words.length > WORDS_MAX || words.any { it.isISOControl() }) return false
            open(SearchScreen(words, opened = tab))
        }
        else -> return routeItem(path)
    }
    return true
}

private fun App.routeItem(path: String): Boolean {
    val parts = path.removePrefix("/").split('/')
    val first = parts.first()
    val section = parts.getOrNull(1)
    val id = parts.getOrNull(2)
    val isHandle = Site.profileName(first)
    when {
        parts.size == 1 && isHandle -> person(first)
        parts.size == 2 && first == "hashtag" && section != null && hashtag.matches(section) -> search("#" + section)
        parts.size == 2 && isHandle && section == "lists" -> lists(first)
        parts.size == 2 && isHandle && section != null && section in relations -> {
            val feeds = live?.feeds ?: return false
            val author = feeds.person(first)
            open(RelationsScreen(author?.id.orEmpty(), author?.name ?: "@$first", first, feeds.own(first), relations.getValue(section)))
        }
        parts.size == 2 && isHandle && section in profileSections -> {
            val current = visits.top as? ProfileScreen
            if (current?.key == "profile:" + first.lowercase()) current.showPart("/$section")
            else open(ProfileScreen(first, opened = "/$section"))
        }
        parts.size == 3 && first == "i" && id != null && linkId.matches(id) -> when (section) {
            "lists" -> list(id)
            "communities" -> community(id)
            "trending" -> story(id, "Story")
            "status" -> linkedPost("i", id)
            else -> return false
        }
        parts.size == 4 && first == "i" && section == "web" && id == "status" && linkId.matches(parts[3]) -> linkedPost("i", parts[3])
        isHandle && section == "status" && id != null && linkId.matches(id) -> {
            val post = live?.feeds?.post(id)
            when {
                parts.size == 4 && parts[3] == "quotes" && post != null -> engagements(post, false)
                parts.size == 4 && parts[3] == "retweets" && post != null -> engagements(post, true)
                parts.size == 4 && parts[3] == "hidden" && post != null -> hiddenReplies(post)
                else -> linkedPost(first, id)
            }
        }
        else -> return false
    }
    return true
}

private fun App.linkedPost(handle: String, id: String) = open(PostScreen(id, handle, live?.feeds?.post(id)))

/** Split first so encoded plus and ampersand signs stay part of the search. */
private fun URI.searchParameters(): Map<String, String>? {
    val values = mutableMapOf<String, String>()
    for (field in rawQuery.orEmpty().split('&')) {
        val key = URLDecoder.decode(field.substringBefore('='), "UTF-8")
        if (key != "q" && key != "f") continue
        val value = URLDecoder.decode(field.substringAfter('=', ""), "UTF-8")
        if (values.put(key, value) != null) return null
    }
    return values
}

private val linkId = Regex("[1-9][0-9]{0,19}")
private val hashtag = Regex("[\\p{L}\\p{N}\\p{M}_]{1,100}")
private val searchTabs = listOf("", "live", "user", "media", "list")
private val relations = mapOf("followers" to "followers", "following" to "following", "verified_followers" to "verified", "followers_you_follow" to "known")
private val profileSections = setOf("media", "with_replies", "reposts")

private fun site(find: () -> Place) = runCatching(find).getOrNull()
