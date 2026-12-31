cmake_minimum_required(VERSION 3.22.1)
if(DEFINED ENV{CI} OR DEFINED ENV{USE_CCACHE})
    find_program(CCACHE_PROGRAM ccache)
    if(CCACHE_PROGRAM)
        # Launch by name: CI caches .cxx, and a baked-in absolute path breaks
        # the restored build when ccache is installed somewhere else.
        set(CMAKE_C_COMPILER_LAUNCHER ccache)
        set(CMAKE_CXX_COMPILER_LAUNCHER ccache)
    endif()
endif()
project(lastwave_audio LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Support 16 KB page sizes on Android 15+ (e.g. Galaxy S25 series)
# Android 15+ devices may run 16 KB memory-page kernels. Shared libraries
# that are only 4 KB ELF-aligned trigger loader compatibility warnings (or
# fail outright) on such devices. Directory-wide so the bundled soxr shared
# library inherits the same alignment.
add_link_options("-Wl,-z,max-page-size=16384")

find_package(oboe REQUIRED CONFIG)

# libsoxr 0.1.3 is pinned for reproducible HQ sinc resampling. It is built as
# a separate LGPL shared library rather than statically folded into the app.
include(FetchContent)
FetchContent_Declare(
    soxr_source
    URL https://github.com/chirlu/soxr/archive/refs/tags/0.1.3.tar.gz
    URL_HASH SHA256=db6ca1b1e8405c6ef92f8294fc123d910abf0a114003b3f0f13fa57a95fd62d0
)
FetchContent_GetProperties(soxr_source)
if(NOT soxr_source_POPULATED)
    FetchContent_Populate(soxr_source)
    list(APPEND CMAKE_MODULE_PATH "${soxr_source_SOURCE_DIR}/cmake/Modules")
    set(BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(BUILD_LSR_TESTS OFF CACHE BOOL "" FORCE)
    set(WITH_LSR_BINDINGS OFF CACHE BOOL "" FORCE)
    set(WITH_OPENMP OFF CACHE BOOL "" FORCE)
    set(WITH_CR32S OFF CACHE BOOL "" FORCE)
    set(WITH_CR64S OFF CACHE BOOL "" FORCE)
    set(WITH_PFFFT OFF CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
    add_subdirectory("${soxr_source_SOURCE_DIR}" "${soxr_source_BINARY_DIR}" EXCLUDE_FROM_ALL)
    # Android APKs need an unversioned DT_SONAME/file name for reliable
    # packaging and namespace loading of transitive native dependencies.
    set_target_properties(soxr PROPERTIES VERSION "" SOVERSION "")
endif()

# libmysofa v1.3.5 (static) + NDK zlib for AES69 .sofa HRTF parsing
FetchContent_Declare(
    libmysofa_source
    URL https://github.com/hoene/libmysofa/archive/refs/tags/v1.3.5.tar.gz
    URL_HASH SHA256=f29508c335c83d8703f943ffc9ca783ac39aca84e851357f13a55af0f8143137
)
set(BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC_LIBS ON CACHE BOOL "" FORCE)
set(CODE_COVERAGE OFF CACHE BOOL "" FORCE)
set(ADDRESS_SANITIZE OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(libmysofa_source)
set_target_properties(mysofa-static PROPERTIES POSITION_INDEPENDENT_CODE ON)

# pffft (static) for partitioned True-Stereo room IR convolution
FetchContent_Declare(
    pffft_source
    URL https://github.com/marton78/pffft/archive/c136dfb36314058c8e2fcbca5cd5a113b083ea26.tar.gz
    URL_HASH SHA256=9e47c5fe8ac5f62eba2839475fd344c7b31edc73a3993aa647c3fd7407273437
)
set(PFFFT_USE_TYPE_FLOAT ON CACHE BOOL "" FORCE)
set(PFFFT_USE_TYPE_DOUBLE OFF CACHE BOOL "" FORCE)
set(PFFFT_USE_SIMD ON CACHE BOOL "" FORCE)
set(PFFFT_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(PFFFT_BUILD_BENCHMARKS OFF CACHE BOOL "" FORCE)
set(PFFFT_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(pffft_source)
set_target_properties(PFFFT PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_library(
    lastwave_audio
    SHARED
    AudioEngine.cpp
    DirectOutputBridge.cpp
    DirectOutputStream.cpp
    QualcommDirectBridge.cpp
    DspProcessor.cpp
    Spatial8DNode.cpp
    DspGraph.cpp
    ConvolverNode.cpp
    DynamicsNodes.cpp
    ColorationNodes.cpp
    AdvancedNodes.cpp
    VdcParser.cpp
    ParametricEq.cpp
    ParametricEqBridge.cpp
    SoundGraph.cpp
    NativeBridge.cpp
    SecretsBridge.cpp
    dsd/DsdDecimator.cpp
    dsd/DsdJniBridge.cpp
    spatial/SpatialDspCore.cpp
    spatial/SofaHrtfConvolver.cpp
    bridge/JniBridge.cpp
    core/LastWaveDspEngine.cpp
    dsp/SofaHrtfProcessor.cpp
    dsp/RoomReflections.cpp
)

target_include_directories(
    lastwave_audio
    PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${soxr_source_SOURCE_DIR}/src"
    "${libmysofa_source_SOURCE_DIR}/src/hrtf"
    "${libmysofa_source_BINARY_DIR}/src"
    "${pffft_source_SOURCE_DIR}/include"
)

target_compile_definitions(
    lastwave_audio
    PRIVATE
    MYSOFA_STATIC_DEFINE
)

target_compile_options(
    lastwave_audio
    PRIVATE
    # Debug builds had no -O flag, so the DSP ran at -O0. Keep symbols but
    # optimize the audio path; release already uses RelWithDebInfo (-O2).
    $<$<CONFIG:Debug>:-O2>
    $<$<CONFIG:Release>:-O3>
    -Wall
    -Wextra
    -Wpedantic
    -Wconversion
    -Wshadow
)

# Keep strict IEEE math (no -ffast-math) on double-biquad & limiter TUs
set_source_files_properties(
    core/LastWaveDspEngine.cpp
    PROPERTIES COMPILE_OPTIONS "-fno-fast-math"
)

find_library(ZLIB_LIB z)

target_link_libraries(
    lastwave_audio
    PRIVATE
    oboe::oboe
    soxr
    mysofa-static
    PFFFT
    ${ZLIB_LIB}
    android
    log
)
