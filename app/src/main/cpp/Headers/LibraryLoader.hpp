#pragma once

#include <cstdint>
#include <sys/types.h>

namespace LibraryLoader
{
    uintptr_t Load(pid_t pid, const char* libraryPath);
}
