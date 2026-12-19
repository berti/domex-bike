package com.domex.bike.ble

import kotlinx.coroutines.CompletableDeferred

/**
 * Correlates BLE command writes with complete reassembled response packets.
 *
 * Notifications that arrive before [armForResponse] or incomplete split-frame fragments
 * (where `assembledPacket == null`) never satisfy a pending command waiter.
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
        if (assembledPacket == null) return
        val waiter = synchronized(lock) {
            pending.also { pending = null }
        }
        waiter?.complete(assembledPacket)
    }
}
