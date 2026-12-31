package io.github.reveny.injector.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dangerous
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.reveny.injector.R
import io.github.reveny.injector.core.InjectorData
import io.github.reveny.injector.core.LogManager
import io.github.reveny.injector.core.Utility
import io.github.reveny.injector.core.root.RootHandler
import io.github.reveny.injector.core.root.RootManager
import io.github.reveny.injector.ui.components.ExpressiveGroupSurface
import io.github.reveny.injector.ui.components.ExpressiveIconBadge
import io.github.reveny.injector.ui.components.ExpressiveSectionHeader
import io.github.reveny.injector.ui.components.ExpressiveSwitchItem
import io.github.reveny.injector.ui.components.GroupPosition
import io.github.reveny.injector.ui.components.groupPositionFor
import io.github.reveny.injector.ui.theme.MonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class InstalledAppItem(
    val packageName: String,
    val label: String
)

private fun loadInstalledApps(context: Context): List<InstalledAppItem> {
    val pm = context.packageManager
    val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
    return packages
        .asSequence()
        .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != context.packageName }
        .map {
            InstalledAppItem(
                packageName = it.packageName,
                label = pm.getApplicationLabel(it).toString()
            )
        }
        .sortedBy { it.label.lowercase() }
        .toList()
}

private fun resolveUriToPath(uri: Uri): String {
    val rawPath = uri.path.orEmpty()
    return rawPath.replace(
        "/document/primary:",
        Environment.getExternalStorageDirectory().path + "/"
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InjectionScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var installedApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var showAppPicker by remember { mutableStateOf(false) }

    var selectedPackage by rememberSaveable { mutableStateOf("") }
    var selectedAppLabel by rememberSaveable { mutableStateOf("") }
    var selectedPid by rememberSaveable { mutableStateOf("-1") }
    var libraryPath by rememberSaveable { mutableStateOf("") }

    var packageError by remember { mutableStateOf<String?>(null) }
    var libraryError by remember { mutableStateOf<String?>(null) }

    var autoLaunch by rememberSaveable { mutableStateOf(false) }
    var killBeforeLaunch by rememberSaveable { mutableStateOf(false) }
    var copyToCache by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(context) {
        installedApps = withContext(Dispatchers.IO) {
            loadInstalledApps(context)
        }
    }

    val invalidFileMsg = stringResource(R.string.error_invalid_file)
    val errorSelectPackage = stringResource(R.string.error_select_package)
    val errorSelectLibrary = stringResource(R.string.error_select_library)
    val errorNoRoot = stringResource(R.string.error_no_root)

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val path = resolveUriToPath(uri)
        if (path.endsWith(".so", ignoreCase = true)) {
            libraryPath = path
            libraryError = null
            LogManager.AddLog("File Selected: $path")
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(invalidFileMsg)
            }
        }
    }

    fun triggerInjection() {
        var valid = true
        if (selectedPackage.isBlank()) {
            packageError = errorSelectPackage
            valid = false
        }
        val trimmedPath = libraryPath.trim()
        if (trimmedPath.isBlank()) {
            libraryError = errorSelectLibrary
            valid = false
        } else if (!trimmedPath.endsWith(".so", ignoreCase = true)) {
            libraryError = invalidFileMsg
            valid = false
        }
        if (!valid) return

        val rootManager = RootManager.instance
        if (rootManager == null || !rootManager.hasRootAccess) {
            scope.launch { snackbarHostState.showSnackbar(errorNoRoot) }
            return
        }

        val data = InjectorData().apply {
            this.packageName = selectedPackage
            this.launcherActivity = Utility.getLaunchActivity(context, selectedPackage)
            this.libraryPath = trimmedPath
            this.isShouldAutoLaunch = autoLaunch
            this.isShouldKillBeforeLaunch = killBeforeLaunch
            this.isCopyToCache = copyToCache
        }

        LogManager.AddLog("Starting Injection...")
        LogManager.AddLog("Injection Data: $data")

        if (activity != null) {
            RootHandler().Inject(activity)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.injection)) },
                scrollBehavior = scrollBehavior
            )
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Button(
                    onClick = ::triggerInjection,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shapes = ButtonDefaults.shapes()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.inject_action),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item(key = "section_target") {
                ExpressiveSectionHeader(title = stringResource(R.string.target_section))
            }

            item(key = "target_package") {
                ExpressiveGroupSurface(
                    position = GroupPosition.TOP,
                    onClick = { showAppPicker = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExpressiveIconBadge(
                            icon = Icons.Outlined.Apps,
                            containerColor = if (selectedPackage.isNotBlank()) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (selectedPackage.isNotBlank()) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = if (selectedAppLabel.isNotBlank()) {
                                    selectedAppLabel
                                } else {
                                    stringResource(R.string.select_target_package)
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (selectedPackage.isNotBlank()) {
                                Text(
                                    text = "$selectedPackage  •  PID: $selectedPid",
                                    style = MonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (packageError != null) {
                                Text(
                                    text = packageError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "library_path") {
                ExpressiveGroupSurface(position = GroupPosition.BOTTOM) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        OutlinedTextField(
                            value = libraryPath,
                            onValueChange = {
                                libraryPath = it
                                if (it.isNotBlank()) libraryError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.library_path)) },
                            singleLine = true,
                            isError = libraryError != null,
                            supportingText = libraryError?.let { err -> { Text(err) } },
                            shape = RoundedCornerShape(16.dp),
                            trailingIcon = {
                                IconButton(
                                    onClick = { filePickerLauncher.launch(arrayOf("*/*")) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderOpen,
                                        contentDescription = stringResource(R.string.pick_library)
                                    )
                                }
                            }
                        )
                    }
                }
            }

            item(key = "section_launch") {
                ExpressiveSectionHeader(title = stringResource(R.string.launch_section))
            }

            item(key = "auto_launch") {
                ExpressiveSwitchItem(
                    title = stringResource(R.string.auto_launch),
                    icon = Icons.Rounded.PlayArrow,
                    checked = autoLaunch,
                    onCheckedChange = {
                        autoLaunch = it
                        LogManager.AddLog("Auto Launch: $it")
                    },
                    position = GroupPosition.TOP
                )
            }

            item(key = "kill_before_launch") {
                ExpressiveSwitchItem(
                    title = stringResource(R.string.kill_before_launch),
                    subtitle = "PID: $selectedPid",
                    icon = Icons.Rounded.Dangerous,
                    checked = killBeforeLaunch,
                    onCheckedChange = {
                        killBeforeLaunch = it
                        LogManager.AddLog("Kill Process: $it")
                    },
                    position = GroupPosition.BOTTOM
                )
            }

            item(key = "section_staging") {
                ExpressiveSectionHeader(title = stringResource(R.string.staging_section))
            }

            item(key = "staging_directory") {
                ExpressiveGroupSurface(position = GroupPosition.SINGLE) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                    ) {
                        ToggleButton(
                            checked = !copyToCache,
                            onCheckedChange = { if (it) copyToCache = false },
                            modifier = Modifier.weight(1f),
                            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Storage,
                                contentDescription = null,
                                modifier = Modifier.size(ToggleButtonDefaults.IconSize)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.staging_data_local_tmp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ToggleButton(
                            checked = copyToCache,
                            onCheckedChange = { if (it) copyToCache = true },
                            modifier = Modifier.weight(1f),
                            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(ToggleButtonDefaults.IconSize)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.staging_app_cache),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAppPicker) {
        AppPickerBottomSheet(
            apps = installedApps,
            selectedPackage = selectedPackage,
            onDismiss = { showAppPicker = false },
            onSelect = { app ->
                selectedPackage = app.packageName
                selectedAppLabel = app.label
                packageError = null
                showAppPicker = false
                LogManager.AddLog("Selected: ${app.packageName}")
                scope.launch {
                    selectedPid = withContext(Dispatchers.IO) {
                        RootManager.instance?.getPid(app.packageName) ?: "-1"
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPickerBottomSheet(
    apps: List<InstalledAppItem>,
    selectedPackage: String,
    onDismiss: () -> Unit,
    onSelect: (InstalledAppItem) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

    val filtered = remember(apps, query) {
        if (query.isBlank()) {
            apps
        } else {
            val q = query.trim().lowercase()
            apps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.select_target_package),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.search_apps)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.no_apps_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    itemsIndexed(filtered, key = { _, item -> item.packageName }) { index, app ->
                        val isSelected = app.packageName == selectedPackage
                        ExpressiveGroupSurface(
                            position = groupPositionFor(index, filtered.size),
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            onClick = { onSelect(app) }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    style = MonoTextStyle,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
