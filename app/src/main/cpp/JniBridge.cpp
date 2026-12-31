#include <cstdlib>
#include <jni.h>
#include <string>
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
    std::string launcherActivity = GetJavaString(env, data, "getLauncherActivity");
    std::string libraryPath = GetJavaString(env, data, "getLibraryPath");
    bool shouldAutoLaunch = GetJavaBool(env, data, "isShouldAutoLaunch");
    bool shouldKillBeforeLaunch = GetJavaBool(env, data, "isShouldKillBeforeLaunch");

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

    if (shouldKillBeforeLaunch)
    {
        std::string killCmd = "am force-stop " + packageName;
        (void)system(killCmd.c_str());
        usleep(300000);
    }

    if (shouldAutoLaunch && !launcherActivity.empty())
    {
        std::string launchCmd = "am start -n " + launcherActivity;
        (void)system(launchCmd.c_str());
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

    NativeLog::Info("Injecting %s into %s (pid=%d)", libraryPath.c_str(), packageName.c_str(), pid);
    return Injector::Inject(pid, libraryPath.c_str()) ? 0 : -1;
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
