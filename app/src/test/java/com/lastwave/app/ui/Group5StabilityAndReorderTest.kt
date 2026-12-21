package com.lastwave.app.ui.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class Group5StabilityAndReorderTest {

    private fun reorderWithCurrentTracking(
        queue: List<String>,
        currentIndex: Int,
        fromIndex: Int,
        toIndex: Int,
    ): Pair<List<String>, Int> {
        if (fromIndex == toIndex || fromIndex !in queue.indices || toIndex !in queue.indices) {
            return queue to currentIndex
        }
        val next = queue.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        val nextCurrent = when (currentIndex) {
            fromIndex -> toIndex
            in minOf(fromIndex, toIndex)..maxOf(fromIndex, toIndex) ->
                if (fromIndex < toIndex) currentIndex - 1 else currentIndex + 1
            else -> currentIndex
        }.coerceIn(next.indices)
        return next to nextCurrent
    }

    @Test
    fun `queue reorder updates current index without snap-back`() {
        val initial = listOf("A", "B", "C", "D")
        // Current is "B" (index 1); move "D" (index 3) to index 0 -> ["D", "A", "B", "C"]
        val (reordered, nextCur) = reorderWithCurrentTracking(initial, currentIndex = 1, fromIndex = 3, toIndex = 0)
        assertThat(reordered).containsExactly("D", "A", "B", "C").inOrder()
        assertThat(reordered[nextCur]).isEqualTo("B")
    }

    @Test
    fun `out-of-bounds reorder is a safe no-op`() {
        val initial = listOf("A", "B")
        val (reordered, nextCur) = reorderWithCurrentTracking(initial, currentIndex = 0, fromIndex = 5, toIndex = 1)
        assertThat(reordered).isEqualTo(initial)
        assertThat(nextCur).isEqualTo(0)
    }
}
