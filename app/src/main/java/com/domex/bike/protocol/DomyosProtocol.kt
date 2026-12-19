package com.domex.bike.protocol

import java.util.UUID
import kotlin.math.exp

enum class ConsoleButton {
    START,
    STOP
}

data class DomyosTelemetry(
    val speedKmh: Double = 0.0,
    val cadenceRpm: Int = 0,
    val resistance: Int = DomyosProtocol.MIN_RESISTANCE,
    val calories: Int = 0,
    val distanceKm: Double = 0.0,
    val heartRateBpm: Int = 0,
    val estimatedWatts: Int = 0,
    val consoleButton: ConsoleButton? = null,
    val lastUpdatedMillis: Long = 0L
)

data class BleCommand(
    val chunks: List<ByteArray>,
    val label: String,
    val waitForResponse: Boolean = true
)

object DomyosProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("49535343-fe7d-4ae5-8fa9-9fafd205e455")
    val WRITE_CHAR_UUID: UUID = UUID.fromString("49535343-8841-43f4-a8d4-ecbe34729bb3")
    val NOTIFY_CHAR_UUID: UUID = UUID.fromString("49535343-1e4d-4bd9-ba61-23c647249616")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val MIN_RESISTANCE = 1
    const val MAX_RESISTANCE = 15
    const val BLE_CHUNK_SIZE = 20

    private const val HEADER_BYTE: Byte = 0xF0.toByte()
    private const val STATUS_TYPE_BYTE: Byte = 0xBC.toByte()

    fun isDomyosBikeName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        return name.startsWith("Domyos-Bike", ignoreCase = true) &&
            !name.startsWith("DomyosBridge", ignoreCase = true)
    }

    fun checksum(bytes: ByteArray, length: Int = bytes.size - 1): Byte {
        var sum = 0
        for (i in 0 until length) {
            sum += bytes[i].toInt() and 0xFF
        }
        return (sum and 0xFF).toByte()
    }

    fun splitChunks(packet: ByteArray, chunkSize: Int = BLE_CHUNK_SIZE): List<ByteArray> {
        if (packet.size <= chunkSize) return listOf(packet)
        val result = mutableListOf<ByteArray>()
        var offset = 0
        while (offset < packet.size) {
            val end = minOf(offset + chunkSize, packet.size)
            result.add(packet.copyOfRange(offset, end))
            offset = end
        }
        return result
    }

    /**
     * Exact ChangYow initialization sequence from qdomyos-zwift (domyosbike.cpp::btinit_changyow).
     */
    fun initSequenceChangYow(): List<BleCommand> = listOf(
        BleCommand(listOf(bytes(0xF0, 0xC8, 0x01, 0xB9)), "init1"),
        BleCommand(listOf(bytes(0xF0, 0xC9, 0xB9)), "init2"),
        BleCommand(listOf(bytes(0xF0, 0xA3, 0x93)), "initStart1"),
        BleCommand(listOf(bytes(0xF0, 0xA4, 0x94)), "initStart2"),
        BleCommand(listOf(bytes(0xF0, 0xA5, 0x95)), "initStart3"),
        BleCommand(listOf(bytes(0xF0, 0xAB, 0x9B)), "initStart4"),
        BleCommand(listOf(bytes(0xF0, 0xC4, 0x03, 0xB7)), "initStart5"),
        BleCommand(
            chunks = listOf(
                bytes(
                    0xF0, 0xAD, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF,
                    0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01, 0xFF
                ),
                bytes(0xFF, 0xFF, 0x8B)
            ),
            label = "initBtIcon"
        ),
        BleCommand(
            chunks = listOf(
                bytes(
                    0xF0, 0xCB, 0x02, 0x00, 0x08, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF,
                    0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01, 0x00
                ),
                bytes(0x00, 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xB6)
            ),
            label = "initBtWord"
        ),
        BleCommand(
            chunks = listOf(
                bytes(
                    0xF0, 0xAD, 0xFF, 0xFF, 0x00, 0x05, 0xFF, 0xFF, 0xFF, 0xFF,
                    0xFF, 0xFF, 0xFF, 0x00, 0x00, 0xFF, 0xFF, 0xFF, 0x01, 0xFF
                ),
                bytes(0xFF, 0xFF, 0x94)
            ),
            label = "initConsoleStart"
        )
    )

    fun noOpCommand(): BleCommand = BleCommand(
        chunks = listOf(bytes(0xF0, 0xAC, 0x9C)),
        label = "noOp",
        waitForResponse = true
    )

    fun forceResistancePacket(level: Int): ByteArray {
        val clamped = level.coerceIn(MIN_RESISTANCE, MAX_RESISTANCE)
        val packet = bytes(
            0xF0, 0xAD, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF,
            clamped, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00, 0x01, 0xFF,
            0xFF, 0xFF, 0x00
        )
        packet[22] = checksum(packet)
        return packet
    }

    fun forceResistanceCommand(level: Int): BleCommand {
        val clamped = level.coerceIn(MIN_RESISTANCE, MAX_RESISTANCE)
        return BleCommand(
            chunks = splitChunks(forceResistancePacket(clamped)),
            label = "forceResistance($clamped)",
            waitForResponse = true
        )
    }

    fun updateDisplayPacket(
        elapsedSeconds: Int,
        speedKmh: Double,
        heartRateBpm: Int,
        cadenceRpm: Int,
        calories: Int
    ): ByteArray {
        val display = bytes(
            0xF0, 0xCB, 0x03, 0x00, 0x00, 0xFF, 0x01, 0x00, 0x00, 0x02,
            0x01, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x01, 0x01, 0x00,
            0x00, 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0x00
        )
        val safeElapsed = elapsedSeconds.coerceAtLeast(0)
        display[3] = ((safeElapsed / 60) and 0xFF).toByte()
        display[4] = ((safeElapsed % 60) and 0xFF).toByte()

        val speedInt = speedKmh.coerceAtLeast(0.0).toInt()
        display[7] = ((speedInt shr 8) and 0xFF).toByte()
        display[8] = (speedInt and 0xFF).toByte()
        display[9] = when {
            speedKmh < 10.0 -> 0x02
            speedKmh < 100.0 -> 0x01
            else -> 0x00
        }.toByte()

        display[12] = (heartRateBpm.coerceIn(0, 255) and 0xFF).toByte()
        display[16] = (cadenceRpm.coerceIn(0, 255) and 0xFF).toByte()

        val calInt = calories.coerceAtLeast(0)
        display[19] = ((calInt shr 8) and 0xFF).toByte()
        display[20] = (calInt and 0xFF).toByte()

        display[26] = checksum(display)
        return display
    }

    fun updateDisplayCommand(
        elapsedSeconds: Int,
        speedKmh: Double,
        heartRateBpm: Int,
        cadenceRpm: Int,
        calories: Int
    ): BleCommand = BleCommand(
        chunks = splitChunks(
            updateDisplayPacket(elapsedSeconds, speedKmh, heartRateBpm, cadenceRpm, calories)
        ),
        label = "updateDisplay(${elapsedSeconds}s)",
        waitForResponse = true
    )

    fun parseTelemetry(packet: ByteArray, nowMillis: Long = System.currentTimeMillis()): DomyosTelemetry? {
        if (packet.size != 26) return null
        if (packet[0] != HEADER_BYTE || packet[1] != STATUS_TYPE_BYTE) return null

        val rawSpeed = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        val speedKmh = rawSpeed / 10.0

        val cadenceRpm = packet[9].toInt() and 0xFF

        val calories = if ((packet[10].toInt() and 0xFF) == 0xFF) {
            0
        } else {
            ((packet[10].toInt() and 0xFF) shl 8) or (packet[11].toInt() and 0xFF)
        }

        val rawDistance = ((packet[12].toInt() and 0xFF) shl 8) or (packet[13].toInt() and 0xFF)
        val distanceKm = rawDistance / 10.0

        val rawResistance = packet[14].toInt() and 0xFF
        val resistance = if (rawResistance < MIN_RESISTANCE) {
            MIN_RESISTANCE
        } else {
            rawResistance.coerceAtMost(MAX_RESISTANCE)
        }

        val heartRateBpm = packet[18].toInt() and 0xFF

        val consoleButton = when (packet[22].toInt() and 0xFF) {
            0x06 -> ConsoleButton.START
            0x07 -> ConsoleButton.STOP
            else -> null
        }

        val estimatedWatts = estimateWatts(resistance, cadenceRpm)

        return DomyosTelemetry(
            speedKmh = speedKmh,
            cadenceRpm = cadenceRpm,
            resistance = resistance,
            calories = calories,
            distanceKm = distanceKm,
            heartRateBpm = heartRateBpm,
            estimatedWatts = estimatedWatts,
            consoleButton = consoleButton,
            lastUpdatedMillis = nowMillis
        )
    }

    fun estimateWatts(resistance: Int, cadenceRpm: Int): Int {
        if (cadenceRpm <= 0) return 0
        val watts = (10.39 + 1.45 * (resistance - 1.0)) * exp(0.028 * cadenceRpm)
        return watts.toInt().coerceAtLeast(0)
    }

    fun ByteArray.toHexString(): String = joinToString(" ") { "%02X".format(it) }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}

/**
 * Reassembles Domyos packets that BLE splits across multiple notifications (e.g. 20 + 6 bytes).
 */
class DomyosPacketAssembler {
    private var pendingPrefix: ByteArray? = null

    val hasIncompletePacket: Boolean
        get() = pendingPrefix != null

    fun reset() {
        pendingPrefix = null
    }

    /**
     * Feed a raw BLE notification payload.
     * Returns the complete reassembled packet if complete, or null if waiting for the second fragment.
     */
    fun onNotification(chunk: ByteArray): ByteArray? {
        val prefix = pendingPrefix
        if (prefix != null && prefix.size == 20) {
            val isStatusTail = prefix[0] == 0xF0.toByte() && prefix[1] == 0xBC.toByte() && chunk.size == 6
            val isDisplayTail = prefix[0] == 0xF0.toByte() &&
                (prefix[1] == 0xDB.toByte() || prefix[1] == 0xDD.toByte()) &&
                chunk.size == 7

            if (isStatusTail || isDisplayTail) {
                pendingPrefix = null
                return prefix + chunk
            }
        }

        val startsSplitFrame = chunk.size == 20 && chunk[0] == 0xF0.toByte() &&
            (chunk[1] == 0xBC.toByte() || chunk[1] == 0xDB.toByte() || chunk[1] == 0xDD.toByte())

        if (startsSplitFrame) {
            pendingPrefix = chunk.copyOf()
            return null
        }

        pendingPrefix = null
        return chunk
    }
}
