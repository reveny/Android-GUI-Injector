#include "Ptrace.hpp"

#include <cerrno>
#include <cstring>
#include <sys/ptrace.h>
#include <sys/wait.h>

#include "NativeLog.hpp"

bool Ptrace::WaitForStop(pid_t pid, int* status)
{
    for (;;)
    {
        int currentStatus = 0;
        pid_t result = waitpid(pid, &currentStatus, __WALL | WUNTRACED);
        if (result == -1)
        {
            if (errno == EINTR) continue;
            NativeLog::Error("waitpid failed pid=%d error=%s", pid, strerror(errno));
            return false;
        }

        if (result != pid)
        {
            NativeLog::Error("waitpid returned unexpected pid=%d for target=%d", result, pid);
            return false;
        }

        if (WIFSTOPPED(currentStatus))
        {
            if (status) *status = currentStatus;
            return true;
        }

        if (WIFEXITED(currentStatus) || WIFSIGNALED(currentStatus))
        {
            if (status) *status = currentStatus;
            NativeLog::Error("Target pid=%d exited while traced status=0x%x", pid, currentStatus);
            return false;
        }
    }
}

long Ptrace::Trace(long request, pid_t pid)
{
    errno = 0;
    long result = ptrace(static_cast<int>(request), pid, nullptr, nullptr);
    if (result == -1 && errno)
    {
        NativeLog::Error("ptrace failed request=%ld pid=%d error=%s", request, pid, strerror(errno));
        return -1;
    }
    return result;
}

long Ptrace::Trace(long request, pid_t pid, void* address)
{
    errno = 0;
    long result = ptrace(static_cast<int>(request), pid, address, nullptr);
    if (result == -1 && errno)
    {
        NativeLog::Error("ptrace failed request=%ld pid=%d error=%s", request, pid, strerror(errno));
        return -1;
    }
    return result;
}

long Ptrace::Trace(long request, pid_t pid, void* address, void* data)
{
    errno = 0;
    long result = ptrace(static_cast<int>(request), pid, address, data);
    if (result == -1 && errno)
    {
        NativeLog::Error("ptrace failed request=%ld pid=%d error=%s", request, pid, strerror(errno));
        return -1;
    }
    return result;
}

long Ptrace::Trace(long request, pid_t pid, void* address, long data)
{
    errno = 0;
    long result = ptrace(static_cast<int>(request), pid, address, reinterpret_cast<void*>(data));
    if (result == -1 && errno)
    {
        NativeLog::Error("ptrace failed request=%ld pid=%d error=%s", request, pid, strerror(errno));
        return -1;
    }
    return result;
}
