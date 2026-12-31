package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Controls6iTest {
    @Test
    fun `wear detection frames match captures`() {
        assertEquals("5A0005002B110100772A", WearDetection6i.readRequest().toFrame().toHex())
        assertEquals("5A0006002B10010101A956", WearDetection6i.writeRequest(true).toFrame().toHex())
        assertEquals("5A0006002B10010100B977", WearDetection6i.writeRequest(false).toFrame().toHex())
    }

    @Test
    fun `dual connect frames match captures`() {
        assertEquals("5A0005002B2F0100A98E", DualConnect6i.readRequest().toFrame().toHex())
        assertEquals("5A0006002B2E01010127E5", DualConnect6i.writeRequest(true).toFrame().toHex())
        assertEquals("5A0006002B2E01010037C4", DualConnect6i.writeRequest(false).toFrame().toHex())
    }

    @Test
    fun `low latency frames match captures`() {
        assertEquals("5A0006002B6C010101A411", LowLatency6i.writeRequest(true).toFrame().toHex())
        assertEquals("5A0006002B6C010100B430", LowLatency6i.writeRequest(false).toFrame().toHex())
    }

    @Test
    fun `parse boolean replies`() {
        assertEquals(true, WearDetection6i.parse(Packet(WearDetection6i.READ, listOf(Tlv.of(1, 1)))))
        assertEquals(false, WearDetection6i.parse(Packet(WearDetection6i.READ, listOf(Tlv.of(1, 0)))))
        assertNull(WearDetection6i.parse(Packet(WearDetection6i.READ, listOf(Tlv.of(1, 2)))))
        assertEquals(true, DualConnect6i.parse(Packet(DualConnect6i.READ, listOf(Tlv.of(1, 1)))))
        assertEquals(false, DualConnect6i.parse(Packet(DualConnect6i.READ, listOf(Tlv.of(1, 0)))))
    }

    @Test
    fun `find requests use documented tlv layouts`() {
        assertEquals("2B5D01020000", FindEarbuds6i.ringRequest(FindSide.LEFT, true).payload().toHex())
        assertEquals("2B5D01020101", FindEarbuds6i.ringRequest(FindSide.RIGHT, false).payload().toHex())
        assertEquals("2B5E010100", FindEarbuds6i.statusRequest(FindSide.LEFT).payload().toHex())
        assertEquals("2B5E010101", FindEarbuds6i.statusRequest(FindSide.RIGHT).payload().toHex())
    }

    @Test
    fun `parses find status reply`() {
        assertEquals(
            FindStatus(FindSide.LEFT, ringing = true),
            FindEarbuds6i.parseStatus(Packet(FindEarbuds6i.STATUS, listOf(Tlv.of(2, 0, 0)))),
        )
        assertEquals(
            FindStatus(FindSide.RIGHT, ringing = false),
            FindEarbuds6i.parseStatus(Packet(FindEarbuds6i.STATUS, listOf(Tlv.of(2, 1, 1)))),
        )
        assertNull(FindEarbuds6i.parseStatus(Packet(FindEarbuds6i.STATUS, listOf(Tlv.of(2, 2, 0)))))
        assertNull(FindEarbuds6i.parseStatus(Packet(FindEarbuds6i.STATUS, listOf(Tlv.of(2, 0, 2)))))
        assertNull(FindEarbuds6i.parseStatus(Packet(FindEarbuds6i.RING, listOf(Tlv.of(2, 0, 0)))))
    }
}
