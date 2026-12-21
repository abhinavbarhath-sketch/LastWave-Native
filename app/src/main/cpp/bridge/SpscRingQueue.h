#pragma once

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>

namespace lastwave::dsp {

/**
 * Wait-free Single-Producer Single-Consumer lock-free ring queue.
 * Capacity must be a power of two.
 */
template <typename T, std::size_t Capacity>
class SpscRingQueue final {
    static_assert((Capacity & (Capacity - 1)) == 0, "Capacity must be power of two");
    static_assert(Capacity >= 2, "Capacity must be >= 2");

public:
    SpscRingQueue() = default;

    bool push(const T& item) noexcept {
        const std::size_t head = head_.load(std::memory_order_relaxed);
        const std::size_t next = (head + 1u) & kMask;
        if (next == tail_.load(std::memory_order_acquire)) {
            return false;
        }
        buffer_[head] = item;
        head_.store(next, std::memory_order_release);
        return true;
    }

    bool pop(T& out) noexcept {
        const std::size_t tail = tail_.load(std::memory_order_relaxed);
        if (tail == head_.load(std::memory_order_acquire)) {
            return false;
        }
        out = buffer_[tail];
        tail_.store((tail + 1u) & kMask, std::memory_order_release);
        return true;
    }

    void clear() noexcept {
        tail_.store(head_.load(std::memory_order_acquire), std::memory_order_release);
    }

private:
    static constexpr std::size_t kMask = Capacity - 1u;
    alignas(64) std::atomic<std::size_t> head_{0};
    alignas(64) std::atomic<std::size_t> tail_{0};
    std::array<T, Capacity> buffer_{};
};

} // namespace lastwave::dsp
