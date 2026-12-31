package applet

import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Does [run] for the person who is signed in, and only while that is proven. Reading and moving on never ask for this.
 * What sends, stores, opens X or turns on sound for them does.
 *
 * Most of the time it runs at once. While X's page moves or is asked again the press waits for the proof, with a small ring
 * on what was pressed. It is dropped when the reader moves on, and otherwise they hear that nothing was done. [dropped]
 * runs whenever [run] never will, and then it can't be tried again from here either.
 */
fun App.sure(dropped: (() -> Unit)? = null, run: () -> Unit) {
    val account = live?.account
    if (account?.open == true) run() else if (account?.here == true && !away) waits.ask(account, dropped, run) else dropped?.invoke()
}

/** The one press that waits. A second one could not know what the first will change, so it is not taken as well. */
class Waits(private val app: App) {
    private var job: Job? = null
    private var pressed: PressNode? = null

    fun ask(account: Account, dropped: (() -> Unit)?, run: () -> Unit) {
        val at = SystemClock.uptimeMillis()
        if (job?.isActive == true) {
            val first = pressed
            dropped?.invoke()
            account.scope.launch {
                // A quick tap is only known as one a moment after it was answered. The same button once more asks for nothing new.
                delay(SOON)
                if (first == null || Press.since(at) !== first) app.tell("Still checking your account. Press that again in a moment.")
            }
            return
        }
        val page = app.visits.top
        val sheet = app.sheet
        val question = app.question
        fun moved() = app.visits.top !== page || app.sheet !== sheet || app.question !== question || app.away
        job = account.scope.launch {
            val mark = launch {
                delay(SOON)
                pressed = Press.since(at)
                pressed?.wait(true) ?: app.tell("Checking your account")
                delay(SOON)
                @Suppress("DEPRECATION")
                app.context.window?.decorView?.announceForAccessibility("Checking your account")
            }
            var done = false
            if (dropped != null) coroutineContext[Job]?.invokeOnCompletion { if (!done) dropped() }
            val known = try {
                withTimeoutOrNull(LONG) { snapshotFlow { account.open || !account.here || moved() }.first { it } } != null
            } finally {
                mark.cancel()
                pressed?.wait(false)
                pressed = null
                job = null
            }
            if (moved()) return@launch
            if (known && account.open) { done = true; run() }
            else if (account.here) app.tell("X couldn’t confirm your account, so nothing was done.", "Try again".takeIf { dropped == null }) { app.sure(run = run) }
        }
    }

    /** The applet left the screen, and the press does not wait for the reader to come back. */
    fun drop() { job?.cancel() }

    private companion object {
        const val SOON = 250L
        const val LONG = 10_000L
    }
}
