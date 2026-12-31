// Host-only stub for ReverbTest / SoundGraphTest where libmysofa is not installed.
// Never compiled into Android CMake builds (app/src/main/cpp/CMakeLists.txt links real SofaHrtfConvolver.cpp + libmysofa).
#include "spatial/SofaHrtfConvolver.h"

namespace lastwave::audio::spatial {

SofaHrtfConvolver::~SofaHrtfConvolver() = default;
void SofaHrtfConvolver::configure(double sampleRate) noexcept { sampleRate_ = sampleRate; }
void SofaHrtfConvolver::reset() noexcept {}
bool SofaHrtfConvolver::loadSofaBytes(const uint8_t*, int32_t) noexcept { return false; }
void SofaHrtfConvolver::unloadSofa() noexcept {}
void SofaHrtfConvolver::updateFirForAngle(MYSOFA_EASY*, float, float) noexcept {}
bool SofaHrtfConvolver::processBinaural(float, float, float, float, float&, float&) noexcept { return false; }

} // namespace lastwave::audio::spatial
