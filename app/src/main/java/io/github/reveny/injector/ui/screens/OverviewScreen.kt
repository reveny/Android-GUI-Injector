package io.github.reveny.injector.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.reveny.injector.BuildConfig
import io.github.reveny.injector.R
import io.github.reveny.injector.core.Utility
import io.github.reveny.injector.core.root.RootManager
import io.github.reveny.injector.ui.components.ExpressiveInfoItem
import io.github.reveny.injector.ui.components.ExpressiveSectionHeader
import io.github.reveny.injector.ui.components.groupPositionFor
import java.io.File

private data class DeviceInfoEntry(
    val icon: ImageVector,
    val label: String,
    val value: String
)

private fun detectRootSolution(context: Context, fallback: String): String {
    val packages = listOf(
        "io.github.huskydg.magisk",
        "me.weishu.kernelsu",
        "me.bmax.apatch",
        "io.github.vvb2060.magisk",
        "com.topjohnwu.magisk"
    )
    val pm = context.packageManager
    for (pkg in packages) {
        try {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
            val appInfo = info.applicationInfo
            if (appInfo != null) {
                return pm.getApplicationLabel(appInfo).toString()
            }
        } catch (_: PackageManager.NameNotFoundException) {
            // Continue checking
        }
    }
    if (File("/sbin/magiskpolicy").exists()) {
        return "Magisk"
    }
    return fallback
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var hasRootAccess by remember {
        mutableStateOf(RootManager.instance?.hasRootAccess == true)
    }
    var showAboutDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = RootManager.RootStateListener { granted ->
            hasRootAccess = granted
        }
        RootManager.instance?.addListener(listener)
        hasRootAccess = RootManager.instance?.hasRootAccess == true
        onDispose {
            RootManager.instance?.removeListener(listener)
        }
    }

    val yesText = stringResource(R.string.yes)
    val noText = stringResource(R.string.no)
    val noneText = stringResource(R.string.none)
    val notDetectedText = stringResource(R.string.not_detected)

    val packageNameLabel = stringResource(R.string.info_package_name)
    val systemVersionLabel = stringResource(R.string.info_system_version)
    val deviceLabel = stringResource(R.string.info_device)
    val abiLabel = stringResource(R.string.info_system_abi)
    val rootedLabel = stringResource(R.string.info_is_rooted)
    val rootSystemLabel = stringResource(R.string.info_system_root)
    val emulatorLabel = stringResource(R.string.info_is_emulator)

    val deviceInfoItems = remember(context, yesText, noText, noneText, notDetectedText) {
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val rooted = Utility.isRooted()
        listOf(
            DeviceInfoEntry(
                icon = Icons.Rounded.Apps,
                label = packageNameLabel,
                value = context.packageName
            ),
            DeviceInfoEntry(
                icon = Icons.Rounded.Android,
                label = systemVersionLabel,
                value = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            ),
            DeviceInfoEntry(
                icon = Icons.Rounded.PhoneAndroid,
                label = deviceLabel,
                value = "${Build.BRAND} ${Build.MODEL}"
            ),
            DeviceInfoEntry(
                icon = Icons.Rounded.Memory,
                label = abiLabel,
                value = primaryAbi
            ),
            DeviceInfoEntry(
                icon = Icons.Rounded.AdminPanelSettings,
                label = rootedLabel,
                value = if (rooted) yesText else noText
            ),
            DeviceInfoEntry(
                icon = Icons.Rounded.Security,
                label = rootSystemLabel,
                value = if (rooted) detectRootSolution(context, notDetectedText) else noneText
            ),
            DeviceInfoEntry(
                icon = Icons.Rounded.Computer,
                label = emulatorLabel,
                value = if (Utility.isEmulator()) yesText else noText
            )
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { showAboutDialog = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.about)
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.Settings)
                        )
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item(key = "hero_status") {
                RootStatusHeroCard(
                    hasRoot = hasRootAccess,
                    onRetryRoot = { RootManager.instance?.requestRoot() }
                )
            }

            item(key = "section_device") {
                ExpressiveSectionHeader(title = stringResource(R.string.device_environment))
            }

            items(
                count = deviceInfoItems.size,
                key = { deviceInfoItems[it].label }
            ) { index ->
                val item = deviceInfoItems[index]
                ExpressiveInfoItem(
                    icon = item.icon,
                    label = item.label,
                    value = item.value,
                    position = groupPositionFor(index, deviceInfoItems.size)
                )
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }
}

@Composable
private fun RootStatusHeroCard(
    hasRoot: Boolean,
    onRetryRoot: () -> Unit
) {
    val containerColor = if (hasRoot) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (hasRoot) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = containerColor,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (hasRoot) Icons.Rounded.CheckCircle else Icons.Rounded.GppBad,
                contentDescription = null,
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(
                        if (hasRoot) R.string.root_granted else R.string.root_not_granted
                    ),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(
                        if (hasRoot) R.string.root_granted_subtitle else R.string.root_not_granted_subtitle
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.85f)
                )
                if (!hasRoot) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FilledTonalButton(onClick = onRetryRoot) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.retry_root))
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current

    fun openUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(intent)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null
            )
        },
        title = {
            Text(text = stringResource(R.string.app_name))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Open-source shared library injector for Android.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalButton(
                        onClick = { openUrl("https://github.com/reveny/Android-GUI-Injector") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Code,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.github))
                    }
                    FilledTonalButton(
                        onClick = { openUrl("https://t.me/reveny1") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.telegram))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}
