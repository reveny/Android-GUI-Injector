#pragma once

#include <cstdint>
#include <string>
#include <sys/types.h>

namespace ProcessMaps
{
    pid_t FindProcessId(const char* packageName);
    void* GetModuleBaseAddr(pid_t pid, const char* moduleName);
    std::string GetRemoteModuleName(pid_t pid, uintptr_t address);
    void* GetRemoteFuncAddr(pid_t pid, const char* moduleName, void* localFuncAddress);
    void* FindRemoteSymbol(pid_t pid, const char* moduleName, const char* symbolName);
}
