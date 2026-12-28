package applet

import android.content.Intent
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.MokshaSettings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The settings of the applet itself. They are kept on this phone.

/** Where links open and what Home starts with. */
class ReadingScreen : Screen {
    override val key = "settings:reading"
    override val address = Site.settings
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Timeline and links", scroll) {
        val prefs = app.reading
        Eyebrow("Open links")
        Column(Modifier.selectableGroup()) { for (where in Destination.entries) { Option(where.label, prefs.destination == where) { prefs.set(links = where) }; Divider() } }
        AnimatedVisibility(prefs.destination != Destination.BROWSER, enter = Motion.unfold, exit = Motion.fold) {
            Column { Switched("Keep the post beside the link", "Shows who posted it and how it starts above the page you opened", prefs.attached) { prefs.set(source = it) }; Divider() }
        }
        Eyebrow("Home opens on")
        Column(Modifier.selectableGroup()) { for (feed in StartFeed.entries) { Option(feed.label, prefs.start == feed) { prefs.set(feed = feed) }; Divider() } }
    }
}

/** X decides what is sent. How much of it is shown here is the reader's own choice. */
fun alertSettings() = SitePage("Notifications", "/settings/notifications/filters",
    before = { app, _ ->
        Line("What to alert me about") { app.open(SitePage("What to alert me about", "/settings/push_notifications")) }
        Divider()
        Line("Email from X") { app.open(SitePage("Email from X", "/settings/email_notifications")) }
        Divider()
    },
    after = { app, _ ->
        Eyebrow("Show in full here")
        for ((icon, name) in optionalAlerts) { Switched(name, "", icon !in app.reading.quiet) { app.reduceAlerts(icon, !it) }; Divider() }
    })

/** What saving a post does, and what can be done with everything saved. */
class SavedSettingsScreen : Screen {
    override val key = "settings:saved"
    override val address = Site.settings
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Saved and categories", scroll) {
        val settings = live.bookmarks.preferences
        val library = live.library
        val ready = library.shelf == Shelf.READY
        Switched("Ask for a category every time", "When off, Save is one tap", settings.ask) { settings.update(prompt = it) }
        Divider()
        if (ready) {
            val usual = settings.initial(library).firstOrNull()
            Line("Usual category", value = library.name(usual.orEmpty()) ?: "None") { app.show { UsualSheet(app, library, settings) } }
            Divider()
            Line("Manage categories", value = "${library.folders.size}") { app.open(FoldersScreen()) }
            Divider()
        }
        Switched("Offer to save on X too", "A second button shows after saving. Notes stay on this phone.", settings.offer) { settings.update(website = it) }
        Divider()
        Switched("Look for new X bookmarks", "Checks the first page when Home has loaded. Nothing is copied before you choose.", settings.check) { settings.update(launchCheck = it) }
        Divider()
        Eyebrow("Your library")
        Line("Bring over X bookmarks", glyph = Icons.Download) { app.open(HistoryScreen(onX = true)) }
        Divider()
        if (!ready) return@SettingsBody
        Line("Save a copy as a file", glyph = Icons.Upload) { app.show { ExportSheet(app, live) } }
        Divider()
        Line("Bring in a file", glyph = Icons.File) { app.bringIn(live) }
        Divider()
        val space = kept(app, library.revision).value
        Line("Space used", glyph = Icons.Storage, value = space?.let { Formatter.formatShortFileSize(app.context, it.saved) }.orEmpty(), leads = false, open = null)
        Divider()
        Line("Delete everything saved", glyph = Icons.Trash, tint = colors.danger, leads = false) { app.eraseSaved(live) }
        Divider()
        Label("Uninstalling the applet deletes this library. Save a copy first if you want to keep it.", Modifier.padding(16.dp), 13, colors.quiet, height = 19.5f)
    }
}

@Composable
private fun UsualSheet(app: App, library: Library, settings: SavePreferences) {
    val now = settings.initial(library).firstOrNull()
    SheetTitle("Usual category")
    Option("None", now == null) { settings.update(id = ""); app.hide() }
    for (folder in library.folders) Option(folder.name, now == folder.id) { settings.update(id = folder.id); app.hide() }
    SheetRow("New category", Icons.Plus) { app.show { NewFolderSheet(app, library) { settings.update(id = it.id) } } }
}

fun App.bringIn(live: Live) = ask("Bring in a saved copy?", "Choose a JSON copy you trust. Posts, notes and categories you don’t have yet are added to this phone. Posts you already have stay as they are, and nothing is sent to X.", "Choose file") {
    (context as MainActivity).chooseBackup(live)
}

/** [busy] is another reason to wait, and [done] runs once everything is gone. */
fun App.eraseSaved(live: Live, busy: () -> Boolean = { false }, done: () -> Unit = {}) {
    val library = live.library
    val version = library.revision
    ask("Delete everything saved?", "All ${library.count} saved posts, your notes and your categories for this account are deleted from this phone. This can’t be undone. Bookmarks on X stay.", "Delete everything") {
        scope.launch {
            if (library.restoring || live.bookmarks.busy || live.bookmarks.unfinished.isNotEmpty() || busy()) return@launch tell("Finish pending saves and imports first")
            val error = said { library.erase(version); library.open() }
            if (error.isEmpty()) done()
            tell(error.ifEmpty { "Everything saved was deleted" })
        }
    }
}

/** How much of the phone each part of the applet takes. */
private class Kept(val pictures: Long, val saved: Long, val drafts: Long, val website: Long) { val all get() = pictures + saved + drafts + website }

private val websiteFiles = Regex("webview|gecko|mozilla|chromium", RegexOption.IGNORE_CASE)

private fun File.weight(): Long = walkBottomUp().filter { it.isFile }.sumOf { it.length() }

private fun measure(app: App): Kept {
    val context = app.context
    val own = context.noBackupFilesDir.listFiles().orEmpty()
    val saved = own.filter { it.name.startsWith("service-") }.sumOf { it.weight() }
    val drafts = own.filter { it.name.startsWith("moksha-documents") || it.name == "chat-drafts" }.sumOf { it.weight() }
    val places = listOf(context.dataDir, context.filesDir, context.cacheDir, context.noBackupFilesDir)
    val website = places.flatMap { it.listFiles().orEmpty().toList() }.filter { websiteFiles.containsMatchIn(it.name) }.distinctBy { it.path }.sumOf { it.weight() }
    return Kept(app.images.folders.sumOf { it.weight() }, saved, drafts, website)
}

/** Counted again whenever [change] is another. */
@Composable
private fun kept(app: App, change: Any?): State<Kept?> = produceState<Kept?>(null, change) { value = withContext(Dispatchers.IO) { runCatching { measure(app) }.getOrNull() } }

class StorageScreen : Screen {
    override val key = "settings:storage"
    override val address = Site.settings
    private val scroll = ScrollState(0)
    private var cleared by mutableIntStateOf(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "Storage on this phone", scroll) {
        val kept = kept(app, cleared).value
        fun size(bytes: Long?) = bytes?.let { Formatter.formatShortFileSize(app.context, it) } ?: "…"
        AnimatedContent(size(kept?.all), Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp), { Motion.swap }, label = "size") { Label(it, size = 28, color = colors.strong, weight = FontWeight.Bold) }
        Label("Used by the applet on this phone", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), 13.5, colors.quiet)
        Divider()
        Part("Pictures and video", size(kept?.pictures)) {
            Say("Clear", enabled = kept != null && kept.pictures > 0) { app.scope.launch { app.images.clear(); cleared++; app.tell("Pictures cleared") } }
        }
        Part("Saved posts and notes", size(kept?.saved))
        Part("Drafts", size(kept?.drafts))
        Part("X’s own page data", size(kept?.website))
        Label("Clearing pictures never touches drafts or saved posts.", Modifier.padding(16.dp), 13, colors.quiet)
    }

    @Composable
    private fun Part(label: String, size: String, end: (@Composable () -> Unit)? = null) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(label, size = 15, color = colors.strong, weight = FontWeight.Medium)
                Label(size, size = 12.5, color = colors.quiet, family = Mono)
            }
            end?.invoke()
        }
        Divider()
    }
}

@Suppress("DEPRECATION")
private fun App.version() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

class HelpScreen : Screen {
    override val key = "settings:help"
    override val address = Site.settings
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, "About and help", scroll) {
        val version = remember { app.version() }
        Line("Version", value = version, leads = false, open = null)
        Divider()
        Line("Show the original page", glyph = Icons.Expand, detail = "x.com, with your sign-in", leads = false) { app.reveal(Site.forYou, "Original page") }
        Divider()
        Line("Report a problem with the applet", glyph = Icons.Report) { app.open(ProblemScreen(app.visits.stack.dropLast(1).lastOrNull { !it.key.startsWith("settings") }?.key?.substringBefore(':').orEmpty())) }
        Divider()
        Line("X Help Center", glyph = Icons.Help, out = true) { app.link("https://help.x.com/") }
        Divider()
        Line("Terms, privacy and X’s other pages", glyph = Icons.File, out = true) { app.reveal(Place("/settings/about"), "About X") }
        Divider()
        Eyebrow("More from X")
        Line("Articles", glyph = Icons.Edit, out = true, detail = "Write and find your long articles", leads = false) { app.reveal(Place("/compose/articles"), "Articles") }
        Divider()
        Line("Business", glyph = Icons.Work, out = true, leads = false) { app.reveal(Place("/i/premium-business?referring_page=dash_menu"), "Business") }
        Divider()
        Line("Ads", glyph = Icons.Views, out = true, leads = false) { app.link("https://ads.x.com/?ref=gl-tw-tw-twitter-ads-rweb") }
        Divider()
        Line("Browser, diagnostics and licences", glyph = Icons.Code, detail = "Moksha Settings · ${MokshaSettings.engine(app.context).title}") { MokshaSettings.show(app.context as android.app.Activity) }
        Divider()
    }
}

/** Words about what went wrong. The reader's own choice of app carries them, since the applet has nowhere to send them. */
@Stable
class ProblemScreen(private val seen: String) : Screen {
    override val key = "settings:problem"
    override val address = Site.settings
    override val bare = true
    override val rises = true
    private var words by mutableStateOf("")
    private var screen by mutableStateOf(true)

    override fun back(): Boolean = false

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(app, "Report a problem", close = true)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Field(words, "Leave out passwords and private details.", Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), 2_000, 12, name = "What happened?", tall = true) { words = it }
            Spacer(Modifier.height(10.dp))
            if (seen.isNotEmpty()) Ticked("Include the screen name", screen, detail = seen) { screen = it }
            Label("Your report opens in the app you choose, with the applet and Android versions added.", Modifier.padding(16.dp), 13, colors.quiet)
        }
        Divider()
        Box(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Wide("Send", enabled = words.isNotBlank()) {
                val text = listOfNotNull(words.trim(), "X for Moksha ${app.version()} · Android ${android.os.Build.VERSION.RELEASE}", if (screen && seen.isNotEmpty()) "Screen: $seen" else null).joinToString("\n\n")
                app.context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send the report with"))
            }
        }
    }
}
