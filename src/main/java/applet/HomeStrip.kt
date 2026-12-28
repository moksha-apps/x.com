package applet

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What Home has to say between its tabs and the posts: a post on its way, one that did not go out, or a lost connection. */
private sealed interface Notice {
    data class Sending(val draft: Draft) : Notice
    data class Stopped(val draft: Draft) : Notice
    data object Offline : Notice
}

@Composable
fun HomeStrip(app: App, live: Live, read: Moment?) {
    val drafts = live.drafts.list
    val online by connected(app.context)
    val notice = drafts.firstOrNull { it.stage == Stage.SENDING && it.attempt.startsWith("send ") }?.let(Notice::Sending)
        ?: drafts.firstOrNull { it.notice && it.stage != Stage.OPEN }?.let(Notice::Stopped)
        ?: Notice.Offline.takeIf { !online }
    // Leaving, it still shows what it said.
    var last by remember { mutableStateOf(notice) }
    if (notice != null) last = notice
    AnimatedVisibility(notice != null, enter = expandVertically(Motion.quick(), Alignment.Top) + fadeIn(Motion.quick()), exit = shrinkVertically(Motion.quick(), Alignment.Top) + fadeOut(Motion.quick())) {
        Column {
            when (val now = last) {
                is Notice.Sending -> Sending(now.draft)
                is Notice.Stopped -> Stopped(app, now.draft)
                Notice.Offline -> Banner(offline(read), Icons.Offline)
                null -> {}
            }
            Divider()
        }
    }
}

@Composable
private fun Sending(draft: Draft) {
    val step by animateFloatAsState(draft.step, Motion.settle(), label = "step")
    Row(Modifier.fillMaxWidth().background(colors.field).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(Icons.Upload, colors.accent, size = 18.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Label(if (draft.replyTo != null) "Sending your reply" else "Sending your post", size = 14, color = colors.strong, weight = FontWeight.Bold)
            Bar({ step })
        }
    }
}

@Composable
private fun Stopped(app: App, draft: Draft) {
    val unsure = draft.stage == Stage.UNSURE
    val text = when {
        unsure -> "X didn’t say whether your post went out. It’s kept as a draft."
        draft.why.isNotEmpty() -> "Your post didn’t send. ${draft.why.trimEnd('.')}. It’s saved as a draft."
        else -> "Your post didn’t send. It’s saved as a draft."
    }
    Row(Modifier.fillMaxWidth().background(colors.field).heightIn(min = 54.dp).padding(start = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Icon(Icons.Warning, colors.danger, size = 19.dp)
        Label(text, Modifier.weight(1f).padding(vertical = 8.dp), 13.5, colors.calm)
        Say(if (unsure) "Check" else "Try again") { if (unsure) app.checkSent() else app.retry(draft) }
        Tap(Icons.Close, "Dismiss", Modifier.offset(x = (-6).dp), colors.quiet, 18.dp) { draft.notice = false }
    }
}

/** Says how old the posts are that can still be read. After a restart of the phone only its clock can tell. */
internal fun offline(read: Moment?): String {
    val minutes = read?.let { maxOf(SystemClock.elapsedRealtime() - it.up, System.currentTimeMillis() - it.wall, 0) / 60_000 } ?: return "You’re offline"
    val past = when {
        minutes < 1 -> "a moment"
        minutes < 60 -> if (minutes == 1L) "1 minute" else "$minutes minutes"
        else -> if (minutes < 120) "1 hour" else "${minutes / 60} hours"
    }
    return "You’re offline. Showing posts from $past ago."
}

/** Whether the phone has a connection, for as long as this is on screen. */
@Composable
fun connected(context: Context): State<Boolean> = produceState(online(context)) {
    val service = context.getSystemService(ConnectivityManager::class.java) ?: return@produceState
    val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { value = true }
        override fun onLost(network: Network) { value = online(context) }
    }
    try { service.registerDefaultNetworkCallback(watch) } catch (_: RuntimeException) { return@produceState }
    awaitDispose { service.unregisterNetworkCallback(watch) }
}
