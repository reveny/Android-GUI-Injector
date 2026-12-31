#include "NativeLog.hpp"

#include <android/log.h>
#include <cstdarg>
#include <cstdio>
#include <mutex>

static constexpr const char* LOG_TAG = "Loader";
static std::mutex gLogMutex;
static std::vector<std::string> gLogs;

static void Append(int priority, const char* fmt, va_list args)
{
    char buffer[1024];
    vsnprintf(buffer, sizeof(buffer), fmt, args);
    __android_log_print(priority, LOG_TAG, "%s", buffer);
    std::lock_guard<std::mutex> lock(gLogMutex);
    gLogs.emplace_back(buffer);
}

void NativeLog::Clear()
{
    std::lock_guard<std::mutex> lock(gLogMutex);
    gLogs.clear();
}

void NativeLog::Info(const char* fmt, ...)
{
    va_list args;
    va_start(args, fmt);
    Append(ANDROID_LOG_INFO, fmt, args);
    va_end(args);
}

void NativeLog::Warn(const char* fmt, ...)
{
    va_list args;
    va_start(args, fmt);
    Append(ANDROID_LOG_WARN, fmt, args);
    va_end(args);
}

void NativeLog::Error(const char* fmt, ...)
{
    va_list args;
    va_start(args, fmt);
    Append(ANDROID_LOG_ERROR, fmt, args);
    va_end(args);
}

std::vector<std::string> NativeLog::GetAll()
{
    std::lock_guard<std::mutex> lock(gLogMutex);
    return gLogs;
}
