package io.github.reveny.injector.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.io.IOException

object Utility {
    @JvmStatic
    fun getInstalledApps(context: Context): List<String> {
        val packages = context.packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
        return packages
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != context.packageName }
            .map { it.packageName }
    }

    @JvmStatic
    fun getFileExtension(uri: Uri): String? {
        val path = uri.path ?: return null
        val lastDot = path.lastIndexOf('.')
        return if (lastDot != -1) path.substring(lastDot + 1) else null
    }

    @JvmStatic
    fun isEmulator(): Boolean {
        try {
            BufferedReader(FileReader("/proc/cpuinfo")).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (line.contains("hypervisor") || line.contains("amd") || line.contains("intel")) {
                        return true
                    }
                    line = reader.readLine()
                }
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
        return false
    }

    @JvmStatic
    fun isRooted(): Boolean {
        val f = File("/system/bin/su")
        return f.exists() && !f.isDirectory
    }

    @JvmStatic
    fun getLaunchActivity(context: Context, packageName: String): String {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return ""
        val activityList = pm.queryIntentActivities(intent, 0)
        if (activityList.isEmpty()) return ""
        val activityName = activityList[0].activityInfo.name
        return "$packageName/$activityName"
    }
}
