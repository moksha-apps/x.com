package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

// The settings, in the order X's own app has them. What is not drawn here opens X's own page for it.

/** One row. It opens the pages [inside] it, a native screen, or else X at [path]. [about] is what else a search finds it by. */
private class Setting(val label: String, val path: String = "", val glyph: Glyph? = null, val about: String = "", val note: String = "", val inside: List<Setting> = emptyList(), val open: ((App) -> Unit)? = null)

private val muting = listOf(
    Setting("Blocked accounts", about = "unblock") { it.open(PeopleSetting(true)) },
    Setting("Muted accounts", about = "unmute") { it.open(PeopleSetting(false)) },
    Setting("Muted words", about = "mute word phrase hashtag filter") { it.open(MutedWordsScreen()) },
    Setting("Muted notifications", "/settings/notifications/advanced_filters", about = "people you don’t follow new account default photo"),
)

private val tree = listOf(
    Setting("Switch or add an account", glyph = Icons.PersonAdd, about = "sign in reconnect reorder accounts") { it.open(AccountsScreen()) },
    Setting("Account", glyph = Icons.Person, inside = listOf(
        Setting("Account information", "/settings/your_x_data/account", about = "username phone email country automation verified", note = "See your username, phone number and email address."),
        Setting("Change your password", "/settings/password", note = "Change it at any time."),
        Setting("Download an archive of your data", "/settings/download_your_data", note = "See what information is stored for your account."),
        Setting("Deactivate your account", "/settings/deactivate", about = "delete", note = "Find out how to deactivate it."),
        Setting("Log out", "/logout", about = "sign out"),
    )),
    Setting("Security and access", "/settings/security_and_account_access", Icons.Lock, "two-factor authentication 2fa passkey apps sessions devices connected accounts delegate login"),
    Setting("Privacy and safety", glyph = Icons.Shield, inside = listOf(
        Setting("Audience and tagging", "/settings/audience_and_tagging", about = "protect your posts private photo tagging", note = "Who can see your posts and tag you."),
        Setting("Your posts", "/settings/your_tweets", about = "sensitive media location", note = "What goes with the posts you write."),
        Setting("Content you see", "/settings/content_you_see", about = "sensitive media topics interests", note = "What X shows you."),
        Setting("Mute and block", note = "Accounts, words and notifications you muted or blocked.", inside = muting),
        Setting("Discoverability and contacts", "/settings/contacts", about = "find by email phone sync", note = "How people find you, and the contacts you imported."),
        Setting("About your account", "/settings/about_your_account", about = "country location based in", note = "What others see about where you are."),
        Setting("Data sharing and personalization", "/settings/account/personalization", about = "ads preferences grok training location partners", note = "Ads, partners and what X learns about you."),
    )),
    Setting("Notifications", "/settings/notifications", Icons.Bell, "push email filters quality"),
    Setting("Premium", "/i/premium_sign_up?referring_page=settings", Icons.SealLine, "subscription"),
    Setting("Chat", "/settings/direct_messages", Icons.Chat, "direct messages requests calls read receipts"),
    Setting("Explore", "/settings/explore", Icons.Search, "trends location"),
    Setting("Spaces", "/settings/spaces", Icons.Spaces, "live audio"),
    Setting("Sports", "/settings/sports", Icons.Flag, "teams leagues"),
    Setting("Accessibility", glyph = Icons.Reach, about = "font text size reduce motion animation video autoplay alt image description reminders debug diagnostics reports") { it.open(AccessibilityScreen()) },
    Setting("Timeline and links", glyph = Icons.Globe, about = "initial home following for you browser destination source attached post") { app ->
        app.show { ReadingOptions(app) }
    },
    Setting("Save preferences", glyph = Icons.Bookmark, about = "saved posts folder category bookmarks prompt notes") { app ->
        app.live?.let { live -> app.show { SaveOptions(app, live) } }
    },
    Setting("Moksha Settings", glyph = Icons.Settings, about = "browser webview geckoview debug diagnostics recording") { computer.nirvana.moksha.runtime.MokshaSettings.show(it.context) },
    Setting("Appearance", glyph = Icons.Edit, about = "theme dark light mode black white moksha color display") { it.open(AppearanceScreen()) },
    Setting("Bookmark folders", glyph = Icons.Folder, about = "history order color rename delete notes") { it.open(FoldersScreen()) },
    Setting("Languages", "/settings/languages", Icons.Globe, "translate content"),
    Setting("Data usage", "/settings/data", Icons.Views, "data saver"),
    Setting("About this app", glyph = Icons.Info, about = "version report problem help original page support") { app ->
        app.show {
            @Suppress("DEPRECATION")
            val version = app.context.packageManager.getPackageInfo(app.context.packageName, 0).versionName.orEmpty()
            SheetTitle("X · $version")
            SheetRow("Open X", Icons.Globe) { app.hide(); app.reveal(Site.forYou, "X") }
            SheetRow("Help Center", Icons.Help) { app.hide(); app.link("https://help.x.com/") }
            SheetRow("Diagnostics and problem reports", Icons.Settings) {
                app.hide()
                computer.nirvana.moksha.runtime.MokshaSettings.show(app.context)
            }
        }
    },
    Setting("Additional resources", "/settings/about", Icons.Info, "terms privacy policy help cookies ads info"),
)

/** Every row with the names of the rows it is under. */
private val every: List<Pair<Setting, String>> = buildList {
    fun add(rows: List<Setting>, under: String) { for (row in rows) { add(row to under); add(row.inside, if (under.isEmpty()) row.label else "$under › ${row.label}") } }
    add(tree, "")
}

/** Rows with every word of [words] in them. Those that have them in the name come first. */
private fun find(words: String): List<Pair<Setting, String>> {
    val asked = words.lowercase().split(' ').filter { it.isNotEmpty() }
    return every.filter { (row, _) -> "${row.label} ${row.about} ${row.note}".lowercase().let { text -> asked.all { it in text } } }
        .sortedBy { (row, _) -> if (asked.all { it in row.label.lowercase() }) 0 else 1 }
}

private fun App.open(row: Setting) {
    val run = row.open
    when { run != null -> run(this); row.inside.isNotEmpty() -> open(SettingsPage(row.label, row.inside)); else -> reveal(Place(row.path), row.label) }
}

@Stable
class SettingsScreen : Screen {
    override val key = "settings"
    override val address = Site.settings
    private var words by mutableStateOf("")
    private val scroll = LazyListState()

    override fun back(): Boolean = words.isNotEmpty().also { words = "" }
    override suspend fun top(app: App) = scroll.animateScrollToItem(0)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val focus = LocalFocusManager.current
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { app.back() }
            BasicTextField(words, { words = it.take(60) }, Modifier.weight(1f).semantics { contentDescription = "Search settings" }, textStyle = style(16, colors.text), singleLine = true,
                cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { focus.clearFocus() }) { inner ->
                Row(Modifier.padding(start = 4.dp).background(colors.field, CircleShape).heightIn(min = 40.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Search, colors.quiet, size = 18.dp)
                    Box(Modifier.padding(horizontal = 10.dp).weight(1f)) {
                        if (words.isEmpty()) Label("Search settings", size = 16, color = colors.quiet, lines = 1)
                        inner()
                    }
                    if (words.isNotEmpty()) Tap(Icons.Close, "Clear", Modifier.size(40.dp), colors.quiet, 18.dp) { words = "" }
                }
            }
        }
        val bottom = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight)
        if (words.isBlank()) LazyColumn(Modifier.fillMaxSize(), scroll, bottom) {
            items(tree, { it.label }) { row -> SettingRow(row.label, row.glyph, value = when (row.label) {
                "Account" -> "@" + live.account.self?.handle.orEmpty()
                "Timeline and links" -> app.reading.start.label
                "Appearance" -> app.appearance.look.label
                "Moksha Settings" -> computer.nirvana.moksha.runtime.MokshaSettings.engine(app.context).title
                else -> ""
            }) { app.open(row) } }
        } else {
            val found = remember(words) { find(words) }
            if (found.isEmpty()) Blank("No results for “${words.trim()}”", "Try another word.")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = bottom) {
                items(found, { it.second + it.first.label }) { (row, under) -> SettingRow(row.label, detail = under) { focus.clearFocus(); app.open(row) } }
            }
        }
    }
}

/** The rows inside another row. */
private class SettingsPage(private val title: String, private val rows: List<Setting>) : Screen {
    override val key = "settings:$title"
    override val address = Site.settings
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = SettingsBody(app, title, scroll) {
        for (row in rows) SettingRow(row.label, detail = row.note, tint = if (row.path == "/logout") colors.danger else colors.strong) { app.open(row) }
    }
}

/** A page of settings: its name, and what is on it. */
@Composable
fun SettingsBody(app: App, title: String, scroll: ScrollState, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, title)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = BarHeight).navigationBarsPadding(), content = content)
    }

@Composable
fun SettingRow(label: String, glyph: Glyph? = null, value: String = "", detail: String = "", tint: Color = colors.strong, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = open).padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) Icon(glyph, colors.quiet, Modifier.padding(end = 28.dp), 20.dp)
        Column(Modifier.weight(1f)) {
            Label(label, size = 16, color = tint, weight = FontWeight.SemiBold)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 1.dp), 14, colors.quiet)
        }
        if (value.isNotEmpty()) Label(value, Modifier.padding(start = 12.dp).widthIn(max = 160.dp), 15, colors.quiet, lines = 1)
        Icon(Icons.Right, colors.quiet, Modifier.padding(start = 8.dp), 18.dp)
    }
