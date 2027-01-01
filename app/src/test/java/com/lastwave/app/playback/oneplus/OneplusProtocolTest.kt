package com.lastwave.app.playback.oneplus

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OneplusProtocolTest {

    private fun hex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun capabilitiesReadVectorAndSplitFeed() {
        // HeyMelody's first read: 0100 at sequence 0 (protocol fact, recorded vector).
        val bytes = hex("aa0700000001000000")
        assertArrayEquals(bytes, OneplusPacket(OneplusCommand.CAPABILITIES, 0).bytes())
        for (split in 0..bytes.size) {
            val parser = OneplusParser()
            val frames = parser.feed(bytes.copyOfRange(0, split)) +
                parser.feed(bytes.copyOfRange(split, bytes.size))
            assertEquals(1, frames.size)
            assertArrayEquals(bytes, frames.single().bytes())
        }
    }

    @Test
    fun responseBitIsOnlyCommandDifference() {
        val request = OneplusPacket(0x0106, 42)
        val reply = OneplusPacket(0x8106, 42)
        assertEquals(request.id, reply.id)
        assertTrue(reply.response)
        assertNotEquals(request.command, reply.command)
    }

    @Test
    fun batteryReplyParsesLevelsAndCharging() {
        // status 0, count 2, (left, 0x32|charging), (right, 0xFF: level 127 = invalid, charging)
        val entries = OneplusParse.batteryReply(hex("000201b202ff"))!!
        assertEquals(listOf(OneplusBatteryEntry(1, 50, true), OneplusBatteryEntry(2, null, true)), entries)
        assertNull(OneplusParse.batteryReply(hex("0100")))
        assertNull(OneplusParse.batteryReply(hex("00020132")))
    }

    @Test
    fun noiseBitmapReadAndWriteRoundTrip() {
        // Nord Buds 3 Pro / Buds Pro 3: noise_cancelling is index 1, so bitmap byte 0x02.
        val reading = OneplusParse.noiseReading(hex("00010102"), currentType = 1)!!
        assertEquals(OneplusParse.NoiseReading(index = 1, type = 1), reading)
        assertArrayEquals(hex("010102"), OneplusParse.noiseWritePayload(index = 1, type = 1))
        // Index 11 (Buds 4 auto) spills into the second bitmap byte.
        assertArrayEquals(hex("01010008"), OneplusParse.noiseWritePayload(index = 11, type = 1))
        assertNull(OneplusParse.noiseReading(hex("00020102"), currentType = 1))
    }

    @Test
    fun presetSwitchAndProductParsing() {
        assertEquals(2, OneplusParse.presetIndex(hex("0002")))
        assertNull(OneplusParse.presetIndex(hex("0102")))
        assertEquals(mapOf(6 to true), OneplusParse.switches(hex("00010601")))
        // 064414 = OnePlus Nord Buds 3 Pro (payload holds the id bytes low byte last).
        assertEquals("064414", OneplusParse.productId(byteArrayOf(0, 0x14, 0x44, 0x06)))
    }

    @Test
    fun capabilityBitsAreLsbFirst() {
        val bits = OneplusParse.capabilityBits(hex("008101"))!!
        assertEquals(setOf(0, 7, 8), bits)
        assertNull(OneplusParse.capabilityBits(hex("0100")))
    }

    @Test
    fun parserResyncsAfterGarbage() {
        val good = OneplusPacket(OneplusCommand.BATTERY, 7).bytes()
        val parser = OneplusParser()
        val frames = parser.feed(hex("0011") + good + good)
        assertEquals(2, frames.size)
    }

    @Test
    fun modelNameMatchingPrefersLongestName() {
        // "OnePlus Nord Buds" is a prefix of the Pro model: the exact/longest name must win.
        assertEquals("OnePlus Nord Buds 3 Pro", OneplusModels.fromName("OnePlus Nord Buds 3 Pro")?.name)
        assertEquals("OnePlus Nord Buds", OneplusModels.fromName("OnePlus Nord Buds")?.name)
        assertEquals("OnePlus Buds Pro 3", OneplusModels.fromName("OnePlus Buds Pro 3")?.name)
        assertEquals("OnePlus Nord Buds 4 Pro", OneplusModels.fromName("OnePlus Nord Buds Einstein 2")?.name)
        assertEquals("OPPO Enco Air5s", OneplusModels.fromName("OPPO Enco Air5s")?.name)
        assertNull(OneplusModels.fromName("Galaxy Buds3 Pro"))
        assertNull(OneplusModels.fromName(null))
    }

    @Test
    fun modelKindsAndWriteIndices() {
        val nord3Pro = OneplusModels.fromName("OnePlus Nord Buds 3 Pro")!!
        assertEquals(
            listOf(OneplusNoiseKind.OFF, OneplusNoiseKind.ANC, OneplusNoiseKind.TRANSPARENCY),
            nord3Pro.kinds(),
        )
        assertEquals(1, nord3Pro.indexForKind(OneplusNoiseKind.ANC))
        assertEquals(0, nord3Pro.indexForKind(OneplusNoiseKind.OFF))
        assertEquals(2, nord3Pro.indexForKind(OneplusNoiseKind.TRANSPARENCY))
        assertEquals(OneplusNoiseKind.ANC, nord3Pro.kindForIndex(7)) // smart child folds into ANC
        assertEquals(listOf(7 to "smart", 4 to "strong", 5 to "moderate", 6 to "light"), nord3Pro.ancStrengthOptions())

        val buds4 = OneplusModels.fromName("OnePlus Buds 4")!!
        assertEquals(11, buds4.indexForKind(OneplusNoiseKind.AUTO))

        val nord1 = OneplusModels.fromName("OnePlus Nord Buds")!!
        assertEquals(emptyList<OneplusNoiseKind>(), nord1.kinds())
        assertTrue(nord1.presets.isNotEmpty())

        // Older top-level strength modes (Buds Pro) fold into ANC too.
        val budsPro = OneplusModels.fromName("OnePlus Buds Pro")!!
        assertEquals(OneplusNoiseKind.ANC, budsPro.kindForIndex(budsPro.indexForKind(OneplusNoiseKind.ANC)))
        assertEquals("OnePlus Buds Pro 3", OneplusModels.byId("064014")?.name)
    }

    @Test
    fun catalogCoversNordSeries() {
        val names = OneplusModels.ALL.map { it.name }.toSet()
        for (expected in listOf(
            "OnePlus Nord Buds", "OnePlus Nord Buds CE", "OnePlus Nord Buds 2",
            "OnePlus Nord Buds 2r", "OnePlus Nord Buds 3", "OnePlus Nord Buds 3 Pro",
            "OnePlus Nord Buds 3r", "OnePlus Nord Buds 4", "OnePlus Nord Buds 4 Pro",
            "OnePlus Buds Pro 2", "OnePlus Buds Pro 3", "OnePlus Buds 3", "OnePlus Buds 4",
        )) {
            assertTrue("missing $expected", expected in names)
        }
    }
}
