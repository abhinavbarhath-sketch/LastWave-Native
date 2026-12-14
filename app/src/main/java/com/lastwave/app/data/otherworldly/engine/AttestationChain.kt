package com.lastwave.app.data.otherworldly.engine

import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Bit-Perfect Attestation (8.1): an append-only SHA-256 hash chain over every
 * PCM block handed to output routing, in presentation order.
 *
 * chain(n) = SHA-256(chain(n-1) || blockHash(n)), blockHash = SHA-256(block).
 * A verifier only needs the block hashes: recomputing the chain exposes any
 * inserted, dropped, reordered or altered block. The tap point is recorded on
 * the certificate itself — it never claims more than where hashing happened.
 */
class AttestationChain {

    data class Block(
        val index: Long,
        val presentationTimeUs: Long,
        val byteCount: Int,
        val frameCount: Long,
        val blockHashHex: String,
        val chainHashHex: String,
    )

    private val lock = Any()
    private val blocks = ArrayList<Block>()
    private var prevChain: ByteArray = GENESIS
    private var totalFrames = 0L
    private var startedAtMs = 0L

    val blockCount: Long get() = synchronized(lock) { blocks.size.toLong() }
    val frames: Long get() = synchronized(lock) { totalFrames }
    val headHashHex: String get() = synchronized(lock) { prevChain.toHex() }

    /** Starts a fresh chain. Safe to call while a previous session is exported. */
    fun begin(nowMs: Long) = synchronized(lock) {
        blocks.clear()
        prevChain = GENESIS
        totalFrames = 0L
        startedAtMs = nowMs
    }

    fun observe(bytes: ByteArray, presentationTimeUs: Long, bytesPerFrame: Int) {
        if (bytes.isEmpty()) return
        val blockHash = MessageDigest.getInstance("SHA-256").digest(bytes)
        synchronized(lock) {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(prevChain)
            md.update(blockHash)
            val chain = md.digest()
            val frames = if (bytesPerFrame > 0) bytes.size / bytesPerFrame else 0
            totalFrames += frames
            blocks += Block(
                index = blocks.size.toLong(),
                presentationTimeUs = presentationTimeUs,
                byteCount = bytes.size,
                frameCount = frames.toLong(),
                blockHashHex = blockHash.toHex(),
                chainHashHex = chain.toHex(),
            )
            prevChain = chain
        }
    }

    /** Hashes a routed buffer without disturbing the caller's position. */
    fun observeBuffer(buffer: ByteBuffer, presentationTimeUs: Long, bytesPerFrame: Int) {
        if (!buffer.hasRemaining()) return
        val view = buffer.duplicate()
        val bytes = ByteArray(view.remaining())
        view.get(bytes)
        observe(bytes, presentationTimeUs, bytesPerFrame)
    }

    fun snapshotBlocks(): List<Block> = synchronized(lock) { blocks.toList() }

    fun certificate(
        endedAtMs: Long,
        tapPoint: String,
        sampleRateHz: Int,
        channelCount: Int,
        encodingLabel: String,
        routeNote: String,
    ): Certificate = synchronized(lock) {
        Certificate(
            version = 1,
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs,
            tapPoint = tapPoint,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            encoding = encodingLabel,
            routeNote = routeNote,
            blockCount = blocks.size.toLong(),
            frameCount = totalFrames,
            headHashHex = prevChain.toHex(),
        )
    }

    data class Certificate(
        val version: Int,
        val startedAtMs: Long,
        val endedAtMs: Long,
        val tapPoint: String,
        val sampleRateHz: Int,
        val channelCount: Int,
        val encoding: String,
        val routeNote: String,
        val blockCount: Long,
        val frameCount: Long,
        val headHashHex: String,
    ) {
        /** Self-describing proof file: metadata plus the full block chain. */
        fun toJson(blocks: List<Block>): String {
            val sb = StringBuilder()
            sb.append("{\n")
            fun field(name: String, value: String) { sb.append("  \"").append(name).append("\": \"").append(escape(value)).append("\",\n") }
            fun num(name: String, value: Long) { sb.append("  \"").append(name).append("\": ").append(value).append(",\n") }
            num("version", version.toLong()); num("startedAtMs", startedAtMs); num("endedAtMs", endedAtMs)
            field("tapPoint", tapPoint); num("sampleRateHz", sampleRateHz.toLong()); num("channelCount", channelCount.toLong())
            field("encoding", encoding); field("routeNote", routeNote)
            num("blockCount", blockCount); num("frameCount", frameCount); field("headHashHex", headHashHex)
            sb.append("  \"blocks\": [\n")
            blocks.forEachIndexed { i, b ->
                sb.append("    {\"index\": ").append(b.index)
                    .append(", \"presentationTimeUs\": ").append(b.presentationTimeUs)
                    .append(", \"byteCount\": ").append(b.byteCount)
                    .append(", \"frameCount\": ").append(b.frameCount)
                    .append(", \"blockHashHex\": \"").append(b.blockHashHex)
                    .append("\", \"chainHashHex\": \"").append(b.chainHashHex).append("\"}")
                if (i < blocks.lastIndex) sb.append(",")
                sb.append("\n")
            }
            sb.append("  ]\n}\n")
            return sb.toString()
        }

        private fun escape(v: String): String = v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
    }

    companion object {
        private val GENESIS = ByteArray(32)

        /** Recomputes a chain from block hashes; true only when every link matches. */
        fun verify(blockHashesHex: List<String>, expectedChainHex: List<String>): Boolean {
            if (blockHashesHex.size != expectedChainHex.size) return false
            var prev = GENESIS
            for (i in blockHashesHex.indices) {
                val block = runCatching { hexToBytes(blockHashesHex[i]) }.getOrNull() ?: return false
                if (block.size != 32) return false
                val md = MessageDigest.getInstance("SHA-256")
                md.update(prev); md.update(block)
                prev = md.digest()
                if (!prev.contentEquals(runCatching { hexToBytes(expectedChainHex[i]) }.getOrNull())) return false
            }
            return true
        }

        internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
        internal fun hexToBytes(hex: String): ByteArray {
            require(hex.length % 2 == 0) { "odd hex length" }
            return ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }
        }
    }
}
