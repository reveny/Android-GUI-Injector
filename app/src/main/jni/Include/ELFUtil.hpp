#pragma once

#include <elf.h>
#include <stdint.h>

namespace ELFParser {
    const size_t INVALID_SYMBOL_OFF = static_cast<size_t>(-1);

    enum class MachineType : uint16_t {
        ELF_EM_NONE = EM_NONE,
        ELF_EM_386 = EM_386,
        ELF_EM_ARM = EM_ARM,
        ELF_EM_X86_64 = EM_X86_64,
        ELF_EM_AARCH64 = EM_AARCH64
    };

    MachineType GetMachineType(const char* filePath);

    uintptr_t GetSymbolOffset32(uintptr_t entryAddr, Elf32_Ehdr* entryElf, const char* symbolName);

    uintptr_t GetSymbolOffset64(uintptr_t entryAddr, Elf64_Ehdr* entryElf, const char* symbolName);

    uintptr_t GetSymbolOffset(const char* elfPath, const char* symbolName);
}
