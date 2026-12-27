package com.extralife.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.extralife.app.R
import com.extralife.app.data.db.ItemState
import com.extralife.app.ui.components.FloatingNavBar
import com.extralife.app.ui.components.LocalBottomInset
import com.extralife.app.ui.components.LocalNavScope
import com.extralife.app.ui.components.LocalSharedScope
import com.extralife.app.ui.components.NavItem
import com.extralife.app.ui.components.TransferPill
import com.extralife.app.ui.screens.ActivityScreen
import com.extralife.app.ui.screens.ArchiveScreen
import com.extralife.app.ui.screens.ConnectPcSheet
import com.extralife.app.ui.screens.FreeSpaceScreen
import com.extralife.app.ui.screens.GalleryScreen
import com.extralife.app.ui.screens.OnboardingScreen
import com.extralife.app.ui.screens.PairScreen
import com.extralife.app.ui.screens.RecoveryScreen
import com.extralife.app.ui.screens.SettingsScreen
import com.extralife.app.ui.screens.ViewerScreen
import com.extralife.app.ui.theme.Motion

private val tabRoutes = listOf("gallery", "archive", "recovery", "settings")

// Transiciones: entre pestañas, fundido con leve escala; pantallas de detalle, suben desde abajo.
private fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(): EnterTransition {
    val toTab = targetState.destination.route in tabRoutes
    return if (toTab) fadeIn(tween(Motion.DURATION, easing = Motion.EmphasizedDecelerate)) +
            scaleIn(tween(Motion.DURATION, easing = Motion.EmphasizedDecelerate), initialScale = .96f)
    else fadeIn(tween(Motion.DURATION)) + slideInVertically(tween(Motion.DURATION, easing = Motion.EmphasizedDecelerate)) { it / 10 }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(): ExitTransition =
    fadeOut(tween(Motion.DURATION / 2, easing = Motion.EmphasizedAccelerate)) +
            scaleOut(tween(Motion.DURATION, easing = Motion.EmphasizedAccelerate), targetScale = 1.02f)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popExit(): ExitTransition {
    val fromTab = initialState.destination.route in tabRoutes
    return if (fromTab) fadeOut(tween(Motion.DURATION / 2))
    else fadeOut(tween(Motion.DURATION / 2)) + slideOutVertically(tween(Motion.DURATION, easing = Motion.EmphasizedAccelerate)) { it / 10 }
}

/**
 * La app se abre como una galería normal. Solo pide acceso a las fotos; la conexión con el PC («tu nube»)
 * se sugiere después, con opción de hacerlo ahora, más tarde o nunca.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppRoot(externalRoute: String?, onExternalRouteHandled: () -> Unit) {
    val vm: MainViewModel = viewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    var access by remember { mutableStateOf(Permissions.mediaAccess(ctx)) }
    var promptDismissedThisSession by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        access = Permissions.mediaAccess(ctx)
        if (access != MediaAccess.NONE) vm.scanNowInApp()
        vm.refreshServer()
        onPauseOrDispose { }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = Permissions.mediaAccess(ctx)
        if (access != MediaAccess.NONE) vm.scanNowInApp()
    }

    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.toast(null) }
    }
    LaunchedEffect(externalRoute, access) {
        if (access != MediaAccess.NONE) externalRoute?.let { nav.navigate(it) { launchSingleTop = true }; onExternalRouteHandled() }
    }
    LaunchedEffect(ui.route) {
        if (ui.route == "recovery_check") {
            nav.navigate("recovery") { popUpTo("gallery") }
            vm.consumeRoute()
        }
    }

    // Si la app se cerró por un error la última vez, se muestra para poder enviarlo.
    CrashReportDialog()

    // 1) Única pantalla previa: el acceso a las fotos (como cualquier galería).
    if (access == MediaAccess.NONE) {
        OnboardingScreen(onRequest = {
            val extra = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
            permissionLauncher.launch(Permissions.mediaRequest() + extra)
        })
        return
    }

    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val onTab = current in tabRoutes
    val pending = summary.filter { it.state == ItemState.QUEUED || it.state == ItemState.UPLOADING || it.state == ItemState.RESTORING }
        .sumOf { it.count }
    val navItems = listOf(
        NavItem("gallery", stringResource(R.string.tab_gallery), Icons.Outlined.PhotoLibrary),
        NavItem("archive", stringResource(R.string.tab_archive), Icons.Outlined.Inventory2),
        NavItem("recovery", stringResource(R.string.tab_restore), Icons.Outlined.CloudDownload),
        NavItem("settings", stringResource(R.string.tab_settings), Icons.Outlined.Settings),
    )

    Box(Modifier.fillMaxSize()) {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalSharedScope provides this, LocalBottomInset provides 112.dp) {
                NavHost(
                    nav, startDestination = "gallery", modifier = Modifier.fillMaxSize(),
                    enterTransition = { enter() }, exitTransition = { exit() },
                    popEnterTransition = { fadeIn(tween(Motion.DURATION)) }, popExitTransition = { popExit() },
                ) {
                    composable("gallery") {
                        CompositionLocalProvider(LocalNavScope provides this) {
                            GalleryScreen(vm, access,
                                onOpen = { nav.navigate("view/$it") },
                                onSearch = { nav.navigate("search") },
                                onPeople = { nav.navigate("people") },
                                onActivity = { nav.navigate("activity") },
                                onFree = { nav.navigate("free") },
                                onConnect = { nav.navigate("pair") },
                                onRequestMore = { permissionLauncher.launch(Permissions.mediaRequest()) })
                        }
                    }
                    composable("archive") {
                        ArchiveScreen(vm, onFree = { nav.navigate("free") }, onConnect = { nav.navigate("pair") },
                            onGrantLocation = { permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION)) })
                    }
                    composable("recovery") { RecoveryScreen(vm, onPair = { nav.navigate("pair") }) }
                    composable("settings") {
                        SettingsScreen(vm, onPair = { nav.navigate("pair") }, onActivity = { nav.navigate("activity") },
                            onPermissions = { permissionLauncher.launch(Permissions.mediaRequest() + Manifest.permission.ACCESS_MEDIA_LOCATION) })
                    }
                    composable("search") {
                        com.extralife.app.ui.screens.SearchScreen(vm, onBack = { nav.popBackStack() },
                            onOpen = { nav.navigate("view/$it?search=true") }, onConnect = { nav.navigate("pair") },
                            onPerson = { nav.navigate("person/$it") })
                    }
                    composable("people") {
                        com.extralife.app.ui.screens.PeopleScreen(vm, onBack = { nav.popBackStack() },
                            onOpen = { nav.navigate("person/$it") }, onConnect = { nav.navigate("pair") })
                    }
                    composable("person/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        com.extralife.app.ui.screens.PersonScreen(vm, entry.arguments!!.getLong("id"), onBack = { nav.popBackStack() },
                            onOpen = { nav.navigate("view/$it?person=true") })
                    }
                    composable("free") { FreeSpaceScreen(vm, onBack = { nav.popBackStack() }) }
                    composable("activity") { ActivityScreen(vm, onBack = { nav.popBackStack() }) }
                    composable("pair") {
                        PairScreen(vm, onDone = { nav.navigate("gallery") { popUpTo("gallery") { inclusive = true } } },
                            onSkip = { nav.popBackStack() })
                    }
                    composable("edit/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments!!.getLong("id")
                        // Fotos → editor de fotos · Vídeos → editor de vídeo
                        if (vm.items.value.firstOrNull { it.id == id }?.mediaType == "video")
                            com.extralife.app.edit.VideoEditorScreen(vm, id, onClose = { nav.popBackStack() })
                        else com.extralife.app.edit.EditorScreen(vm, id, onClose = { nav.popBackStack() })
                    }
                    composable(
                        "view/{id}?search={search}&person={person}", arguments = listOf(navArgument("id") { type = NavType.LongType },
                            navArgument("search") { type = NavType.BoolType; defaultValue = false },
                            navArgument("person") { type = NavType.BoolType; defaultValue = false }),
                        enterTransition = { fadeIn(tween(Motion.DURATION)) }, popExitTransition = { fadeOut(tween(Motion.DURATION)) },
                    ) { entry ->
                        CompositionLocalProvider(LocalNavScope provides this) {
                            ViewerScreen(vm, entry.arguments!!.getLong("id"), onBack = { nav.popBackStack() },
                                onConnect = { nav.navigate("pair") }, onEdit = { id -> nav.navigate("edit/$id") },
                                fromSearch = entry.arguments!!.getBoolean("search"),
                                fromPerson = entry.arguments!!.getBoolean("person"))
                        }
                    }
                }
            }
        }

        if (ui.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))

        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            SnackbarHost(snackbar)
            AnimatedVisibility(onTab && pending > 0,
                enter = fadeIn() + slideInVertically(Motion.bouncy()) { it }, exit = fadeOut() + slideOutVertically { it }) {
                val paused = settings.transfersPaused
                TransferPill(stringResource(if (paused) R.string.transfer_pill_paused else R.string.transfer_pill, pending), onClick = {
                    nav.navigate("archive") { popUpTo("gallery"); launchSingleTop = true }
                }, Modifier.padding(bottom = 4.dp), paused = paused,
                    onTogglePause = { if (paused) vm.resumeTransfers() else vm.pauseTransfers() })
            }
            AnimatedVisibility(onTab,
                enter = fadeIn(tween(Motion.DURATION)) + slideInVertically(tween(Motion.DURATION, easing = Motion.EmphasizedDecelerate)) { it },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(Motion.DURATION, easing = Motion.EmphasizedAccelerate)) { it }) {
                FloatingNavBar(navItems, current, onSelect = { route ->
                    nav.navigate(route) { popUpTo("gallery"); launchSingleTop = true }
                })
            }
        }
    }

    // 2) Sugerencia de conectar el PC, una vez dentro de la galería.
    val loaded by vm.settingsLoaded.collectAsStateWithLifecycle()
    val showPrompt = loaded && pairing == null && !settings.pcPromptNever && settings.pcPromptLaterUntil < System.currentTimeMillis() &&
            !promptDismissedThisSession && current == "gallery"
    if (showPrompt) {
        ConnectPcSheet(
            onConnect = { promptDismissedThisSession = true; nav.navigate("pair") },
            onLater = { promptDismissedThisSession = true; vm.pcPromptLater() },
            onNever = { promptDismissedThisSession = true; vm.pcPromptNever() },
        )
    }
}
