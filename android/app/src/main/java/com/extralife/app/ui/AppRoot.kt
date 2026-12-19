package com.extralife.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.extralife.app.R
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

private data class Tab(val route: String, val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab("gallery", R.string.tab_gallery, Icons.Outlined.PhotoLibrary),
    Tab("archive", R.string.tab_archive, Icons.Outlined.Inventory2),
    Tab("recovery", R.string.tab_restore, Icons.Outlined.CloudDownload),
    Tab("settings", R.string.tab_settings, Icons.Outlined.Settings),
)

/**
 * La app se abre como una galería normal. Solo pide acceso a las fotos; la conexión con el PC («tu nube»)
 * se sugiere después, con opción de hacerlo ahora, más tarde o nunca.
 */
@Composable
fun AppRoot(externalRoute: String?, onExternalRouteHandled: () -> Unit) {
    val vm: MainViewModel = viewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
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
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (tabs.any { it.route == current }) {
                NavigationBar {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = current == t.route,
                            onClick = { nav.navigate(t.route) { popUpTo("gallery"); launchSingleTop = true } },
                            icon = { Icon(t.icon, null) },
                            label = { Text(stringResource(t.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (ui.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            NavHost(nav, startDestination = "gallery") {
                composable("gallery") {
                    GalleryScreen(vm, access,
                        onOpen = { nav.navigate("view/$it") },
                        onActivity = { nav.navigate("activity") },
                        onFree = { nav.navigate("free") },
                        onConnect = { nav.navigate("pair") },
                        onRequestMore = { permissionLauncher.launch(Permissions.mediaRequest()) })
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
                composable("free") { FreeSpaceScreen(vm, onBack = { nav.popBackStack() }) }
                composable("activity") { ActivityScreen(vm, onBack = { nav.popBackStack() }) }
                composable("pair") {
                    PairScreen(vm, onDone = { nav.navigate("gallery") { popUpTo("gallery") { inclusive = true } } },
                        onSkip = { nav.popBackStack() })
                }
                composable("view/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    ViewerScreen(vm, entry.arguments!!.getLong("id"), onBack = { nav.popBackStack() },
                        onConnect = { nav.navigate("pair") })
                }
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
