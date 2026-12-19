package com.domex.bike.protocol

import org.junit.Assert.*
import org.junit.Test

class DomyosProtocolTest {
    @Test fun initSequence_allPacketsHaveValidChecksumsAndMax20ByteChunks() {
        val commands = DomyosProtocol.initSequenceChangYow()
        assertEquals(10, commands.size)
        for (cmd in commands) {
            val full = cmd.chunks.reduce { acc, b -> acc + b }
            assertEquals("Checksum mismatch in ${cmd.label}", DomyosProtocol.checksum(full), full.last())
            assertTrue(cmd.chunks.all { it.size <= 20 })
        }
    }

    @Test fun forceResistancePacket_encodesLevelChecksumSplitsAndClamps() {
        val p = DomyosProtocol.forceResistancePacket(5)
        assertEquals(23, p.size)
        assertEquals(0x05.toByte(), p[10])
        assertEquals(0x92.toByte(), p[22])
        assertEquals(1.toByte(), DomyosProtocol.forceResistancePacket(0)[10])
        assertEquals(15.toByte(), DomyosProtocol.forceResistancePacket(20)[10])
        val cmd = DomyosProtocol.forceResistanceCommand(5)
        assertEquals(listOf(20, 3), cmd.chunks.map { it.size })
    }

    @Test fun updateDisplayPacket_encodesElapsedSpeedHrCadenceCaloriesAndChecksum() {
        val p = DomyosProtocol.updateDisplayPacket(
            elapsedSeconds = 125, speedKmh = 24.5, heartRateBpm = 132, cadenceRpm = 75, calories = 310
        )
        assertEquals(27, p.size)
        assertEquals(2.toByte(), p[3])
        assertEquals(5.toByte(), p[4])
        assertEquals(132.toByte(), p[12])
        assertEquals(75.toByte(), p[16])
        assertEquals(DomyosProtocol.checksum(p), p[26])
    }

    @Test fun packetAssembler_reassembles20Plus6AndParsesTelemetry() {
        val assembler = DomyosPacketAssembler()
        val head = ByteArray(20).apply {
            this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte()
            this[7] = 0xFA.toByte(); this[9] = 72; this[11] = 45
            this[13] = 32; this[14] = 8; this[18] = 135.toByte()
        }
        val tail = byteArrayOf(0x00, 0xFF.toByte(), 0x00, 0x00, 0x01, 0xAB.toByte())
        assertNull(assembler.onNotification(head))
        assertTrue(assembler.hasIncompletePacket)
        val full = assembler.onNotification(tail)!!
        assertFalse(assembler.hasIncompletePacket)
        val t = DomyosProtocol.parseTelemetry(full, nowMillis = 1234L)!!
        assertEquals(25.0, t.speedKmh, 0.001)
        assertEquals(72, t.cadenceRpm)
        assertEquals(45, t.calories)
        assertEquals(3.2, t.distanceKm, 0.001)
        assertEquals(8, t.resistance)
        assertEquals(135, t.heartRateBpm)
        assertTrue(t.estimatedWatts > 0)
    }

    @Test fun packetAssembler_recoversFromDroppedTailAndCorruptedHeader() {
        val assembler = DomyosPacketAssembler()
        val firstHead = ByteArray(20).apply { this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte() }
        val secondHead = ByteArray(20).apply {
            this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte(); this[9] = 80; this[14] = 6
        }
        val tail = byteArrayOf(0x00, 0x00, 0x06, 0x00, 0x01, 0x00)
        assertNull(assembler.onNotification(firstHead))
        assertNull(assembler.onNotification(secondHead))
        val recovered = assembler.onNotification(tail)!!
        val t = DomyosProtocol.parseTelemetry(recovered)!!
        assertEquals(80, t.cadenceRpm)
        assertEquals(6, t.resistance)
        assertEquals(ConsoleButton.START, t.consoleButton)
        assertNull(DomyosProtocol.parseTelemetry(ByteArray(26)))
    }

    @Test fun parseTelemetry_handlesStartupCaloriesFFFFZeroResistanceAndBikeFilter() {
        val p = ByteArray(26).apply {
            this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte()
            this[10] = 0xFF.toByte(); this[11] = 0xFF.toByte()
            this[14] = 0; this[22] = 0x07
        }
        val t = DomyosProtocol.parseTelemetry(p)!!
        assertEquals(0, t.calories)
        assertEquals(1, t.resistance)
        assertEquals(ConsoleButton.STOP, t.consoleButton)
        assertEquals(0, t.estimatedWatts)
        assertTrue(DomyosProtocol.isDomyosBikeName("Domyos-Bike-3775"))
        assertFalse(DomyosProtocol.isDomyosBikeName("DomyosBridge-1234"))
    }
}
