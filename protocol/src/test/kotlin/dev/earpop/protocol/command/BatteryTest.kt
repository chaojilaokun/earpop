package dev.earpop.protocol.command

import dev.earpop.protocol.frame.LinkFrame
import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryTest {
    private fun parse(frameHex: String): BatteryState? = Battery.parse6i(Packet.fromFrame(LinkFrame.decode(hex(frameHex))))

    @Test
    fun `parses official 6i battery response`() {
        val state = parse("5A001B000108010164020364646403030000000402140A0502010106010A5607")!!
        assertEquals(BatterySlot(100, false), state.left)
        assertEquals(BatterySlot(100, false), state.right)
        assertEquals(BatterySlot(100, false), state.case)
    }

    @Test
    fun `keeps case 96 from verified 6i vector`() {
        val state = parse("5A001B000108010164020364646003030000010402140A0502000106010ABCAB")!!
        assertEquals(BatterySlot(100, false), state.left)
        assertEquals(BatterySlot(100, false), state.right)
        assertEquals(BatterySlot(96, true), state.case)
    }

    @Test
    fun `zero percent earbud is unavailable and tlv 05 is ignored`() {
        val packet =
            Packet(
                Battery.READ,
                listOf(
                    Tlv.of(2, 0x00, 0x64, 0x60),
                    Tlv.of(3, 0x01, 0x00, 0x00),
                    Tlv.of(5, 0x02, 0x01, 0x01),
                ),
            )
        val state = Battery.parse6i(packet)!!
        assertNull(state.left)
        assertEquals(BatterySlot(100, false), state.right)
        assertEquals(BatterySlot(96, false), state.case)
    }

    @Test
    fun `charging flags follow level order`() {
        val packet =
            Packet(
                Battery.READ,
                listOf(
                    Tlv.of(2, 55, 42, 10),
                    Tlv.of(3, 1, 0, 1),
                ),
            )
        val state = Battery.parse6i(packet)!!
        assertEquals(BatterySlot(55, true), state.left)
        assertEquals(BatterySlot(42, false), state.right)
        assertEquals(BatterySlot(10, true), state.case)
    }

    @Test
    fun `missing case level reports null case`() {
        val packet =
            Packet(
                Battery.NOTIFY,
                listOf(
                    Tlv.of(2, 80, 70),
                    Tlv.of(3, 0, 1),
                ),
            )
        val state = Battery.parse6i(packet)!!
        assertEquals(BatterySlot(80, false), state.left)
        assertEquals(BatterySlot(70, true), state.right)
        assertNull(state.case)
    }

    @Test
    fun `read request frame matches capture`() {
        assertEquals("5A0009000108010002000300FBB9", Battery.readRequest().toFrame().toHex())
    }

    @Test
    fun `rejects other commands and short level arrays`() {
        assertNull(Battery.parse6i(Packet(CommandId(0x2B, 0x2A), emptyList())))
        assertNull(Battery.parse6i(Packet(Battery.READ, listOf(Tlv.of(2, 0x64)))))
    }
}
