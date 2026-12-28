package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    app.bars.travel = with(LocalDensity.current) { (BarHeight + TabsHeight).toPx() }
    val live = app.live
    Box(Modifier.fillMaxSize()) {
        when {
            app.ended -> Blank("X was disconnected", "Reconnect to go on.", Modifier.align(Alignment.Center), "Reconnect", reconnect)
            app.saved.view != null -> app.saved.view?.let { Early(app, it) }
            live == null || live.account.phase == Phase.STARTING -> Opening()
            live.account.phase == Phase.SIGN_IN -> SignIn(app)
            live.account.phase == Phase.STUCK -> Column(Modifier.align(Alignment.Center)) {
                Blank("Couldn’t reach your account", "Check the connection, then try again.", action = "Try again") { app.reconnect() }
                Pill("Open X", Modifier.padding(start = 32.dp), quiet = true, height = 44.dp) { app.signIn() }
            }
            else -> Proven(live.account) { Signed(app, live) }
        }
        if ((app.ended || live?.account?.phase != Phase.READY) && !app.away) {
            Tap(Icons.Settings, "Moksha Settings", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 4.dp)) {
                computer.nirvana.moksha.runtime.MokshaSettings.show(app.context)
            }
        }
        // A message can quote someone, so it needs somebody who may read it.
        if (live != null && !app.ended && !live.account.covered && !live.account.resting) ToastHost(app)
    }
}

/** What belongs to an account is neither drawn nor reached without a proof. Before the first one there is only an empty Home to see. */
@Composable
private fun Proven(account: Account, content: @Composable () -> Unit) {
    val shown = account.shown
    Box(Modifier.fillMaxSize().drawWithContent { if (!account.covered) drawContent() }.unreachable(!shown).focusGroup()) { content() }
    if (!shown) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { if (account.covered) Ring() }
}

@Composable
private fun Signed(app: App, live: Live) {
    key(live.account.self?.id) {
        val visits = app.visits
        val leaving = visits.leaving
        // The page below stays composed, so Back shows it at once.
        val pages = visits.stack.takeLast(if (leaving == null) 2 else 1) + listOfNotNull(leaving)
        // While a sheet, a question or the menu is open, neither a keyboard nor TalkBack reaches what is behind it.
        val shut by remember { derivedStateOf { app.sheet != null || app.question != null || app.drawer.value == 1f } }
        val behind = remember { FocusRequester() }
        val focus = LocalFocusManager.current
        var left by remember { mutableStateOf<Screen?>(null) }
        LaunchedEffect(shut) {
            if (shut) { left = visits.top.takeIf { behind.saveFocusedChild() }; focus.clearFocus() }
            else { if (left === visits.top) behind.restoreFocusedChild(); left = null }
        }
        Box(Modifier.fillMaxSize().nestedScroll(if (visits.top.steady) Still else app.bars).focusRequester(behind).unreachable(shut).focusGroup()) {
            pages.forEachIndexed { index, page ->
                key(page) {
                    val upper = index == pages.lastIndex && pages.size > 1
                    val under = index < pages.lastIndex
                    // The view behind all pages has this colour already. Only a page that moves over another one paints its own.
                    val paper = colors.page
                    // Covered, it cannot be reached. It is still drawn when the page above lets it through.
                    val covered by remember(under) { derivedStateOf { under && visits.leaving == null && visits.cover.value == 1f } }
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        if (upper && page.clear) alpha = visits.cover.value
                        else if (upper && page.rises) translationY = (1f - visits.cover.value) * size.height
                        else if (upper) translationX = (1f - visits.cover.value) * size.width
                        else if (under && !pages.last().rises && !pages.last().clear) translationX = -visits.cover.value * size.width * .2f
                    }.drawWithContent { if (!covered || pages.last().clear) drawContent() }.then(if (covered) Modifier.unreachable(true).focusGroup() else Modifier).drawBehind { if (upper && !page.clear && (visits.leaving != null || visits.cover.value < 1f)) drawRect(paper) }) { CompositionLocalProvider(LocalPage provides page) { page.Draw(app, live) } }
                }
            }
        }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        if (!visits.top.bare && !visits.top.tall) Spacer(Modifier.fillMaxWidth().height(status).background(colors.page))
        if (!visits.top.bare) {
            Box(Modifier.fillMaxSize().unreachable(shut).focusGroup(), Alignment.BottomCenter) {
                Compose(app)
                BottomBar(app, live.account.self, Modifier.graphicsLayer { translationY = app.bars.level * BarHeight.toPx() })
            }
            Drawer(app, live.account.self)
        }
        SheetHost(app)
        AskHost(app)
    }
}

/** Lets a list move without the bars. */
private object Still : NestedScrollConnection

/** Keeps the keyboard's focus and TalkBack out while [shut]. It goes before a focusGroup. */
fun Modifier.unreachable(shut: Boolean) = then(if (shut) Modifier.clearAndSetSemantics { } else Modifier).focusProperties { onEnter = { if (shut) cancelFocusChange() } }

/** The blue button for a new post, or in Chat for a new message. It shows on a tab's first page and drops with the bottom bar. */
@Composable
private fun Compose(app: App) {
    if (app.visits.stack.size > 1) return
    if (app.visits.tab == Tab.CHAT) Fab(app, Icons.Edit, "New message") { app.open(NewMessageScreen()) } else Fab(app, Icons.Plus, "New post") { app.compose() }
}

/** The round button above the bottom bar, for the one thing a page is there to make. */
@Composable
fun Fab(app: App, glyph: Glyph, label: String, action: () -> Unit) =
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(end = 16.dp, bottom = BarHeight + 16.dp), Alignment.BottomEnd) {
        Box(Modifier.graphicsLayer { translationY = app.bars.level * BarHeight.toPx() }.shadow(6.dp, CircleShape).size(56.dp).clip(CircleShape).background(colors.action)
            .clickable(role = Role.Button, onClick = action).semantics { contentDescription = label }, Alignment.Center) { Icon(glyph, colors.onAction, size = 24.dp) }
    }

/** The first moment, before the session answers. It already looks like Home. */
@Composable
private fun Opening() = Column(Modifier.statusBarsPadding()) {
    Box(Modifier.fillMaxWidth().height(BarHeight), Alignment.Center) { Icon(Icons.XLogo, colors.strong, size = 27.dp) }
    Spacer(Modifier.height(TabsHeight))
    Bones()
}

@Composable
private fun SignIn(app: App) = Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp)) {
    Icon(Icons.XLogo, colors.strong, Modifier.padding(top = 16.dp).align(Alignment.CenterHorizontally), 28.dp, "X")
    Label("X, made for your phone.", Modifier.padding(top = 64.dp).semantics { heading() }, 32, colors.strong, FontWeight.ExtraBold, height = 38f)
    Box(Modifier.padding(top = 28.dp, bottom = 12.dp).fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(50)).background(colors.follow)
        .clickable(role = Role.Button) { app.signIn() }, Alignment.Center) { Label("Sign in on x.com", size = 17, color = colors.onFollow, weight = FontWeight.Bold) }
    Label("Read, post and message in the app. Sign in on X’s own page. Your password stays there.", size = 14, color = colors.quiet)
    Label("Appearance", Modifier.padding(top = 24.dp).semantics { heading() }, 17, colors.strong, FontWeight.Bold)
    Column(Modifier.selectableGroup()) {
        for (look in Look.entries) Option(look.label, app.appearance.look == look) { app.appearance.choose(look) }
    }
}
