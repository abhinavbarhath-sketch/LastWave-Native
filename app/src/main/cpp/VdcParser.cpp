/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "VdcParser.h"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <sstream>

namespace lastwave::audio {

bool VdcParser::isStableSos(double a1, double a2) noexcept {
    if (!std::isfinite(a1) || !std::isfinite(a2)) return false;
    // Schur-Cohn stability jury for 2nd-order denominator 1 + a1*z^-1 + a2*z^-2:
    // |a2| < 1 and |a1| < 1 + a2
    constexpr double kMargin = 0.9999;
    return std::abs(a2) < kMargin && std::abs(a1) < (kMargin + a2);
}

bool VdcParser::parse(const std::string& text, std::vector<VdcRateBank>& outBanks) noexcept {
    outBanks.clear();
    if (text.empty()) return false;

    std::istringstream stream(text);
    std::string line;
    while (std::getline(stream, line)) {
        // Trim whitespace
        const auto first = line.find_first_not_of(" \t\r\n");
        if (first == std::string::npos) continue;
        line = line.substr(first);
        if (line.empty() || line[0] == '#' || line[0] == ';') continue;

        if (line.rfind("SR_", 0) == 0) {
            const auto colon = line.find(':');
            if (colon == std::string::npos) continue;
            const std::string rateStr = line.substr(3, colon - 3);
            const long sr = std::strtol(rateStr.c_str(), nullptr, 10);
            if (sr < 8000 || sr > 384000) continue;

            VdcRateBank bank;
            bank.sampleRate = static_cast<std::int32_t>(sr);

            std::string coeffStr = line.substr(colon + 1);
            std::vector<double> vals;
            std::istringstream cs(coeffStr);
            std::string token;
            while (std::getline(cs, token, ',')) {
                char* endPtr = nullptr;
                const double v = std::strtod(token.c_str(), &endPtr);
                if (endPtr != token.c_str() && std::isfinite(v)) {
                    vals.push_back(v);
                }
            }
            // Each biquad is 6 values: b0, b1, b2, a0, a1, a2 (or 5 normalized: b0,b1,b2,a1,a2 if a0 omitted? standard .vdc uses 6)
            for (std::size_t i = 0; i + 5 < vals.size() && bank.sections.size() < kMaxSosSections; i += 6) {
                const double a0 = vals[i + 3];
                if (std::abs(a0) < 1e-12) continue;
                VdcBiquad bq;
                bq.b0 = vals[i] / a0;
                bq.b1 = vals[i + 1] / a0;
                bq.b2 = vals[i + 2] / a0;
                bq.a1 = vals[i + 4] / a0;
                bq.a2 = vals[i + 5] / a0;
                if (isStableSos(bq.a1, bq.a2)) {
                    bank.sections.push_back(bq);
                }
            }
            if (!bank.sections.empty()) {
                outBanks.push_back(std::move(bank));
            }
        }
    }
    return !outBanks.empty();
}

void VdcNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    selectBestBank();
    reset();
}

void VdcNode::reset() noexcept {
    for (auto& s : z1_) s.fill(0.0);
    for (auto& s : z2_) s.fill(0.0);
}

void VdcNode::selectBestBank() noexcept {
    if (cachedBanks_.empty()) return;
    const VdcRateBank* best = &cachedBanks_[0];
    double bestDiff = std::abs(static_cast<double>(best->sampleRate) - sampleRate_);
    for (const auto& b : cachedBanks_) {
        const double diff = std::abs(static_cast<double>(b.sampleRate) - sampleRate_);
        if (diff < bestDiff) {
            best = &b;
            bestDiff = diff;
        }
    }
    const std::uint32_t cur = activeBank_.load(std::memory_order_acquire);
    const std::uint32_t next = cur ^ 1U;
    SosBank& dst = banks_[next];
    dst.count = std::min(best->sections.size(), VdcParser::kMaxSosSections);
    for (std::size_t i = 0; i < dst.count; ++i) {
        dst.sos[i] = best->sections[i];
    }
    activeBank_.store(next, std::memory_order_release);
    revision_.fetch_add(1U, std::memory_order_release);
}

bool VdcNode::loadBanks(const std::vector<VdcRateBank>& banks) noexcept {
    if (banks.empty()) return false;
    cachedBanks_ = banks;
    selectBestBank();
    return true;
}

void VdcNode::clear() noexcept {
    cachedBanks_.clear();
    const std::uint32_t cur = activeBank_.load(std::memory_order_acquire);
    const std::uint32_t next = cur ^ 1U;
    banks_[next].count = 0;
    activeBank_.store(next, std::memory_order_release);
    revision_.fetch_add(1U, std::memory_order_release);
}

void VdcNode::setParams(bool enabled, float wetMix) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    wetMix_.store(std::isfinite(wetMix) ? std::clamp(wetMix, 0.0f, 1.0f) : 1.0f, std::memory_order_relaxed);
}

void VdcNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (interleaved == nullptr || frameCount <= 0 || (channelCount != 1 && channelCount != 2)) return;
    const std::uint32_t rev = revision_.load(std::memory_order_acquire);
    if (rev != appliedRevision_) {
        appliedRevision_ = rev;
        reset();
    }
    if (!isActive()) return;

    const auto& bank = banks_[activeBank_.load(std::memory_order_acquire)];
    const float wet = wetMix_.load(std::memory_order_relaxed);
    const float dry = 1.0f - wet;

    for (std::int32_t f = 0; f < frameCount; ++f) {
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            const float drySample = interleaved[f * channelCount + ch];
            double x = static_cast<double>(drySample);
            for (std::size_t i = 0; i < bank.count; ++i) {
                const VdcBiquad& c = bank.sos[i];
                double& s1 = z1_[i][ch];
                double& s2 = z2_[i][ch];
                const double y = c.b0 * x + s1;
                s1 = c.b1 * x - c.a1 * y + s2;
                s2 = c.b2 * x - c.a2 * y;
                x = y;
            }
            const float out = drySample * dry + static_cast<float>(x) * wet;
            interleaved[f * channelCount + ch] = std::isfinite(out) ? out : 0.0f;
        }
    }
}

} // namespace lastwave::audio
