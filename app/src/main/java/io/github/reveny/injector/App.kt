package io.github.reveny.injector

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Process
import io.github.reveny.injector.core.root.RootManager

class App : Application() {
    private lateinit var pref: SharedPreferences

    override fun onCreate() {
        super.onCreate()
        instance = this
        pref = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val manager = RootManager()
        manager.requestRoot()
    }

    companion object {
        const val PREFS_NAME = "gui_injector_prefs"

        @JvmField
        val isParasitic: Boolean = !Process.isApplicationUid(Process.myUid())

        private var instance: App? = null

        @JvmStatic
        fun getInstance(): App = instance!!

        @JvmStatic
        fun getPreferences(): SharedPreferences = instance!!.pref
    }
}
