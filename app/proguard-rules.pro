# Preserve JNI entry points and data classes accessed from native code
-keep class io.github.reveny.injector.core.Native {
    native <methods>;
}

-keep class io.github.reveny.injector.core.InjectorData {
    *;
}

-keep class io.github.reveny.injector.core.root.RootService {
    *;
}
