package applet

import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.launch

/** Every duration, curve and spring in the app. Nothing else names a number of milliseconds for a movement. */
object Motion {
    /** Quick away and soft into place, for whatever arrives or changes. */
    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    /** Picks up speed, for whatever leaves. */
    val leave = CubicBezierEasing(.3f, 0f, .8f, .15f)

    /** The reader asked for less of it here. */
    var reduced by mutableStateOf(false)
    /** Animations are switched off for the whole phone. */
    private var still by mutableStateOf(false)
    /** Everything arrives at once. */
    val calm get() = reduced || still

    private var watched = false

    /** Follows the phone's own switch for as long as the applet runs, also while a page is open. */
    fun read(context: Context) {
        val resolver = context.applicationContext.contentResolver
        fun look() { still = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
        look()
        if (watched) return
        watched = true
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(self: Boolean) = look()
        })
    }

    /** A page opens, and goes back. */
    fun <T> page(): FiniteAnimationSpec<T> = lasting(300)
    fun <T> back(): FiniteAnimationSpec<T> = lasting(240)
    /** One tab takes the place of another. */
    fun <T> tab(): FiniteAnimationSpec<T> = lasting(200)
    /** A sheet, menu or message comes, and goes. */
    fun <T> rise(): FiniteAnimationSpec<T> = lasting(280)
    fun <T> fall(): FiniteAnimationSpec<T> = lasting(200, leave)
    /** A small change of state. */
    fun <T> quick(): FiniteAnimationSpec<T> = lasting(170)
    fun <T> press(): FiniteAnimationSpec<T> = lasting(100)
    /** Where a finger let go. It never overshoots. */
    fun <T> settle(): FiniteAnimationSpec<T> = if (calm) snap() else spring(Spring.DampingRatioNoBouncy, 420f)
    /** The small bounce of something the reader just chose. */
    fun <T> bounce(): FiniteAnimationSpec<T> = if (calm) snap() else spring(.48f, 520f)
    fun <T> lasting(ms: Int, easing: Easing = ease): FiniteAnimationSpec<T> = if (calm) snap() else tween(ms, easing = easing)

    /** What goes round for as long as something is being waited for. */
    val lap: InfiniteRepeatableSpec<Float> get() = infiniteRepeatable(tween(1_400, easing = LinearEasing))
    val turn: InfiniteRepeatableSpec<Float> get() = infiniteRepeatable(tween(750, easing = LinearEasing))

    /** Something appears in a page and pushes what follows down, and the reverse. */
    val unfold get() = expandVertically(quick()) + fadeIn(quick())
    val fold get() = shrinkVertically(quick()) + fadeOut(press())
    /** One thing takes another's place without either moving. */
    val swap get() = fadeIn(lasting(200)) togetherWith fadeOut(press())
    /** A task opens over the page it belongs to and rises a little, or sinks back and shows that page again. */
    fun over(opens: Boolean) =
        if (opens) (fadeIn(lasting(200)) + slideInVertically(rise()) { it / 14 }) togetherWith fadeOut(press())
        else fadeIn(lasting(200)) togetherWith (fadeOut(lasting(160)) + slideOutVertically(fall()) { it / 14 })
}

/** A row of a list that comes, moves and goes. [comes] is off for a row that its own page brings in. */
fun LazyItemScope.settling(comes: Boolean = true) = Modifier.animateItem(if (comes) Motion.quick() else null, Motion.settle(), Motion.press())

/** Goes to a place in a list or page, at once for a reader who wants less movement. */
suspend fun LazyListState.glide(index: Int = 0) = if (Motion.calm) scrollToItem(index) else animateScrollToItem(index)
suspend fun ScrollState.glide(to: Int = 0, spec: FiniteAnimationSpec<Float> = Motion.page()) { if (Motion.calm) scrollTo(to) else animateScrollTo(to, spec) }

/** A soft tint on press and focus. Clip the target before making it clickable. */
object Press : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1

    internal var last: PressNode? = null
    internal var at = 0L
    /** What the reader pressed for something that was asked for at [time]. A press by TalkBack leaves no trace here. */
    internal fun since(time: Long) = last?.takeIf { it.isAttached && at > time - 2_000 }
}

internal class PressNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val level = Animatable(0f)
    private val turn = Animatable(0f)
    private var turning: Job? = null

    /** Draws a small ring at the end of what was pressed while its work waits. */
    fun wait(on: Boolean) {
        turning?.cancel()
        turning = if (on && isAttached) coroutineScope.launch {
            invalidateDraw()
            try { while (!Motion.calm) { turn.snapTo(0f); turn.animateTo(1f, tween(900, easing = LinearEasing)) }; awaitCancellation() } finally { turning = null; invalidateDraw() }
        } else null
    }

    override fun onAttach() {
        coroutineScope.launch {
            val held = mutableSetOf<Interaction>()
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> { held.add(event); Press.last = this@PressNode; Press.at = SystemClock.uptimeMillis() }
                    is PressInteraction.Release -> held.remove(event.press)
                    is PressInteraction.Cancel -> held.remove(event.press)
                    is FocusInteraction.Focus -> held.add(event)
                    is FocusInteraction.Unfocus -> held.remove(event.focus)
                }
                val target = if (held.isEmpty()) 0f else 1f
                launch { level.animateTo(target, if (target > 0) Motion.press() else Motion.quick()) }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (level.value > 0f) drawRect(Tint, alpha = .1f * level.value)
        if (turning == null) return
        val ink = currentValueOf(LocalPalette)
        val wide = 13.dp.toPx()
        val at = Offset(if (layoutDirection == LayoutDirection.Ltr) size.width - 11.dp.toPx() else 11.dp.toPx(), size.height / 2)
        // Its own ground makes it plain on any button.
        drawCircle(ink.page, 9.dp.toPx(), at)
        drawArc(ink.accent, turn.value * 360f, 270f, false, at - Offset(wide / 2, wide / 2), Size(wide, wide), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

private val Tint = Color(0xff80604a)
