package io.github.reveny.injector.core.root

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.topjohnwu.superuser.Shell
import io.github.reveny.injector.core.InjectorData
import io.github.reveny.injector.core.LogManager
import io.github.reveny.injector.core.Native

class RootService : com.topjohnwu.superuser.ipc.RootService(), Handler.Callback {
    override fun onBind(intent: Intent): IBinder {
        LogManager.AddLog("RootService: onBind")
        val handler = Handler(Looper.getMainLooper(), this)
        return Messenger(handler).binder
    }

    override fun handleMessage(msg: Message): Boolean {
        LogManager.AddLog("RootService: handleMessage")
        if (msg.what != 1) {
            return false
        }

        val data = InjectorData().fromMessage(msg)
        val pkg = data.packageName
        if (data.isShouldKillBeforeLaunch && !pkg.isNullOrBlank()) {
            Shell.cmd("am force-stop $pkg").exec()
            Thread.sleep(300)
        }
        val activity = data.launcherActivity
        if (data.isShouldAutoLaunch && !activity.isNullOrBlank()) {
            Shell.cmd("am start -n $activity").exec()
        }

        val result = Native.Inject(data)
        val logs = Native.GetNativeLogs()

        val message = Message.obtain()
        val bundle = Bundle().apply {
            putInt("result", result)
            putStringArray("logs", logs)
        }
        message.data = bundle

        try {
            msg.replyTo.send(message)
        } catch (e: Exception) {
            LogManager.AddLog("Failed to send message: ${e.message}")
        }

        return false
    }
}
