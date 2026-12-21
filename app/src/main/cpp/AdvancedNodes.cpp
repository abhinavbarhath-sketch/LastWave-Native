/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "AdvancedNodes.h"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <sstream>

namespace lastwave::audio {

void DynamicEqNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    for (std::size_t i = 0; i < kMaxBands; ++i) {
        detectBpf_[i].setPeaking(sampleRate_, configs_[i].freqHz, configs_[i].q, 0.0);
        activeFilter_[i].setPeaking(sampleRate_, configs_[i].freqHz, configs_[i].q, 0.0);
    }
    reset();
}

void DynamicEqNode::reset() noexcept {
    for (auto& f : detectBpf_) f.clear();
    for (auto& f : activeFilter_) f.clear();
    envDb_.fill(-60.0f);
    appliedGainDb_.fill(0.0f);
}

void DynamicEqNode::setGlobal(bool enabled, bool deltaListen) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    deltaListen_.store(deltaListen, std::memory_order_relaxed);
}

void DynamicEqNode::setBand(std::size_t idx, const BandConfig& cfg) noexcept {
    if (idx >= kMaxBands) return;
    configs_[idx] = cfg;
    detectBpf_[idx].setPeaking(sampleRate_, cfg.freqHz, cfg.q, 6.0);
}

void DynamicEqNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const bool delta = deltaListen_.load(std::memory_order_relaxed);

    for (std::int32_t f = 0; f < frameCount; ++f) {
        const float dryL = interleaved[f * channelCount];
        const float dryR = (channelCount > 1) ? interleaved[f * channelCount + 1] : dryL;
        double outL = dryL;
        double outR = dryR;

        for (std::size_t b = 0; b < kMaxBands; ++b) {
            const auto& cfg = configs_[b];
            if (!cfg.enabled) continue;

            const double midDet = detectBpf_[b].tick((dryL + dryR) * 0.5, 0);
            const float detDb = 20.0f * std::log10(std::max(static_cast<float>(std::abs(midDet)), 1e-6f));
            const float atk = static_cast<float>(std::exp(-1.0 / (sampleRate_ * (cfg.attackMs / 1000.0))));
            const float rel = static_cast<float>(std::exp(-1.0 / (sampleRate_ * (cfg.releaseMs / 1000.0))));
            const float coeff = (detDb > envDb_[b]) ? atk : rel;
            envDb_[b] = envDb_[b] * coeff + detDb * (1.0f - coeff);

            const float over = envDb_[b] - cfg.threshDb;
            float dynGain = 0.0f;
            if (over > 0.0f) {
                const float norm = std::clamp(over / 12.0f, 0.0f, 1.0f);
                dynGain = cfg.maxGainDb * norm;
            }
            if ((f & 31) == 0 && std::abs(dynGain - appliedGainDb_[b]) > 0.08f) {
                appliedGainDb_[b] = dynGain;
                activeFilter_[b].setPeaking(sampleRate_, cfg.freqHz, cfg.q, dynGain);
            }
            outL = activeFilter_[b].tick(outL, 0);
            if (channelCount > 1) outR = activeFilter_[b].tick(outR, 1);
        }

        if (delta) {
            interleaved[f * channelCount] = static_cast<float>(outL - dryL);
            if (channelCount > 1) interleaved[f * channelCount + 1] = static_cast<float>(outR - dryR);
        } else {
            interleaved[f * channelCount] = static_cast<float>(outL);
            if (channelCount > 1) interleaved[f * channelCount + 1] = static_cast<float>(outR);
        }
    }
}

void LiveprogNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    reset();
}

void LiveprogNode::reset() noexcept {
    vars_.fill(0.0f);
    watchdogTripped_.store(false, std::memory_order_relaxed);
}

void LiveprogNode::setEnabled(bool enabled) noexcept {
    enabled_.store(enabled, std::memory_order_release);
}

void LiveprogNode::setSliderValue(std::size_t idx, float value) noexcept {
    if (idx < kMaxSliders && std::isfinite(value)) {
        sliders_[idx].store(value, std::memory_order_relaxed);
    }
}

bool LiveprogNode::compile(
    const std::string& script,
    std::vector<SliderDecl>& outSliders,
    std::string& outError) noexcept {
    outSliders.clear();
    outError.clear();

    const std::uint32_t cur = activeProg_.load(std::memory_order_acquire);
    const std::uint32_t next = cur ^ 1U;
    Program& prog = programs_[next];
    prog.count = 0;

    auto emit = [&](Op op, std::uint16_t arg = 0, float imm = 0.0f) -> bool {
        if (prog.count >= kMaxInstructions) {
            outError = "Script exceeds maximum instruction limit";
            return false;
        }
        prog.code[prog.count++] = {op, arg, imm};
        return true;
    };

    std::istringstream ss(script);
    std::string line;
    int lineNo = 0;
    while (std::getline(ss, line)) {
        ++lineNo;
        const auto first = line.find_first_not_of(" \t\r\n");
        if (first == std::string::npos) continue;
        line = line.substr(first);
        if (line.rfind("//", 0) == 0 || line.rfind("#", 0) == 0) continue;

        if (line.rfind("@slider", 0) == 0) {
            // Format: @slider1:Drive=0.5,0.0,1.0,0.01
            const auto colon = line.find(':');
            const auto eq = line.find('=');
            if (colon == std::string::npos || eq == std::string::npos || eq < colon) {
                outError = "Line " + std::to_string(lineNo) + ": invalid @slider syntax";
                return false;
            }
            SliderDecl sd;
            sd.name = line.substr(colon + 1, eq - colon - 1);
            std::istringstream vs(line.substr(eq + 1));
            std::string tok;
            std::vector<float> nums;
            while (std::getline(vs, tok, ',')) {
                nums.push_back(std::strtof(tok.c_str(), nullptr));
            }
            if (nums.size() >= 1) sd.defaultVal = nums[0];
            if (nums.size() >= 2) sd.minVal = nums[1];
            if (nums.size() >= 3) sd.maxVal = nums[2];
            if (nums.size() >= 4) sd.step = nums[3];
            if (outSliders.size() < kMaxSliders) {
                sliders_[outSliders.size()].store(sd.defaultVal, std::memory_order_relaxed);
                outSliders.push_back(sd);
            }
            continue;
        }
        if (line.rfind("@sample", 0) == 0 || line.rfind("@init", 0) == 0) continue;

        // Parse simple EEL2 assignment: spl0 = spl0 * slider1; or spl0 = tanh(spl0 * slider1);
        const auto eq = line.find('=');
        if (eq == std::string::npos) {
            outError = "Line " + std::to_string(lineNo) + ": expected '='";
            return false;
        }
        const std::string lhs = line.substr(0, eq);
        std::string rhs = line.substr(eq + 1);
        if (!rhs.empty() && rhs.back() == ';') rhs.pop_back();

        auto trim = [](std::string s) {
            const auto a = s.find_first_not_of(" \t");
            const auto b = s.find_last_not_of(" \t");
            return (a == std::string::npos) ? std::string() : s.substr(a, b - a + 1);
        };
        const std::string target = trim(lhs);
        rhs = trim(rhs);

        bool wrapTanh = false;
        if (rhs.rfind("tanh(", 0) == 0 && rhs.back() == ')') {
            wrapTanh = true;
            rhs = trim(rhs.substr(5, rhs.size() - 6));
        }

        auto emitAtom = [&](const std::string& atom) -> bool {
            if (atom == "spl0") return emit(Op::kLoadSpl0);
            if (atom == "spl1") return emit(Op::kLoadSpl1);
            if (atom.rfind("slider", 0) == 0 && atom.size() >= 7) {
                const int idx = std::atoi(atom.c_str() + 6) - 1;
                if (idx >= 0 && idx < static_cast<int>(kMaxSliders)) {
                    return emit(Op::kLoadSlider, static_cast<std::uint16_t>(idx));
                }
            }
            char* endPtr = nullptr;
            const float val = std::strtof(atom.c_str(), &endPtr);
            if (endPtr != atom.c_str() && std::isfinite(val)) {
                return emit(Op::kLoadConst, 0, val);
            }
            outError = "Line " + std::to_string(lineNo) + ": unknown symbol '" + atom + "'";
            return false;
        };

        const auto opPos = rhs.find_first_of("*+-/");
        if (opPos == std::string::npos) {
            if (!emitAtom(rhs)) return false;
        } else {
            const char opChar = rhs[opPos];
            const std::string a = trim(rhs.substr(0, opPos));
            const std::string b = trim(rhs.substr(opPos + 1));
            if (!emitAtom(a) || !emitAtom(b)) return false;
            switch (opChar) {
                case '*': if (!emit(Op::kMul)) return false; break;
                case '+': if (!emit(Op::kAdd)) return false; break;
                case '-': if (!emit(Op::kSub)) return false; break;
                case '/': if (!emit(Op::kDiv)) return false; break;
                default: break;
            }
        }
        if (wrapTanh && !emit(Op::kTanh)) return false;

        if (target == "spl0") {
            if (!emit(Op::kStoreSpl0)) return false;
        } else if (target == "spl1") {
            if (!emit(Op::kStoreSpl1)) return false;
        } else {
            outError = "Line " + std::to_string(lineNo) + ": unsupported target '" + target + "'";
            return false;
        }
    }

    watchdogTripped_.store(false, std::memory_order_relaxed);
    activeProg_.store(next, std::memory_order_release);
    return true;
}

void LiveprogNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const auto& prog = programs_[activeProg_.load(std::memory_order_acquire)];
    if (prog.count == 0) return;

    std::array<float, 32> stack{};
    for (std::int32_t f = 0; f < frameCount; ++f) {
        float spl0 = interleaved[f * channelCount];
        float spl1 = (channelCount > 1) ? interleaved[f * channelCount + 1] : spl0;
        std::size_t sp = 0;
        std::size_t steps = 0;

        for (std::size_t pc = 0; pc < prog.count; ++pc) {
            if (++steps > kMaxStepsPerSample) {
                watchdogTripped_.store(true, std::memory_order_relaxed);
                return;
            }
            const Instr& ins = prog.code[pc];
            switch (ins.op) {
                case Op::kLoadSpl0: if (sp < stack.size()) stack[sp++] = spl0; break;
                case Op::kLoadSpl1: if (sp < stack.size()) stack[sp++] = spl1; break;
                case Op::kLoadSlider:
                    if (sp < stack.size()) {
                        stack[sp++] = sliders_[std::min<std::size_t>(ins.arg, kMaxSliders - 1)].load(std::memory_order_relaxed);
                    }
                    break;
                case Op::kLoadConst: if (sp < stack.size()) stack[sp++] = ins.imm; break;
                case Op::kLoadVar: if (sp < stack.size()) stack[sp++] = vars_[ins.arg % vars_.size()]; break;
                case Op::kStoreSpl0: if (sp > 0) spl0 = stack[--sp]; break;
                case Op::kStoreSpl1: if (sp > 0) spl1 = stack[--sp]; break;
                case Op::kStoreVar: if (sp > 0) vars_[ins.arg % vars_.size()] = stack[--sp]; break;
                case Op::kAdd: if (sp >= 2) { stack[sp - 2] += stack[sp - 1]; --sp; } break;
                case Op::kSub: if (sp >= 2) { stack[sp - 2] -= stack[sp - 1]; --sp; } break;
                case Op::kMul: if (sp >= 2) { stack[sp - 2] *= stack[sp - 1]; --sp; } break;
                case Op::kDiv: if (sp >= 2) {
                    const float d = stack[sp - 1];
                    stack[sp - 2] = (std::abs(d) > 1e-6f) ? (stack[sp - 2] / d) : 0.0f;
                    --sp;
                } break;
                case Op::kTanh: if (sp >= 1) stack[sp - 1] = std::tanh(stack[sp - 1]); break;
                case Op::kSin: if (sp >= 1) stack[sp - 1] = std::sin(stack[sp - 1]); break;
                case Op::kCos: if (sp >= 1) stack[sp - 1] = std::cos(stack[sp - 1]); break;
                case Op::kAbs: if (sp >= 1) stack[sp - 1] = std::abs(stack[sp - 1]); break;
                case Op::kMin: if (sp >= 2) { stack[sp - 2] = std::min(stack[sp - 2], stack[sp - 1]); --sp; } break;
                case Op::kMax: if (sp >= 2) { stack[sp - 2] = std::max(stack[sp - 2], stack[sp - 1]); --sp; } break;
                case Op::kClamp: if (sp >= 1) stack[sp - 1] = std::clamp(stack[sp - 1], -1.0f, 1.0f); break;
            }
        }
        interleaved[f * channelCount] = std::isfinite(spl0) ? spl0 : 0.0f;
        if (channelCount > 1) interleaved[f * channelCount + 1] = std::isfinite(spl1) ? spl1 : 0.0f;
    }
}

} // namespace lastwave::audio
