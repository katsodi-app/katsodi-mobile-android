package watch.katsodi.app.ui.shell

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.data.auth.ServerStatus
import watch.katsodi.app.domain.DeepLink
import watch.katsodi.app.domain.Links
import watch.katsodi.app.ui.Routes
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.Avatar
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.create.CreateRoomScreen
import watch.katsodi.app.ui.music.MusicScreen
import watch.katsodi.app.ui.music.NowPlayingSheet
import watch.katsodi.app.ui.music.TuneBar
import watch.katsodi.app.ui.people.EditProfileScreen
import watch.katsodi.app.ui.people.FriendsScreen
import watch.katsodi.app.ui.people.ProfileScreen
import watch.katsodi.app.ui.room.RoomScreen
import watch.katsodi.app.ui.search.SearchScreen
import watch.katsodi.app.ui.screens.ComingSoonScreen
import watch.katsodi.app.ui.screens.FandomPageScreen
import watch.katsodi.app.ui.screens.FandomsScreen
import watch.katsodi.app.ui.screens.HomeScreen
import watch.katsodi.app.ui.screens.LibraryScreen
import watch.katsodi.app.ui.screens.RoomsScreen
import watch.katsodi.app.ui.screens.SettingsScreen
import watch.katsodi.app.ui.screens.SignInScreen
import watch.katsodi.app.ui.screens.UpdateRequiredScreen
import watch.katsodi.app.ui.theme.K

private data class Destination(val route: Any, val labelKey: String, val icon: String)

private val destinations = listOf(
    Destination(Routes.Home, "navHome", "home"),
    Destination(Routes.Rooms, "androidNavRooms", "rooms"),
    Destination(Routes.Fandoms, "navFandoms", "fandoms"),
    Destination(Routes.Music, "navMusic", "music"),
    Destination(Routes.Library, "navLibrary", "library"),
)

/** The phone's bottom bar: Mine lives in the account sheet, next to the profile. */
private val barDestinations = destinations.filter { it.route != Routes.Library }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppShell(vm: ShellViewModel) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val auth by vm.auth.collectAsStateWithLifecycle()
    val server by vm.server.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val pending by vm.pendingLink.collectAsStateWithLifecycle()
    val recovered by vm.library.health.collectAsStateWithLifecycle()
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    val width = LocalConfiguration.current.screenWidthDp
    val phone = width < 600

    val roomSession by vm.sessions.current.collectAsStateWithLifecycle()
    // The mark moves while music plays: the personal player, or a music room you are in.
    val tuneNow by vm.tune.ui.collectAsStateWithLifecycle()
    val roomPlaying = roomSession?.let { session ->
        androidx.compose.runtime.key(session.roomId) {
            val snap by session.snapshot.collectAsStateWithLifecycle()
            val play by session.playback.ui.collectAsStateWithLifecycle()
            snap?.room?.format == watch.katsodi.app.domain.RoomFormat.Music && play.playing
        }
    } == true
    val musicPlaying = tuneNow.playing || roomPlaying
    val inPip = watch.katsodi.app.LocalInPip.current
    val onRoomScreen = destination.isRoute(Routes.Room("x"))
    // Picture-in-Picture while on another screen: only the room's player.
    roomSession?.let { session ->
        if (inPip && !onRoomScreen) {
            watch.katsodi.app.ui.room.PipPlayer(session, vm.playerHost)
            return
        }
    }

    if (server == ServerStatus.UpdateRequired) {
        UpdateRequiredScreen()
        return
    }

    fun navigateTop(route: Any) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Deep links (spec 10.6). Invitations and profiles need an account: the
    // link waits as pending until sign-in, then applies (desktop pendingLink).
    val signedIn = auth is AuthState.SignedIn
    LaunchedEffect(pending, signedIn) {
        val link = pending ?: return@LaunchedEffect
        when (link.route) {
            DeepLink.Route.Fandom -> {
                if (vm.bundled.fandom(link.id) != null) nav.navigate(Routes.FandomPage(link.id))
                vm.consumeLink()
            }
            DeepLink.Route.Room -> {
                nav.navigate(Routes.Room(link.id))
                vm.consumeLink()
            }
            DeepLink.Route.Profile, DeepLink.Route.Invite -> when {
                auth is AuthState.Starting || auth is AuthState.Authenticating -> Unit
                !signedIn -> if (!destination.isRoute(Routes.SignIn)) nav.navigate(Routes.SignIn)
                link.route == DeepLink.Route.Profile -> {
                    vm.consumeLink()
                    nav.navigate(Routes.Profile(link.id))
                }
                else -> {
                    vm.consumeLink()
                    vm.redeemInvite(link.id)?.let { nav.navigate(Routes.Room(it)) }
                }
            }
        }
    }
    val shared by vm.sharedLink.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        val url = shared ?: return@LaunchedEffect
        vm.consumeShare()
        nav.navigate(Routes.CreateRoom(url = url))
    }
    val openRoom: (String) -> Unit = { nav.navigate(Routes.Room(it)) }
    val openProfile: (String) -> Unit = { nav.navigate(Routes.Profile(it)) }
    val openFandom: (String) -> Unit = { nav.navigate(Routes.FandomPage(it)) }
    val signIn: () -> Unit = { nav.navigate(Routes.SignIn) }

    val isTop = destinations.any { destination.isRoute(it.route) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ambient = remember { AmbientState() }

    androidx.compose.runtime.CompositionLocalProvider(LocalAmbient provides ambient) {
    AmbientBackdrop(ambient, adaptive = settings.backdrop == watch.katsodi.app.data.prefs.Backdrop.Adaptive, Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize()) {
        if (!phone && !ShellChrome.hidden.value) {
            NavigationRail(
                containerColor = c.railFill,
                modifier = Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing),
                header = { LogoMark(musicPlaying) },
            ) {
                (destinations + Destination(Routes.Friends, "navFriends", "friends")).forEach { d ->
                    val selected = destination.isRoute(d.route)
                    NavigationRailItem(
                        selected = selected,
                        onClick = { navigateTop(d.route) },
                        icon = { NavIcon(d.icon, selected) },
                        label = railLabel(width >= 840, s[d.labelKey]),
                        // The lime "you are here" (olive on Paper), on the neutral pill.
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = c.accent, unselectedIconColor = c.muted,
                            selectedTextColor = c.text, unselectedTextColor = c.muted, indicatorColor = c.selected,
                        ),
                    )
                }
                Spacer(Modifier.weight(1f))
                NavigationRailItem(
                    selected = destination.isRoute(Routes.Search),
                    onClick = { nav.navigate(Routes.Search) },
                    icon = { Icon(KIcons.get("search"), contentDescription = s["navSearch"]) },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = c.text, unselectedIconColor = c.muted, indicatorColor = c.selected,
                    ),
                )
                NavigationRailItem(
                    selected = destination.isRoute(Routes.Settings),
                    onClick = { navigateTop(Routes.Settings) },
                    icon = { Icon(KIcons.get("settings", KIcons.Weight.Fill), contentDescription = s["navSettings"]) },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = c.text, unselectedIconColor = c.muted, indicatorColor = c.selected,
                    ),
                )
                AccountButton(auth, server) { accountOpen = true }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (phone && isTop) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = gutter() - 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LogoMark(musicPlaying)
                    Text("Katsodi", color = c.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    KIconButton(KIcons.get("search"), s["navSearch"], { nav.navigate(Routes.Search) })
                    AccountButton(auth, server) { accountOpen = true }
                }
            } else if (!phone) {
                Spacer(Modifier.statusBarsPadding())
            }
            if (server == ServerStatus.Offline) {
                OfflineBanner(onRetry = vm::retryServer)
            }
            // The bars below float over the page: it runs under their fade by FLOAT_OVERLAP.
            var barsHeight by remember { mutableIntStateOf(0) }
            val density = androidx.compose.ui.platform.LocalDensity.current
            val under = with(density) { (barsHeight.toDp() - FLOAT_OVERLAP).coerceAtLeast(0.dp) }
            Box(Modifier.weight(1f)) {
            Box(Modifier.fillMaxSize().padding(bottom = under)) {
                // Screens rise and fade in, as on desktop; none with reduced motion.
                val still = K.motion.still
                NavHost(
                    nav,
                    startDestination = Routes.Home,
                    enterTransition = {
                        if (still) androidx.compose.animation.EnterTransition.None
                        else androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(260, delayMillis = 60)) +
                            androidx.compose.animation.slideInVertically(
                                androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                            ) { it / 28 }
                    },
                    exitTransition = {
                        if (still) androidx.compose.animation.ExitTransition.None
                        else androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140))
                    },
                    popEnterTransition = {
                        if (still) androidx.compose.animation.EnterTransition.None
                        else androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240, delayMillis = 40)) +
                            androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(300), initialScale = 0.98f)
                    },
                    popExitTransition = {
                        if (still) androidx.compose.animation.ExitTransition.None
                        else androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                            androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220)) { it / 28 }
                    },
                ) {
                    composable<Routes.Home> {
                        HomeScreen(
                            vm,
                            onFandom = openFandom,
                            onAllFandoms = { navigateTop(Routes.Fandoms) },
                            onAllRooms = { navigateTop(Routes.Rooms) },
                            onRoom = openRoom,
                            onCreate = { nav.navigate(Routes.CreateRoom()) },
                            onSearch = { nav.navigate(Routes.Search) },
                            onDraft = { nav.navigate(Routes.CreateRoom(draftId = it)) },
                            onMusic = { vm.pendingMusicShelf = it; navigateTop(Routes.Music) },
                            onSignIn = signIn,
                        )
                    }
                    composable<Routes.Rooms> {
                        RoomsScreen(vm, onRoom = openRoom, onCreate = { nav.navigate(Routes.CreateRoom()) }, onSignIn = signIn)
                    }
                    composable<Routes.Fandoms> { FandomsScreen(vm, onFandom = openFandom) }
                    composable<Routes.FandomPage> { entry ->
                        val id = entry.toRoute<Routes.FandomPage>().id
                        FandomPageScreen(
                            vm,
                            id = id,
                            onBack = { nav.popBackStack() },
                            onRoom = openRoom,
                            onCreate = { nav.navigate(Routes.CreateRoom(fandomId = id)) },
                        )
                    }
                    composable<Routes.Music> { MusicScreen(vm, onRoom = openRoom, onSignIn = signIn) }
                    composable<Routes.Library> {
                        LibraryScreen(
                            vm,
                            onFandom = openFandom,
                            onRoom = openRoom,
                            onDraft = { nav.navigate(Routes.CreateRoom(draftId = it)) },
                            onCreate = { nav.navigate(Routes.CreateRoom()) },
                        )
                    }
                    composable<Routes.Friends> { FriendsScreen(vm, onProfile = openProfile, onSignIn = signIn) }
                    composable<Routes.Room> {
                        RoomScreen(vm, onBack = { nav.popBackStack() }, onSignIn = signIn, onProfile = openProfile)
                    }
                    composable<Routes.Profile> { entry ->
                        val username = entry.toRoute<Routes.Profile>().username
                        ProfileScreen(
                            vm,
                            username = username,
                            onBack = { nav.popBackStack() },
                            onEdit = { nav.navigate(Routes.EditProfile(username)) },
                            onFandom = openFandom,
                            onProfile = openProfile,
                        )
                    }
                    composable<Routes.EditProfile> { entry ->
                        EditProfileScreen(vm, entry.toRoute<Routes.EditProfile>().username, onBack = { nav.popBackStack() })
                    }
                    composable<Routes.Search> {
                        SearchScreen(
                            vm,
                            onClose = { nav.popBackStack() },
                            onRoom = openRoom,
                            onFandom = openFandom,
                            onWatchTogether = { url, title -> nav.navigate(Routes.CreateRoom(url = url, name = title.take(80))) },
                            onSignIn = signIn,
                        )
                    }
                    composable<Routes.CreateRoom> { entry ->
                        val route = entry.toRoute<Routes.CreateRoom>()
                        CreateRoomScreen(
                            vm,
                            initialUrl = route.url,
                            initialName = route.name,
                            initialFandom = route.fandomId,
                            draftId = route.draftId,
                            onBack = { nav.popBackStack() },
                            onCreated = { id ->
                                nav.popBackStack()
                                nav.navigate(Routes.Room(id))
                            },
                            onDraftSaved = {
                                nav.popBackStack()
                                navigateTop(Routes.Library)
                            },
                            onSignIn = signIn,
                        )
                    }
                    composable<Routes.SignIn> { SignInScreen(vm, onDone = { nav.popBackStack() }) }
                    composable<Routes.Settings> {
                        SettingsScreen(
                            vm,
                            onSignIn = signIn,
                            onBack = { nav.popBackStack() },
                            onEditProfile = { username -> nav.navigate(Routes.EditProfile(username)) },
                        )
                    }
                }
                roomSession?.let { session ->
                    if (!onRoomScreen) {
                        watch.katsodi.app.ui.room.MiniPlayer(session, vm.playerHost) {
                            nav.navigate(Routes.Room(session.roomId)) { launchSingleTop = true }
                        }
                    }
                }
            }
            val fade = c.background
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .onSizeChanged { barsHeight = it.height }
                    .drawBehind {
                        drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to fade.copy(alpha = 0f),
                                (FLOAT_OVERLAP.toPx() / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f) to fade.copy(alpha = 0.88f),
                                1f to fade.copy(alpha = 0.97f),
                            ),
                        )
                    }
                    .padding(top = if (barsHeight > 0) FLOAT_OVERLAP else 0.dp),
            ) {
            roomSession?.let { session ->
                if (!onRoomScreen) {
                    val snap = session.snapshot.collectAsStateWithLifecycle().value
                    val musicRoom = snap?.joined == true && snap.room.format == watch.katsodi.app.domain.RoomFormat.Music
                    watch.katsodi.app.ui.room.NowBar(
                        session,
                        onReturn = { nav.navigate(Routes.Room(session.roomId)) { launchSingleTop = true } },
                        onLeft = { vm.sessions.close(session.roomId) },
                        // Without the bottom navigation the bar sits above the gesture area itself.
                        modifier = if (phone && isTop) Modifier else Modifier.navigationBarsPadding(),
                        audioHost = if (musicRoom) vm.playerHost else null,
                    )
                }
            }
            val tuneUi by vm.tune.ui.collectAsStateWithLifecycle()
            val notifications = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
            ) { }
            LaunchedEffect(tuneUi.active) {
                if (!tuneUi.active) return@LaunchedEffect
                // The media session's notification: asked at the first music playback (Android 13+).
                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                watch.katsodi.app.media.TuneService.start(context)
            }
            val inRoom = destination.isRoute(Routes.Room("x"))
            // Audio-only players stay attached and 1 dp visible: a music room you are in
            // (on another screen) or, without a room, the personal player. A video room's
            // mini player holds the WebView itself.
            if (tuneUi.active && !inRoom) {
                TuneBar(
                    vm.tune,
                    onOpen = { nowPlaying = true },
                    modifier = if (phone && isTop) Modifier else Modifier.navigationBarsPadding(),
                    audioHost = if (roomSession == null) vm.playerHost else null,
                )
            }
            if (phone && isTop) {
                NavigationBar(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    tonalElevation = 0.dp,
                    modifier = Modifier.navigationBarsPadding(),
                ) {
                    val colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = c.accent, unselectedIconColor = c.muted,
                        selectedTextColor = c.text, unselectedTextColor = c.muted,
                        indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    )
                    barDestinations.forEachIndexed { index, d ->
                        // Search sits in the middle: it opens over the page, as the top row's button does.
                        if (index == barDestinations.size / 2) {
                            NavigationBarItem(
                                selected = false,
                                onClick = { nav.navigate(Routes.Search) },
                                icon = { Icon(KIcons.get("search"), contentDescription = null) },
                                label = { Text(s["navSearch"], maxLines = 1) },
                                colors = colors,
                            )
                        }
                        NavigationBarItem(
                            selected = destination.isRoute(d.route),
                            onClick = { navigateTop(d.route) },
                            icon = { NavIcon(d.icon, destination.isRoute(d.route)) },
                            label = { Text(s[d.labelKey], maxLines = 1) },
                            colors = colors,
                        )
                    }
                }
            }
            }
            }
        }
    }

    }
    }

    if (nowPlaying) NowPlayingSheet(vm.tune, loadLyrics = vm::lyrics, onDismiss = { nowPlaying = false })

    if (accountOpen) {
        ModalBottomSheet(onDismissRequest = { accountOpen = false }, containerColor = c.surfaceElevated) {
            AccountSheet(
                auth = auth,
                server = server,
                onNavigate = { route ->
                    accountOpen = false
                    when (route) {
                        Routes.SignIn, is Routes.Profile -> nav.navigate(route)
                        else -> navigateTop(route)
                    }
                },
                onDiscord = { openExternal(context, Links.DISCORD) },
                onSignOut = {
                    accountOpen = false
                    vm.signOut()
                },
            )
        }
    }

    val noticeKey = notice ?: if (recovered == watch.katsodi.app.data.library.LibraryHealth.Recovered) "libraryRecovered" else null
    if (noticeKey != null) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
            StateMessage(s[noticeKey], action = s["close"], onAction = {
                vm.dismissNotice()
                vm.library.acknowledgeRecovery()
            })
        }
    }
}

/** Typed routes are serialized under their class name ("…Routes.FandomPage/{id}"). */
/** Matches by the route's serializer (Navigation's own check): class names change under R8. */
private fun NavDestination?.isRoute(route: Any): Boolean =
    this?.hasRoute(route::class) == true

private fun railLabel(show: Boolean, text: String): (@Composable () -> Unit)? =
    if (show) {
        { Text(text) }
    } else {
        null
    }

@Composable
private fun LogoMark(playing: Boolean = false) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        KatsodiMark(Modifier.size(30.dp), playing = playing)
    }
}

/**
 * The Katsodi mark, drawn from the brand file (desktop/resources/icons/logo.svg,
 * a 64-unit square): a lime rounded square turned -8° with five sound bars. The same
 * lime in every palette: it is the logo, not a theme colour. While music plays the
 * bars move like a level meter and the square sways a little (still with reduced motion).
 */
@Composable
fun KatsodiMark(modifier: Modifier = Modifier, playing: Boolean = false) {
    val still = watch.katsodi.app.ui.theme.K.motion.still
    val live = playing && !still
    // 0 at rest; eases to 1 while playing so the bars never jump.
    val level by androidx.compose.animation.core.animateFloatAsState(if (live) 1f else 0f, androidx.compose.animation.core.tween(420), label = "level")
    val clock = androidx.compose.animation.core.rememberInfiniteTransition(label = "mark")
    val phase by if (live || level > 0f) {
        clock.animateFloat(
            0f, (2 * Math.PI).toFloat(),
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.LinearEasing),
            ),
            label = "phase",
        )
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }
    androidx.compose.foundation.Canvas(modifier) {
        val unit = size.minDimension / 64f
        val sway = level * 3f * kotlin.math.sin(phase)
        rotate(-8f + sway) {
            drawRoundRect(
                color = Color(0xFFD8F18C),
                topLeft = Offset(4f * unit, 4f * unit),
                size = Size(56f * unit, 56f * unit),
                cornerRadius = CornerRadius(17f * unit),
            )
        }
        // M16 28v8 m8-14v20 m8-26v32 m8-22v12 m8-16v20 (round caps, width 3).
        listOf(16f to (28f to 36f), 24f to (22f to 42f), 32f to (16f to 48f), 40f to (26f to 38f), 48f to (22f to 42f))
            .forEachIndexed { i, (x, ys) ->
                val mid = (ys.first + ys.second) / 2f
                val half = (ys.second - ys.first) / 2f
                // Each bar on its own beat: between 35 % and 130 % of its drawn length.
                val wave = kotlin.math.sin(phase * (1f + i * 0.37f) + i * 1.7f)
                val k = 1f + level * (0.475f * wave - 0.175f)
                val h = (half * k).coerceIn(2f, 22f)
                drawLine(
                    color = Color(0xFF11150E),
                    start = Offset(x * unit, (mid - h) * unit),
                    end = Offset(x * unit, (mid + h) * unit),
                    strokeWidth = 3f * unit,
                    cap = StrokeCap.Round,
                )
            }
    }
}

@Composable
private fun AccountButton(auth: AuthState, server: ServerStatus, onClick: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val name = (auth as? AuthState.SignedIn)?.account?.displayName
    val dot = when (server) {
        ServerStatus.Online -> c.success
        ServerStatus.Offline -> c.warning
        ServerStatus.Unconfigured -> c.danger
        else -> c.faint
    }
    val statusKey = when (server) {
        ServerStatus.Online -> "serverOnline"
        ServerStatus.Offline -> "serverOffline"
        ServerStatus.Unconfigured -> "serverUnconfigured"
        else -> "loading"
    }
    Box(
        Modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = s["androidAccountSheet"] + ". " + s[statusKey] },
        contentAlignment = Alignment.Center,
    ) {
        if (name != null) {
            Avatar(name, 32.dp)
        } else {
            Icon(KIcons.get("user", KIcons.Weight.Fill), contentDescription = null, tint = c.muted, modifier = Modifier.size(24.dp))
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(8.dp).size(10.dp)
                .background(dot, CircleShape).border(2.dp, c.background, CircleShape),
        )
    }
}

@Composable
private fun AccountSheet(
    auth: AuthState,
    server: ServerStatus,
    onNavigate: (Any) -> Unit,
    onDiscord: () -> Unit,
    onSignOut: () -> Unit,
) {
    val c = K.colors
    val s = K.strings
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val profile = (auth as? AuthState.SignedIn)?.account?.username?.takeIf { it.isNotEmpty() }?.let { Routes.Profile(it) }
        when (auth) {
            is AuthState.SignedIn -> {
                // The account card opens your own profile.
                Row(
                    Modifier.fillMaxWidth().clip(Shapes.small)
                        .then(if (profile != null) Modifier.clickable(role = Role.Button) { onNavigate(profile) } else Modifier)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(auth.account.displayName, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(auth.account.displayName, color = c.text, style = MaterialTheme.typography.titleMedium)
                        if (auth.account.username.isNotEmpty()) {
                            Text("@" + auth.account.username, color = c.muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            else -> Text(s["accountSignedOut"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            s[
                when (server) {
                    ServerStatus.Online -> "serverOnline"
                    ServerStatus.Offline -> "serverOffline"
                    ServerStatus.Unconfigured -> "serverUnconfigured"
                    else -> "loading"
                },
            ],
            color = c.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(4.dp))
        if (profile != null) {
            KButton(s["androidMyProfile"], { onNavigate(profile) }, Modifier.fillMaxWidth(), icon = "user")
        }
        // Mine is local: it works signed out too.
        KButton(s["navLibrary"], { onNavigate(Routes.Library) }, Modifier.fillMaxWidth(), icon = "library")
        KButton(s["navFriends"], { onNavigate(Routes.Friends) }, Modifier.fillMaxWidth(), icon = "friends")
        KButton(s["navSettings"], { onNavigate(Routes.Settings) }, Modifier.fillMaxWidth(), icon = "settings")
        KButton(s["freeWatchJoin"], onDiscord, Modifier.fillMaxWidth(), icon = "discord")
        if (auth is AuthState.SignedIn) {
            KButton(s["signOut"], onSignOut, Modifier.fillMaxWidth(), kind = ButtonKind.Quiet, icon = "leave")
        } else {
            KButton(s["signIn"], { onNavigate(Routes.SignIn) }, Modifier.fillMaxWidth(), kind = ButtonKind.Accent, icon = "signin")
        }
    }
}

@Composable
private fun OfflineBanner(onRetry: () -> Unit) {
    val c = K.colors
    val s = K.strings
    Row(
        Modifier.fillMaxWidth().padding(horizontal = gutter(), vertical = 6.dp)
            .background(c.warning.copy(alpha = 0.14f), Shapes.small).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s["serverOffline"], color = c.warning, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        KIconButton(KIcons.get("repeat"), s["retry"], onRetry, tint = c.warning)
    }
}

/** The shell's own navigation steps aside while a video plays fullscreen (ImmersiveEffect). */
object ShellChrome {
    val hidden = androidx.compose.runtime.mutableStateOf(false)
}

/** How far a page runs under the floating bars' fade. */
private val FLOAT_OVERLAP = 24.dp

/**
 * A navigation icon: outlined at rest, filled when chosen, with a small hop
 * as it becomes the current page (still with reduced motion).
 */
@Composable
private fun NavIcon(name: String, selected: Boolean) {
    val still = K.motion.still
    val hop = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected && !still) {
            hop.snapTo(0.8f)
            hop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 500f))
        }
    }
    androidx.compose.animation.Crossfade(selected, animationSpec = androidx.compose.animation.core.tween(if (still) 0 else 180), label = "nav") { on ->
        Icon(
            KIcons.get(name, if (on) KIcons.Weight.Fill else KIcons.Weight.Regular),
            contentDescription = null,
            modifier = Modifier.graphicsLayer { scaleX = hop.value; scaleY = hop.value },
        )
    }
}
