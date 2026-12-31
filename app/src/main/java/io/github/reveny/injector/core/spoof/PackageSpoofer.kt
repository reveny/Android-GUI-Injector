package io.github.reveny.injector.core.spoof

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.whenResumed
import io.github.reveny.injector.core.LogManager
import io.github.reveny.injector.core.spoof.signing.JarMap
import io.github.reveny.injector.core.spoof.signing.SignApk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.OutputStream
import java.security.SecureRandom
import kotlin.coroutines.resume

sealed class SpoofResult {
    data class Installed(val newPackageName: String) : SpoofResult()
    data object Cancelled : SpoofResult()
    data class Error(val message: String) : SpoofResult()
}

object PackageSpoofer {
    const val ORIGINAL_PACKAGE = "io.github.reveny.injector"
    const val EXTRA_OLD_PACKAGE = "io.github.reveny.injector.EXTRA_OLD_PACKAGE"

    private const val ANDROID_MANIFEST = "AndroidManifest.xml"
    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"
    private const val ALPHANUM = "abcdefghijklmnopqrstuvwxyz0123456789"

    private val RESERVED_WORDS = setOf(
        "do", "if", "for", "int", "new", "try", "byte", "case", "char", "else",
        "enum", "goto", "long", "null", "this", "true", "void", "class", "const",
        "false", "final", "float", "short", "super", "throw", "while"
    )

    fun isSpoofed(context: Context): Boolean = context.packageName != ORIGINAL_PACKAGE

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun generateRandomPackageName(): String {
        val random = SecureRandom()
        fun randomSegment(): String {
            while (true) {
                val len = 4 + random.nextInt(5)
                val sb = StringBuilder(len)
                sb.append(LETTERS[random.nextInt(LETTERS.length)])
                for (i in 1 until len) {
                    sb.append(ALPHANUM[random.nextInt(ALPHANUM.length)])
                }
                val seg = sb.toString()
                if (seg !in RESERVED_WORDS) return seg
            }
        }
        return "${randomSegment()}.${randomSegment()}.${randomSegment()}"
    }

    private fun repackageAndSign(
        context: Context,
        newPackageName: String,
        output: OutputStream
    ) {
        val sourceApk = File(context.applicationInfo.sourceDir)
        val currentPkg = context.packageName

        JarMap.open(sourceApk, false).use { jar ->
            val manifestEntry = jar.getJarEntry(ANDROID_MANIFEST)
                ?: error("AndroidManifest.xml not found in APK")
            val axml = AxmlPatcher(jar.getRawData(manifestEntry))
            val patched = axml.patchStrings { str ->
                when (str) {
                    currentPkg -> newPackageName
                    "$currentPkg.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" ->
                        "$newPackageName.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
                    "$currentPkg.androidx-startup" ->
                        "$newPackageName.androidx-startup"
                    else -> str
                }
            }
            check(patched) { "Failed to patch AndroidManifest.xml string pool" }
            axml.clearTestOnlyFlag()

            jar.getOutputStream(manifestEntry).use { it.write(axml.bytes) }
            val credentials = ApkKeygen.generate()
            SignApk.sign(credentials.certificate, credentials.privateKey, jar, output)
        }
    }

    suspend fun randomizeAndInstall(
        activity: Activity,
        newPackageName: String = generateRandomPackageName()
    ): SpoofResult {
        val appContext = activity.applicationContext
        val installer = appContext.packageManager.packageInstaller
        val action = "${appContext.packageName}.ACTION_SPOOF_INSTALL_${System.nanoTime()}"

        LogManager.AddLog("Repackaging APK as $newPackageName...")

        val sessionId: Int = try {
            withContext(Dispatchers.IO) {
                val params = PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL
                ).apply {
                    setAppPackageName(newPackageName)
                }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, -1).use { out ->
                        repackageAndSign(appContext, newPackageName, out)
                        session.fsync(out)
                    }
                }
                id
            }
        } catch (e: Exception) {
            LogManager.AddLog("Repackaging failed: ${e.message}")
            return SpoofResult.Error(e.message ?: "Failed to repackage APK")
        }

        return suspendCancellableCoroutine { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val status = intent.getIntExtra(
                        PackageInstaller.EXTRA_STATUS,
                        PackageInstaller.STATUS_FAILURE
                    )
                    when (status) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                            } else {
                                @Suppress("DEPRECATION")
                                intent.getParcelableExtra(Intent.EXTRA_INTENT)
                            }
                            if (confirmIntent != null) {
                                activity.startActivity(confirmIntent)
                            } else {
                                unregisterSafe(appContext, this)
                                if (cont.isActive) {
                                    cont.resume(SpoofResult.Error("Installer confirmation intent missing"))
                                }
                            }
                        }

                        PackageInstaller.STATUS_SUCCESS -> {
                            unregisterSafe(appContext, this)
                            LogManager.AddLog("Installed repackaged app: $newPackageName")
                            if (cont.isActive) {
                                cont.resume(SpoofResult.Installed(newPackageName))
                            }
                        }

                        PackageInstaller.STATUS_FAILURE_ABORTED -> {
                            unregisterSafe(appContext, this)
                            if (cont.isActive) {
                                cont.resume(SpoofResult.Cancelled)
                            }
                        }

                        else -> {
                            unregisterSafe(appContext, this)
                            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                                ?: "Installation failed (status $status)"
                            LogManager.AddLog("Install failed: $msg")
                            if (cont.isActive) {
                                cont.resume(SpoofResult.Error(msg))
                            }
                        }
                    }
                }
            }

            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(action),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )

            cont.invokeOnCancellation {
                unregisterSafe(appContext, receiver)
            }

            try {
                val callbackIntent = Intent(action).setPackage(appContext.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    sessionId,
                    callbackIntent,
                    flags
                )
                installer.openSession(sessionId).use { session ->
                    session.commit(pendingIntent.intentSender)
                }
            } catch (e: Exception) {
                unregisterSafe(appContext, receiver)
                if (cont.isActive) {
                    cont.resume(SpoofResult.Error(e.message ?: "Failed to commit install session"))
                }
            }
        }
    }

    suspend fun launchNewPackage(activity: Activity, newPackageName: String) {
        withContext(Dispatchers.Main) {
            // Wait briefly for our activity to return to foreground after PackageInstaller closes
            // so Android does not block the launch as a background activity start.
            if (activity is LifecycleOwner) {
                withTimeoutOrNull(2000L) {
                    @Suppress("DEPRECATION")
                    activity.lifecycle.whenResumed { }
                }
            }
            // Wait briefly for PackageManager to publish the newly installed launch intent
            var launchIntent: Intent? = null
            repeat(10) {
                launchIntent = activity.packageManager.getLaunchIntentForPackage(newPackageName)
                if (launchIntent != null) return@repeat
                delay(150L)
            }
            val intent = launchIntent ?: return@withContext
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            intent.putExtra(EXTRA_OLD_PACKAGE, activity.packageName)

            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                options.setShareIdentityEnabled(true)
            }
            activity.startActivity(intent, options.toBundle())
            activity.finish()
        }
    }

    fun requestUninstallPackage(activity: Activity, packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(intent)
    }

    private fun unregisterSafe(context: Context, receiver: BroadcastReceiver) {
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
    }
}
