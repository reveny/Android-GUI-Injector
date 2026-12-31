#include "RemoteProcess.hpp"

#include <algorithm>
#include <cerrno>
#include <csignal>
#include <cstdarg>
#include <cstdlib>
#include <cstring>
#include <elf.h>
#include <string>
#include <sys/ptrace.h>
#include <sys/uio.h>
#include <sys/wait.h>
#include <unistd.h>
#include <vector>
#if defined(__x86_64__) || defined(__i386__)
#include <sys/user.h>
#endif

#include "NativeLog.hpp"
#include "ProcessMaps.hpp"
#include "Ptrace.hpp"

#if defined(__aarch64__)
using RegisterSet = user_pt_regs;
static constexpr uintptr_t CPSR_T_MASK = (1u << 5);
#elif defined(__arm__)
using RegisterSet = pt_regs;
static constexpr uintptr_t CPSR_T_MASK = (1u << 5);
#elif defined(__x86_64__) || defined(__i386__)
using RegisterSet = user_regs_struct;
#else
#error "Unsupported architecture"
#endif

static bool RemoteRead(pid_t pid, uintptr_t address, void* buffer, size_t length)
{
    for (size_t i = 0; i < length; i += sizeof(long))
    {
        errno = 0;
        long data = Ptrace::Trace(PTRACE_PEEKTEXT, pid, reinterpret_cast<void*>(address + i));
        if (data == -1 && errno != 0) return false;

        memcpy(static_cast<uint8_t*>(buffer) + i, &data, std::min(length - i, sizeof(data)));
    }
    return true;
}

static bool RemoteWrite(pid_t pid, uintptr_t address, const void* buffer, size_t length)
{
    for (size_t i = 0; i < length; i += sizeof(long))
    {
        long data = 0;
        size_t chunk = std::min(length - i, sizeof(data));
        if (chunk < sizeof(data))
        {
            errno = 0;
            long existing = Ptrace::Trace(PTRACE_PEEKTEXT, pid, reinterpret_cast<void*>(address + i));
            if (existing == -1 && errno != 0) return false;
            data = existing;
        }
        memcpy(&data, static_cast<const uint8_t*>(buffer) + i, chunk);

        if (Ptrace::Trace(PTRACE_POKETEXT, pid, reinterpret_cast<void*>(address + i), data) < 0) return false;
    }
    return true;
}

static bool RemoteGetRegs(pid_t pid, RegisterSet* regs)
{
#if defined(__arm__)
    if (Ptrace::Trace(PTRACE_GETREGS, pid, nullptr, regs) == -1)
    {
        NativeLog::Error("Failed to get remote registers: %s", strerror(errno));
        return false;
    }
    return true;
#else
    iovec iov{};
    iov.iov_base = regs;
    iov.iov_len = sizeof(*regs);

    if (Ptrace::Trace(PTRACE_GETREGSET, pid, reinterpret_cast<void*>(NT_PRSTATUS), &iov) == -1)
    {
        NativeLog::Error("Failed to get remote registers: %s", strerror(errno));
        return false;
    }
    return true;
#endif
}

static bool RemoteSetRegs(pid_t pid, RegisterSet* regs)
{
#if defined(__arm__)
    if (Ptrace::Trace(PTRACE_SETREGS, pid, nullptr, regs) == -1)
    {
        NativeLog::Error("Failed to set remote registers: %s", strerror(errno));
        return false;
    }
    return true;
#else
    iovec iov{};
    iov.iov_base = regs;
    iov.iov_len = sizeof(*regs);

    if (Ptrace::Trace(PTRACE_SETREGSET, pid, reinterpret_cast<void*>(NT_PRSTATUS), &iov) == -1)
    {
        NativeLog::Error("Failed to set remote registers: %s", strerror(errno));
        return false;
    }
    return true;
#endif
}

static uintptr_t RemoteCallAbi(pid_t pid, uintptr_t functionAddress, int argCount, va_list args)
{
    RegisterSet regs{};
    RegisterSet originalRegs{};

    if (!RemoteGetRegs(pid, &regs))
    {
        NativeLog::Error("Failed to read remote registers for call");
        return static_cast<uintptr_t>(-1);
    }

    memcpy(&originalRegs, &regs, sizeof(regs));

    std::vector<uintptr_t> argValues(static_cast<size_t>(argCount));
    for (int i = 0; i < argCount; ++i)
    {
        argValues[static_cast<size_t>(i)] = va_arg(args, uintptr_t);
    }

#if defined(__aarch64__)
    constexpr int PARAMS_IN_REGS = 8;
    for (int i = 0; i < argCount && i < PARAMS_IN_REGS; ++i)
    {
        regs.regs[i] = argValues[static_cast<size_t>(i)];
    }
    if (argCount > PARAMS_IN_REGS)
    {
        size_t stackSize = sizeof(uintptr_t) * static_cast<size_t>(argCount - PARAMS_IN_REGS);
        stackSize = (stackSize + 15u) & ~static_cast<size_t>(15u);
        regs.sp -= stackSize;
        uintptr_t stack = regs.sp;
        for (int i = PARAMS_IN_REGS; i < argCount; ++i)
        {
            uintptr_t arg = argValues[static_cast<size_t>(i)];
            if (!RemoteWrite(pid, stack, &arg, sizeof(uintptr_t)))
            {
                (void)RemoteSetRegs(pid, &originalRegs);
                return static_cast<uintptr_t>(-1);
            }
            stack += sizeof(uintptr_t);
        }
    }
    regs.pc = functionAddress;
    if (regs.pc & 1)
    {
        regs.pc &= ~static_cast<uintptr_t>(1u);
        regs.pstate |= CPSR_T_MASK;
    }
    else
    {
        regs.pstate &= ~CPSR_T_MASK;
    }
    regs.regs[30] = 0;

#elif defined(__arm__)
    constexpr int PARAMS_IN_REGS = 4;
    for (int i = 0; i < argCount && i < PARAMS_IN_REGS; ++i)
    {
        regs.uregs[i] = static_cast<long>(argValues[static_cast<size_t>(i)]);
    }
    if (argCount > PARAMS_IN_REGS)
    {
        size_t stackSize = sizeof(uintptr_t) * static_cast<size_t>(argCount - PARAMS_IN_REGS);
        stackSize = (stackSize + 7u) & ~static_cast<size_t>(7u);
        regs.ARM_sp -= static_cast<long>(stackSize);
        uintptr_t stack = static_cast<uintptr_t>(regs.ARM_sp);
        for (int i = PARAMS_IN_REGS; i < argCount; ++i)
        {
            uintptr_t arg = argValues[static_cast<size_t>(i)];
            if (!RemoteWrite(pid, stack, &arg, sizeof(uintptr_t)))
            {
                (void)RemoteSetRegs(pid, &originalRegs);
                return static_cast<uintptr_t>(-1);
            }
            stack += sizeof(uintptr_t);
        }
    }
    regs.ARM_pc = static_cast<long>(functionAddress);
    if (regs.ARM_pc & 1)
    {
        regs.ARM_pc &= ~1L;
        regs.ARM_cpsr |= static_cast<long>(CPSR_T_MASK);
    }
    else
    {
        regs.ARM_cpsr &= ~static_cast<long>(CPSR_T_MASK);
    }
    regs.ARM_lr = 0;

#elif defined(__x86_64__)
    constexpr int PARAMS_IN_REGS = 6;
    if (argCount > 0) regs.rdi = argValues[0];
    if (argCount > 1) regs.rsi = argValues[1];
    if (argCount > 2) regs.rdx = argValues[2];
    if (argCount > 3) regs.rcx = argValues[3];
    if (argCount > 4) regs.r8 = argValues[4];
    if (argCount > 5) regs.r9 = argValues[5];

    regs.rsp &= ~static_cast<unsigned long long>(15u);
    if (argCount > PARAMS_IN_REGS)
    {
        size_t extraBytes = sizeof(uintptr_t) * static_cast<size_t>(argCount - PARAMS_IN_REGS);
        extraBytes = (extraBytes + 15u) & ~static_cast<size_t>(15u);
        regs.rsp -= extraBytes;
        uintptr_t stack = static_cast<uintptr_t>(regs.rsp);
        for (int i = PARAMS_IN_REGS; i < argCount; ++i)
        {
            uintptr_t arg = argValues[static_cast<size_t>(i)];
            if (!RemoteWrite(pid, stack, &arg, sizeof(uintptr_t)))
            {
                (void)RemoteSetRegs(pid, &originalRegs);
                return static_cast<uintptr_t>(-1);
            }
            stack += sizeof(uintptr_t);
        }
    }
    regs.rsp -= sizeof(uintptr_t);
    uintptr_t returnAddr = 0;
    if (!RemoteWrite(pid, static_cast<uintptr_t>(regs.rsp), &returnAddr, sizeof(uintptr_t)))
    {
        (void)RemoteSetRegs(pid, &originalRegs);
        return static_cast<uintptr_t>(-1);
    }
    regs.rip = functionAddress;

#elif defined(__i386__)
    regs.esp &= ~15L;
    if (argCount > 0)
    {
        size_t argsBytes = sizeof(uintptr_t) * static_cast<size_t>(argCount);
        argsBytes = (argsBytes + 15u) & ~static_cast<size_t>(15u);
        regs.esp -= static_cast<long>(argsBytes);
        uintptr_t stack = static_cast<uintptr_t>(regs.esp);
        for (int i = 0; i < argCount; ++i)
        {
            uintptr_t arg = argValues[static_cast<size_t>(i)];
            if (!RemoteWrite(pid, stack, &arg, sizeof(uintptr_t)))
            {
                (void)RemoteSetRegs(pid, &originalRegs);
                return static_cast<uintptr_t>(-1);
            }
            stack += sizeof(uintptr_t);
        }
    }
    regs.esp -= static_cast<long>(sizeof(uintptr_t));
    uintptr_t returnAddr = 0;
    if (!RemoteWrite(pid, static_cast<uintptr_t>(regs.esp), &returnAddr, sizeof(uintptr_t)))
    {
        (void)RemoteSetRegs(pid, &originalRegs);
        return static_cast<uintptr_t>(-1);
    }
    regs.eip = static_cast<long>(functionAddress);
#endif

    if (!RemoteSetRegs(pid, &regs))
    {
        (void)RemoteSetRegs(pid, &originalRegs);
        return static_cast<uintptr_t>(-1);
    }

    if (Ptrace::Trace(PTRACE_CONT, pid) == -1)
    {
        (void)RemoteSetRegs(pid, &originalRegs);
        return static_cast<uintptr_t>(-1);
    }

    int status = 0;
    if (!Ptrace::WaitForStop(pid, &status))
    {
        NativeLog::Error("Remote call failed while waiting for pid=%d to stop", pid);
        return static_cast<uintptr_t>(-1);
    }

    bool haveResultRegs = RemoteGetRegs(pid, &regs);
    if (!haveResultRegs)
    {
        NativeLog::Error("Failed to read remote registers after call");
    }

    int stopSignal = WSTOPSIG(status);
#if defined(__aarch64__)
    uintptr_t stopPc = haveResultRegs ? regs.pc : 0;
    uintptr_t result = haveResultRegs ? regs.regs[0] : static_cast<uintptr_t>(-1);
#elif defined(__arm__)
    uintptr_t stopPc = haveResultRegs ? static_cast<uintptr_t>(regs.ARM_pc) : 0;
    uintptr_t result = haveResultRegs ? static_cast<uintptr_t>(regs.ARM_r0) : static_cast<uintptr_t>(-1);
#elif defined(__x86_64__)
    uintptr_t stopPc = haveResultRegs ? static_cast<uintptr_t>(regs.rip) : 0;
    uintptr_t result = haveResultRegs ? static_cast<uintptr_t>(regs.rax) : static_cast<uintptr_t>(-1);
#elif defined(__i386__)
    uintptr_t stopPc = haveResultRegs ? static_cast<uintptr_t>(regs.eip) : 0;
    uintptr_t result = haveResultRegs ? static_cast<uintptr_t>(regs.eax) : static_cast<uintptr_t>(-1);
#endif

    if (haveResultRegs && (stopSignal != SIGSEGV || stopPc != 0))
    {
        siginfo_t signalInfo{};
        void* faultAddress = nullptr;
        if (ptrace(PTRACE_GETSIGINFO, pid, nullptr, &signalInfo) == 0) faultAddress = signalInfo.si_addr;
        NativeLog::Error("Remote call stopped unexpectedly signal=%d pc=%p fault=%p", stopSignal,
                         reinterpret_cast<void*>(stopPc), faultAddress);
    }

    if (!RemoteSetRegs(pid, &originalRegs))
    {
        NativeLog::Error("Failed to restore remote registers");
        return static_cast<uintptr_t>(-1);
    }

    if (!haveResultRegs) return static_cast<uintptr_t>(-1);
    if (stopSignal != SIGSEGV || stopPc != 0) return static_cast<uintptr_t>(-1);

    return result;
}

uintptr_t RemoteProcess::RemoteString(pid_t pid, const char* string)
{
    size_t len = strlen(string) + 1;
    size_t allocSize = std::max<size_t>(256, len);
    uintptr_t map = Call(pid, reinterpret_cast<uintptr_t>(malloc), 1, static_cast<uintptr_t>(allocSize));
    if (map == 0 || map == static_cast<uintptr_t>(-1))
    {
        NativeLog::Error("Failed to allocate remote string memory");
        return static_cast<uintptr_t>(-1);
    }

    if (!Write(pid, map, string, len))
    {
        NativeLog::Error("Failed to write remote string at %p", reinterpret_cast<void*>(map));
        return static_cast<uintptr_t>(-1);
    }

    return map;
}

uintptr_t RemoteProcess::CallAbsolute(pid_t pid, uintptr_t address, int argCount, ...)
{
    va_list args;
    va_start(args, argCount);
    uintptr_t result = RemoteCallAbi(pid, address, argCount, args);
    va_end(args);
    return result;
}

uintptr_t RemoteProcess::Call(pid_t pid, uintptr_t functionAddress, int argCount, ...)
{
    std::string moduleName = ProcessMaps::GetRemoteModuleName(getpid(), functionAddress);
    if (moduleName.empty())
    {
        NativeLog::Error("Failed to resolve module for address %p", reinterpret_cast<void*>(functionAddress));
        return 0x0;
    }

    void* remoteAddress = ProcessMaps::GetRemoteFuncAddr(pid, moduleName.c_str(), reinterpret_cast<void*>(functionAddress));
    if (!remoteAddress)
    {
        NativeLog::Error("Failed to resolve remote function for %s", moduleName.c_str());
        return 0x0;
    }

    NativeLog::Info("Calling remote %s address=%p", moduleName.c_str(), remoteAddress);

    va_list args;
    va_start(args, argCount);
    uintptr_t result = RemoteCallAbi(pid, reinterpret_cast<uintptr_t>(remoteAddress), argCount, args);
    va_end(args);
    return result;
}

bool RemoteProcess::Write(pid_t pid, uintptr_t address, const void* buffer, size_t length)
{
    return RemoteWrite(pid, address, buffer, length);
}

bool RemoteProcess::Read(pid_t pid, uintptr_t address, void* buffer, size_t length)
{
    return RemoteRead(pid, address, buffer, length);
}
