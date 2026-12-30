package applet

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.SparseArray
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.AbstractComposeView
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Ends a gesture when what it began on is no longer there: the same account, the same proof, the same page and nothing new
 * over it. A finger that went down on one thing then never presses, holds or drags another. The rest of that touch is
 * dropped, and the next one starts afresh.
 *
 * Only a list that is being scrolled on a public page goes on while the account is checked. Letting go of it does nothing.
 */
class Touches(private val app: App) : NestedScrollConnection {
    /** All that a gesture relies on. */
    private data class Ground(val scope: Any?, val proof: Long, val page: Screen, val sheet: Any?, val question: Any?, val menu: Boolean, val away: Boolean)

    private var view: View? = null
    private var send: ((MotionEvent) -> Boolean)? = null
    private var began: Ground? = null
    private var reach: Ground? = null
    /** What a key relies on besides that: the control that has the focus, and what each editor stands for. */
    private data class Press(val ground: Ground, val focus: Int, val editors: List<Any?>)

    private val keys = HashMap<Int, Press?>()
    /** Grows with each move of the focus. */
    private var focus = 0
    private val editors = ArrayList<() -> Any?>()
    private var down = 0L
    private var sending = false
    private var scrolls = false
    /** Counts the gestures, so that an end which comes late reaches only the one it was meant for. */
    private var turn = 0
    /** Where each finger went down and where it was last heard of, by its ID: two numbers each. */
    private val fingers = SparseArray<FloatArray>()
    /** Something took a move of this gesture for itself, such as a list that scrolls. */
    private var claimed = false
    /** The touch on the screen was ended before the finger left it. */
    var cut = false
        private set

    /** Whether a gesture that lets go now may still do what it was for. */
    val holds get() = !cut && began?.let(::same) != false

    private fun ground(): Ground {
        val account = app.live?.account
        return Ground(account?.scope, account?.proof?.value ?: 0L, app.visits.top, app.sheet, app.question, app.menuOut, app.away)
    }

    /** Whether all of [from] is still so. Every move of a finger asks this twice, so it makes nothing anew. */
    private fun same(from: Ground, proven: Boolean = true): Boolean {
        val account = app.live?.account
        return from.scope == account?.scope && (!proven || from.proof == (account?.proof?.value ?: 0L)) && from.page == app.visits.top &&
            from.sheet == app.sheet && from.question == app.question && from.menu == app.menuOut && from.away == app.away
    }

    /** Whether the touch may go on. */
    private fun stands(): Boolean {
        val from = began ?: return true
        return same(from, proven = !scrolls || app.visits.top.personal(app.live?.feeds))
    }

    fun watch(scope: CoroutineScope) { scope.launch { snapshotFlow { ground() }.collect { check() } } }

    /** Looks at once whether the touch may go on, so that no timer of a long press comes first. */
    fun check() {
        if (cut || sending || stands()) return
        cut = true
        // This can be asked for by the very press that is being answered.
        val mine = turn
        view?.handler?.postAtFrontOfQueue { if (mine == turn) cancel() } ?: cancel()
    }

    /** The proof ended. Nothing of the touch may come after that, not even in the same moment. */
    fun lost() {
        if (cut || sending || stands()) return
        cut = true
        cancel()
    }

    private fun cancel() {
        if (began == null) return
        began = null
        val now = SystemClock.uptimeMillis()
        val end = MotionEvent.obtain(down, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        try { send?.invoke(end) } finally { end.recycle() }
    }

    /** Compose says so of every move that something of it takes. */
    fun claim() { claimed = true }

    private fun follow(event: MotionEvent, at: Int) = fingers.put(event.getPointerId(at), floatArrayOf(event.getX(at), event.getY(at), event.getX(at), event.getY(at)))

    fun touch(on: View, event: MotionEvent, send: (MotionEvent) -> Boolean): Boolean {
        val last = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // The one before was cut off and has not been told yet. It ends before this one begins.
            if (began != null) cancel()
            turn++
            claimed = false
            fingers.clear()
            follow(event, 0)
            view = on
            this.send = send
            began = ground()
            down = event.downTime
            cut = false
            scrolls = false
            // Whatever is meant by it, it is no answer to what comes up at this moment, nor to what lies behind that.
            if (app.unread && !spare(event.x, event.y)) { cut = true; began = null; return true }
        } else {
            if (!cut && !stands()) { cut = true; cancel() }
            if (cut) return true
        }
        // On its way up a finger can be far from where it was last heard of, with no word of the way there. That is a drag and
        // no press, so the way is told first. When nothing takes it, not even a list, the touch ends without pressing anything.
        // The same goes for a finger that wandered off with nothing to drag, by more than an unsteady press does. Each finger is
        // looked at as it leaves, also while others stay, since two of them can be on two different things.
        val at = event.actionIndex
        var far = false
        var astray = false
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) follow(event, at)
        else if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_POINTER_UP) fingers[event.getPointerId(at)]?.let { way ->
            val slop = ViewConfiguration.get(on.context).scaledTouchSlop
            far = hypot(event.getX(at) - way[2], event.getY(at) - way[3]) > slop
            astray = far || hypot(event.getX(at) - way[0], event.getY(at) - way[1]) > slop * ASTRAY
            fingers.remove(event.getPointerId(at))
        }
        for (each in 0 until event.pointerCount) fingers[event.getPointerId(each)]?.let { way -> way[2] = event.getX(each); way[3] = event.getY(each) }
        sending = true
        val taken = try {
            if (far) MotionEvent.obtain(event).run { action = MotionEvent.ACTION_MOVE; try { send(this) } finally { recycle() } }
            if (astray && !claimed) {
                // With another finger still down, the rest of it is dropped as well.
                cut = !last
                began = null
                MotionEvent.obtain(event).run { action = MotionEvent.ACTION_CANCEL; try { send(this) } finally { recycle() } }
            }
            else send(event)
        } finally { sending = false }
        if (last || cut) began = null else if (!stands()) { cut = true; cancel() }
        return taken
    }

    /** The focus went to another control, or left. */
    fun focused() { focus++ }

    /** Heeds what an editor stands for, as long as it is there. The answer ends that. */
    fun heed(editor: () -> Any?): () -> Unit { editors += editor; return { editors -= editor } }

    /** A field has the cursor, and the keyboard is on its way. */
    fun writes() = app.playback.silence()

    /** Holding down a key that leads on takes the focus along, so for that one only the ground counts. */
    private fun press(code: Int) = if (code in LEADING) Press(ground(), 0, emptyList()) else Press(ground(), focus, editors.map { it() })

    /**
     * A key that went down for one thing does nothing to another, neither while it is held nor when it is let go. A key that
     * is held already when it first comes here belonged to something else as well.
     */
    fun key(event: KeyEvent, send: (KeyEvent) -> Boolean): Boolean {
        if (event.isSystem) return send(event)
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            val now = if (shut(code)) null else press(code)
            if (event.repeatCount == 0) keys[code] = now else if (keys[code] != now) keys[code] = null
            if (keys[code] == null) return true
        } else if (event.action == KeyEvent.ACTION_UP && code in keys && keys.remove(code) != press(code)) return true
        return send(event)
    }

    /** Where the button stands that asks X once more who is signed in. It is above everything and tells nothing of anybody. */
    var again: Rect? = null
    /** That button is what the keys press now. */
    var chosen = false

    /**
     * Without a proof nobody can read what was opened, so that would wait for its answer forever if this button waited too.
     * Everything else stays shut by itself: the pages, the sheet and the question each have their own seal.
     */
    private val adrift get() = again != null && app.live?.account?.open == false
    private fun spare(x: Float, y: Float) = adrift && again?.contains(Offset(x, y)) == true
    /** While that button is there, a key only leads somewhere or presses something. Of what waits, only the button is pressed. */
    private fun shut(code: Int) = if (adrift) code !in LEADING && (code !in PRESSING || app.unread && !chosen) else app.unread

    /** A Back swipe begins. */
    fun reach() { reach = ground() }
    /** Whether that swipe may still close something. Back without a swipe always may. */
    fun reaches(done: Boolean): Boolean = (reach == null || reach == ground()).also { if (done) reach = null }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y != 0f) scrolls = true
        return Offset.Zero
    }
}

private val LEADING = setOf(KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
private val PRESSING = setOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE)

/** How many times further than the slop of a press a finger may wander and still press. */
private const val ASTRAY = 3

/** The one view that everything of the applet is drawn in. Each touch and key passes [Touches] first. */
@SuppressLint("ViewConstructor")
class Glass(context: Context, private val touches: Touches, private val content: @Composable () -> Unit) : AbstractComposeView(context) {
    @Composable
    override fun Content() = content()
    override fun dispatchTouchEvent(event: MotionEvent) = touches.touch(this, event) { super.dispatchTouchEvent(it) }
    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
        if (disallow) touches.claim()
        super.requestDisallowInterceptTouchEvent(disallow)
    }
    override fun dispatchKeyEvent(event: KeyEvent) = touches.key(event) { super.dispatchKeyEvent(it) }
}
