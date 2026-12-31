package io.github.reveny.injector.core

import android.os.Handler
import android.os.Message

class InjectorData {
    var packageName: String? = null
    var launcherActivity: String? = null
    var libraryPath: String? = null

    var isShouldAutoLaunch: Boolean = false
    var isShouldKillBeforeLaunch: Boolean = false

    var isInjectZygote: Boolean = false
    var isRemapLibrary: Boolean = false

    var isUseProxy: Boolean = false
    var isRandomizeProxyName: Boolean = false
    var isCopyToCache: Boolean = false
    var isHideLibrary: Boolean = false

    var isBypassNamespaceRestrictions: Boolean = false

    init {
        instance = this
    }

    fun toMessage(what: Int): Message {
        val message = Message.obtain(null as Handler?, what)
        val data = message.data

        data.putString("packageName", packageName)
        data.putString("launcherActivity", launcherActivity)
        data.putString("libraryPath", libraryPath)

        data.putBoolean("shouldAutoLaunch", isShouldAutoLaunch)
        data.putBoolean("shouldKillBeforeLaunch", isShouldKillBeforeLaunch)

        data.putBoolean("injectZygote", isInjectZygote)
        data.putBoolean("remapLibrary", isRemapLibrary)
        data.putBoolean("useProxy", isUseProxy)
        data.putBoolean("randomizeProxyName", isRandomizeProxyName)
        data.putBoolean("copyToCache", isCopyToCache)
        data.putBoolean("hideLibrary", isHideLibrary)
        data.putBoolean("bypassLinkerRestrictions", isBypassNamespaceRestrictions)

        message.data = data
        return message
    }

    fun fromMessage(message: Message): InjectorData {
        val data = message.data

        packageName = data.getString("packageName")
        launcherActivity = data.getString("launcherActivity")
        libraryPath = data.getString("libraryPath")

        isShouldAutoLaunch = data.getBoolean("shouldAutoLaunch")
        isShouldKillBeforeLaunch = data.getBoolean("shouldKillBeforeLaunch")

        isInjectZygote = data.getBoolean("injectZygote")
        isRemapLibrary = data.getBoolean("remapLibrary")
        isUseProxy = data.getBoolean("useProxy")
        isRandomizeProxyName = data.getBoolean("randomizeProxyName")
        isCopyToCache = data.getBoolean("copyToCache")
        isHideLibrary = data.getBoolean("hideLibrary")
        isBypassNamespaceRestrictions = data.getBoolean("bypassLinkerRestrictions")

        return this
    }

    override fun toString(): String {
        return "InjectorData{" +
            "packageName='$packageName'" +
            ", launcherActivity='$launcherActivity'" +
            ", libraryPath='$libraryPath'" +
            ", shouldAutoLaunch=$isShouldAutoLaunch" +
            ", shouldKillBeforeLaunch=$isShouldKillBeforeLaunch" +
            ", injectZygote=$isInjectZygote" +
            ", remapLibrary=$isRemapLibrary" +
            ", useProxy=$isUseProxy" +
            ", randomizeProxyName=$isRandomizeProxyName" +
            ", copyToCache=$isCopyToCache" +
            ", hideLibrary=$isHideLibrary" +
            ", bypassNamespaceRestrictions=$isBypassNamespaceRestrictions" +
            '}'
    }

    companion object {
        @JvmField
        var instance: InjectorData? = null
    }
}
