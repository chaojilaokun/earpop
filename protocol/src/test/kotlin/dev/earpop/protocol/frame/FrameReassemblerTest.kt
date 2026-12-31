package dev.earpop.protocol.frame

import dev.earpop.protocol.hex
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameReassemblerTest {
    private val batteryResponse = hex("5A001B000108010164020364646403030000000402140A0502010106010A5607")

    @Test
    fun `reassembles a frame split across arbitrary chunks`() {
        val reassembler = FrameReassembler()
        assertTrue(reassembler.feed(batteryResponse.copyOfRange(0, 5)).isEmpty())
        assertTrue(reassembler.feed(batteryResponse.copyOfRange(5, 17)).isEmpty())
        val events = reassembler.feed(batteryResponse.copyOfRange(17, batteryResponse.size))
        assertEquals(1, events.size)
        val payload = (events.single() as RxEvent.Payload).bytes
        assertEquals(batteryResponse.copyOfRange(4, batteryResponse.size - 2).toHex(), payload.toHex())
    }

    @Test
    fun `skips junk before a valid frame`() {
        val reassembler = FrameReassembler()
        val events = reassembler.feed(hex("001122") + batteryResponse)
        val dropped = events.filterIsInstance<RxEvent.Dropped>()
        assertEquals(listOf(DropReason.JUNK), dropped.map { it.reason })
        assertEquals(3, dropped.single().bytes.size)
        assertEquals(1, events.filterIsInstance<RxEvent.Payload>().size)
    }

    @Test
    fun `drops corrupt frame and recovers on next valid frame`() {
        val corrupt = batteryResponse.copyOf()
        corrupt[corrupt.size - 1] = (corrupt[corrupt.size - 1].toInt() xor 0xFF).toByte()
        val reassembler = FrameReassembler()
        val events = reassembler.feed(corrupt + batteryResponse)
        assertTrue(events.any { it is RxEvent.Dropped && it.reason == DropReason.BAD_CRC })
        assertEquals(1, events.filterIsInstance<RxEvent.Payload>().size)
    }

    @Test
    fun `reassembles first and last fragments into one payload`() {
        val payload = hex("2B2A0100")
        val first = LinkFrame.encodeFragment(1, 0, payload.copyOfRange(0, 2))
        val last = LinkFrame.encodeFragment(3, 1, payload.copyOfRange(2, 4))
        val reassembler = FrameReassembler()
        assertTrue(reassembler.feed(first).isEmpty())
        val events = reassembler.feed(last)
        assertEquals(payload.toHex(), (events.single() as RxEvent.Payload).bytes.toHex())
    }

    @Test
    fun `rejects fragment that does not start with index zero`() {
        val reassembler = FrameReassembler()
        val events = reassembler.feed(LinkFrame.encodeFragment(3, 0, byteArrayOf(1, 2)))
        assertEquals(DropReason.FRAGMENT_SEQUENCE, (events.single() as RxEvent.Dropped).reason)
    }

    @Test
    fun `rejects unknown flag`() {
        val prefix = hex("5A0004092B2A01")
        val crc = Crc16.xmodem(prefix)
        val raw = prefix + byteArrayOf(((crc ushr 8) and 0xFF).toByte(), (crc and 0xFF).toByte())
        val events = FrameReassembler().feed(raw)
        assertEquals(DropReason.UNKNOWN_FLAG, (events.single() as RxEvent.Dropped).reason)
    }
}
