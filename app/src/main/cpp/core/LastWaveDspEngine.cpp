#include "LastWaveDspEngine.h"
#include <algorithm>
#include <cmath>

namespace lastwave::dsp {

namespace {
float linearToDb(float peak) noexcept {
    if (peak <= 1e-6f) return -120.0f;
    return 20.0f * std::log10(peak);
}
} // namespace

void LastWaveDspEngine::prepare(double sampleRate, int32_t maxFrames) noexcept {
    sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
    maxFrames_ = std::max(64, maxFrames);

    const std::size_t n = static_cast<std::size_t>(maxFrames_);
    inL_.assign(n, 0.0f);
    inR_.assign(n, 0.0f);
    dryMatchedL_.assign(n, 0.0f);
    dryMatchedR_.assign(n, 0.0f);
    subMono_.assign(n, 0.0f);
    highL_.assign(n, 0.0f);
    highR_.assign(n, 0.0f);
    layer0_.assign(n, 0.0f);
    layer1_.assign(n, 0.0f);
    layer2_.assign(n, 0.0f);
    spatialL_.assign(n, 0.0f);
    spatialR_.assign(n, 0.0f);
    convertScratch_.assign(n * 2u, 0.0f);

    wetMixSmooth_.configure(sampleRate_, 10.0, 0.85f);
    headroom_.prepare(sampleRate_);
    subBassAnchor_.prepare(sampleRate_);
    splitter_.prepare(sampleRate_);
    choreographer_.prepare(sampleRate_);
    hrtf_.prepare(sampleRate_);
    room_.prepare(sampleRate_);
    autoEq_.prepare(sampleRate_);
    limiter_.prepare(sampleRate_);

    telemetry_.sampleRateHz.store(static_cast<int32_t>(sampleRate_), std::memory_order_relaxed);
    prepared_ = true;
}

void LastWaveDspEngine::reset() noexcept {
    headroom_.reset();
    subBassAnchor_.reset();
    splitter_.reset();
    choreographer_.reset();
    hrtf_.reset();
    room_.reset();
    autoEq_.reset();
    limiter_.reset();
}

void LastWaveDspEngine::drainCommands() noexcept {
    EngineCommand cmd{};
    while (cmdQueue_.pop(cmd)) {
        if (cmd.type == EngineCmdType::SetSofaHandle) {
            if (ownedSofa_ != nullptr && ownedSofa_ != cmd.sofaHandle) {
                RetiredResource retired{ownedSofa_};
                retireQueue_.push(retired);
            }
            ownedSofa_ = cmd.sofaHandle;
            hrtf_.setSofaHandle(cmd.sofaHandle, cmd.sofaFilterLen, cmd.sofaId);
            telemetry_.activeSofaId.store(cmd.sofaId, std::memory_order_relaxed);
        } else if (cmd.type == EngineCmdType::SetAutoEqTable) {
            autoEq_.applyTable(cmd.eqTable);
        }
    }
}

void LastWaveDspEngine::processDirect(
    const uint8_t* src,
    PcmSampleFormat srcFormat,
    int32_t srcChannels,
    int32_t frameCount,
    float* dstStereo) noexcept {
    if (!src || !dstStereo || frameCount <= 0) return;
    if (!prepared_) prepare(sampleRate_, std::max(frameCount, kDefaultMaxFrames));

    int32_t offset = 0;
    const int32_t srcStride = std::max(1, srcChannels) *
        (srcFormat == PcmSampleFormat::Int16 ? 2
         : srcFormat == PcmSampleFormat::Int24Packed ? 3 : 4);

    while (offset < frameCount) {
        const int32_t chunk = std::min(frameCount - offset, maxFrames_);
        FormatConverter::toStereoFloat32(
            src + static_cast<std::size_t>(offset) * static_cast<std::size_t>(srcStride),
            srcFormat,
            srcChannels,
            chunk,
            dstStereo + static_cast<std::size_t>(offset) * 2u);
        processBlock(dstStereo + static_cast<std::size_t>(offset) * 2u, chunk);
        offset += chunk;
    }
}

void LastWaveDspEngine::processBlock(float* interleavedStereo, int32_t frameCount) noexcept {
    if (!interleavedStereo || frameCount <= 0) return;
    if (!prepared_) prepare(sampleRate_, std::max(frameCount, kDefaultMaxFrames));

    int32_t offset = 0;
    while (offset < frameCount) {
        const int32_t chunk = std::min(frameCount - offset, maxFrames_);
        float* ptr = interleavedStereo + static_cast<std::size_t>(offset) * 2u;

        float inPeak = 0.0f;
        for (int32_t i = 0; i < chunk; ++i) {
            const float l = ptr[i * 2];
            const float r = ptr[i * 2 + 1];
            inL_[i] = l;
            inR_[i] = r;
            const float p = std::max(std::abs(l), std::abs(r));
            if (p > inPeak) inPeak = p;
        }
        telemetry_.inputPeakDb.store(linearToDb(inPeak), std::memory_order_relaxed);

        runCoreChain(chunk, false, nullptr, nullptr, nullptr, nullptr);

        float outPeak = 0.0f;
        for (int32_t i = 0; i < chunk; ++i) {
            const float l = spatialL_[i];
            const float r = spatialR_[i];
            ptr[i * 2] = l;
            ptr[i * 2 + 1] = r;
            const float p = std::max(std::abs(l), std::abs(r));
            if (p > outPeak) outPeak = p;
        }
        telemetry_.outputPeakDb.store(linearToDb(outPeak), std::memory_order_relaxed);
        offset += chunk;
    }
}

void LastWaveDspEngine::processStemsBlock(
    const float* vocals,
    const float* other,
    const float* drums,
    const float* bass,
    float* outInterleavedStereo,
    int32_t frameCount) noexcept {
    if (!vocals || !other || !drums || !bass || !outInterleavedStereo || frameCount <= 0) return;
    if (!prepared_) prepare(sampleRate_, std::max(frameCount, kDefaultMaxFrames));

    int32_t offset = 0;
    while (offset < frameCount) {
        const int32_t chunk = std::min(frameCount - offset, maxFrames_);
        for (int32_t i = 0; i < chunk; ++i) {
            const float s = vocals[offset + i] + other[offset + i] + drums[offset + i] + bass[offset + i];
            inL_[i] = s;
            inR_[i] = s;
        }
        runCoreChain(
            chunk,
            true,
            vocals + offset,
            other + offset,
            drums + offset,
            bass + offset);
        for (int32_t i = 0; i < chunk; ++i) {
            outInterleavedStereo[(offset + i) * 2] = spatialL_[i];
            outInterleavedStereo[(offset + i) * 2 + 1] = spatialR_[i];
        }
        offset += chunk;
    }
}

void LastWaveDspEngine::runCoreChain(
    int32_t chunk,
    bool useCachedStems,
    const float* stemVocals,
    const float* stemOther,
    const float* stemDrums,
    const float* stemBass) noexcept {
    drainCommands();

    const bool enabled = params_.enabled.load(std::memory_order_relaxed);
    const bool bypassAb = params_.bypassAb.load(std::memory_order_relaxed);
    const float rgDb = params_.replayGainDb.load(std::memory_order_relaxed);
    const float headroomDb = params_.headroomDb.load(std::memory_order_relaxed);

    headroom_.configure(rgDb, headroomDb, !enabled || bypassAb);
    headroom_.processInput(
        inL_.data(),
        inR_.data(),
        highL_.data(),
        highR_.data(),
        dryMatchedL_.data(),
        dryMatchedR_.data(),
        chunk);

    if (!enabled) {
        std::copy_n(dryMatchedL_.data(), chunk, spatialL_.data());
        std::copy_n(dryMatchedR_.data(), chunk, spatialR_.data());
        limiter_.setCeilingDb(params_.limiterCeilingDb.load(std::memory_order_relaxed));
        limiter_.process(spatialL_.data(), spatialR_.data(), chunk);
        telemetry_.limiterGainReductionDb.store(limiter_.lastGainReductionDb(), std::memory_order_relaxed);
        telemetry_.clipCount.store(limiter_.clipCount(), std::memory_order_relaxed);
        return;
    }

    // 1. LR4 Sub-Bass Mono Anchor (60-180 Hz)
    const bool anchorEnabled = params_.subBassAnchorEnabled.load(std::memory_order_relaxed);
    subBassAnchor_.setCutoffHz(params_.subBassCutoffHz.load(std::memory_order_relaxed));
    subBassAnchor_.process(
        highL_.data(),
        highR_.data(),
        subMono_.data(),
        inL_.data(),
        inR_.data(),
        chunk,
        anchorEnabled);

    // 2. Spatial Layer Splitter (Zero-Latency Multiband vs Cached AI Stems)
    if (useCachedStems && stemVocals && stemOther && stemDrums && stemBass) {
        SpatialLayerSplitter::processCachedStems(
            stemVocals, stemOther, stemDrums,
            layer0_.data(), layer1_.data(), layer2_.data(), chunk);
        for (int32_t i = 0; i < chunk; ++i) {
            subMono_[i] = stemBass[i];
        }
        telemetry_.activeLayerMode.store(
            static_cast<int32_t>(SpatialLayerMode::CachedAiStems),
            std::memory_order_relaxed);
    } else {
        splitter_.processZeroLatency(
            inL_.data(), inR_.data(),
            layer0_.data(), layer1_.data(), layer2_.data(), chunk);
        telemetry_.activeLayerMode.store(
            static_cast<int32_t>(SpatialLayerMode::ZeroLatencyMultiband),
            std::memory_order_relaxed);
    }

    // 3. Orbit Choreographer + Beat Tracker + Head-Tracking Quaternion Fusion
    choreographer_.updateBeatTracker(subMono_.data(), chunk);
    LayerPose poses[3]{};
    float centerAz = 0.0f;
    float centerEl = 0.0f;
    choreographer_.advanceBlock(chunk, params_, poses, centerAz, centerEl);

    telemetry_.currentAzimuthDeg.store(centerAz, std::memory_order_relaxed);
    telemetry_.currentElevationDeg.store(centerEl, std::memory_order_relaxed);
    telemetry_.detectedBpm.store(choreographer_.detectedBpm(), std::memory_order_relaxed);
    telemetry_.stem1AzimuthDeg.store(poses[0].azimuthDeg, std::memory_order_relaxed);
    telemetry_.stem2AzimuthDeg.store(poses[1].azimuthDeg, std::memory_order_relaxed);
    telemetry_.stem3AzimuthDeg.store(poses[2].azimuthDeg, std::memory_order_relaxed);

    // 4. Dual-Slot SOFA HRTF Convolution + Fractional ITD
    const bool useSofa = params_.hrtfEnabled.load(std::memory_order_relaxed);
    std::fill_n(spatialL_.data(), chunk, 0.0f);
    std::fill_n(spatialR_.data(), chunk, 0.0f);
    hrtf_.processLayerAndAccumulate(0, layer0_.data(), spatialL_.data(), spatialR_.data(), chunk, poses[0], useSofa);
    hrtf_.processLayerAndAccumulate(1, layer1_.data(), spatialL_.data(), spatialR_.data(), chunk, poses[1], useSofa);
    hrtf_.processLayerAndAccumulate(2, layer2_.data(), spatialL_.data(), spatialR_.data(), chunk, poses[2], useSofa);

    // 5. Recombine mono-anchored Sub-Bass + Wet/Dry 3D blend
    wetMixSmooth_.setTarget(std::clamp(params_.wetMix.load(std::memory_order_relaxed), 0.0f, 1.0f));
    for (int32_t i = 0; i < chunk; ++i) {
        const float w = wetMixSmooth_.next();
        const float d = 1.0f - w;
        spatialL_[i] = subMono_[i] + spatialL_[i] * w + inL_[i] * d;
        spatialR_[i] = subMono_[i] + spatialR_[i] * w + inR_[i] * d;
    }

    // 6. Room Reflections (Early taps + pffft True-Stereo Convolver)
    const auto roomPreset = static_cast<RoomPreset>(params_.roomPreset.load(std::memory_order_relaxed));
    const float roomMix = params_.roomMix.load(std::memory_order_relaxed);
    const float outOfHeadDist = params_.outOfHeadDistance.load(std::memory_order_relaxed);
    room_.setPreset(roomPreset, roomMix, outOfHeadDist);
    room_.process(spatialL_.data(), spatialR_.data(), chunk);

    // 7. AutoEQ Headphone Calibration (64-bit double biquads)
    const bool autoEqOn = params_.autoEqEnabled.load(std::memory_order_relaxed);
    const auto eqProfile = static_cast<AutoEqProfile>(params_.autoEqProfile.load(std::memory_order_relaxed));
    if (autoEqOn && eqProfile != lastAutoEqProfile_) {
        lastAutoEqProfile_ = eqProfile;
        autoEq_.applyProfile(eqProfile);
    }
    autoEq_.process(spatialL_.data(), spatialR_.data(), chunk, autoEqOn);

    // 8. Volume-matched A/B bypass crossfade
    headroom_.blendOutput(
        spatialL_.data(),
        spatialR_.data(),
        dryMatchedL_.data(),
        dryMatchedR_.data(),
        chunk);

    // 9. 4x Oversampled Lookahead True-Peak Limiter (-0.5 dBTP)
    limiter_.setCeilingDb(params_.limiterCeilingDb.load(std::memory_order_relaxed));
    limiter_.process(spatialL_.data(), spatialR_.data(), chunk);
    telemetry_.limiterGainReductionDb.store(limiter_.lastGainReductionDb(), std::memory_order_relaxed);
    telemetry_.clipCount.store(limiter_.clipCount(), std::memory_order_relaxed);
}

} // namespace lastwave::dsp
