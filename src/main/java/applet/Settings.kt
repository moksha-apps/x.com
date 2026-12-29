package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// The settings. What protects the account or belongs to X alone opens X's own page, and its row says so.

/** One row. [run] opens it here, else X opens at [path]. [about] is what else a search finds it by, and [head] starts a new part of the page. */
private class Setting(val label: String, val glyph: Glyph? = null, val path: String = "", val about: String = "", val detail: String = "", val head: String = "", val inside: Inside? = null,
                      val value: (App, Live) -> String = { _, _ -> "" }, val run: ((App) -> Unit)? = null)

/** The rows of a page inside another one. */
private class Inside(val title: String, val note: String, val rows: List<Setting>)

private fun page(label: String, vararg parts: String, glyph: Glyph? = null, about: String = "", head: String = "", note: String = "", value: (App, Live) -> String = { _, _ -> "" }) =
    Setting(label, glyph, about = about, head = head, value = value) { it.open(SitePage(label, *parts, note = note)) }

private fun choice(live: Live, path: String): String {
    val rows = live.feeds.info("choices:$path").value?.optJSONArray("rows").items { it }
    return rows.find { it.optBoolean("radio") && it.optBoolean("on") }?.optString("label").orEmpty()
}

private fun protected(live: Live): String {
    val rows = live.feeds.info("choices:/settings/audience_and_tagging").value?.optJSONArray("rows").items { it }
    val row = rows.find { it.optString("label").startsWith("Protect your posts") } ?: return ""
    return if (row.optBoolean("on")) "People you approve" else "Everyone"
}

/** What X does with sensitive pictures, once its page has said so. */
private fun warned(live: Live): String {
    val rows = live.feeds.info("choices:/settings/content_you_see").value?.optJSONArray("rows").items { it }
    val row = rows.find { it.optString("label").startsWith("Display media that may contain", true) } ?: return ""
    return if (row.optBoolean("on")) "Show" else "Warn me"
}

private val account = Inside("Your account", "", listOf(
    Setting("Username", path = "/settings/screen_name", about = "handle change name", value = { _, live -> "@" + live.account.self?.handle.orEmpty() }),
    Setting("Phone", path = "/settings/phone", about = "number"),
    Setting("Email", path = "/settings/email", about = "address"),
    Setting("Country", path = "/settings/country", about = "region location"),
    page("Label this account", "/settings/account/automation", about = "automated bot parody commentary fan", note = "A label tells people what kind of account this is."),
    Setting("Change password", Icons.Key, "/settings/password"),
    Setting("Download your X data", Icons.Download, "/settings/download_your_data", "archive"),
    Setting("Deactivate account", Icons.PersonOff, "/settings/deactivate", "delete close"),
    Setting(SIGN_OUT, Icons.SignOut, about = "log out") { it.signOut() },
))

private const val SIGN_OUT = "Sign out on this phone"

private val security = Inside("Security and access", "These protect your account, so they open on x.com.", listOf(
    Setting("Two-step sign-in", path = "/settings/account/login_verification", about = "two-factor 2fa passkey security key"),
    Setting("Extra password check", path = "/settings/security", about = "password reset protect verification"),
    Setting("Apps and sessions", path = "/settings/apps_and_sessions", about = "devices login history"),
    Setting("Connected accounts", path = "/settings/connected_accounts", about = "google apple"),
    Setting("Shared access", path = "/settings/delegate", about = "delegate post for you team"),
    Setting("Everything about security", path = "/settings/security_and_account_access", about = "id verification parental controls"),
))

private val privacy = Inside("Privacy and safety", "", listOf(
    page("Who sees your posts", "/settings/audience_and_tagging", head = "What you share", about = "protect private audience videos", value = { _, live -> protected(live) }),
    page("Photo tagging", "/settings/tagging", about = "tag", value = { _, live -> choice(live, "/settings/tagging").let { if (it.startsWith("Anyone")) "Anyone" else if (it.isEmpty()) "" else "People you follow" } }),
    page("Your posts", "/settings/your_tweets", about = "sensitive media location"),
    Setting("Sensitive media", head = "What you see", about = "what x shows you topics interests explore warn", value = { _, live -> warned(live) }) { it.open(SitePage("What X shows you", "/settings/content_you_see")) },
    Setting("Muted accounts", about = "unmute", value = { _, live -> live.feeds.size(Site.muted.list) }) { it.open(PeopleSetting(false)) },
    Setting("Muted words", about = "mute word phrase hashtag filter", value = { _, live -> live.feeds.size("words") }) { it.open(MutedWordsScreen()) },
    Setting("Blocked accounts", about = "unblock", value = { _, live -> live.feeds.size(Site.blocked.list) }) { it.open(PeopleSetting(true)) },
    page("Being found and contacts", "/settings/contacts", head = "Finding you", about = "email phone sync address book discoverability"),
    page("About your account", "/settings/about_your_account", about = "country location based in region proxy vpn"),
    page("Ads, partners and Grok", "/settings/ads_preferences", "/settings/data_sharing_with_business_partners", "/settings/location_information", "/settings/grok_settings", "/settings/account/personalization",
        head = "Your data", about = "personalization training location sharing history"),
    Setting("Your X data", path = "/settings/your_x_data/account", about = "archive information"),
))

private fun inside(page: Inside, glyph: Glyph, about: String = "") = Setting(page.title, glyph, about = about, inside = page) { it.open(SettingsPage(page)) }

private val tree = listOf(
    inside(account, Icons.Person, "account information"),
    inside(security, Icons.Shield, "login"),
    inside(privacy, Icons.Lock, "mute block"),
    Setting("Notifications", Icons.Bell, about = "alerts push email filter quality") { it.open(alertSettings()) },
    Setting("Premium", Icons.Premium, "/i/premium_sign_up?referring_page=settings", "subscription"),
    Setting("Timeline and links", Icons.Lists, about = "home opens on following for you browser link post beside") { it.open(ReadingScreen()) },
    Setting("Chat", Icons.Chat, about = "direct messages requests calls read receipts relay") { it.open(chatSettings()) },
    page("Explore", "/settings/explore", "/settings/sports", glyph = Icons.Search, about = "trends location places sport teams"),
    page("Spaces", "/settings/spaces", glyph = Icons.Mic, about = "live audio listening"),
    Setting("Accessibility and display", Icons.Reach, about = "text size font theme dark light mode color reduce motion animation video autoplay contrast data saver") { it.open(AccessibilityScreen()) },
    page("Languages", "/settings/languages", glyph = Icons.Globe, about = "translate translations read"),
    Setting("Saved settings", Icons.Bookmark, head = "This applet", about = "saved categories category folder library bookmarks import export backup copy notes delete") { it.open(SavedSettingsScreen()) },
    Setting("Storage on this phone", Icons.Storage, about = "cache clear pictures space drafts") { it.open(StorageScreen()) },
    Setting("About and help", Icons.Info, about = "version report problem original page licences terms privacy moksha browser diagnostics") { it.open(HelpScreen()) },
)

/** Every row with the name of the page it is on. */
private val every: List<Pair<Setting, String>> = tree.flatMap { row -> listOf(row to "Settings") + row.inside?.rows.orEmpty().map { it to row.label } }

/** Rows with every word of [words] in them. Those that have them in the name come first. */
private fun find(words: String): List<Pair<Setting, String>> {
    val asked = words.lowercase().split(' ').filter { it.isNotEmpty() }
    return every.filter { (row, _) -> "${row.label} ${row.about}".lowercase().let { text -> asked.all { it in text } } }
        .sortedBy { (row, _) -> if (asked.all { it in row.label.lowercase() }) 0 else 1 }
}

private fun App.open(row: Setting) { row.run?.invoke(this) ?: reveal(Place(row.path), row.label) }

@Stable
class SettingsScreen : Screen {
    override val key = "settings"
    override val address = Site.settings
    private var searching by mutableStateOf(false)
    private var words by mutableStateOf("")
    private val scroll = ScrollState(0)

    override fun back(): Boolean = searching.also { searching = false }
    override suspend fun top(app: App) = scroll.glide()

    @Composable
    override fun Draw(app: App, live: Live) = AnimatedContent(searching, transitionSpec = { Motion.swap }, label = "settings search") { search ->
        if (search) Search(app) else SettingsBody(app, "Settings", scroll) {
            SearchBox(true, "Search settings", Modifier.padding(16.dp).clip(corner(22.dp)).clickable(role = Role.Button) { words = ""; searching = true }.semantics { contentDescription = "Search settings" }) {}
            val self = live.account.self
            if (self != null) {
                Divider()
                Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClickLabel = "Manage accounts", role = Role.Button) { app.open(AccountsScreen()) }.padding(horizontal = 16.dp, vertical = 12.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Avatar(self.avatar, 44.dp)
                    Column(Modifier.weight(1f)) {
                        Label(self.name, size = 15.5, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                        Label("@${self.handle}", size = 13.5, color = colors.quiet, lines = 1)
                    }
                    Icon(Icons.Right, colors.quiet, size = 18.dp)
                }
                Divider()
            }
            if (live.actions.unsure.isNotEmpty() || live.actions.damaged > 0 || live.actions.unread) {
                Line("Not confirmed by X", glyph = Icons.Warning, value = "${live.actions.unsure.count { !it.away } + live.actions.damaged}".takeIf { it != "0" }.orEmpty()) { app.open(UnconfirmedScreen()) }
                Divider()
            }
            for (row in tree) {
                if (row.head.isNotEmpty()) Eyebrow(row.head)
                Line(row.label, glyph = row.glyph, leads = false, out = row.run == null) { app.open(row) }
                Divider()
            }
        }
    }

    @Composable
    private fun Search(app: App) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val focus = LocalFocusManager.current
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Row(Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(start = 4.dp, end = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { focus.clearFocus(); app.back() }
            SearchField(words, "Search settings", Modifier.weight(1f).focusRequester(first), 60) { words = it }
        }
        val found = remember(words) { if (words.isBlank()) emptyList() else find(words) }
        if (words.isNotBlank() && found.isEmpty()) Blank("Nothing called “${words.trim()}”", "Try another word.")
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight)) {
            items(found, { it.second + it.first.label }, { "setting" }) { (row, under) ->
                Column(settling()) { Line(row.label, detail = under, out = row.run == null) { focus.clearFocus(); app.open(row) }; Divider() }
            }
        }
    }
}

/** The rows inside another row. */
private class SettingsPage(private val inside: Inside) : Screen {
    override val key = "settings:${inside.title}"
    override val address = Site.settings
    private val scroll = ScrollState(0)
    override suspend fun top(app: App) = scroll.glide()

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, inside.title, scroll) {
        if (inside.note.isNotEmpty()) Label(inside.note, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), 14, colors.quiet, height = 21f)
        for (row in inside.rows) {
            if (row.head.isNotEmpty()) Eyebrow(row.head)
            val value = row.value(app, live)
            // A glyph marks what is done rather than looked at, and there the words say where it leads.
            Line(row.label, detail = if (row.glyph != null && row.run == null) "Opens x.com" else "", value = value, glyph = row.glyph,
                tint = if (row.label == SIGN_OUT) colors.danger else colors.strong, leads = row.label != SIGN_OUT, out = row.run == null) { app.open(row) }
            Divider()
        }
    }
}

/** A page of settings: its name, and what is on it. */
@Composable
fun SettingsBody(app: App, title: String, scroll: ScrollState, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, title)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = NavHeight).navigationBarsPadding(), content = content)
    }
