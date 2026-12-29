package applet

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import java.net.URI
import kotlinx.coroutines.launch

enum class StartFeed(val label: String, val place: Place?) {
    LAST("Where I left off", null), FOR_YOU("For you", Site.forYou), FOLLOWING("Following", Site.following)
}

enum class Destination(val label: String) {
    APP("Inside the applet"), BROWSER("In your browser"), ASK("Ask every time")
}

class ReadingPreferences(private val store: Stored) {
    private var key = ""
    var start by mutableStateOf(StartFeed.LAST)
        private set
    var destination by mutableStateOf(Destination.APP)
        private set
    var attached by mutableStateOf(true)
        private set
    var quiet by mutableStateOf(emptySet<String>())
        private set

    fun open(owner: String) {
        key = ownerKey(owner)
        start = StartFeed.entries.find { it.name == store.read<String>("$key.start") } ?: StartFeed.LAST
        destination = Destination.entries.find { it.name == store.read<String>("$key.links") } ?: Destination.APP
        attached = store.read<Boolean>("$key.source") ?: true
        quiet = store.words("$key.alerts")
    }

    fun forget() {
        key = ""
        start = StartFeed.LAST
        destination = Destination.APP
        attached = true
        quiet = emptySet()
    }

    fun set(feed: StartFeed = start, links: Destination = destination, source: Boolean = attached, reduced: Set<String> = quiet) {
        if (key.isEmpty()) return
        // Only what the reader changed is stored, so a value beside it that can't be read stays as it is.
        store.edit {
            if (feed != start) putString("$key.start", feed.name)
            if (links != destination) putString("$key.links", links.name)
            if (source != attached) putBoolean("$key.source", source)
            if (reduced != quiet) putStringSet("$key.alerts", reduced)
        }
        start = feed
        destination = links
        attached = source
        quiet = reduced
    }
}

internal fun webAddress(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null
}.getOrDefault(false)

/** Opens [address] outside this applet. True once something took it. */
internal fun App.external(address: String): Boolean {
    if (!webAddress(address)) { tell("This link is unavailable"); return false }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE))
        return true
    } catch (_: android.content.ActivityNotFoundException) {
        tell("No browser is available")
    } catch (_: SecurityException) {
        tell("This link could not open")
    }
    return false
}

internal fun App.embedded(address: String, source: Post?) {
    val session = live?.session ?: return
    val attached = source?.takeIf { reading.attached && it.anyone && live?.feeds?.public(it) == true && !it.sensitive }
    val title = attached?.let { "@" + it.author.handle }.orEmpty()
    val detail = attached?.text?.points(100).orEmpty()
    scope.launch {
        try {
            session.openLink(PRIMARY, address, WebsiteSheet(title, detail, color = palette.page.argb(), accent = palette.accent.argb()))
        } catch (_: ClientFailure) {
            tell("Couldn’t open this link here", "Open in browser") { external(address) }
        }
    }
}
