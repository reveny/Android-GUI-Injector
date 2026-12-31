package io.github.reveny.injector.core.root

import com.topjohnwu.superuser.Shell
import io.github.reveny.injector.core.LogManager
import java.util.concurrent.CopyOnWriteArrayList

class RootManager {
    fun interface RootStateListener {
        fun onRootStateChanged(granted: Boolean)
    }

    private val listeners = CopyOnWriteArrayList<RootStateListener>()

    @Volatile
    var hasRootAccess: Boolean = false

    init {
        instance = this
        Shell.enableVerboseLogging = true
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_REDIRECT_STDERR)
                .setTimeout(10)
        )
    }

    fun addListener(listener: RootStateListener) {
        listeners.add(listener)
    }

    fun removeListener(listener: RootStateListener) {
        listeners.remove(listener)
    }

    fun requestRoot() {
        LogManager.AddLog("Requesting Root Permission...")
        Shell.getShell {
            val granted = Shell.isAppGrantedRoot() == true
            LogManager.AddLog("Root Permission Granted: $granted")
            hasRootAccess = granted
            for (listener in listeners) {
                listener.onRootStateChanged(granted)
            }
        }
    }

    fun isAppRunning(packageName: String): Boolean {
        val res = mutableListOf<String>()
        Shell.cmd("pidof $packageName").to(res).exec()
        return res.isNotEmpty()
    }

    fun getPid(packageName: String): String {
        val res = mutableListOf<String>()
        Shell.cmd("pidof $packageName").to(res).exec()
        return if (res.isEmpty()) "-1" else res[0]
    }

    companion object {
        @JvmField
        var instance: RootManager? = null
    }
}
