#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <jni.h>
#include <string>
#include <sys/stat.h>
#include <sys/xattr.h>
#include <unistd.h>

#include "Injector.hpp"
#include "NativeLog.hpp"
#include "ProcessMaps.hpp"

static std::string GetJavaString(JNIEnv* env, jobject obj, const char* methodName)
{
    jclass cls = env->GetObjectClass(obj);
    if (!cls) return "";
    jmethodID mid = env->GetMethodID(cls, methodName, "()Ljava/lang/String;");
    env->DeleteLocalRef(cls);
    if (!mid) return "";

    auto jstr = static_cast<jstring>(env->CallObjectMethod(obj, mid));
    if (!jstr) return "";

    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    std::string result = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(jstr, chars);
    env->DeleteLocalRef(jstr);
    return result;
}

static bool GetJavaBool(JNIEnv* env, jobject obj, const char* methodName)
{
    jclass cls = env->GetObjectClass(obj);
    if (!cls) return false;
    jmethodID mid = env->GetMethodID(cls, methodName, "()Z");
    env->DeleteLocalRef(cls);
    if (!mid) return false;
    return env->CallBooleanMethod(obj, mid) == JNI_TRUE;
}

static bool CopyFile(const std::string& srcPath, const std::string& dstPath)
{
    FILE* src = fopen(srcPath.c_str(), "rb");
    if (!src)
    {
        NativeLog::Error("Failed to open source library %s: %s", srcPath.c_str(), strerror(errno));
        return false;
    }

    FILE* dst = fopen(dstPath.c_str(), "wb");
    if (!dst)
    {
        NativeLog::Error("Failed to open staging path %s: %s", dstPath.c_str(), strerror(errno));
        fclose(src);
        return false;
    }

    char buffer[16384];
    size_t bytesRead = 0;
    bool ok = true;
    while ((bytesRead = fread(buffer, 1, sizeof(buffer), src)) > 0)
    {
        if (fwrite(buffer, 1, bytesRead, dst) != bytesRead)
        {
            NativeLog::Error("Failed writing staged library %s: %s", dstPath.c_str(), strerror(errno));
            ok = false;
            break;
        }
    }

    if (ferror(src))
    {
        NativeLog::Error("Failed reading source library %s: %s", srcPath.c_str(), strerror(errno));
        ok = false;
    }

    fclose(src);
    fclose(dst);
    return ok;
}

static std::string StageLibrary(const std::string& sourcePath, const std::string& packageName, bool copyToCache)
{
    size_t slash = sourcePath.find_last_of('/');
    std::string fileName = (slash == std::string::npos) ? sourcePath : sourcePath.substr(slash + 1);
    if (fileName.empty())
    {
        NativeLog::Error("Invalid library filename in path: %s", sourcePath.c_str());
        return "";
    }

    std::string stagedPath;
    struct stat appDirStat{};
    bool hasAppOwner = false;

    if (copyToCache)
    {
        std::string appDataDir = "/data/data/" + packageName;
        std::string cacheDir = appDataDir + "/cache";
        hasAppOwner = (stat(appDataDir.c_str(), &appDirStat) == 0);
        mkdir(cacheDir.c_str(), 0771);
        if (hasAppOwner)
        {
            (void)chown(cacheDir.c_str(), appDirStat.st_uid, appDirStat.st_gid);
        }
        stagedPath = cacheDir + "/" + fileName;
    }
    else
    {
        stagedPath = "/data/local/tmp/" + fileName;
    }

    if (sourcePath != stagedPath)
    {
        if (!CopyFile(sourcePath, stagedPath))
        {
            return "";
        }
        NativeLog::Info("Staged %s -> %s", sourcePath.c_str(), stagedPath.c_str());
    }

    if (copyToCache && hasAppOwner)
    {
        if (chown(stagedPath.c_str(), appDirStat.st_uid, appDirStat.st_gid) != 0)
        {
            NativeLog::Warn("chown failed on %s: %s", stagedPath.c_str(), strerror(errno));
        }
    }

    if (chmod(stagedPath.c_str(), 0755) != 0)
    {
        NativeLog::Warn("chmod 0755 failed on %s: %s", stagedPath.c_str(), strerror(errno));
    }

    static constexpr const char* SELINUX_CONTEXT = "u:object_r:apk_data_file:s0";
    if (setxattr(stagedPath.c_str(), "security.selinux", SELINUX_CONTEXT, strlen(SELINUX_CONTEXT) + 1, 0) != 0)
    {
        NativeLog::Warn("setxattr selinux failed on %s: %s", stagedPath.c_str(), strerror(errno));
    }

    return stagedPath;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_reveny_injector_core_Native_Inject(JNIEnv* env, jclass, jobject data)
{
    NativeLog::Clear();
    if (!data)
    {
        NativeLog::Error("InjectorData is null");
        return -1;
    }

    std::string packageName = GetJavaString(env, data, "getPackageName");
    std::string libraryPath = GetJavaString(env, data, "getLibraryPath");
    bool shouldAutoLaunch = GetJavaBool(env, data, "isShouldAutoLaunch");
    bool copyToCache = GetJavaBool(env, data, "isCopyToCache");

    if (packageName.empty() || libraryPath.empty())
    {
        NativeLog::Error("Package name or library path is empty");
        return -1;
    }

    if (access(libraryPath.c_str(), R_OK) != 0)
    {
        NativeLog::Error("Library not readable: %s", libraryPath.c_str());
        return -1;
    }

    std::string stagedPath = StageLibrary(libraryPath, packageName, copyToCache);
    if (stagedPath.empty())
    {
        return -1;
    }

    pid_t pid = ProcessMaps::FindProcessId(packageName.c_str());
    if (pid <= 0 && shouldAutoLaunch)
    {
        for (int i = 0; i < 40 && pid <= 0; ++i)
        {
            usleep(100000);
            pid = ProcessMaps::FindProcessId(packageName.c_str());
        }
    }

    if (pid <= 0)
    {
        NativeLog::Error("Target process %s is not running", packageName.c_str());
        return -1;
    }

    NativeLog::Info("Injecting %s into %s (pid=%d)", stagedPath.c_str(), packageName.c_str(), pid);
    return Injector::Inject(pid, stagedPath.c_str()) ? 0 : -1;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_io_github_reveny_injector_core_Native_GetNativeLogs(JNIEnv* env, jclass)
{
    auto logs = NativeLog::GetAll();
    jclass stringClass = env->FindClass("java/lang/String");
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(logs.size()), stringClass, nullptr);
    for (size_t i = 0; i < logs.size(); ++i)
    {
        jstring str = env->NewStringUTF(logs[i].c_str());
        env->SetObjectArrayElement(result, static_cast<jsize>(i), str);
        env->DeleteLocalRef(str);
    }
    env->DeleteLocalRef(stringClass);
    return result;
}
