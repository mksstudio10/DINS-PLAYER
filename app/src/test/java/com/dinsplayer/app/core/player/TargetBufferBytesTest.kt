package com.dinsplayer.app.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TargetBufferBytesTest {

    private val mb = 1024 * 1024

    @Test
    fun largeHeapKeepsFullCeiling() {
        assertEquals(128 * mb, StreamPlaybackFactory.computeTargetBufferBytes(512, false))
    }

    @Test
    fun midHeapUsesOneThird() {
        assertEquals(256 * mb / 3, StreamPlaybackFactory.computeTargetBufferBytes(256, false))
    }

    @Test
    fun smallHeapNeverDropsBelowFloor() {
        assertEquals(24 * mb, StreamPlaybackFactory.computeTargetBufferBytes(48, false))
    }

    @Test
    fun lowRamDeviceIsCappedAt32Mb() {
        assertEquals(32 * mb, StreamPlaybackFactory.computeTargetBufferBytes(512, true))
    }

    @Test
    fun multiSlotLargeHeapCapsAt20MbPerSlot() {
        assertEquals(20 * mb, StreamPlaybackFactory.computeMultiSlotBufferBytes(512, false, slotCount = 4))
    }

    @Test
    fun multiSlotMidHeapScalesByThirdDividedBySlots() {
        assertEquals(128 * mb / 3 / 4, StreamPlaybackFactory.computeMultiSlotBufferBytes(128, false, slotCount = 4))
    }

    @Test
    fun multiSlotSmallHeapHas6MbFloorAndLowRam8MbCap() {
        assertEquals(6 * mb, StreamPlaybackFactory.computeMultiSlotBufferBytes(48, false, slotCount = 4))
        assertEquals(8 * mb, StreamPlaybackFactory.computeMultiSlotBufferBytes(512, true, slotCount = 4))
    }
}
