#pragma once

#include <string>
#include <vector>

namespace NativeLog
{
    void Clear();
    void Info(const char* fmt, ...);
    void Warn(const char* fmt, ...);
    void Error(const char* fmt, ...);
    std::vector<std::string> GetAll();
}
