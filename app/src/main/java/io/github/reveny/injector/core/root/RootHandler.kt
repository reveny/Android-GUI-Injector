package io.github.reveny.injector.core.root

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.widget.Toast
import io.github.reveny.injector.core.LogManager

class RootHandler : Handler.Callback {
    var activity: Activity? = null
    var messageConnection: MessageConnection? = null
    var remoteMessenger: Messenger? = null
    val replyMessenger: Messenger = Messenger(Handler(Looper.getMainLooper(), this))

    init {
        instance = this
    }

    fun Inject(activity: Activity) {
        this.activity = activity
        val conn = messageConnection
        if (conn == null) {
            com.topjohnwu.superuser.ipc.RootService.bind(
                Intent(activity, RootService::class.java),
                MessageConnection(this)
            )
        } else {
            com.topjohnwu.superuser.ipc.RootService.unbind(conn)
        }
    }

    override fun handleMessage(msg: Message): Boolean {
        val result = msg.data.getInt("result")

        if (result == -1) {
            LogManager.AddLog("Injection failed: $result")
            activity?.let { Toast.makeText(it, "Injection failed", Toast.LENGTH_SHORT).show() }
        } else {
            LogManager.AddLog("Injection success: $result")
            activity?.let { Toast.makeText(it, "Injection success", Toast.LENGTH_SHORT).show() }
        }

        val logs = msg.data.getStringArray("logs")
        if (logs == null) {
            LogManager.AddLog("Failed to get native Log")
            return false
        }

        LogManager.AddLogs(logs)
        return false
    }

    companion object {
        @JvmField
        var instance: RootHandler? = null
    }
}
