cmake_minimum_required(VERSION 3.22.1)
project(Loader LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(Loader SHARED
    JniBridge.cpp
    Injector.cpp
    LibraryLoader.cpp
    NativeLog.cpp
    ProcessMaps.cpp
    Ptrace.cpp
    RemoteProcess.cpp
)

target_include_directories(Loader PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/Headers
)

target_compile_options(Loader PRIVATE
    -fvisibility=hidden
    -Wall
    -Wextra
)

target_link_options(Loader PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
)

target_link_libraries(Loader PRIVATE
    log
    dl
)
