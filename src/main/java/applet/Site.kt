package applet

import androidx.compose.foundation.layout.*
import java.net.URI
import java.net.URLEncoder

/** The one website context this applet uses. */
const val PRIMARY = "primary"
const val ORIGIN = "https://x.com"
/** The longest search the applet asks for. */
const val WORDS_MAX = 200

/** Somewhere the hidden website can be: an address, and the list it shows there. */
data class Place(val path: String, val list: String = "") {
    /** The address alone does not say which list it is. The website has to be brought to it once it is there. */
    val shared get() = list.startsWith("search:bookmarks:") || list.startsWith("story:")
}

/** The orders X offers for the replies of a post. [asked] is its word for one in the address. */
enum class Order(val label: String, val short: String, val asked: String) {
    RECENT("Most recent", "Recent", "recency"), RELEVANT("Most relevant", "Relevant", ""), LIKED("Most liked", "Likes", "likes")
}

/** Addresses seen to work on the website. Nothing here is guessed. */
object Site {
    val forYou = Place("/home", "home:for-you")
    val following = Place("/home", "home:following")
    /** Home's tab for a pinned topic or list, by the words on it. */
    fun pinned(tab: String) = Place("/home", "home:pin:$tab")
    val bookmarks = Place("/i/history", "bookmarks")
    val likes = Place("/i/history/likes", "likes")
    val explore = Place("/explore", "explore:for_you")
    val grok = Place("/i/grok")
    /** Posts with a Space in them. X has no page of its own that lists Spaces. */
    val spaces = search("filter:spaces", "live", "latest")
    val newSpace = Place("/i/spaces/start")
    private val room = Regex("[A-Za-z0-9]{8,20}")
    fun space(id: String): Place { require(room.matches(id)); return Place("/i/spaces/$id") }
    val notifications = Place("/notifications", "notifications:all")
    val mentions = Place("/notifications/mentions", "notifications:mentions")
    val chat = Place("/i/chat")
    val requests = Place("/i/chat/requests")
    private val talk = Regex("/i/chat/[A-Za-z0-9:_-]{1,80}")
    fun talk(path: String): Place { require(talk.matches(path)); return Place(path) }
    /** The conversation of two people. X puts the older account first. */
    fun talk(one: String, other: String): Place {
        require(number.matches(one) && number.matches(other))
        val (first, second) = listOf(one, other).sortedBy(String::toBigInteger)
        return talk("/i/chat/$first-$second")
    }
    val unsent = Place("/compose/post/unsent/drafts")
    val scheduled = Place("/compose/post/unsent/scheduled")
    val settings = Place("/settings")
    /** Where X lets a person choose, add or leave an account. */
    val accounts = Place("/account/switch")

    /** X may end the sign-in as soon as this page opens, so it is said before that as well. */
    const val LEAVES = "Continue to X to sign out. Opening this page may sign you out immediately."

    /** What the reader should know about a page of X before using it. */
    fun note(place: Place): String = when {
        place.path == accounts.path -> "X keeps each account’s sign-in on its own page. Your other accounts stay signed in."
        place.path == "/logout" -> LEAVES
        place.path == chat.path || place.path.startsWith("/i/chat/pin") -> "If X asks for your passcode, type it on this page. The applet never sees it."
        place.path.startsWith("/i/jf/creators") -> "Numbers, earnings and uploads stay on X’s own page."
        place.path.startsWith("/i/premium_sign_up") -> "Plans and payment are only on X’s own page. The applet never handles cards."
        else -> "This part of x.com opens as its original page. Your sign-in carries over."
    }
    val blocked = Place("/settings/blocked/all", "blocked")
    val muted = Place("/settings/muted/all", "muted")
    val mutedWords = Place("/settings/muted_keywords")
    val newMutedWord = Place("/settings/add_muted_keyword")
    fun mutedWord(id: String): Place { require(number.matches(id)); return Place("/settings/muted_keywords/$id") }

    private val name = Regex("[A-Za-z0-9_]{1,15}")
    private val number = Regex("[0-9]{1,20}")
    private val pages = setOf(
        "home", "explore", "notifications", "messages", "settings", "search", "compose", "i", "jobs", "login",
        "logout", "account", "tos", "privacy", "signup", "intent", "oauth", "authorize", "hashtag", "help", "share"
    )

    /** A link or a QR code can use the same spelling for a page and a person. */
    fun profileName(handle: String) = name.matches(handle) && handle.lowercase() !in pages

    fun post(handle: String, id: String): Place {
        require(name.matches(handle) && number.matches(id))
        return Place("/$handle/status/$id", "post:$id")
    }

    /** A post with its replies in another order. X's own order has no name in the address. */
    fun post(handle: String, id: String, order: Order) = post(handle, id).let {
        if (order == Order.RELEVANT) it else Place("${it.path}?sort_replies=${order.asked}", "${it.list}:${order.asked}")
    }

    fun hidden(handle: String, id: String) = Place(post(handle, id).path + "/hidden", "hidden:$id")

    /** What a reader added to a post, with X's own questions about it. */
    fun note(id: String): Place { require(number.matches(id)); return Place("/i/birdwatch/n/$id") }

    fun quotes(handle: String, id: String) = Place(post(handle, id).path + "/quotes", "quotes:$id")
    /** The same quotes with the newest first, which X shows as a search. */
    fun newestQuotes(id: String): Place { require(number.matches(id)); return Place("/search?q=quoted_tweet_id%3A$id&f=live", "quotes:latest:$id") }
    fun reposts(handle: String, id: String) = Place(post(handle, id).path + "/retweets", "reposts:$id")

    /** X's composer, for a new post or for the one that is answered, quoted or opened again. */
    fun compose(replyTo: String = "", quote: String = "", unsent: String = "", scheduled: String = ""): Place {
        val asked = listOf("draft_tweet_id" to unsent, "scheduled_tweet_id" to scheduled, "in_reply_to" to replyTo, "quote_tweet_id" to quote).firstOrNull { it.second.isNotEmpty() } ?: return Place("/compose/post")
        require(number.matches(asked.second))
        return Place("/compose/post?${asked.first}=${asked.second}")
    }

    fun profile(handle: String, part: String = "", list: String = ""): Place {
        require(name.matches(handle))
        return Place("/$handle$part", if (list.isEmpty()) "" else "$list:${handle.lowercase()}")
    }

    /** [tab] is how X names the kind of results in the address, and [list] how the page names their list. */
    fun search(words: String, tab: String = "", list: String = "top"): Place {
        val asked = words.trim().take(WORDS_MAX).trim()
        return Place("/search?q=" + coded(asked) + if (tab.isEmpty()) "" else "&f=$tab", "search:$list:$asked")
    }

    /** X's own search among the bookmarks. Its words are not in the address, so they are typed in there. */
    fun saved(words: String) = Place("/i/history?search=true", "search:bookmarks:${words.trim()}")

    /** One of Explore's other tabs: "trending", "news" or "sports". */
    fun explore(tab: String) = Place("/explore/tabs/$tab", "explore:$tab")

    /** A story X wrote about something many people post about. [side] is "top" or "latest". */
    fun story(id: String, side: String): Place {
        require(number.matches(id))
        return Place("/i/trending/$id", "story:$id:$side")
    }

    /** The Lists someone made or follows. */
    fun lists(handle: String) = profile(handle, "/lists", "lists")
    /** The Lists someone was put on. */
    fun listsOn(handle: String) = profile(handle, "/lists/memberships", "lists:on")
    val moreLists = Place("/i/lists/suggested", "lists:discover")
    val newList = Place("/i/lists/create")
    /** [part] is a page of the List, and [list] what that page lists. */
    fun list(id: String, part: String = "", list: String = "list"): Place {
        require(number.matches(id))
        return Place("/i/lists/$id$part", if (list.isEmpty()) "" else "$list:$id")
    }
    /** X's dialog with the reader's own Lists, for putting one person on them. */
    fun listing(person: String): Place { require(number.matches(person)); return Place("/i/lists/add_member?user_id=$person") }

    /** Posts from the reader's own communities. */
    fun communities(handle: String) = Place(profile(handle, "/communities").path, "communities")
    /** Posts from communities anyone can read, about one [topic] when it is given. */
    fun communitiesAbout(handle: String, topic: String) = Place(profile(handle, "/communities/explore").path + if (topic.isEmpty()) "" else "?topic=$topic", "communities:topic:$topic")
    /** [kind] is "suggested" for communities by name, or "top" and "latest" for the posts in all of them. */
    fun communitySearch(words: String, kind: String) = Place("/i/communities/$kind?q=${coded(words)}", "communities:${if (kind == "suggested") "" else "$kind:"}${words.trim()}")
    /** [part] is a page of the community, and [list] what that page lists. */
    fun community(id: String, part: String = "", list: String = "community"): Place {
        require(number.matches(id))
        return Place("/i/communities/$id$part", if (list.isEmpty()) "" else "$list:$id")
    }
    fun inCommunity(id: String, words: String) = Place(community(id).path + "/search?q=${coded(words)}", "community:words:$id:${words.trim()}")

    private fun coded(words: String) = URLEncoder.encode(words.trim(), "UTF-8").replace("+", "%20")

    fun address(place: Place) = ORIGIN + place.path

    private val hosts = setOf("x.com", "www.x.com", "mobile.x.com", "twitter.com", "www.twitter.com", "mobile.twitter.com")

    /** Only trusted X links and paths enter native navigation. Keep the query for searches. */
    fun inside(address: String): URI? {
        val url = if (address.startsWith('/') && !address.startsWith("//")) ORIGIN + address else address
        val uri = try { URI(url) } catch (_: Exception) { return null }
        if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null || uri.port != -1 || uri.host?.lowercase() !in hosts) return null
        if (uri.rawPath.contains("%2f", true) || uri.path.contains("//") || uri.path.contains('\\')) return null
        return uri
    }
}
