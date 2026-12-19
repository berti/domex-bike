package com.domex.bike.ble

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BleResponseMatcherTest {
    @Test
    fun staleNotificationBeforeWrite_doesNotSatisfyNewCommand() = runTest {
        val matcher = BleResponseMatcher()
        // Stale 6-byte tail arrives before we arm a new command
        matcher.onNotificationChunk(byteArrayOf(0, 0, 0, 0, 1, 2), assembledPacket = null)
        val waiter = matcher.armForResponse()
        assertFalse(waiter.isCompleted)
    }

    @Test
    fun twentyBytePrefixFragment_doesNotPrematurelyAckCommand() = runTest {
        val matcher = BleResponseMatcher()
        val waiter = matcher.armForResponse()
        val prefix = ByteArray(20).apply { this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte() }
        matcher.onNotificationChunk(prefix, assembledPacket = null)
        assertFalse(waiter.isCompleted)
        val full = ByteArray(26)
        matcher.onNotificationChunk(ByteArray(6), assembledPacket = full)
        assertTrue(waiter.isCompleted)
        assertSame(full, waiter.await())
    }

    @Test
    fun shortAckPacket_completesArmedWaiterAndClearCancelsPrevious() = runTest {
        val matcher = BleResponseMatcher()
        val first = matcher.armForResponse()
        val second = matcher.armForResponse()
        assertTrue(first.isCancelled)
        val ack = byteArrayOf(0xF0.toByte(), 0xB8.toByte(), 0x01)
        matcher.onNotificationChunk(ack, assembledPacket = ack)
        assertTrue(second.isCompleted)
        assertArrayEquals(ack, second.await())
    }

    @Test
    fun clearPending_cancelsActiveWaiter() = runTest {
        val matcher = BleResponseMatcher()
        val waiter = matcher.armForResponse()
        matcher.clearPending()
        assertTrue(waiter.isCancelled)
        // Subsequent packet does not fail or affect anything
        val ack = byteArrayOf(0xF0.toByte(), 0xAC.toByte(), 0x9C.toByte())
        matcher.onNotificationChunk(ack, assembledPacket = ack)
        val next = matcher.armForResponse()
        assertFalse(next.isCompleted)
    }

    @Test
    fun strayNonHeaderTailChunkAfterPrefixTimeout_doesNotSatisfyArmedWaiter() = runTest {
        val matcher = BleResponseMatcher()
        val waiter = matcher.armForResponse()
        val strayTail = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06)
        matcher.onNotificationChunk(strayTail, assembledPacket = strayTail)
        assertFalse(waiter.isCompleted)

        val ack = byteArrayOf(0xF0.toByte(), 0xAC.toByte(), 0x9C.toByte())
        matcher.onNotificationChunk(ack, assembledPacket = ack)
        assertTrue(waiter.isCompleted)
        assertArrayEquals(ack, waiter.await())
    }

    @Test
    fun emptyAssembledPacket_doesNotSatisfyArmedWaiter() = runTest {
        val matcher = BleResponseMatcher()
        val waiter = matcher.armForResponse()
        matcher.onNotificationChunk(ByteArray(0), assembledPacket = ByteArray(0))
        assertFalse(waiter.isCompleted)
    }
}
