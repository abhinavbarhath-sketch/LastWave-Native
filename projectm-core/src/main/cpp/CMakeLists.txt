cmake_minimum_required(VERSION 3.22.1)
if(DEFINED ENV{CI} OR DEFINED ENV{USE_CCACHE})
    find_program(CCACHE_PROGRAM ccache)
    if(CCACHE_PROGRAM)
        set(CMAKE_C_COMPILER_LAUNCHER ccache)
        set(CMAKE_CXX_COMPILER_LAUNCHER ccache)
    endif()
endif()

project(projectmtv)

# Android 15+ 16 KB page alignment (required by LastWave AGENTS.md).
add_link_options("-Wl,-z,max-page-size=16384")

find_library(log-lib log)
find_library(GLESv3-lib GLESv3)
find_library(EGL-lib EGL)
find_library(android-lib android)

get_filename_component(MODULE_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/../../.. ABSOLUTE)

# Fetch exact upstream projectM commit pinned by johnneerdael/ProjectM-Android (LGPL-2.1).
include(FetchContent)
FetchContent_Declare(
    projectm_source
    URL https://github.com/projectM-visualizer/projectm/archive/6f64807467e312034883a4389e6aa80a675458bc.tar.gz
)
FetchContent_GetProperties(projectm_source)
if(NOT projectm_source_POPULATED)
    FetchContent_Populate(projectm_source)
endif()
set(PROJECTM_SOURCE ${projectm_source_SOURCE_DIR})

# GitHub archive tarballs omit submodules; fetch the pinned vendor/projectm-eval commit too.
if(NOT EXISTS ${PROJECTM_SOURCE}/vendor/projectm-eval/CMakeLists.txt)
    FetchContent_Declare(
        projectm_eval_source
        URL https://github.com/projectM-visualizer/projectm-eval/archive/22fb0cfd8f2dfbcd2b68f2443e7f44e19b32c09a.tar.gz
        SOURCE_DIR ${PROJECTM_SOURCE}/vendor/projectm-eval
    )
    FetchContent_GetProperties(projectm_eval_source)
    if(NOT projectm_eval_source_POPULATED)
        FetchContent_Populate(projectm_eval_source)
    endif()
endif()

if(NOT EXISTS ${PROJECTM_SOURCE}/CMakeLists.txt OR NOT EXISTS ${PROJECTM_SOURCE}/vendor/projectm-eval/CMakeLists.txt)
    message(FATAL_ERROR "projectM sources missing or incomplete at ${PROJECTM_SOURCE}")
endif()

# Apply johnneerdael/ProjectM-Android's 38 Android GLES 3.0 patches.
# Each ABI has its own _deps/projectm_source-src; run `git init` inside it so
# `git apply` never walks up into the parent LastWave-Native/.git repository
# (where .cxx/ is gitignored, which caused git apply to skip files).
find_package(Git REQUIRED)
if(NOT EXISTS "${PROJECTM_SOURCE}/.git")
    execute_process(COMMAND ${GIT_EXECUTABLE} init --quiet
        WORKING_DIRECTORY ${PROJECTM_SOURCE} RESULT_VARIABLE init_rc)
    if(NOT init_rc EQUAL 0)
        message(FATAL_ERROR "git init failed in ${PROJECTM_SOURCE}")
    endif()
endif()

set(PROJECTM_PATCH_MARKER "${PROJECTM_SOURCE}/.lastwave_patches_applied")
file(GLOB PROJECTM_PATCHES CONFIGURE_DEPENDS ${MODULE_ROOT}/patches/*.patch)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${PROJECTM_PATCHES})
list(SORT PROJECTM_PATCHES)

if(NOT EXISTS "${PROJECTM_PATCH_MARKER}")
    foreach(patch IN LISTS PROJECTM_PATCHES)
        execute_process(COMMAND ${GIT_EXECUTABLE} apply --whitespace=nowarn ${patch}
            WORKING_DIRECTORY ${PROJECTM_SOURCE}
            RESULT_VARIABLE result
            ERROR_VARIABLE apply_err)
        if(NOT result EQUAL 0)
            message(FATAL_ERROR "projectM patch failed (${result}): ${patch}\n${apply_err}")
        endif()
        message(STATUS "Applied projectM patch ${patch}")
    endforeach()
    file(WRITE "${PROJECTM_PATCH_MARKER}" "ok\n")
endif()

# Hard guard: fail fast if patched API declarations are missing.
file(READ "${PROJECTM_SOURCE}/src/api/include/projectM-4/render_opengl.h" _pm_hdr)
string(FIND "${_pm_hdr}" "projectm_opengl_set_line_reference_size" _pm_patched)
if(_pm_patched EQUAL -1)
    message(FATAL_ERROR "projectM patches did not update render_opengl.h in ${PROJECTM_SOURCE}")
endif()

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(ENABLE_PLAYLIST OFF CACHE BOOL "" FORCE)
set(ENABLE_SYSTEM_PROJECTM_EVAL OFF CACHE BOOL "" FORCE)
set(ENABLE_SYSTEM_GLM OFF CACHE BOOL "" FORCE)
set(ENABLE_SDL_UI OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(BUILD_DOCS OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_DISABLE_FIND_PACKAGE_FLEX ON)
set(CMAKE_DISABLE_FIND_PACKAGE_BISON ON)

file(STRINGS ${PROJECTM_SOURCE}/CMakeLists.txt PROJECTM_VERSION_LINE REGEX "^[ \t]*VERSION [0-9]+\\.[0-9]+\\.[0-9]+")
string(REGEX MATCH "([0-9]+)\\.([0-9]+)\\.([0-9]+)" CMAKE_PROJECT_VERSION "${PROJECTM_VERSION_LINE}")
if(NOT CMAKE_PROJECT_VERSION)
    message(FATAL_ERROR "projectM version not found in ${PROJECTM_SOURCE}/CMakeLists.txt")
endif()
set(CMAKE_PROJECT_VERSION_MAJOR ${CMAKE_MATCH_1})
set(CMAKE_PROJECT_VERSION_MINOR ${CMAKE_MATCH_2})
set(CMAKE_PROJECT_VERSION_PATCH ${CMAKE_MATCH_3})
add_subdirectory(${PROJECTM_SOURCE} projectm EXCLUDE_FROM_ALL)

add_library(projectmtv SHARED native-lib.cpp snapshot_fade.cpp preset_prewarm.cpp)

target_compile_options(projectmtv PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter)

target_link_libraries(projectmtv
    libprojectM::projectM
    ${log-lib}
    ${GLESv3-lib}
    ${EGL-lib}
    ${android-lib}
)

set_target_properties(projectmtv PROPERTIES
    CXX_STANDARD 17
    CXX_STANDARD_REQUIRED ON
    DEBUG_POSTFIX ""
)
