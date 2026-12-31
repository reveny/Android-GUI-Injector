#include "LibraryLoader.hpp"

#include <android/dlext.h>
#include <cstdint>
#include <cstdlib>
#include <dlfcn.h>

#include "NativeLog.hpp"
#include "ProcessMaps.hpp"
#include "RemoteProcess.hpp"

static constexpr const char* EXPORTED_NAMESPACE_FUNCTION = "__loader_android_get_exported_namespace";
static constexpr const char* SYSTEM_NAMESPACE_NAME = "default";
#if defined(__LP64__)
static constexpr const char* LINKER_MODULE_NAME = "linker64";
#else
static constexpr const char* LINKER_MODULE_NAME = "linker";
#endif

uintptr_t LibraryLoader::Load(pid_t pid, const char* libraryPath)
{
    uintptr_t pathAddress = RemoteProcess::RemoteString(pid, libraryPath);
    if (pathAddress == 0 || pathAddress == static_cast<uintptr_t>(-1))
    {
        NativeLog::Error("Failed to allocate remote path for %s", libraryPath);
        return 0x0;
    }

    void* localNamespaceFunction = dlsym(RTLD_DEFAULT, EXPORTED_NAMESPACE_FUNCTION);
    if (!localNamespaceFunction)
    {
        NativeLog::Warn("Failed to resolve %s locally, falling back to dlopen", EXPORTED_NAMESPACE_FUNCTION);
        return RemoteProcess::Call(pid, reinterpret_cast<uintptr_t>(dlopen), 2, pathAddress,
                                   static_cast<uintptr_t>(RTLD_NOW));
    }

    void* remoteNamespaceFunction = ProcessMaps::GetRemoteFuncAddr(pid, LINKER_MODULE_NAME, localNamespaceFunction);
    if (!remoteNamespaceFunction)
    {
        NativeLog::Warn("Failed to resolve %s remotely, falling back to dlopen", EXPORTED_NAMESPACE_FUNCTION);
        return RemoteProcess::Call(pid, reinterpret_cast<uintptr_t>(dlopen), 2, pathAddress,
                                   static_cast<uintptr_t>(RTLD_NOW));
    }

    uintptr_t defaultNamespace = RemoteProcess::CallAbsolute(pid, reinterpret_cast<uintptr_t>(remoteNamespaceFunction), 1,
                                                             RemoteProcess::RemoteString(pid, SYSTEM_NAMESPACE_NAME));
    if (defaultNamespace == 0 || defaultNamespace == static_cast<uintptr_t>(-1))
    {
        NativeLog::Warn("Failed to get %s namespace, falling back to dlopen", SYSTEM_NAMESPACE_NAME);
        return RemoteProcess::Call(pid, reinterpret_cast<uintptr_t>(dlopen), 2, pathAddress,
                                   static_cast<uintptr_t>(RTLD_NOW));
    }

    uintptr_t infoAddress = RemoteProcess::Call(pid, reinterpret_cast<uintptr_t>(malloc), 1,
                                                static_cast<uintptr_t>(sizeof(android_dlextinfo)));
    if (infoAddress == 0 || infoAddress == static_cast<uintptr_t>(-1))
    {
        NativeLog::Error("Failed to allocate remote dlopen info");
        return 0x0;
    }

    android_dlextinfo info{};
    info.flags = ANDROID_DLEXT_USE_NAMESPACE;
    info.library_namespace = reinterpret_cast<android_namespace_t*>(defaultNamespace);
    if (!RemoteProcess::Write(pid, infoAddress, &info, sizeof(info)))
    {
        NativeLog::Error("Failed to write remote dlopen info");
        return 0x0;
    }

    NativeLog::Info("Loading %s with default namespace %p", libraryPath, reinterpret_cast<void*>(defaultNamespace));
    return RemoteProcess::Call(pid, reinterpret_cast<uintptr_t>(android_dlopen_ext), 3, pathAddress,
                               static_cast<uintptr_t>(RTLD_NOW), infoAddress);
}
