package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** How often a field asks for the cursor before it leaves that to the reader. */
private const val TRIES = 8

/** Whether the reader has the keyboard up, or works without the one on the screen. Only then may a field that lost the cursor take it back. */
@Composable
fun writing(): () -> Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val mode = LocalInputModeManager.current
    return remember(ime, density, mode) { { ime.getBottom(density) > 0 || mode.inputMode == InputMode.Keyboard } }
}

/**
 * Puts the cursor in this field by itself while it is [wanted], as soon as its page or sheet stands in front and may be
 * used. It looks whether that worked and tries a few times more. After that the cursor is the reader's, unless [anew]
 * asks for it each time the field is in front again.
 */
@Composable
fun Modifier.eager(app: App, wanted: Boolean = true, anew: Boolean = false, got: () -> Unit = {}): Modifier {
    val page = LocalPage.current
    val guard = LocalGuard.current
    val asked = remember { FocusRequester() }
    val has = remember { booleanArrayOf(false) }
    var done by remember { mutableStateOf(false) }
    val told by rememberUpdatedState(got)
    val clear by remember(app, page, guard) { derivedStateOf {
        guard?.open != false && app.question == null && if (page == null) app.sheetSeen.ready else app.sheet == null && app.drawer.targetValue == 0f && app.faces(page)
    } }
    LaunchedEffect(clear, wanted) {
        if (!clear || !wanted) { if (anew) done = false; return@LaunchedEffect }
        var left = TRIES
        while (!done && left-- > 0) {
            if (!has[0]) runCatching { asked.requestFocus() }
            withFrameNanos { }
            if (has[0]) { done = true; told() } else if (left < TRIES - 2) delay(50)
        }
    }
    return focusRequester(asked).onFocusChanged { has[0] = it.isFocused }
}

// The places where the reader types. Every one of them has the same outline, which turns red while it is used or refused.

/**
 * One line, or a few, of the reader's own words. The [name] stands above it when the words alone would not say what it is for,
 * and beside that how many of [count] letters are used.
 */
@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, max: Int = Int.MAX_VALUE, lines: Int = 1, action: ImeAction = ImeAction.Done,
          shown: String = hint, keys: KeyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (lines == 1) action else ImeAction.Default),
          name: String = "", count: Int = 0, wrong: Boolean = false, enabled: Boolean = true, tall: Boolean = false, end: (@Composable () -> Unit)? = null, done: () -> Unit = {}, change: (String) -> Unit) {
    val source = remember { MutableInteractionSource() }
    // Words that are there already are gone on with, so the cursor starts after them.
    var typed by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // Two letters can come before this is drawn again, so what was passed on last is kept apart.
    var passed by remember(value) { mutableStateOf(value) }
    BasicTextField(typed.copy(text = value), {
        val words = it.text.points(max)
        typed = it.copy(text = words)
        if (words != passed) { passed = words; change(words) }
    }, modifier.fillMaxWidth().semantics { contentDescription = name.ifEmpty { hint } }, enabled, textStyle = style(15.5, if (enabled) colors.text else colors.quiet, height = 22f),
        singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(colors.accent), interactionSource = source,
        keyboardOptions = keys, keyboardActions = if (keys.imeAction == ImeAction.Next) KeyboardActions.Default else KeyboardActions { done() }) { inner ->
        Column {
            if (name.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).clearAndSetSemantics { }, Arrangement.SpaceBetween) {
                Label(name, size = 13, color = colors.strong, weight = FontWeight.Bold)
                if (count > 0) Label("${value.codePointCount(0, value.length)} of ${grouped(count)}", size = 13, color = colors.quiet)
            }
            Row(Modifier.outlined(source, wrong).heightIn(min = if (tall) 96.dp else 46.dp).padding(start = 13.dp, end = if (end == null) 13.dp else 2.dp), verticalAlignment = if (tall) Alignment.Top else Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(vertical = 11.dp), Alignment.CenterStart) {
                    if (value.isEmpty()) Label(shown, Modifier.clearAndSetSemantics { }, 15.5, colors.quiet, lines = if (lines == 1) 1 else 3, height = 22f)
                    inner()
                }
                end?.invoke()
            }
        }
    }
}

@Composable
private fun Modifier.outlined(source: MutableInteractionSource, wrong: Boolean = false): Modifier {
    val focused by source.collectIsFocusedAsState()
    val edge by animateColorAsState(if (wrong || focused) colors.danger else colors.line, Motion.quick(), label = "edge")
    return background(colors.page, corner(12.dp)).border(1.dp, edge, corner(12.dp))
}

/** What is wrong with the words above it. */
@Composable
fun Wrong(text: String, modifier: Modifier = Modifier) {
    if (text.isNotEmpty()) Row(modifier.padding(top = 7.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Icon(Icons.Warning, colors.danger, size = 16.dp)
        Label(text, size = 13, color = colors.danger)
    }
}

/** The box of a search, around whatever field [inner] is. */
@Composable
fun SearchBox(empty: Boolean, hint: String, modifier: Modifier = Modifier, source: MutableInteractionSource? = null, clear: () -> Unit = {}, inner: @Composable () -> Unit) {
    val focused = source?.collectIsFocusedAsState()?.value == true
    val edge by animateColorAsState(if (focused) colors.danger else colors.line, Motion.quick(), label = "edge")
    val shown = animateFloatAsState(if (empty) 0f else 1f, Motion.quick(), label = "clear")
    Row(modifier.fillMaxWidth().background(colors.field, corner(22.dp)).border(1.dp, edge, corner(22.dp)).heightIn(min = 44.dp).padding(start = 12.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Icon(Icons.Search, colors.quiet, size = 19.dp)
        Box(Modifier.weight(1f).padding(vertical = 9.dp), Alignment.CenterStart) {
            if (empty) Label(hint, Modifier.clearAndSetSemantics { }, 15, colors.quiet, lines = 1)
            inner()
        }
        Box(Modifier.size(42.dp).graphicsLayer { alpha = shown.value; scaleX = .8f + .2f * shown.value; scaleY = scaleX }) { if (!empty) Tap(Icons.Close, "Clear search", tint = colors.quiet, size = 19.dp, action = clear) }
    }
}

/** Looks like the field of a search, holds the [words] of the last one, and opens the page to type in. */
@Composable
fun SearchBox(words: String, modifier: Modifier = Modifier, hint: String = "Search X", clear: () -> Unit = {}, open: () -> Unit) =
    SearchBox(words.isEmpty(), hint, modifier.clip(corner(22.dp)).clickable(onClickLabel = "Search", role = Role.Button, onClick = open).semantics { contentDescription = words.ifEmpty { hint } }, clear = clear) {
        if (words.isNotEmpty()) Label(words, Modifier.clearAndSetSemantics { }, 15, lines = 1)
    }

/** Looks through what is already here as the reader types. */
@Composable
fun SearchField(value: String, hint: String, modifier: Modifier = Modifier, max: Int = 100, go: () -> Unit = {}, change: (String) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focus = LocalFocusManager.current
    BasicTextField(value, { change(it.points(max)) }, modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = style(15, colors.text), singleLine = true,
        cursorBrush = SolidColor(colors.accent), interactionSource = source, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { focus.clearFocus(); go() }) { inner -> SearchBox(value.isEmpty(), hint, source = source, clear = { change("") }, inner = inner) }
}
