package applet

import androidx.compose.ui.layout.Layout
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.delay

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    app.bars.travel = with(LocalDensity.current) { (BarHeight + TabsHeight).toPx() }
    val hearing = remember { app.context.getSystemService(AccessibilityManager::class.java) }
    DisposableEffect(app, hearing) {
        val watch = AccessibilityManager.TouchExplorationStateChangeListener { app.bars.fixed = it }
        app.bars.fixed = hearing?.isTouchExplorationEnabled == true
        hearing?.addTouchExplorationStateChangeListener(watch)
        onDispose { hearing?.removeTouchExplorationStateChangeListener(watch) }
    }
    val keys = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(keys, density) { snapshotFlow { keys.getBottom(density) > 0 }.collect { app.typing = it } }
    val live = app.live
    val online by connected(app.context)
    val guard = remember(live) { live?.let { Guard(it.account) } }
    guard?.Follow()
    CompositionLocalProvider(LocalGuard provides guard, LocalFeeds provides live?.feeds) { Box(Modifier.fillMaxSize().onFocusEvent { app.touches.focused() }) {
        // The menu can be open while somebody is being proven. It doesn't wait behind a page that has none.
        val none = app.ended || live != null && (live.account.phase == Phase.STARTING && !online || live.account.phase != Phase.STARTING && live.account.phase != Phase.READY)
        LaunchedEffect(none) { if (none) app.dropMenu() }
        when {
            app.ended -> Blank("X was disconnected", "Nothing on this phone is lost.", Modifier.align(Alignment.CenterStart), "Reconnect", Art.HILLS, Icons.Reload, run = reconnect)
            live == null || live.account.phase == Phase.STARTING && online -> { Opening(app); Drawer(app, null) }
            live.account.phase == Phase.SIGN_IN -> SignIn(app, live.account.known)
            live.account.phase == Phase.ASKED -> Removed(app, live.account)
            live.account.phase == Phase.LOCKED -> Held(app)
            // Without a connection nobody can be proven, so there is no use in waiting for it.
            live.account.phase == Phase.STUCK || live.account.phase == Phase.STARTING -> Blank(if (online) "X didn’t answer" else "You’re offline",
                (if (online) "Your connection is fine. This is usually short." else "Connect to the internet, then try again.") + if (live.account.known) " Your timeline shows as soon as X confirms it’s you." else "", Modifier.align(Alignment.CenterStart), "Try again", Art.HILLS, Icons.Reload,
                { Pill("Open original page", quiet = true, height = 46.dp) { app.signIn() } }) { app.reconnect() }
            else -> Told(app, live.account.late, online) {
                val account = live.account
                Typing(app.touches, { if (account.open) account.scope to account.proof.value else null }) { Signed(app, live, guard!!) }
            }
        }
        if ((app.ended || live?.account?.phase != Phase.READY) && !app.away && app.drawer.targetValue == 0f) {
            Tap(Icons.Settings, "Moksha Settings", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 4.dp),
                // The picture behind it is as light in the dark.
                if (live?.account?.phase == Phase.SIGN_IN && !app.ended) Color(0xff2a1a14) else colors.strong) {
                computer.nirvana.moksha.runtime.MokshaSettings.show(app.context)
            }
        }
        // A message can quote someone, so it needs somebody who may read it.
        if (live != null && !app.ended) key(live.account.self?.id) { ToastHost(app) }
    } }
}

/**
 * One quiet line above the pages once X has not said for a while who is signed in. The pages stay below it, and only
 * move down by the height of that line.
 */
@Composable
private fun Told(app: App, late: Boolean, online: Boolean, content: @Composable () -> Unit) {
    val status = WindowInsets.statusBars
    val retry = remember { FocusRequester() }
    Layout({
        Box { content() }
        if (late) Row(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding().padding(start = 16.dp, end = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Label(if (online) "X is slow to confirm it’s you" else "You’re offline", Modifier.weight(1f), 14, colors.quiet)
            DisposableEffect(app) { onDispose { app.touches.again = null; app.touches.chosen = false } }
            Say("Try again", Modifier.focusRequester(retry).onPlaced { app.touches.again = it.boundsInRoot() }.onFocusChanged { app.touches.chosen = it.hasFocus }) { app.reconnect() }
        }
        // The page comes first and refuses the focus while it is shut, so a key would never lead on to the button.
    }, Modifier.fillMaxSize().focusProperties { onEnter = { if (late && app.live?.account?.open == false) retry.requestFocus() } }.focusGroup()) { parts, limits ->
        val line = parts.getOrNull(1)?.measure(limits.copy(minHeight = 0))
        // The pages leave room for the status bar themselves, and that is where the line begins.
        val down = line?.let { it.height - status.getTop(this) } ?: 0
        val pages = parts[0].measure(limits.copy(minHeight = 0, maxHeight = limits.maxHeight - down))
        layout(limits.maxWidth, limits.maxHeight) { pages.place(0, down); line?.place(0, 0) }
    }
}

/**
 * Stands in for a private page while its proof is missing. The page itself stays built below, neither drawn nor reached, and
 * is back at the same place with the next proof. The bar here says nothing that is the reader's own.
 */
@Composable
private fun Hold(app: App, page: Screen, guard: Guard) {
    if (guard.open) return
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(600); late = true }
    Box(Modifier.fillMaxSize()) {
        if (!page.tall) Column(Modifier.statusBarsPadding()) {
            val root = app.visits.stack.size == 1
            if (root) MainBar(app.visits.tab.label, start = { Spacer(Modifier.size(48.dp)) })
            else TopBar(app, page.heading, edge = false, close = page.rises, leave = { app.sure { app.back() } })
            if (page is ProfileScreen) WaitingProfile()
        }
        if (late) Ring(Modifier.align(Alignment.Center))
    }
}

@Composable
private fun Signed(app: App, live: Live, guard: Guard) {
    key(live.account.self?.id) {
        val visits = app.visits
        val leaving = visits.leaving
        // The page below stays composed, so Back shows it at once. So does the one below that, which nobody sees until it is next.
        val pages = listOfNotNull(visits.fading) + visits.stack.takeLast(if (leaving == null && visits.fading == null) 3 else 2) + listOfNotNull(leaving)
        val near = visits.stack.getOrNull(visits.stack.lastIndex - 1)
        // While a sheet, a question or the menu is open, neither a keyboard nor TalkBack reaches what is behind it.
        val shut by remember { derivedStateOf { app.sheet != null || app.question != null || app.drawer.value == 1f } }
        val behind = remember { FocusRequester() }
        val focus = LocalFocusManager.current
        var left by remember { mutableStateOf<Screen?>(null) }
        val writing = writing()
        // What moves, or lies behind the menu, is drawn once as a picture. Drawn anew in each frame it would take most of that frame.
        val moves by remember { derivedStateOf { !visits.still } }
        val dims by remember { derivedStateOf { app.drawer.value > 0f } }
        val turned = { shuts: Boolean ->
            if (shuts) { left = visits.top.takeIf { writing() && behind.saveFocusedChild() }; focus.clearFocus() }
            else { if (left === visits.top) behind.restoreFocusedChild(); left = null }
        }
        Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = if (dims) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.keys(guard).nestedScroll(app.touches).nestedScroll(if (visits.top.steady) Still else app.bars).focusRequester(behind).unreachable(turned) { shut }.focusGroup()) {
            for (page in pages) key(page) {
                val old = page === visits.fading
                val upper = !old && page === pages.last() && (leaving != null || visits.stack.size > 1)
                val deep = !old && page !== leaving && page !== visits.top && (leaving != null || page !== near)
                val under = !old && !upper && page !== visits.top
                    || leaving != null && page === visits.top
                val above = pages.last()
                // The view behind all pages has this colour already. Only a page that moves over another one paints its own.
                val paper = colors.page
                // Covered, it cannot be reached. It is still drawn when the page above lets it through.
                val covered by remember(under, deep) { derivedStateOf { deep || under && visits.leaving == null && visits.cover.value == 1f } }
                Box(Modifier.fillMaxSize().graphicsLayer {
                    if (moves && !deep) compositingStrategy = CompositingStrategy.Offscreen
                    if (old) { alpha = 1f - (visits.turn.value * 2.5f).coerceAtMost(1f); translationX = -visits.side * visits.turn.value * Aside.toPx() }
                    else {
                        val away = 1f - visits.cover.value
                        // Opaque before it has quite arrived, and for the whole of a Back swipe that is still undecided.
                        if (upper) alpha = if (page.clear) visits.cover.value else (visits.cover.value * 1.5f).coerceAtMost(1f)
                        if (upper && page.rises) translationY = away * size.height * .12f
                        else if (upper && !page.clear) { visits.width = size.width; translationX = Visits.aside(visits.cover.value) * size.width }
                        else if (under && !above.rises && !above.clear) translationX = -visits.cover.value * size.width * .05f
                        if (!upper && !under && visits.turn.value < 1f) { alpha = visits.turn.value; translationX = visits.side * (1f - visits.turn.value) * Aside.toPx() }
                    }
                }.drawWithContent { if (!deep && (!covered || above.clear)) drawContent() }
                    // Only the page in front answers, from the moment it is in front. Nothing on another can be pressed, however much of it still shows.
                    .sealed(false) { page !== visits.top }
                    .drawBehind { if (upper && !page.clear && (visits.leaving != null || visits.cover.value < 1f)) drawRect(paper) }) {
                    val personal = page.personal(live.feeds)
                    Box(Modifier.fillMaxSize().behind(guard, personal)) { CompositionLocalProvider(LocalPage provides page, LocalSettled provides remember(page) { { visits.top === page && !app.away } }) { page.Draw(app, live) } }
                    if (personal && page === visits.top) Hold(app, page, guard)
                }
            }
        }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        if (!visits.top.bare && !visits.top.tall) Spacer(Modifier.fillMaxWidth().height(status).background(colors.page))
        // Kept on a page without them, so Back need not make them anew. There they have no place, and so take no touch.
        Box(Modifier.fillMaxSize().unreachable { shut || visits.top.bare }.focusGroup().placed { !visits.top.bare }) {
            Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
                Compose(app)
                BottomBar(app, live.account.self, Modifier.graphicsLayer { translationY = app.bars.level * NavHeight.toPx() }.sealed(false) { app.bars.gone })
            }
        }
        // The menu, a sheet and a question stand over the small video.
        SmallHost(app, live)
        Making(visits)
        Drawer(app, live.account.self)
        SheetHost(app)
        AskHost(app)
    }
}

/** Takes the touches of the two frames in which a page is made. It is there only for those. */
@Composable
private fun Making(visits: Visits) { if (visits.coming != null) Box(Modifier.fillMaxSize().stops { true }) }

/** How far a tab's page moves while it takes the place of another. */
private val Aside = 18.dp

/** Lets a list move without the bars. */
private object Still : NestedScrollConnection

/** Measures what is inside at all times, and gives it a place only while [here]. Without one it is neither drawn nor touched. */
fun Modifier.placed(here: () -> Boolean) = layout { inner, limits ->
    val made = inner.measure(limits)
    layout(made.width, made.height) { if (here()) made.place(0, 0) }
}

/** The button for a new post, or in Chat for a new message. It shows on a tab's first page and drops with the bottom bar. */
@Composable
private fun Compose(app: App) {
    // The small window has that corner.
    if (app.visits.stack.size > 1 || app.small != null) return
    if (app.visits.tab == Tab.CHAT) Fab(app, Icons.Edit, "New message") { app.open(NewMessageScreen()) }
    else if (app.visits.tab == Tab.HOME || app.visits.tab == Tab.EXPLORE) Fab(app, Icons.Edit, "New post") { app.compose() }
}

/** The gold button above the bottom bar, for the one thing a page is there to make. [worded] shows its [label] as well. */
@Composable
fun Fab(app: App, glyph: Glyph, label: String, worded: Boolean = false, action: () -> Unit) {
    val shape = if (colors.sharp) RoundedCornerShape(4.dp) else CircleShape
    val fill = Brush.verticalGradient(0f to colors.key.first(), .48f to colors.key[colors.key.size / 2], 1f to colors.key.last())
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(end = 16.dp, bottom = NavHeight + 16.dp), Alignment.BottomEnd) {
        Box(Modifier.graphicsLayer { translationY = app.bars.level * NavHeight.toPx() }.shadow(5.dp, shape).sizeIn(52.dp, 52.dp).clip(shape).background(fill).border(1.dp, colors.keyEdge, shape)
            .clickable(role = Role.Button, onClick = action).semantics { contentDescription = label }, Alignment.Center) {
            if (!worded) Icon(glyph, colors.onKey, size = 22.dp)
            else Row(Modifier.padding(horizontal = 19.dp).clearAndSetSemantics { }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Icon(glyph, colors.onKey, size = 22.dp)
                Label(label, size = 15, color = colors.onKey, weight = FontWeight.Bold, lines = 1)
            }
        }
    }
}

/** X keeps the account shut until its owner has been to its own page. What was open waits out of sight, and nobody is proven, so nobody is named. */
@Composable
private fun Held(app: App) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    Box(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 16.dp), Alignment.CenterStart) {
        Label("X", Modifier.padding(end = 48.dp).semantics { heading() }, 18, colors.strong, FontWeight.Bold, 1)
    }
    Divider()
    Message("X has locked this account", "They need you to confirm something on their own page. Nothing here is lost.", "Continue on x.com", art = Art.SHUT,
        more = { Pill("Switch account", quiet = true, height = 46.dp) { app.otherAccount() } }) { app.unlock() }
}

/** The shapes of Home while nobody is proven. It is the same for everybody, so it tells nothing about the one who was here last. */
@Composable
private fun Opening(app: App) = Box(Modifier.fillMaxSize()) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1_500); late = true }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        MainBar("Home", start = { Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Open menu", role = Role.Button) { app.menu() }.semantics { contentDescription = "Menu" }, Alignment.Center) { Box(Modifier.size(32.dp).background(colors.bones, CircleShape)) } })
        Box(Modifier.fillMaxWidth().height(TabsHeight), Alignment.CenterStart) {
            if (late) Label("Checking your account", Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14.5, colors.quiet, lines = 1) else TabBones()
        }
        Divider()
        Bones()
    }
    BottomBar(app, null, Modifier.align(Alignment.BottomCenter).stops { true }.unreachable { true }.focusGroup())
}

/** Who this is and the one way in. The way in stays in reach at the foot. */
@Composable
private fun SignIn(app: App, back: Boolean) = Column(Modifier.fillMaxSize().background(colors.page)) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Artwork(if (back) Art.SHELF else Art.WAVES, Modifier.fillMaxWidth().height(330.dp), RectangleShape)
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 24.dp)) {
            Label("MOKSHA · X.COM", size = 11, color = colors.danger, weight = FontWeight.Medium, family = Mono, tracking = .08.em)
            Column(Modifier.padding(top = 10.dp).semantics(mergeDescendants = true) { heading() }) {
                Label("X,", size = 32, color = colors.strong, weight = FontWeight.Bold, height = 35f, tracking = (-.02).em)
                Label("made for your phone.", size = 32, color = colors.accent, weight = FontWeight.Bold, height = 35f, tracking = (-.02).em)
            }
            Label(if (back) "You’re signed out. Drafts and everything you saved are still on this phone."
                else "Read, post and message in a calm native app. Sign in on X’s own page; your password stays there.",
                Modifier.padding(top = 10.dp), 15.5, colors.calm, height = 22.5f)
        }
    }
    Column(Modifier.fillMaxWidth().background(colors.card)) {
        Divider()
        Wide(if (back) "Sign in again" else "Sign in on x.com", Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) { app.signIn() }
    }
}
