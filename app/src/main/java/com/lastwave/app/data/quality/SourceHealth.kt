package com.lastwave.app.data.quality

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Per-mirror health memory (features 6 + 13): success rate, latency and a
 * circuit breaker per source, so resolution tries historically reliable,
 * fast mirrors first and stops hammering dead ones mid-playlist.
 */
class SourceHealthMemory(private val nowMs: () -> Long = { System.currentTimeMillis() }) {

    data class Stats(
        val source: String,
        val attempts: Int = 0,
        val successes: Int = 0,
        val totalLatencyMs: Long = 0L,
        val consecutiveFailures: Int = 0,
        val lastFailureMs: Long = 0L,
    ) {
        val successRate: Float get() = if (attempts == 0) 0f else successes.toFloat() / attempts
        val avgLatencyMs: Long get() = if (successes == 0) 0L else totalLatencyMs / successes
    }

    private val stats = HashMap<String, Stats>()

    companion object {
        const val CIRCUIT_FAILURES = 3
        const val CIRCUIT_OPEN_MS = 60_000L

        /** Process-wide memory shared by streaming resolution and downloads. */
        @Volatile
        var shared: SourceHealthMemory = SourceHealthMemory()
    }

    @Synchronized
    fun recordSuccess(source: String, latencyMs: Long) {
        val cur = stats[source] ?: Stats(source)
        stats[source] = cur.copy(
            attempts = cur.attempts + 1,
            successes = cur.successes + 1,
            totalLatencyMs = cur.totalLatencyMs + latencyMs.coerceAtLeast(0L),
            consecutiveFailures = 0,
        )
    }

    @Synchronized
    fun recordFailure(source: String) {
        val cur = stats[source] ?: Stats(source)
        stats[source] = cur.copy(
            attempts = cur.attempts + 1,
            consecutiveFailures = cur.consecutiveFailures + 1,
            lastFailureMs = nowMs(),
        )
    }

    @Synchronized
    fun statsFor(source: String): Stats? = stats[source]

    /** Open circuits are skipped while cooling down; afterwards one retry is allowed (half-open). */
    @Synchronized
    fun isCircuitOpen(source: String): Boolean {
        val s = stats[source] ?: return false
        return s.consecutiveFailures >= CIRCUIT_FAILURES &&
            nowMs() - s.lastFailureMs < CIRCUIT_OPEN_MS
    }

    /** Higher wins: reliability first, latency second, recent failures last. Unknown = 0. */
    @Synchronized
    fun score(source: String): Double {
        val s = stats[source] ?: return 0.0
        return s.successRate * 1_000.0 - s.avgLatencyMs / 10.0 - s.consecutiveFailures * 50.0
    }

    /** Reliable/fast sources first; circuit-open sources sink to the end, order otherwise stable. */
    @Synchronized
    fun ordered(sources: List<String>): List<String> =
        sources.sortedWith(
            compareBy<String> { if (isCircuitOpen(it)) 1 else 0 }
                .thenByDescending { score(it) }
        )
}

/**
 * Hedged mirror racing (feature 6): start the best source, and if it has not
 * produced bytes within [hedgeDelayMs], start the next ones too — first
 * success wins, losers are cancelled. With `hedgeDelayMs = 0` every source
 * starts at once (the existing addon race mode); a positive delay avoids
 * paying for duplicate requests on healthy networks.
 */
object HedgedRace {

    suspend fun <T> race(
        blocks: List<suspend () -> T?>,
        hedgeDelayMs: Long = 0L,
    ): T? {
        if (blocks.isEmpty()) return null
        if (blocks.size == 1) return blocks.first().invoke()
        return coroutineScope {
            val results = Channel<T?>(blocks.size)
            val jobs = mutableListOf<kotlinx.coroutines.Job>()
            fun launchBlock(block: suspend () -> T?) {
                jobs += launch {
                    val value = try {
                        block()
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Throwable) {
                        null
                    }
                    results.trySend(value)
                }
            }
            launchBlock(blocks.first())
            if (hedgeDelayMs > 0L) delay(hedgeDelayMs)
            blocks.drop(1).forEach { launchBlock(it) }
            var winner: T? = null
            var received = 0
            while (winner == null && received < blocks.size) {
                val value = results.receive()
                received++
                if (value != null) winner = value
            }
            jobs.forEach { it.cancel() }
            winner
        }
    }
}
