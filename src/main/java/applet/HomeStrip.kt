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
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** What Home says between its tabs and the posts while the connection is lost. */
@Composable
fun HomeStrip(app: App, read: Moment?) {
    val online by connected(app.context)
    AnimatedVisibility(!online, enter = expandVertically(Motion.quick(), Alignment.Top) + fadeIn(Motion.quick()), exit = shrinkVertically(Motion.quick(), Alignment.Top) + fadeOut(Motion.quick())) {
        Column { Banner(if (marked()) offline(read) else "You’re offline", Icons.Offline); Divider() }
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
fun connected(context: Context): State<Boolean> = produceState(online(context)) { links(context).collect { value = it } }

/** Whether the phone has a connection, now and on every change. */
fun links(context: Context): Flow<Boolean> = callbackFlow {
    trySend(online(context))
    val service = context.getSystemService(ConnectivityManager::class.java)
    val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { trySend(true) }
        override fun onLost(network: Network) { trySend(online(context)) }
    }
    val watched = try { service?.registerDefaultNetworkCallback(watch); service != null } catch (_: RuntimeException) { false }
    awaitClose { if (watched) service.unregisterNetworkCallback(watch) }
}
