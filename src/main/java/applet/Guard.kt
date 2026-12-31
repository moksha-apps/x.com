package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The one place that says whether what belongs to the account may be seen. It is shut from the moment the proof ends, also
 * while the applet only moves X's page, and opens softly with the next proof. What is pressed meanwhile waits in [App.sure].
 *
 * A page is private unless it says otherwise, see [Screen.personal]. On a public page the parts that tell something about
 * the reader stand behind [mine]. Moving on from there still works.
 */
@Stable
class Guard(private val account: Account) {
    private val level = Animatable(1f)
    val open get() = account.open
    /** How much of it shows, from 0 to 1. Once it is shut that is nothing, whatever is still moving. */
    val seen get() = if (open) level.value else 0f

    @Composable
    fun Follow() = LaunchedEffect(open) { if (open) level.animateTo(1f, Motion.quick()) else level.snapTo(0f) }
}

/** Missing only where nobody is known yet, and then nothing of theirs is drawn either. */
/** What is known of everybody, for the parts that draw a person and get no more than the person. */
val LocalFeeds = staticCompositionLocalOf<Feeds?> { null }
val LocalGuard = staticCompositionLocalOf<Guard?> { null }

/** Whether the reader's own marks may show here. */
@Composable
fun marked(): Boolean = LocalGuard.current?.open != false

/** For something that belongs to the account. Without a proof it is neither drawn, touched nor read out. What was typed in it stays. */
@Composable
fun Modifier.mine(): Modifier = LocalGuard.current?.let { behind(it, true) } ?: this

/**
 * The same for a picture or a number inside a button that anybody may press. It leaves the touches alone, because one that
 * it took would be lost to the button.
 */
@Composable
fun Modifier.veiled(): Modifier = LocalGuard.current?.let { guard -> graphicsLayer { alpha = guard.seen }.hushed { !guard.open } } ?: this

/**
 * For a list X picked for the reader. Which posts are in it, and in what order, tells about them even where everybody may
 * read each post. Without a proof [stand] is there in its place, which says nothing about anybody, and gives way softly.
 */
@Composable
fun Veil(modifier: Modifier = Modifier, stand: @Composable () -> Unit, content: @Composable () -> Unit) {
    val guard = LocalGuard.current
    val veiled by remember(guard) { derivedStateOf { guard != null && guard.seen < 1f } }
    Box(modifier) {
        Box(Modifier.mine()) { content() }
        if (veiled) Box(Modifier.graphicsLayer { alpha = 1f - (guard?.seen ?: 1f) }) { stand() }
    }
}

/** The same for something that is only [sometimes] the account's. */
fun Modifier.behind(guard: Guard, sometimes: Boolean): Modifier =
    graphicsLayer { alpha = if (sometimes) guard.seen else 1f }.sealed { sometimes && !guard.open }

/**
 * Keeps touches, keys, the keyboard and TalkBack away from what is inside while [shut] says so. A field that was being
 * written in lets go of the keyboard. With [again] it takes it back once this opens.
 */
fun Modifier.sealed(again: Boolean = true, shut: () -> Boolean): Modifier = stops(shut).silent(again, shut)

/** The part of [sealed] that is not about touches. */
private fun Modifier.silent(again: Boolean, shut: () -> Boolean): Modifier = composed {
    val now by rememberUpdatedState(shut)
    val inside = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val held = remember { booleanArrayOf(false, false) }
    val closed = remember { derivedStateOf { now() } }
    val writing = writing()
    onPreviewKeyEvent { now() && !it.nativeKeyEvent.isSystem }
        .onFocusChanged { held[0] = it.hasFocus }.focusRequester(inside).unreachable({ shuts ->
            if (shuts) { if (held[0]) { held[1] = again && writing() && inside.saveFocusedChild(); focus.clearFocus(true) } }
            else if (held[1]) { held[1] = false; inside.restoreFocusedChild() }
        }) { closed.value }.focusGroup()
}

/** Keeps the keyboard's focus and TalkBack out while [shut], and tells [turned] when that changes. It goes before a focusGroup. */
fun Modifier.unreachable(turned: ((Boolean) -> Unit)? = null, shut: () -> Boolean) = hushed(turned, shut).focusProperties { onEnter = { if (shut()) cancelFocusChange() } }

/**
 * Leaves what is inside out of what is read aloud while [shut] says so. It watches that by itself, so a page is not
 * composed again each time a proof, a sheet or the menu comes or goes. That would fall into the frames of a movement.
 */
fun Modifier.hushed(turned: ((Boolean) -> Unit)? = null, shut: () -> Boolean): Modifier = this then Hush(shut, turned)

private data class Hush(val shut: () -> Boolean, val turned: ((Boolean) -> Unit)?) : ModifierNodeElement<HushNode>() {
    override fun create() = HushNode(shut, turned)
    override fun update(node: HushNode) { node.shut = shut; node.turned = turned; node.look() }
    override fun InspectorInfo.inspectableProperties() { name = "hushed" }
}

private class HushNode(var shut: () -> Boolean, var turned: ((Boolean) -> Unit)?) : Modifier.Node(), SemanticsModifierNode, ObserverModifierNode {
    private var closed = false
    override val shouldClearDescendantSemantics get() = closed
    override fun SemanticsPropertyReceiver.applySemantics() { }
    override fun onAttach() = look()
    override fun onObservedReadsChanged() = look()

    fun look() {
        var now = false
        observeReads { now = shut() }
        if (now == closed) return
        closed = now
        invalidateSemantics()
        turned?.let { coroutineScope.launch { it(now) } }
    }
}

/** How far to the side something stands that is drawn here but cannot be touched here. */
private const val FAR = 1 shl 16

/**
 * For what is fading away. It is still drawn where it was, but it stands out of reach, so a touch, a key and TalkBack go to
 * what is behind it. While it stays it has nothing here that could take a touch from its neighbours.
 */
fun Modifier.passing(gone: () -> Boolean) = drawWithContent { if (gone()) translate(-FAR.toFloat()) { this@drawWithContent.drawContent() } else drawContent() }
    .layout { inner, limits -> val made = inner.measure(limits); layout(made.width, made.height) { made.place(if (gone()) FAR else 0, 0) } }
    .silent(false, gone)

/**
 * For a button that says or decides by what belongs to the reader: whether they saved, liked, reposted or voted. While that
 * is hidden the button stands there without a mark, takes no touch or key, and TalkBack does not offer it.
 */
@Composable
fun Modifier.acts(): Modifier = LocalGuard.current?.let { this then Acts(it) } ?: this

/** Every row has three of these, so all of it is one node that does nothing until something happens. */
private data class Acts(val guard: Guard) : ModifierNodeElement<ActsNode>() {
    override fun create() = ActsNode(guard)
    override fun update(node: ActsNode) { node.guard = guard; node.hush.look() }
    override fun InspectorInfo.inspectableProperties() { name = "acts" }
}

private class ActsNode(var guard: Guard) : DelegatingNode(), PointerInputModifierNode, KeyInputModifierNode, FocusPropertiesModifierNode {
    val hush = delegate(HushNode({ !guard.open }, null))
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass == PointerEventPass.Initial && !guard.open) pointerEvent.changes.forEach { it.consume() }
    }
    override fun onCancelPointerInput() { }
    override fun onPreKeyEvent(event: KeyEvent) = !guard.open && !event.nativeKeyEvent.isSystem
    override fun onKeyEvent(event: KeyEvent) = false
    override fun applyFocusProperties(focusProperties: FocusProperties) { focusProperties.onEnter = { if (!guard.open) cancelFocusChange() } }
}

/** Something that comes and goes. On its way out it no longer answers. */
@Composable
fun Coming(visible: Boolean, modifier: Modifier = Modifier, enter: EnterTransition = Motion.unfold, exit: ExitTransition = Motion.fold, content: @Composable () -> Unit) =
    AnimatedVisibility(visible, modifier, enter, exit) { Box(Modifier.passing { transition.targetState != EnterExitState.Visible }, propagateMinConstraints = true) { content() } }

/** One thing in the place of another. The old one no longer answers. */
@Composable
fun <T> Swap(state: T, modifier: Modifier = Modifier, how: AnimatedContentTransitionScope<T>.() -> ContentTransform = { Motion.swap }, content: @Composable (T) -> Unit) =
    AnimatedContent(state, modifier, how, label = "swap") { shown -> Box(Modifier.passing { transition.targetState != EnterExitState.Visible }, propagateMinConstraints = true) { content(shown) } }

/** Takes every touch away from what is inside while [shut] says so. */
fun Modifier.stops(shut: () -> Boolean): Modifier = composed {
    val now by rememberUpdatedState(shut)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (now()) event.changes.forEach { it.consume() }
            }
        }
    }
}

/** Only the keys of the phone itself work while everything is hidden, so that no button is pressed that cannot be seen. */
fun Modifier.keys(guard: Guard) = onPreviewKeyEvent { !guard.open && !it.nativeKeyEvent.isSystem }
