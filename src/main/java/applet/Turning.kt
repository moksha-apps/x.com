package applet

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.OrientationEventListener
import kotlin.math.abs

/**
 * Which way round the screen is while a video fills it, and afterwards. A phone that lies flat never tells Android that it is
 * upright again. So when a button put an upright screen on its side, it is set upright afterwards and held there until the
 * phone itself is. From then on it turns with the phone as before. A screen that was on its side already is let go at once.
 */
internal class Turning(private val activity: Activity) {
    private var upright = false
    private var holds = false
    private var front = true
    private var matched = false
    private val handler = Handler(Looper.getMainLooper())
    private val free = Runnable { if (holds) release() }
    private var listener: OrientationEventListener? = null

    fun side() {
        upright = holds || activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        holds = false
        listen()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun back() {
        if (!upright) return release()
        holds = true
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        listen()
    }

    /** The applet came to the front, or left it. Nothing listens behind another app. */
    fun front(now: Boolean) { front = now; listen() }

    private fun release() {
        holds = false
        listen()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    private fun listen() {
        handler.removeCallbacks(free)
        listener?.disable()
        listener = null
        matched = false
        if (!holds || !front) return
        listener = object : OrientationEventListener(activity) { override fun onOrientationChanged(degrees: Int) = held(degrees) }.also {
            // Without such a sensor nothing would ever end the wait, and nothing turns the screen either.
            if (it.canDetectOrientation()) it.enable() else release()
        }
    }

    /** The phone is held at [degrees] from its natural way up, or lies flat below 0. One moment of the right angle is not enough. */
    private fun held(degrees: Int) {
        @Suppress("DEPRECATION") val wanted = (360 - activity.windowManager.defaultDisplay.rotation * 90) % 360
        val off = abs(degrees - wanted).let { minOf(it, 360 - it) }
        val matches = degrees >= 0 && off <= 30 && activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (matches == matched) return
        matched = matches
        if (matches) handler.postDelayed(free, 600) else handler.removeCallbacks(free)
    }
}
