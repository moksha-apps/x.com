package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.FileFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

private data class Terms(val name: String = "", val text: String = "", val hidden: Boolean = false)

/** Makes a List, or changes [about]. X's own form stays open on the hidden website, and nothing changes before it is saved. */
@Stable
class ListForm(private val about: Roster?) : Screen {
    private val form = about?.id ?: "new"
    override val key = "list form:$form"
    override val place = if (about == null) Site.newList else Site.list(about.id, "/info", "")
    override val bare = true
    override val rises = true

    /** What X's form says. Null until it is open. */
    private var first by mutableStateOf<Terms?>(null)
    private var terms by mutableStateOf(about?.let { Terms(it.name, it.text, it.hidden) } ?: Terms())
    private var since = 0L
    private var cover by mutableStateOf<Chosen?>(null)
    private var placing by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var leaving by mutableStateOf(false)
    private val changed get() = cover != null || terms != (first ?: about?.let { Terms(it.name, it.text, it.hidden) } ?: Terms())

    override fun back(): Boolean {
        leaving = changed && !saving
        return changed || saving
    }

    override fun close(live: Live) = live.feeds.drop("form:$form")

    @Composable
    override fun Draw(app: App, live: Live) {
        val info = remember(live) { live.feeds.info("form:$form") }
        // Read ahead, so the new List's number is here with X's answer.
        remember(live) { live.feeds.info("made") }
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(first == null, late) { if (first == null && !late) { delay(15_000); late = true } }
        LaunchedEffect(info.value) { info.value?.takeIf { it.optBoolean("open") }?.let { read(app, it) } }
        // The keyboard would cover the question and the result.
        val focus = LocalFocusManager.current
        LaunchedEffect(leaving, saving) { if (leaving || saving) focus.clearFocus() }
        LaunchedEffect(leaving) {
            if (!leaving) return@LaunchedEffect
            leaving = false
            app.ask("Discard changes?", if (about == null) "Your List won’t be created." else "Your List will stay as it was.", "Discard") { leave(app) }
        }
        Column(Modifier.fillMaxSize().background(colors.page).statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Word("Cancel", true) { app.back() }
                Label(if (about == null) "Create your List" else "Edit List", Modifier.weight(1f).semantics { heading() }, 17, colors.strong, FontWeight.Bold, 1, TextAlign.Center)
                if (saving) Box(Modifier.width(72.dp), Alignment.Center) { Ring(size = 22.dp) }
                else Word("Done", first != null && changed && !placing && terms.name.isNotBlank()) { save(app, live) }
            }
            if (late && first == null) return@Column Blank("Something went wrong", "X did not open its form.", action = "Try again") { late = false; app.scope.launch { live.web.again(place) } }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                Photo(app, live, info.value?.optString("cover").orEmpty().ifEmpty { about?.cover.orEmpty() })
                Line("Name", terms.name, "Enter a name", 25, !saving) { terms = terms.copy(name = it) }
                Line("Description", terms.text, "What is it about?", 100, !saving, lines = 4) { terms = terms.copy(text = it) }
                Row(Modifier.fillMaxWidth().toggleable(terms.hidden, !saving, Role.Switch) { terms = terms.copy(hidden = it) }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Label("Private", size = 15, color = colors.strong, weight = FontWeight.Bold)
                        Label("When you make a List private, only you can see it.", Modifier.padding(top = 2.dp), 14, colors.quiet)
                    }
                    Knob(terms.hidden)
                }
                Divider()
                if (about == null) return@Column
                Row(Modifier.fillMaxWidth().clickable(enabled = !saving, role = Role.Button) { app.open(RosterScreen(about.id, about.name)) }.heightIn(min = 52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("Manage members", Modifier.weight(1f), 15, colors.strong, FontWeight.Bold)
                    Icon(Icons.Right, colors.quiet, size = 18.dp)
                }
                Divider()
                Box(Modifier.fillMaxWidth().clickable(enabled = !saving && first != null, role = Role.Button) {
                    app.ask("Delete List?", "This can’t be undone and you’ll lose your List.", "Delete") { delete(app, live, about) }
                }.heightIn(min = 56.dp), Alignment.Center) { Label("Delete List", size = 16, color = colors.danger) }
                Divider()
            }
        }
    }

    /** X's form opened. When it opened anew, the reader's words stay, and a photo has to be chosen again. */
    private fun read(app: App, form: JSONObject) {
        if (form.optLong("since") == since) return
        since = form.optLong("since")
        val said = Terms(form.optString("name"), form.optString("text"), form.optBoolean("private"))
        if (!changed) terms = said
        first = said
        if (cover != null) app.tell("X opened its form again. Choose your photo once more.")
        cover = null
    }

    private fun leave(app: App) {
        cover = null
        first?.let { terms = it } ?: run { terms = about?.let { Terms(it.name, it.text, it.hidden) } ?: Terms() }
        app.back()
    }

    @Composable
    private fun Photo(app: App, live: Live, before: String) {
        val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        Box(Modifier.fillMaxWidth().aspectRatio(3f).background(colors.line).clickable(enabled = first != null && !placing && !saving, role = Role.Button) { choose(app, live) }
            .semantics { contentDescription = "Change cover photo" }, Alignment.Center) {
            val chosen = cover
            if (chosen != null) New(chosen) else if (before.isNotEmpty()) Picture(before, width, Modifier.fillMaxSize(), back = colors.line)
            if (chosen == null || chosen.picture != null || placing) Camera(placing, Modifier.fillMaxSize())
        }
    }

    private fun choose(app: App, live: Live) {
        app.scope.launch {
            val file = try { live.session.pickFiles(listOf("image/jpeg", "image/png", "image/webp")).firstOrNull() } catch (_: FileFailure) { app.tell("Couldn’t open your photos"); null } ?: return@launch
            placing = true
            val picture = try { live.session.preview(file, 1024, 1024).asImageBitmap() } catch (_: ClientFailure) { null } catch (_: FileFailure) { null }
            val taken = try { live.web.at(place) { live.actions.cover(form, file.handle) } == true } catch (_: ClientFailure) { false }
            placing = false
            runCatching { live.session.release(file) }
            if (taken) cover = Chosen(picture) else app.tell("X didn’t take this photo")
        }
    }

    private fun save(app: App, live: Live) {
        terms = Terms(terms.name.trim(), terms.text.trim(), terms.hidden)
        saving = true
        app.scope.launch {
            val target = "list save $form" + if (about == null) " ${UUID.randomUUID()}" else ""
            val args = JSONObject().put("form", form).put("name", terms.name).put("text", terms.text).put("private", terms.hidden).put("cover", cover != null)
            // X leaves its form by itself once it is saved.
            val result = live.web.at(place) { live.actions.submit("saveList", target, args).also { live.web.lost() } } ?: Outcome.FAILED
            saving = false
            if (result == Outcome.FAILED) return@launch app.tell(if (about == null) "Couldn’t create your List" else "Couldn’t save your List")
            live.rolls.changes++
            if (about != null) live.rolls[about.id].changes++
            if (result == Outcome.UNSURE) app.tell("Not confirmed by X", "Check on X") { app.reveal(Site.lists(live.account.self?.handle ?: return@tell), "Lists") }
            else first = terms
            leave(app)
            if (result != Outcome.DONE || about != null) return@launch
            val (tab, top) = app.visits.tab to app.visits.top
            // The number is that of this very List, or none, and the reader then finds it among their own.
            val made = live.feeds.info("made")
            withTimeoutOrNull(1_500) { snapshotFlow { made.value }.first { it?.optString("by") == target } }?.optString("id")?.let { id ->
                live.feeds.drop("made")
                // The reader may have gone on by now.
                if (app.visits.tab != tab || app.visits.top !== top) return@launch
                // X fills in a List it has just made without asking for it, so its page has nothing to read until it is loaded again.
                live.feeds.follow(Site.list(id, "/members", "members").list).run { known = true; more = false }
                app.open(ListScreen(id, true))
                app.open(RosterScreen(id, terms.name))
            }
        }
    }

    private fun delete(app: App, live: Live, about: Roster) {
        saving = true
        app.scope.launch {
            val result = live.web.at(place) { live.actions.submit("deleteList", "list delete ${about.id}", JSONObject().put("id", about.id)).also { live.web.lost() } } ?: Outcome.FAILED
            saving = false
            if (result == Outcome.FAILED) return@launch app.tell("Couldn’t delete your List")
            live.rolls.changes++
            leave(app)
            if (result == Outcome.UNSURE) return@launch app.tell("Not confirmed by X", "Check on X") { app.reveal(Site.lists(live.account.self?.handle ?: return@tell), "Lists") }
            // The page of the List itself is still below.
            if (app.visits.top.key == "list:${about.id}") app.back()
            app.tell("List deleted")
        }
    }
}

/** Puts a chosen photo into X's form. True once the form shows it. */
private suspend fun Actions.cover(form: String, file: String): Boolean {
    val before = revision("placeCover", "cover $form").toIntOrNull() ?: 0
    view("placeCover", "cover $form", JSONObject().put("form", form).put("file", file))
    return (revision("placeCover", "cover $form").toIntOrNull() ?: 0) > before
}
