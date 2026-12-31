#include "ProcessMaps.hpp"

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <elf.h>
#include <vector>

#include "NativeLog.hpp"

#if defined(__LP64__)
using ElfEhdr = Elf64_Ehdr;
using ElfPhdr = Elf64_Phdr;
using ElfShdr = Elf64_Shdr;
using ElfSym = Elf64_Sym;
#else
using ElfEhdr = Elf32_Ehdr;
using ElfPhdr = Elf32_Phdr;
using ElfShdr = Elf32_Shdr;
using ElfSym = Elf32_Sym;
#endif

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

void* ProcessMaps::FindRemoteSymbol(pid_t pid, const char* moduleName, const char* symbolName)
{
    char mapsPath[64];
    snprintf(mapsPath, sizeof(mapsPath), "/proc/%d/maps", pid);

    FILE* mapsFile = fopen(mapsPath, "r");
    if (!mapsFile) return nullptr;

    uintptr_t baseAddress = 0;
    std::string modulePath;
    char line[1024];
    while (fgets(line, sizeof(line), mapsFile))
    {
        if (!strstr(line, moduleName)) continue;

        unsigned long start = 0;
        if (sscanf(line, "%lx-", &start) != 1) continue;
        char* pathPtr = strchr(line, '/');
        if (!pathPtr) continue;
        char* newline = strchr(pathPtr, '\n');
        if (newline) *newline = '\0';

        baseAddress = static_cast<uintptr_t>(start);
        modulePath = pathPtr;
        break;
    }
    fclose(mapsFile);

    if (baseAddress == 0 || modulePath.empty()) return nullptr;

    FILE* elf = fopen(modulePath.c_str(), "rb");
    if (!elf) return nullptr;

    ElfEhdr ehdr{};
    if (fread(&ehdr, 1, sizeof(ehdr), elf) != sizeof(ehdr) ||
        memcmp(ehdr.e_ident, ELFMAG, SELFMAG) != 0)
    {
        fclose(elf);
        return nullptr;
    }

    uintptr_t minLoadVaddr = ~static_cast<uintptr_t>(0);
    if (ehdr.e_phnum > 0 && fseek(elf, static_cast<long>(ehdr.e_phoff), SEEK_SET) == 0)
    {
        for (uint16_t i = 0; i < ehdr.e_phnum; ++i)
        {
            ElfPhdr phdr{};
            if (fread(&phdr, 1, sizeof(phdr), elf) != sizeof(phdr)) break;
            if (phdr.p_type == PT_LOAD && phdr.p_vaddr < minLoadVaddr)
            {
                minLoadVaddr = static_cast<uintptr_t>(phdr.p_vaddr);
            }
        }
    }
    if (minLoadVaddr == ~static_cast<uintptr_t>(0)) minLoadVaddr = 0;

    if (ehdr.e_shnum == 0 || fseek(elf, static_cast<long>(ehdr.e_shoff), SEEK_SET) != 0)
    {
        fclose(elf);
        return nullptr;
    }

    std::vector<ElfShdr> sections(ehdr.e_shnum);
    if (fread(sections.data(), sizeof(ElfShdr), ehdr.e_shnum, elf) != ehdr.e_shnum)
    {
        fclose(elf);
        return nullptr;
    }

    for (const auto& shdr : sections)
    {
        if (shdr.sh_type != SHT_DYNSYM && shdr.sh_type != SHT_SYMTAB) continue;
        if (shdr.sh_link >= sections.size() || shdr.sh_entsize != sizeof(ElfSym)) continue;

        const auto& strShdr = sections[shdr.sh_link];
        std::vector<char> strtab(strShdr.sh_size);
        if (fseek(elf, static_cast<long>(strShdr.sh_offset), SEEK_SET) != 0 ||
            fread(strtab.data(), 1, strtab.size(), elf) != strtab.size())
        {
            continue;
        }

        size_t symCount = shdr.sh_size / sizeof(ElfSym);
        std::vector<ElfSym> syms(symCount);
        if (fseek(elf, static_cast<long>(shdr.sh_offset), SEEK_SET) != 0 ||
            fread(syms.data(), sizeof(ElfSym), symCount, elf) != symCount)
        {
            continue;
        }

        for (const auto& sym : syms)
        {
            if (sym.st_value == 0 || sym.st_name >= strtab.size()) continue;
            if (strcmp(strtab.data() + sym.st_name, symbolName) == 0)
            {
                fclose(elf);
                return reinterpret_cast<void*>(baseAddress + (static_cast<uintptr_t>(sym.st_value) - minLoadVaddr));
            }
        }
    }

    fclose(elf);
    return nullptr;
}
