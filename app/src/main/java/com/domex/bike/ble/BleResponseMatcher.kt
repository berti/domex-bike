package com.domex.bike.ble

import kotlinx.coroutines.CompletableDeferred

/**
 * Correlates BLE command writes with complete reassembled response packets.
 *
 * Notifications that arrive before [armForResponse], incomplete split-frame fragments
 * (where `assembledPacket == null`), empty packets, and un-reassembled non-`0xF0` tail chunks
 * never satisfy a pending command waiter.
 */
class BleResponseMatcher {
    private val lock = Any()

    @Volatile
    private var pending: CompletableDeferred<ByteArray>? = null

    fun armForResponse(): CompletableDeferred<ByteArray> {
        val next = CompletableDeferred<ByteArray>()
        val previous = synchronized(lock) {
            pending.also { pending = next }
        }
        previous?.cancel()
        return next
    }

    fun clearPending() {
        val previous = synchronized(lock) {
            pending.also { pending = null }
        }
        previous?.cancel()
    }

    fun onNotificationChunk(chunk: ByteArray, assembledPacket: ByteArray?) {
        if (assembledPacket == null || assembledPacket.isEmpty()) return
        if (assembledPacket.size == chunk.size && assembledPacket[0] != DOMYOS_HEADER_BYTE) {
            return
        }
        val waiter = synchronized(lock) {
            pending.also { pending = null }
        }
        waiter?.complete(assembledPacket)
    }

    companion object {
        private const val DOMYOS_HEADER_BYTE: Byte = 0xF0.toByte()
    }
}
