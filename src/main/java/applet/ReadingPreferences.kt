package applet

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import java.net.URI
import kotlinx.coroutines.launch

enum class StartFeed(val label: String, val place: Place?) {
    LAST("Last timeline", null), FOR_YOU("For you", Site.forYou), FOLLOWING("Following", Site.following)
}

enum class Destination(val label: String) {
    APP("In this app"), BROWSER("In browser"), ASK("Ask every time")
}

class ReadingPreferences(context: Context) {
    private val store = context.getSharedPreferences("reading", Context.MODE_PRIVATE)
    private var key = ""
    var start by mutableStateOf(StartFeed.LAST)
        private set
    var destination by mutableStateOf(Destination.APP)
        private set
    var attached by mutableStateOf(true)
        private set
    var remindAlt by mutableStateOf(false)
        private set
    var quiet by mutableStateOf(emptySet<String>())
        private set

    fun open(owner: String) {
        key = ownerKey(owner)
        start = StartFeed.entries.find { it.name == store.getString("$key.start", null) } ?: StartFeed.LAST
        destination = Destination.entries.find { it.name == store.getString("$key.links", null) } ?: Destination.APP
        attached = store.getBoolean("$key.source", true)
        remindAlt = store.getBoolean("$key.alt", false)
        quiet = store.getStringSet("$key.alerts", null).orEmpty().toSet()
    }

    fun forget() {
        key = ""
        start = StartFeed.LAST
        destination = Destination.APP
        attached = true
        remindAlt = false
        quiet = emptySet()
    }

    fun remind(enabled: Boolean) {
        if (key.isEmpty()) return
        remindAlt = enabled
        store.edit().putBoolean("$key.alt", enabled).apply()
    }

    fun set(feed: StartFeed = start, links: Destination = destination, source: Boolean = attached, reduced: Set<String> = quiet) {
        if (key.isEmpty()) return
        start = feed
        destination = links
        attached = source
        quiet = reduced
        store.edit().putString("$key.start", feed.name).putString("$key.links", links.name)
            .putBoolean("$key.source", source).putStringSet("$key.alerts", reduced).apply()
    }
}

@Composable
fun ReadingOptions(app: App) {
    val prefs = app.reading
    SheetTitle("Initial timeline")
    for (feed in StartFeed.entries) Option(feed.label, prefs.start == feed) { prefs.set(feed = feed) }
    SheetTitle("Open outside links")
    for (where in Destination.entries) Option(where.label, prefs.destination == where) { prefs.set(links = where) }
    Switched("Show source post", "Show the author and an excerpt above a link card opened in the app.", prefs.attached) {
        prefs.set(source = it)
    }
}

internal fun webAddress(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null
}.getOrDefault(false)

internal fun App.external(address: String) {
    if (!webAddress(address)) return tell("This link is unavailable")
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (_: android.content.ActivityNotFoundException) {
        tell("No browser is available")
    } catch (_: SecurityException) {
        tell("This link could not open")
    }
}

internal fun App.embedded(address: String, source: Post?) {
    val session = live?.session ?: return
    val attached = source?.takeIf { reading.attached && it.anyone && it.author.open && !it.sensitive }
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
