#pragma once

#include <sys/types.h>

namespace Injector
{
    bool Inject(pid_t pid, const char* libraryPath);
}
