package io.github.reveny.injector.ui

import android.app.Activity
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.reveny.injector.R
import io.github.reveny.injector.core.spoof.PackageSpoofer
import io.github.reveny.injector.core.spoof.SpoofResult
import io.github.reveny.injector.ui.screens.InjectionScreen
import io.github.reveny.injector.ui.screens.LogsScreen
import io.github.reveny.injector.ui.screens.OverviewScreen
import io.github.reveny.injector.ui.screens.SettingsScreen
import io.github.reveny.injector.ui.theme.AppSettings
import io.github.reveny.injector.ui.theme.SettingsRepository
import kotlinx.coroutines.launch

private enum class TopDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    INJECTION(
        route = "injection",
        labelRes = R.string.injection,
        selectedIcon = Icons.Filled.Memory,
        unselectedIcon = Icons.Outlined.Memory
    ),
    OVERVIEW(
        route = "overview",
        labelRes = R.string.overview,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    LOGS(
        route = "logs",
        labelRes = R.string.logs,
        selectedIcon = Icons.Filled.Terminal,
        unselectedIcon = Icons.Outlined.Terminal
    )
}

private const val ROUTE_SETTINGS = "settings"

@Composable
fun GuiInjectorApp(
    settings: AppSettings,
    initialOldPackageToUninstall: String? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val showBottomBar = TopDestination.entries.any { dest ->
        currentDestination?.hierarchy?.any { it.route == dest.route } == true
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var oldPackagePrompt by remember(initialOldPackageToUninstall) {
        mutableStateOf(initialOldPackageToUninstall)
    }
    var isSpoofing by remember { mutableStateOf(false) }

    val showFirstLaunchSpoofPrompt = !PackageSpoofer.isSpoofed(context) &&
        !settings.hasSeenSpoofPrompt &&
        !isSpoofing &&
        oldPackagePrompt == null

    val cancelledMsg = stringResource(R.string.spoof_cancelled)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                NavigationBar {
                    TopDestination.entries.forEach { dest ->
                        val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = stringResource(dest.labelRes)
                                )
                            },
                            label = { Text(stringResource(dest.labelRes)) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            NavHost(
                navController = navController,
                startDestination = TopDestination.OVERVIEW.route
            ) {
                composable(TopDestination.INJECTION.route) {
                    InjectionScreen()
                }
                composable(TopDestination.OVERVIEW.route) {
                    OverviewScreen(
                        onOpenSettings = {
                            navController.navigate(ROUTE_SETTINGS) {
                                launchSingleTop = true
                            }
                        }
                    )
                }
                composable(TopDestination.LOGS.route) {
                    LogsScreen()
                }
                composable(ROUTE_SETTINGS) {
                    SettingsScreen(
                        settings = settings,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }

    if (oldPackagePrompt != null) {
        val oldPkg = oldPackagePrompt!!
        AlertDialog(
            onDismissRequest = { oldPackagePrompt = null },
            shape = RoundedCornerShape(28.dp),
            icon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
            title = { Text(stringResource(R.string.uninstall_old_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.uninstall_old_body,
                        context.packageName,
                        oldPkg
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        oldPackagePrompt = null
                        if (activity != null) {
                            PackageSpoofer.requestUninstallPackage(activity, oldPkg)
                        }
                    }
                ) {
                    Text(stringResource(R.string.uninstall_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { oldPackagePrompt = null }) {
                    Text(stringResource(R.string.later))
                }
            }
        )
    } else if (showFirstLaunchSpoofPrompt) {
        AlertDialog(
            onDismissRequest = { SettingsRepository.markSpoofPromptSeen() },
            shape = RoundedCornerShape(28.dp),
            icon = { Icon(Icons.Rounded.Shield, contentDescription = null) },
            title = { Text(stringResource(R.string.spoof_prompt_title)) },
            text = { Text(stringResource(R.string.spoof_prompt_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        SettingsRepository.markSpoofPromptSeen()
                        if (activity == null) return@Button
                        isSpoofing = true
                        scope.launch {
                            val result = PackageSpoofer.randomizeAndInstall(activity)
                            isSpoofing = false
                            when (result) {
                                is SpoofResult.Installed -> {
                                    PackageSpoofer.launchNewPackage(activity, result.newPackageName)
                                }
                                is SpoofResult.Cancelled -> {
                                    snackbarHostState.showSnackbar(cancelledMsg)
                                }
                                is SpoofResult.Error -> {
                                    snackbarHostState.showSnackbar(result.message)
                                }
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.spoof_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { SettingsRepository.markSpoofPromptSeen() }) {
                    Text(stringResource(R.string.spoof_skip))
                }
            }
        )
    }

    if (isSpoofing) {
        AlertDialog(
            onDismissRequest = {},
            shape = RoundedCornerShape(28.dp),
            icon = { CircularProgressIndicator(modifier = Modifier.size(32.dp)) },
            title = { Text(stringResource(R.string.spoof_working_title)) },
            text = { Text(stringResource(R.string.spoof_working_body)) },
            confirmButton = {}
        )
    }
}
