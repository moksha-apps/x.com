package applet

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.FileFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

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
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            TopBar(app, "Edit profile", close = true) { SaveButton("Save", saving, changed && placing.isEmpty() && words.name.isNotBlank()) { save(app, live) } }
            if (late && first == null) {
                Failed(app, place) { late = false; app.scope.launch { live.web.again(place) } }
                return@Column
            }
            val ready = first != null && !saving
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                Photos(app, live, profile, ready && placing.isEmpty())
                // Until the form is open, the profile's own words hold the place.
                val shown = if (first != null) words else Texts(self.name, profile?.person?.bio?.text.orEmpty(), profile?.place.orEmpty(), profile?.siteName.orEmpty())
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(18.dp)) {
                    Field(shown.name, "Your name", max = 50, action = ImeAction.Next, name = "Name", count = 50, enabled = ready) { words = words.copy(name = it) }
                    Field(shown.bio, "A few words about you", max = 160, lines = 8, name = "Bio", count = 160, enabled = ready, tall = true) { words = words.copy(bio = it) }
                    Field(shown.place, "Where you are", max = 30, action = ImeAction.Next, name = "Location", enabled = ready) { words = words.copy(place = it) }
                    Field(shown.site, "https://", max = 92, keys = Web, name = "Website", enabled = ready) { words = words.copy(site = it) }
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { app.reveal(place, "Edit profile") }.semantics(mergeDescendants = true) { }) {
                        Label("Birth date", Modifier.padding(bottom = 6.dp), 13, colors.strong, FontWeight.Bold)
                        // Who may see it is for X to say, so nothing is claimed about it here.
                        Row(Modifier.fillMaxWidth().border(1.dp, colors.line, corner(12.dp)).heightIn(min = 46.dp).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label(profile?.born.orEmpty().ifEmpty { "Not on your profile" }, Modifier.weight(1f), 15.5, colors.text)
                            Icon(Icons.Right, colors.quiet, size = 18.dp)
                        }
                        Label("Changing it opens x.com.", Modifier.padding(top = 6.dp), 13, colors.quiet)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Line("Work", detail = "Changing it opens x.com.", out = true) { app.reveal(place, "Edit profile") }
                Spacer(Modifier.height(24.dp))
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
    private fun Photos(app: App, live: Live, profile: Profile?, enabled: Boolean) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val before = profile?.banner.orEmpty()
        Box(Modifier.fillMaxWidth().height(118.dp).background(colors.bones)) {
            val chosen = banner
            if (chosen != null) New(chosen) else if (!cleared && before.isNotEmpty()) Picture(before, width, Modifier.fillMaxSize(), back = colors.bones)
            Box(Modifier.align(Alignment.BottomEnd).padding(12.dp).background(colors.page, corner(22.dp))) {
                PhotoButton(if (banner == null && (cleared || before.isEmpty())) "Add header" else "Change header", placing == "banner", enabled) {
                    if (banner == null && (cleared || before.isEmpty())) choose(app, live, "banner")
                    else app.show {
                        SheetRow("Choose a photo", Icons.Photo) { app.hide(); choose(app, live, "banner") }
                        SheetRow("Remove header photo", Icons.Trash, colors.danger) { app.hide(); banner = null; cleared = true }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val chosen = avatar
            Box(Modifier.size(68.dp).clip(CircleShape)) { if (chosen != null) New(chosen) else Avatar(profile?.person?.author?.avatar ?: self.avatar, 68.dp, before = 76.dp) }
            PhotoButton("Change photo", placing == "avatar", enabled) { choose(app, live, "avatar") }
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

private val Web = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)

/** The one button of a page with a form. While [busy] it stays as wide, and can't be pressed twice. */
@Composable
internal fun SaveButton(word: String, busy: Boolean, enabled: Boolean, action: () -> Unit) = Box(Modifier.padding(end = 8.dp), Alignment.Center) {
    Pill(word, Modifier.graphicsLayer { alpha = if (busy) 0f else 1f }.then(if (busy) Modifier.clearAndSetSemantics { } else Modifier), enabled = enabled && !busy, height = 44.dp, action = action)
    if (busy) Ring(size = 22.dp)
}

/** Asks for another picture, and turns while that one is on its way. */
@Composable
internal fun PhotoButton(word: String, busy: Boolean, enabled: Boolean, action: () -> Unit) = Box(contentAlignment = Alignment.Center) {
    Pill(word, Modifier.graphicsLayer { alpha = if (busy) 0f else 1f }, quiet = true, enabled = enabled && !busy, height = 44.dp, glyph = Icons.Camera, action = action)
    if (busy) Ring(size = 22.dp)
}

/** The photo that was just chosen, or a sign for it. */
@Composable
internal fun New(chosen: Chosen) {
    if (chosen.picture != null) Image(chosen.picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else Box(Modifier.fillMaxSize().background(colors.field), Alignment.Center) { Icon(Icons.Photo, colors.accent, size = 28.dp) }
}
