#pragma once

#include <ELFUtil.hpp>
#include <string>

namespace Utility {
    int GetSDKVersion();

    std::string GetProcessName();
    std::string GetSystemProperty(const char *property);
    ELFParser::MachineType GetMachineType();
}
