package applet

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.FileFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private val Header = 148.dp

/** The words of a profile that can be changed here. */
private data class Texts(val name: String = "", val bio: String = "", val place: String = "", val site: String = "")

/** A photo that X's form holds. Moksha can't show one over 4 MB beforehand, though X takes it. */
internal class Chosen(val picture: ImageBitmap?)

/** A save that X confirmed. */
private class Change(val id: String, val before: Texts, val after: Texts) {
    private val since = SystemClock.elapsedRealtime()
    val fresh get() = SystemClock.elapsedRealtime() - since < 60_000

    fun over(said: Texts): Texts {
        fun word(of: Texts.() -> String) = if (said.of() == before.of()) after.of() else said.of()
        return Texts(word { name }, word { bio }, word { place }, word { site })
    }
}

/**
 * The saves of the last minute. X's servers can answer with an old profile for a moment. Its form then opens with a word
 * that was just replaced, and the next save would bring that word back.
 */
private val changes = ArrayList<Change>()

/**
 * The reader's own profile, to be changed. X's own form stays open on the hidden website. It takes a chosen photo at
 * once and gets the words when the reader is done. Nothing at X has changed until then.
 */
@Stable
class EditProfileScreen(private val self: Self) : Screen {
    override val key = "edit"
    override val place = Place("/settings/profile")
    override val bare = true
    override val rises = true

    /** What X's form says. Null until it is open. */
    private var first by mutableStateOf<Texts?>(null)
    private var words by mutableStateOf(Texts())
    /** When the form that was read last had opened. The screen can be drawn afresh over the same form. */
    private var since = 0L
    private var avatar by mutableStateOf<Chosen?>(null)
    private var banner by mutableStateOf<Chosen?>(null)
    /** The reader took the banner away, the one X has or one just chosen. X's form can hold either. */
    private var cleared by mutableStateOf(false)
    /** X has a banner to take away. Without one X's form answers nothing when only this changed. */
    private var had by mutableStateOf(false)
    /** "avatar" or "banner" while that photo is on its way into the form. */
    private var placing by mutableStateOf("")
    private var saving by mutableStateOf(false)
    private var leaving by mutableStateOf(false)
    private val changed get() = first != null && (words != first || avatar != null || banner != null || cleared && had)

    override fun back(): Boolean {
        leaving = changed && !saving
        return changed || saving
    }

    override fun close(live: Live) = live.feeds.drop(key)

    @Composable
    override fun Draw(app: App, live: Live) {
        val form = remember(live) { live.feeds.info(key) }
        val known = remember(live) { live.feeds.info("profile:${self.handle.lowercase()}") }
        val profile = remember(known.value) { known.value?.let(::Profile) }
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(first == null, late) { if (first == null && !late) { delay(15_000); late = true } }
        LaunchedEffect(form.value) { form.value?.takeIf { it.optBoolean("open") }?.let { read(app, it) } }
        // The keyboard would cover the question and the result.
        val focus = LocalFocusManager.current
        LaunchedEffect(leaving, saving) { if (leaving || saving) focus.clearFocus() }
        LaunchedEffect(leaving) {
            if (!leaving) return@LaunchedEffect
            leaving = false
            app.ask("Discard changes?", "Your profile will stay as it was.", "Discard") { leave(app) }
        }
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Word("Cancel", true) { app.back() }
                Label("Edit profile", Modifier.weight(1f).semantics { heading() }, 17, colors.strong, FontWeight.Bold, 1, TextAlign.Center)
                if (saving) Box(Modifier.width(72.dp), Alignment.Center) { Ring(size = 22.dp) }
                else Word("Done", changed && placing.isEmpty() && words.name.isNotBlank()) { save(app, live) }
            }
            if (late && first == null) {
                Blank("Something went wrong", "X did not open its form.", action = "Try again") { late = false; app.scope.launch { live.web.again(place) } }
                return@Column
            }
            val ready = first != null && !saving
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                Photos(app, live, profile, ready && placing.isEmpty())
                Divider()
                // Until the form is open, the profile's own words hold the place.
                val shown = if (first != null) words else Texts(self.name, profile?.person?.bio?.text.orEmpty(), profile?.place.orEmpty(), profile?.siteName.orEmpty())
                Line("Name", shown.name, "Add your name", 50, ready) { words = words.copy(name = it) }
                Line("Bio", shown.bio, "Add a bio to your profile", 160, ready, lines = 8) { words = words.copy(bio = it) }
                Line("Location", shown.place, "Add your location", 30, ready) { words = words.copy(place = it) }
                Line("Website", shown.site, "Add your website", 92, ready, address = true) { words = words.copy(site = it) }
                Elsewhere("Birth date", profile?.born.orEmpty().ifEmpty { "Change on X" }) { app.reveal(place, "Edit profile") }
                Elsewhere("Work", "Change on X") { app.reveal(place, "Edit profile") }
            }
        }
    }

    /** X's form opened. When it opened anew, the reader's words stay, and photos have to be chosen again. */
    private fun read(app: App, form: JSONObject) {
        if (form.optLong("since") == since) return
        since = form.optLong("since")
        val drawn = Texts(form.optString("name"), form.optString("bio"), form.optString("place"), form.optString("site"))
        changes.removeAll { !it.fresh || it.id != self.id }
        val said = changes.fold(drawn) { said, change -> change.over(said) }
        if (first == null || words == first) words = said
        first = said
        had = form.optString("banner").isNotEmpty()
        if (avatar != null || banner != null) app.tell("X opened its form again. Choose your photo once more.")
        avatar = null
        banner = null
    }

    private fun leave(app: App) {
        first = null
        app.back()
    }

    @Composable
    private fun Photos(app: App, live: Live, profile: Profile?, enabled: Boolean) = Box(Modifier.fillMaxWidth().height(Header + 44.dp)) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val before = profile?.banner.orEmpty()
        Box(Modifier.fillMaxWidth().height(Header).background(colors.line).clickable(enabled = enabled, role = Role.Button) {
            if (banner == null && (cleared || before.isEmpty())) choose(app, live, "banner")
            else app.show {
                SheetRow("Choose a photo", Icons.Photo) { app.hide(); choose(app, live, "banner") }
                SheetRow("Remove header photo", Icons.Trash, colors.danger) { app.hide(); banner = null; cleared = true }
            }
        }.semantics { contentDescription = "Change header photo" }, Alignment.Center) {
            val chosen = banner
            if (chosen != null) New(chosen)
            else if (!cleared && before.isNotEmpty()) Picture(before, width, Modifier.fillMaxSize(), back = colors.line)
            if (chosen == null || chosen.picture != null || placing == "banner") Camera(placing == "banner", Modifier.fillMaxSize())
        }
        Box(Modifier.align(Alignment.BottomStart).padding(start = 12.dp).size(76.dp).clip(CircleShape).background(colors.page).padding(4.dp).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button) { choose(app, live, "avatar") }.semantics { contentDescription = "Change profile photo" }) {
            val chosen = avatar
            if (chosen != null) New(chosen)
            else Avatar(profile?.person?.author?.avatar ?: self.avatar, 68.dp, before = 80.dp)
            if (chosen == null || chosen.picture != null || placing == "avatar") Camera(placing == "avatar", Modifier.fillMaxSize())
        }
    }

    /** X's form must be open before the photo is chosen, because the photo is only lent to the page that is open then. */
    private fun choose(app: App, live: Live, kind: String) {
        app.scope.launch {
            val file = try { live.session.pickFiles(listOf("image/jpeg", "image/png", "image/webp")).firstOrNull() } catch (_: FileFailure) { app.tell("Couldn’t open your photos"); null } ?: return@launch
            placing = kind
            val picture = try { live.session.preview(file, 1024, 1024).asImageBitmap() } catch (_: ClientFailure) { null } catch (_: FileFailure) { null }
            val taken = try { live.web.at(place) { live.actions.place(kind, file.handle) } == true } catch (_: ClientFailure) { false }
            placing = ""
            runCatching { live.session.release(file) }
            when {
                !taken -> app.tell("X didn’t take this photo")
                kind == "avatar" -> avatar = Chosen(picture)
                else -> { banner = Chosen(picture); cleared = false }
            }
        }
    }

    private fun save(app: App, live: Live) {
        words = Texts(words.name.trim(), words.bio.trim(), words.place.trim(), words.site.trim())
        if (words.site.isNotEmpty() && !Address.matches(words.site)) return app.tell("That website address doesn’t look right")
        saving = true
        app.scope.launch {
            val args = JSONObject().put("id", self.id).put("name", words.name).put("bio", words.bio).put("place", words.place).put("site", words.site)
                .put("avatar", avatar != null).put("banner", if (banner != null) "new" else if (cleared) "none" else "keep")
            val mine = Site.profile(self.handle, list = "posts")
            when (live.actions.saveProfile(self.id, args, place)) {
                Outcome.DONE -> {
                    first?.let { changes += Change(self.id, it, words) }
                    // X keeps showing the old profile until it is loaded again.
                    val known = live.feeds.info("profile:${self.handle.lowercase()}")
                    val before = known.value
                    live.web.again(mine)
                    withTimeoutOrNull(6_000) { while (known.value === before) delay(50) }
                    saving = false
                    leave(app)
                }
                Outcome.UNSURE -> {
                    // The form opened anew says what X has now, and Done is offered only for what still differs.
                    live.web.again(place)
                    saving = false
                    app.tell("Not confirmed by X", "Check on X") { app.reveal(mine, "@${self.handle}") }
                }
                else -> { saving = false; app.tell("Couldn’t save your profile") }
            }
        }
    }
}

private val Address = Regex("(https?://)?[^\\s/.]+(\\.[^\\s/.]+)+(/\\S*)?", RegexOption.IGNORE_CASE)

/** Puts a chosen photo into X's form. True once the form shows it. */
private suspend fun Actions.place(kind: String, file: String): Boolean {
    val before = revision("placePhoto", "photo $kind")
    view("placePhoto", "photo $kind", JSONObject().put("kind", kind).put("file", file))
    val now = revision("placePhoto", "photo $kind").toIntOrNull() ?: 0
    return now > (before.toIntOrNull() ?: 0)
}

/** X leaves its form with its answer, so the page is asked whether that answer took the changes before they count as unsure. */
private suspend fun Actions.saveProfile(id: String, args: JSONObject, place: Place): Outcome {
    val before = revision("placePhoto", "saves own")
    val result = write("saveProfile", "edit $id", args, place)
    if (result != Outcome.UNSURE) return result
    val now = revision("placePhoto", "saves own").toIntOrNull() ?: 0
    return if (now > (before.toIntOrNull() ?: 0)) Outcome.DONE else Outcome.UNSURE
}

@Composable
internal fun Word(text: String, enabled: Boolean, action: () -> Unit) =
    Box(Modifier.widthIn(min = 72.dp).heightIn(min = 48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 12.dp), Alignment.Center) {
        Label(text, size = 16, color = if (enabled) colors.strong else colors.quiet, weight = if (text == "Done") FontWeight.Bold else FontWeight.Normal, lines = 1)
    }

/** The photo that was just chosen, or a sign for it. */
@Composable
internal fun New(chosen: Chosen) {
    if (chosen.picture != null) Image(chosen.picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else Box(Modifier.fillMaxSize().background(colors.field), Alignment.Center) { Icon(Icons.Photo, colors.accent, size = 28.dp) }
}

/** The camera over a picture that can be changed, or a ring while a new one is on its way. */
@Composable
internal fun Camera(busy: Boolean, modifier: Modifier) = Box(modifier.background(Color.Black.copy(alpha = .35f)), Alignment.Center) {
    if (busy) Ring() else Icon(Icons.CameraPlus, Color.White, size = 28.dp)
}

/** A name with the words behind it, which can be typed over. */
@Composable
internal fun Line(name: String, value: String, hint: String, max: Int, enabled: Boolean, lines: Int = 1, address: Boolean = false, change: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (lines > 1) 92.dp else 50.dp).padding(horizontal = 12.dp, vertical = 14.dp)) {
        Label(name, Modifier.width(96.dp).clearAndSetSemantics { }, 15, colors.strong, FontWeight.Bold)
        BasicTextField(value, { change(it.points(max)) }, Modifier.weight(1f).semantics { contentDescription = name }, enabled = enabled, textStyle = style(15, colors.link),
            singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(if (address) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, autoCorrectEnabled = !address,
                keyboardType = if (address) KeyboardType.Uri else KeyboardType.Text, imeAction = if (lines == 1) ImeAction.Next else ImeAction.Default)) { inner ->
            if (value.isEmpty()) Label(hint, size = 15, color = colors.quiet)
            inner()
        }
    }
    Divider()
}

/** What only X itself can change. */
@Composable
private fun Elsewhere(name: String, value: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 14.dp)) {
        Label(name, Modifier.width(96.dp), 15, colors.strong, FontWeight.Bold)
        Label(value, Modifier.weight(1f), 15, colors.link)
    }
    Divider()
}
