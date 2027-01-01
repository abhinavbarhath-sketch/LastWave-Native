package com.lastwave.app.playback.oneplus

/**
 * HeyMelody's wire protocol for OnePlus / OPPO earbuds (the "OPOv1" framing), as documented by
 * the PairFree project from HeyMelody source analysis (GPL-3.0, docs/oneplus/PROTOCOL.md):
 * `0xAA`, varint length, kind byte, zero byte, then command (LE u16) / sequence / payload
 * length (LE u16) / payload. Replies set bit 0x8000 on the command. Pure JVM, no Android types.
 */
object OneplusWire {
    const val START = 0xAA
    const val RESPONSE_BIT = 0x8000
    const val FRAGMENT_MASK = 0x03
    const val SINGLE = 0
    const val FIRST = 1
    const val MIDDLE = 2
    const val LAST = 3
    const val SPP_UUID = "0000079A-D102-11E1-9B23-00025B00A5A5"

    /** The only other service HeyMelody allows; some models (e.g. OPPO Enco Buds2 Pro) list only this one. */
    const val SPP_UUID_FALLBACK = "00001107-D102-11E1-9B23-00025B00A5A5"
    const val MAX_CAPABILITY_BITS = 69
    const val MAX_INNER = 4096
}

object OneplusCommand {
    const val CAPABILITIES = 0x0100
    const val MTU = 0x0101
    const val VENDOR = 0x0102
    const val PRODUCT = 0x0103
    const val BATTERY = 0x0106
    const val TYPED_NOISE = 0x010C
    const val SWITCHES = 0x010D
    const val EQ_PRESET = 0x010F
    const val EVENT_LIST = 0x0200
    const val SET_EVENT = 0x0201
    const val EVENT = 0x0204
    const val SET_EVENTS = 0x0205
    const val SET_SWITCH = 0x0403
    const val SET_NOISE = 0x0404
    const val SET_EQ_PRESET = 0x0406
}

data class OneplusPacket(
    val command: Int,
    val sequence: Int,
    val payload: ByteArray = byteArrayOf(),
) {
    val response: Boolean get() = command and OneplusWire.RESPONSE_BIT != 0
    val id: Int get() = command and OneplusWire.RESPONSE_BIT.inv()

    fun inner(): ByteArray {
        require(command in 0..0xffff && sequence in 0..255 && payload.size + 5 <= OneplusWire.MAX_INNER)
        return byteArrayOf(
            command.toByte(), (command shr 8).toByte(), sequence.toByte(),
            payload.size.toByte(), (payload.size shr 8).toByte(),
        ) + payload
    }

    fun bytes(): ByteArray = wrap(OneplusWire.SINGLE, null, inner())

    companion object {
        private fun wrap(kind: Int, fragment: Int?, bytes: ByteArray): ByteArray {
            var length = bytes.size + if (fragment == null) 2 else 3
            val encoded = mutableListOf<Byte>()
            do {
                val low = length and 0x7f
                length = length ushr 7
                encoded += (low or if (length > 0) 0x80 else 0).toByte()
            } while (length > 0)
            return byteArrayOf(OneplusWire.START.toByte()) + encoded.toByteArray() +
                byteArrayOf(kind.toByte(), 0) +
                (fragment?.let { byteArrayOf(it.toByte()) } ?: byteArrayOf()) + bytes
        }
    }
}

/** Streaming reassembler for socket chunks: tolerates split frames, garbage resync, and numbered fragments. */
class OneplusParser {
    private var pending: ByteArray = byteArrayOf()
    private var fragments: ByteArray? = null
    private var nextFragment = 0

    fun reset() {
        pending = byteArrayOf()
        fragments = null
        nextFragment = 0
    }

    fun feed(bytes: ByteArray): List<OneplusPacket> {
        pending += bytes
        val out = mutableListOf<OneplusPacket>()
        while (pending.isNotEmpty()) {
            if (pending[0].u() != OneplusWire.START) {
                pending = pending.drop(1).toByteArray()
                fragments = null
                continue
            }
            if (pending.size < 2) break
            var length = pending[1].u() and 0x7f
            var count = 1
            if (pending[1].u() and 0x80 != 0) {
                if (pending.size < 3) break
                if (pending[2].u() and 0x80 != 0) {
                    pending = pending.drop(1).toByteArray()
                    fragments = null
                    continue
                }
                length = length or (pending[2].u() shl 7)
                count = 2
                if (length < 128) { // overlong/non-canonical varint: resync
                    pending = pending.drop(1).toByteArray()
                    fragments = null
                    continue
                }
            }
            if (length !in 2..OneplusWire.MAX_INNER + 3) {
                pending = pending.drop(1).toByteArray()
                fragments = null
                continue
            }
            val total = 1 + count + length
            if (pending.size < total) break
            val body = pending.copyOfRange(1 + count, total)
            pending = pending.drop(total).toByteArray()
            val kind = body[0].u() and OneplusWire.FRAGMENT_MASK
            if (kind == OneplusWire.SINGLE) {
                fragments = null
                decode(body.copyOfRange(2, body.size))?.let(out::add)
                continue
            }
            if (body.size < 4) {
                fragments = null
                continue
            }
            val index = body[2].u()
            val piece = body.copyOfRange(3, body.size)
            if (kind == OneplusWire.FIRST) {
                if (index != 0) continue
                fragments = piece
                nextFragment = 1
            } else {
                val previous = fragments
                if (previous == null || index != nextFragment ||
                    previous.size + piece.size > OneplusWire.MAX_INNER
                ) {
                    fragments = null
                    continue
                }
                fragments = previous + piece
                nextFragment++
                if (kind == OneplusWire.LAST) {
                    decode(fragments!!)?.let(out::add)
                    fragments = null
                }
            }
        }
        return out
    }

    private fun decode(inner: ByteArray): OneplusPacket? {
        if (inner.size !in 5..OneplusWire.MAX_INNER) return null
        val length = inner[3].u() or (inner[4].u() shl 8)
        if (length + 5 != inner.size) return null
        return OneplusPacket(
            inner[0].u() or (inner[1].u() shl 8),
            inner[2].u(),
            inner.copyOfRange(5, inner.size),
        )
    }
}

private fun Byte.u(): Int = toInt() and 0xff

/** One battery record: [type] 1 = left, 2 = right, 3 = case; level's low 7 bits, bit 7 = charging. */
data class OneplusBatteryEntry(val type: Int, val percent: Int?, val charging: Boolean)

object OneplusParse {
    /** `count, (device type, packed level)...` starting at [at]. */
    fun batteryRecords(payload: ByteArray, at: Int): List<OneplusBatteryEntry>? {
        if (payload.size <= at) return null
        val count = payload[at].u()
        if (count == 0 || payload.size < at + 1 + count * 2) return null
        return (0 until count).map { i ->
            val raw = payload[at + 2 + i * 2].u()
            OneplusBatteryEntry(
                type = payload[at + 1 + i * 2].u(),
                percent = (raw and 0x7f).takeIf { it <= 100 },
                charging = raw and 0x80 != 0,
            )
        }
    }

    /** Battery reply payload: status byte, then records. */
    fun batteryReply(payload: ByteArray): List<OneplusBatteryEntry>? =
        if (payload.firstOrNull()?.u() == 0) batteryRecords(payload, 1) else null

    data class NoiseReading(val index: Int, val type: Int)

    /**
     * Noise reply payload `status, 01, type, bitmap...`: the first set bit is the current
     * mode's protocol index. Only the bitmap types are accepted (1, or 5 on wide models).
     */
    fun noiseReading(payload: ByteArray, currentType: Int = 1): NoiseReading? {
        if (payload.size < 4 || payload[1].u() != 1) return null
        val type = payload[2].u()
        if (type != 1 && type != 5 && type != currentType) return null
        val bits = payload.copyOfRange(3, payload.size)
        val index = (0 until bits.size * 8).firstOrNull { bit ->
            bits[bit / 8].u() and (1 shl (bit % 8)) != 0
        } ?: return null
        return NoiseReading(index, type)
    }

    /** `0404` payload: action 1, the bitmap type, then a bitmap with only [index] set. */
    fun noiseWritePayload(index: Int, type: Int): ByteArray {
        val bitmap = ByteArray(index / 8 + 1).also { it[index / 8] = (1 shl (index % 8)).toByte() }
        return byteArrayOf(1, type.toByte()) + bitmap
    }

    fun presetIndex(payload: ByteArray): Int? =
        if (payload.firstOrNull()?.u() == 0 && payload.size >= 2) payload[1].u() else null

    /** Switches reply payload: `status, count, (feature id, state)...`. */
    fun switches(payload: ByteArray): Map<Int, Boolean> {
        if (payload.firstOrNull()?.u() != 0 || payload.size < 2) return emptyMap()
        val count = payload[1].u()
        if (payload.size < 2 + count * 2) return emptyMap()
        return (0 until count).associate { i ->
            payload[2 + i * 2].u() to (payload[3 + i * 2].u() != 0)
        }
    }

    /** Product reply: three id bytes at payload[1..3], reported low byte last. */
    fun productId(payload: ByteArray): String? {
        if (payload.size < 4) return null
        return listOf(payload[3], payload[2], payload[1]).joinToString("") { "%02X".format(it.toInt() and 0xff) }
    }

    /** Capability reply: status byte then LSB-first bits (69 entries in HeyMelody). */
    fun capabilityBits(payload: ByteArray): Set<Int>? {
        if (payload.firstOrNull()?.u() != 0) return null
        return (0 until OneplusWire.MAX_CAPABILITY_BITS).filter { bit ->
            payload.getOrNull(1 + bit / 8)?.u()?.and(1 shl (bit % 8)) == 1 shl (bit % 8)
        }.toSet()
    }

    /** Event-list reply: `status, count, codes...`. */
    fun eventCodes(payload: ByteArray): List<Int> {
        if (payload.firstOrNull()?.u() != 0 || payload.size < 2) return emptyList()
        val count = payload[1].u()
        if (payload.size < 2 + count) return emptyList()
        return (0 until count).map { payload[2 + it].u() }
    }
}
