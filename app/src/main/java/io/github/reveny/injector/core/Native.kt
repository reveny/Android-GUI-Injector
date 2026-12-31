package io.github.reveny.injector.core

object Native {
    init {
        System.loadLibrary("RevenyInjector")
    }

    @JvmStatic
    external fun Inject(data: InjectorData): Int

    @JvmStatic
    external fun GetNativeLogs(): Array<String>
}
