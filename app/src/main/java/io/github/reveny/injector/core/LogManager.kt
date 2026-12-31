package io.github.reveny.injector.core

import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList

object LogManager {
    const val TAG = "RevenyInjector"

    @JvmField
    val logs: MutableList<String> = CopyOnWriteArrayList()

    fun interface Listener {
        fun onLogsChanged(currentLogs: List<String>)
    }

    private val listeners = CopyOnWriteArrayList<Listener>()

    @JvmStatic
    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    @JvmStatic
    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        val snapshot = ArrayList(logs)
        for (listener in listeners) {
            listener.onLogsChanged(snapshot)
        }
    }

    @JvmStatic
    fun AddLog(log: String) {
        Log.i(TAG, log)
        logs.add(log)
        notifyListeners()
    }

    @JvmStatic
    fun AddLogs(newLogs: Array<String>?) {
        if (newLogs == null || newLogs.isEmpty()) {
            return
        }
        logs.addAll(newLogs)
        notifyListeners()
    }

    @JvmStatic
    fun ClearLogs() {
        logs.clear()
        notifyListeners()
    }

    @JvmStatic
    fun GetLogs(): List<String> = ArrayList(logs)
}
