#pragma once

#include <cstddef>
#include <cstdint>
#include <sys/types.h>

namespace RemoteProcess
{
    uintptr_t RemoteString(pid_t pid, const char* string);
    bool Write(pid_t pid, uintptr_t address, const void* buffer, size_t length);
    bool Read(pid_t pid, uintptr_t address, void* buffer, size_t length);
    uintptr_t Call(pid_t pid, uintptr_t functionAddress, int argCount, ...);
    uintptr_t CallAbsolute(pid_t pid, uintptr_t address, int argCount, ...);
}
