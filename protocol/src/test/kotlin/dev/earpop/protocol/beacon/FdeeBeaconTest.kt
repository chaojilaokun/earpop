package dev.earpop.protocol.beacon

import dev.earpop.protocol.hex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FdeeBeaconTest {
    @Test
    fun `parses close range popup beacon`() {
        val beacon =
            FdeeBeacon.parse(
                hex("01 01 01 02 BA 03 00 01 55 04 01 0C E4 0D 50 0E 30 11 C4"),
            )!!
        assertEquals(1, beacon.businessType)
        assertEquals(1, beacon.businessFlags)
        assertTrue(beacon.closeRangeEnabled)
        assertFalse(beacon.reconnectEnabled)
        assertEquals(-70, beacon.referenceRssi)
        assertEquals("000155", beacon.modelId)
        assertEquals(1, beacon.subModelId)
        assertEquals(BeaconBattery(100, charging = true), beacon.left)
        assertEquals(BeaconBattery(80, charging = false), beacon.right)
        assertEquals(BeaconBattery(48, charging = false), beacon.case)
        assertNull(beacon.total)
        assertEquals(-60, beacon.advPower)
        assertEquals(BeaconFormat.CLOSE_RANGE, beacon.format)
    }

    @Test
    fun `reads reconnect flag and rejects missing business record`() {
        val both = FdeeBeacon.parse(hex("01 01 03"))!!
        assertTrue(both.closeRangeEnabled)
        assertTrue(both.reconnectEnabled)
        val other = FdeeBeacon.parse(hex("01 03 01"))!!
        assertEquals(3, other.businessType)
        assertFalse(other.closeRangeEnabled)
        assertNull(FdeeBeacon.parse(hex("03 00 01 55")))
    }

    @Test
    fun `rejects truncated and duplicate records`() {
        assertNull(FdeeBeacon.parse(hex("01 01 01 03 00 01")))
        assertNull(FdeeBeacon.parse(hex("01 01 01 03 00 01 55 03 00 01 55")))
        assertNull(FdeeBeacon.parse(ByteArray(0)))
        assertNull(FdeeBeacon.parse(hex("FF")))
    }

    @Test
    fun `compact frame reads head batteries and lid open`() {
        val beacon =
            FdeeBeacon.parse(
                hex("01 02 03 FF 0C 00 00 01 41 00 03 4A AB 59 64 E4 F0 50"),
            )!!
        assertEquals(BeaconFormat.COMPACT, beacon.format)
        assertEquals("000141", beacon.modelId)
        assertEquals(0, beacon.subModelId)
        assertEquals(0x03FF, beacon.flags)
        assertEquals(LidState.OPEN, beacon.lid)
        assertTrue(beacon.caseOpen)
        assertEquals(0x4A, beacon.state)
        assertEquals(BeaconBattery(89, charging = false), beacon.case)
        assertEquals(BeaconBattery(100, charging = false), beacon.left)
        assertEquals(BeaconBattery(100, charging = true), beacon.right)
        assertEquals(listOf(0xF0, 0x50), beacon.tail)
    }

    @Test
    fun `compact flags tell which batteries are present`() {
        val closedCase = FdeeBeacon.parse(hex("01 02 00 7F 00 00 00 01 57 16 03 44 AB 00 64"))!!
        assertNull(closedCase.case)
        assertEquals(100, closedCase.left?.percent)
        assertNull(closedCase.right)
        assertEquals(LidState.TRANSITIONAL, closedCase.lid)

        val budsOut = FdeeBeacon.parse(hex("01 02 03 DF 0C 00 00 01 31 01 03 8B AB 64 63 EF 10"))!!
        assertEquals(LidState.BUDS_OUT, budsOut.lid)
        assertFalse(budsOut.caseOpen)
        assertNull(budsOut.case)
        assertEquals(99, budsOut.right?.percent)

        val idle = FdeeBeacon.parse(hex("01 02 00 3F 00 00 00 01 49 00 03 44 AB 2D"))!!
        assertEquals(LidState.CLOSED, idle.lid)
        assertEquals(45, idle.case?.percent)
    }

    @Test
    fun `compact frame shorter than its flags is rejected`() {
        for (text in listOf("01 02", "01 02 03 FF", "01 02 03 FF 0C 00 00 01 41 00 03 42 AB 59 64 64 F0")) {
            assertNull(FdeeBeacon.parse(hex(text)))
        }
        assertEquals(
            "000141",
            FdeeBeacon.parse(hex("01 02 00 3F 00 00 00 01 41 00 03 44 AB 00 99"))?.modelId,
        )
    }

    @Test
    fun `extended and unknown frames are not decoded`() {
        assertNull(FdeeBeacon.parse(hex("05 03 00 05 0C 12 5A 41 41 4C 04 30 32 11 00 0B 64")))
        assertNull(FdeeBeacon.parse(hex("00 10 00 01 00 00 00 00 00 00 02 5A 41 41 4C 03 30 32")))
    }
}
