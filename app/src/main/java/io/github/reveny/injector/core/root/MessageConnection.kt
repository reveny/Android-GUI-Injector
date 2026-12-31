package io.github.reveny.injector.core.root

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Messenger
import io.github.reveny.injector.core.InjectorData
import io.github.reveny.injector.core.LogManager

class MessageConnection(private val handler: RootHandler) : ServiceConnection {
    init {
        LogManager.AddLog("MessageConnection: Constructor")
    }

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        LogManager.AddLog("MessageConnection: onServiceConnected")

        handler.remoteMessenger = Messenger(service)
        handler.messageConnection = this

        val message = InjectorData.instance?.toMessage(1) ?: return
        message.replyTo = handler.replyMessenger

        try {
            handler.remoteMessenger?.send(message)
        } catch (e: Exception) {
            LogManager.AddLog("Failed to send message: ${e.message}")
        }
    }

    override fun onServiceDisconnected(name: ComponentName) {
        LogManager.AddLog("MessageConnection: onServiceDisconnected")

        handler.remoteMessenger = null
        handler.messageConnection = null
    }
}
