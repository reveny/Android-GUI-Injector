#include "Injector.hpp"

#include <cstdint>
#include <sys/ptrace.h>
#include <sys/wait.h>

#include "LibraryLoader.hpp"
#include "NativeLog.hpp"
#include "Ptrace.hpp"

bool Injector::Inject(pid_t pid, const char* libraryPath)
{
    if (Ptrace::Trace(PTRACE_ATTACH, pid) == -1)
    {
        NativeLog::Error("Failed to attach pid=%d", pid);
        return false;
    }

    int attachStatus = 0;
    if (!Ptrace::WaitForStop(pid, &attachStatus))
    {
        NativeLog::Error("Failed to wait for pid=%d to stop after attach", pid);
        (void)Ptrace::Trace(PTRACE_DETACH, pid);
        return false;
    }

    if (WSTOPSIG(attachStatus) != SIGSTOP)
    {
        NativeLog::Error("Unexpected attach stop signal=%d for pid=%d", WSTOPSIG(attachStatus), pid);
        (void)Ptrace::Trace(PTRACE_DETACH, pid);
        return false;
    }

    uintptr_t handle = LibraryLoader::Load(pid, libraryPath);
    (void)Ptrace::Trace(PTRACE_DETACH, pid);

    if (handle == 0 || handle == static_cast<uintptr_t>(-1))
    {
        NativeLog::Error("Failed to load %s into pid=%d", libraryPath, pid);
        return false;
    }

    NativeLog::Info("Loaded %s into pid=%d handle=%p", libraryPath, pid, reinterpret_cast<void*>(handle));
    return true;
}
