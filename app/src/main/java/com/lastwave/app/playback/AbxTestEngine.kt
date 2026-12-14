package com.lastwave.app.playback

import kotlin.math.pow
import kotlin.random.Random

enum class AbxSlot { A, B, X }

data class AbxSessionState(
    val trialsCompleted: Int = 0,
    val correctCount: Int = 0,
    val activeSlot: AbxSlot = AbxSlot.A,
    val currentXIsA: Boolean = true,
    val revealed: Boolean = false,
) {
    val accuracyPercent: Int
        get() = if (trialsCompleted > 0) ((correctCount * 100.0) / trialsCompleted).toInt() else 0

    val pValue: Double
        get() = AbxStatistics.binomialRightTailPValue(trialsCompleted, correctCount)
}

/**
 * Pure statistical math & state machine for Blind A/B/X listening tests
 * (null hypothesis p = 0.50 random guessing).
 */
object AbxStatistics {
    /** Exact upper-tail binomial p-value P(K >= correct) under Binomial(trials, 0.5). */
    fun binomialRightTailPValue(trials: Int, correct: Int): Double {
        if (trials <= 0) return 1.0
        val kMin = correct.coerceAtLeast(0)
        if (kMin == 0) return 1.0
        if (kMin > trials) return 0.0
        val denom = 2.0.pow(trials)
        var sum = 0.0
        for (k in kMin..trials) {
            sum += comb(trials, k) / denom
        }
        return sum.coerceIn(0.0, 1.0)
    }

    fun submitAnswer(state: AbxSessionState, guessedXIsA: Boolean, random: Random = Random.Default): AbxSessionState {
        val isCorrect = guessedXIsA == state.currentXIsA
        return state.copy(
            trialsCompleted = state.trialsCompleted + 1,
            correctCount = state.correctCount + if (isCorrect) 1 else 0,
            activeSlot = AbxSlot.A,
            currentXIsA = random.nextBoolean(),
        )
    }

    private fun comb(n: Int, k: Int): Double {
        if (k < 0 || k > n) return 0.0
        val kk = minOf(k, n - k)
        var res = 1.0
        for (i in 1..kk) {
            res = res * (n - kk + i) / i
        }
        return res
    }
}
