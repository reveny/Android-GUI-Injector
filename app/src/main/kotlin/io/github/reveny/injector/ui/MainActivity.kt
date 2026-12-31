package io.github.reveny.injector.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.reveny.injector.core.spoof.PackageSpoofer
import io.github.reveny.injector.ui.theme.GuiInjectorTheme
import io.github.reveny.injector.ui.theme.SettingsRepository
import io.github.reveny.injector.ui.theme.ThemeMode

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val oldPackageToUninstall = resolveOldPackageToUninstall()

        setContent {
            val settings by SettingsRepository.settings.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT
                    ) { isDark },
                    navigationBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT
                    ) { isDark }
                )
            }

            GuiInjectorTheme(settings = settings) {
                GuiInjectorApp(
                    settings = settings,
                    initialOldPackageToUninstall = oldPackageToUninstall
                )
            }
        }
    }

    private fun resolveOldPackageToUninstall(): String? {
        val explicitOld = intent?.getStringExtra(PackageSpoofer.EXTRA_OLD_PACKAGE)
            ?.takeIf { it.isNotBlank() && it != packageName }
        if (explicitOld != null && PackageSpoofer.isPackageInstalled(this, explicitOld)) {
            return explicitOld
        }
        if (PackageSpoofer.isSpoofed(this) &&
            PackageSpoofer.isPackageInstalled(this, PackageSpoofer.ORIGINAL_PACKAGE)
        ) {
            return PackageSpoofer.ORIGINAL_PACKAGE
        }
        return null
    }
}
