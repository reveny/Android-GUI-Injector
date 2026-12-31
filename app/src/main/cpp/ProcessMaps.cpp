#include "ProcessMaps.hpp"

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>

#include "NativeLog.hpp"

pid_t ProcessMaps::FindProcessId(const char* packageName)
{
    if (!packageName) return -1;

    DIR* proc = opendir("/proc");
    if (!proc) return -1;

    struct dirent* entry;
    while ((entry = readdir(proc)) != nullptr)
    {
        pid_t pid = static_cast<pid_t>(atoi(entry->d_name));
        if (pid <= 0) continue;

        char path[64];
        snprintf(path, sizeof(path), "/proc/%d/cmdline", pid);
        FILE* file = fopen(path, "rb");
        if (!file) continue;

        char cmdline[256] = {};
        size_t length = fread(cmdline, 1, sizeof(cmdline) - 1, file);
        fclose(file);
        (void)length;

        if (strcmp(cmdline, packageName) == 0)
        {
            closedir(proc);
            return pid;
        }
    }

    closedir(proc);
    return -1;
}

void* ProcessMaps::GetModuleBaseAddr(pid_t pid, const char* moduleName)
{
    uintptr_t moduleBaseAddress = 0;
    char fileName[64] = {};
    char mapLine[1024] = {};

    if (pid < 0)
    {
        snprintf(fileName, sizeof(fileName), "/proc/self/maps");
    }
    else
    {
        snprintf(fileName, sizeof(fileName), "/proc/%d/maps", pid);
    }

    FILE* file = fopen(fileName, "r");
    if (!file) return nullptr;

    while (fgets(mapLine, sizeof(mapLine), file))
    {
        if (!strstr(mapLine, moduleName)) continue;

        char* address = strtok(mapLine, "-");
        if (!address) break;

        moduleBaseAddress = strtoul(address, nullptr, 16);
        if (moduleBaseAddress == 0x8000) moduleBaseAddress = 0;
        break;
    }

    fclose(file);
    return reinterpret_cast<void*>(moduleBaseAddress);
}

std::string ProcessMaps::GetRemoteModuleName(pid_t pid, uintptr_t address)
{
    char filePath[64];
    snprintf(filePath, sizeof(filePath), "/proc/%d/maps", pid);

    FILE* mapsFile = fopen(filePath, "r");
    if (!mapsFile)
    {
        NativeLog::Error("Failed to open %s", filePath);
        return "";
    }

    auto targetAddress = static_cast<unsigned long>(address);
    char line[1024];
    while (fgets(line, sizeof(line), mapsFile))
    {
        unsigned long startAddress = 0;
        unsigned long endAddress = 0;
        if (sscanf(line, "%lx-%lx", &startAddress, &endAddress) != 2) continue;
        if (targetAddress < startAddress || targetAddress >= endAddress) continue;

        char* libPath = strchr(line, '/');
        if (!libPath) continue;

        char* newline = strchr(libPath, '\n');
        if (newline) *newline = '\0';

        fclose(mapsFile);
        return std::string(libPath);
    }

    fclose(mapsFile);
    return "";
}

void* ProcessMaps::GetRemoteFuncAddr(pid_t pid, const char* moduleName, void* localFuncAddress)
{
    void* localModuleAddress = GetModuleBaseAddr(-1, moduleName);
    void* remoteModuleAddress = GetModuleBaseAddr(pid, moduleName);
    if (!localModuleAddress || !remoteModuleAddress) return nullptr;

    uintptr_t offset = reinterpret_cast<uintptr_t>(localFuncAddress) - reinterpret_cast<uintptr_t>(localModuleAddress);
    return reinterpret_cast<void*>(reinterpret_cast<uintptr_t>(remoteModuleAddress) + offset);
}
