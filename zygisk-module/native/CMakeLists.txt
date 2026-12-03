cmake_minimum_required(VERSION 3.22.1)
project(tanukisms_zygisk LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)

option(TANUKI_USE_FETCHCONTENT "Fetch LSPlant and Dobby automatically if not vendored" ON)

# Optional: vendored third_party/lsplant & third_party/dobby or FetchContent
if(EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/third_party/lsplant/lsplant/src/main/jni/CMakeLists.txt")
    set(LSPLANT_BUILD_SHARED OFF CACHE BOOL "" FORCE)
    add_subdirectory(third_party/lsplant/lsplant/src/main/jni)
elseif(TANUKI_USE_FETCHCONTENT)
    include(FetchContent)
    set(LSPLANT_BUILD_SHARED OFF CACHE BOOL "" FORCE)
    FetchContent_Declare(
        lsplant
        GIT_REPOSITORY https://github.com/LSPosed/LSPlant.git
        GIT_TAG v6.4
        GIT_SHALLOW TRUE
        GIT_SUBMODULES "lsplant/src/main/jni/external/dex_builder"
        SOURCE_SUBDIR lsplant/src/main/jni
    )
    FetchContent_Declare(
        dobby
        GIT_REPOSITORY https://github.com/LSPosed/Dobby.git
        GIT_TAG master
        GIT_SHALLOW TRUE
        GIT_SUBMODULES ""
    )
    set(DOBBY_GENERATE_SHARED OFF CACHE BOOL "" FORCE)
    set(DOBBY_DEBUG OFF CACHE BOOL "" FORCE)
    FetchContent_MakeAvailable(lsplant dobby)
endif()

add_library(tanukisms_zygisk SHARED
    src/main.cpp
    src/companion.cpp
)

target_include_directories(tanukisms_zygisk PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/include
)

target_compile_options(tanukisms_zygisk PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
    -fno-exceptions
    -fno-rtti
    -O2
)

target_link_options(tanukisms_zygisk PRIVATE
    -Wl,--exclude-libs,ALL
    -Wl,--gc-sections
)

find_library(log-lib log)

target_link_libraries(tanukisms_zygisk PRIVATE
    ${log-lib}
)

if(TARGET lsplant_static)
    target_link_libraries(tanukisms_zygisk PRIVATE lsplant_static)
    target_compile_definitions(tanukisms_zygisk PRIVATE TANUKI_HAS_LSPLANT=1)
elseif(TARGET lsplant)
    target_link_libraries(tanukisms_zygisk PRIVATE lsplant)
    target_compile_definitions(tanukisms_zygisk PRIVATE TANUKI_HAS_LSPLANT=1)
endif()

if(TARGET dobby_static)
    target_link_libraries(tanukisms_zygisk PRIVATE dobby_static)
    target_compile_definitions(tanukisms_zygisk PRIVATE TANUKI_HAS_DOBBY=1)
elseif(TARGET dobby)
    target_link_libraries(tanukisms_zygisk PRIVATE dobby)
    target_compile_definitions(tanukisms_zygisk PRIVATE TANUKI_HAS_DOBBY=1)
endif()
