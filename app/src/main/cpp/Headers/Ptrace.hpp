#pragma once

#include <sys/types.h>

namespace Ptrace
{
    bool WaitForStop(pid_t pid, int* status);
    long Trace(long request, pid_t pid);
    long Trace(long request, pid_t pid, void* address);
    long Trace(long request, pid_t pid, void* address, void* data);
    long Trace(long request, pid_t pid, void* address, long data);
}
