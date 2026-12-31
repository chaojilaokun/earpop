package dev.earpop.protocol.frame

import dev.earpop.protocol.hex
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class LinkFrameTest {
    @Test
    fun `battery read request matches captured 6i query`() {
        val packet =
            dev.earpop.protocol.packet.Packet.read(
                dev.earpop.protocol.packet
                    .CommandId(0x01, 0x08),
                1,
                2,
                3,
            )
        assertEquals(
            "5A0009000108010002000300FBB9",
            packet.toFrame().toHex(),
        )
        assertEquals(
            "5A0009000108010002000300FBB9",
            LinkFrame.encode(0x01, 0x08, listOf(Tlv.empty(1), Tlv.empty(2), Tlv.empty(3))).toHex(),
        )
    }

    @Test
    fun `noise state read request matches captured 6i query`() {
        val frame = LinkFrame.encode(0x2B, 0x2A, listOf(Tlv.empty(1)))
        assertEquals("5A0005002B2A0100427E", frame.toHex())
    }

    @Test
    fun `decodes official 6i battery response`() {
        val frame = LinkFrame.decode(hex("5A001B000108010164020364646403030000000402140A0502010106010A5607"))
        assertEquals(0x01, frame.service)
        assertEquals(0x08, frame.command)
        assertEquals(listOf(0x64, 0x64, 0x64), frame.tlv(2)?.map { it.toInt() and 0xFF })
        assertEquals(listOf(0, 0, 0), frame.tlv(3)?.map { it.toInt() and 0xFF })
        assertNotNull(frame.tlv(5))
    }

    @Test
    fun `decodes 6i equalizer state capture`() {
        val frame =
            LinkFrame.decode(
                hex(
                    "5A00A9002B4A01010102016403040102030904010105010A060A28140A000A2319000A14" +
                        "0718E585A8E9A291E6A0A1E58786000000000000000000000000086C640A28140A000A" +
                        "2319000A14E585A8E9A291E6A0A1E58786000000000000000000000000650A2314EC0A" +
                        "0AECEC00323CE6B581E8A18CE9A38EE59091000000000000000000000000660A0A0A0A" +
                        "0A00F1F1001414E59D87E8A1A1E4BABAE5A3B0000000000000000000000000CA62",
                ),
            )
        assertEquals(0x2B, frame.service)
        assertEquals(0x4A, frame.command)
        assertEquals(listOf(0x64), frame.tlv(2)?.map { it.toInt() and 0xFF })
        assertEquals(listOf(1, 2, 3, 9), frame.tlv(3)?.map { it.toInt() and 0xFF })
        assertEquals(10, frame.tlv(5)?.first()?.toInt())
    }

    @Test
    fun `rejects bad crc`() {
        val bytes = hex("5A0009000108010002000300FBB9")
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0x01).toByte()
        assertThrows(MalformedFrameException::class.java) { LinkFrame.decode(bytes) }
    }

    @Test
    fun `rejects length mismatch`() {
        val bytes = hex("5A0009000108010002000300FBB9") + byteArrayOf(0)
        assertThrows(MalformedFrameException::class.java) { LinkFrame.decode(bytes) }
    }

    @Test
    fun `rejects fragment flag in single-frame decode`() {
        val fragment = LinkFrame.encodeFragment(1, 0, byteArrayOf(0x2B, 0x2A))
        assertThrows(MalformedFrameException::class.java) { LinkFrame.decode(fragment) }
    }

    @Test
    fun `rejects tlv that declares more bytes than remain`() {
        val prefix = hex("5A0005002B2A0101")
        val crc = Crc16.xmodem(prefix)
        val raw = prefix + byteArrayOf(((crc ushr 8) and 0xFF).toByte(), (crc and 0xFF).toByte())
        assertThrows(MalformedFrameException::class.java) { LinkFrame.decode(raw) }
    }

    @Test
    fun `tlv codec round trip preserves order and values`() {
        val tlvs = listOf(Tlv.of(1, 0xFF), Tlv.empty(2), Tlv.of(3, 1, 2, 3))
        val encoded = TlvCodec.encode(tlvs)
        assertEquals(tlvs, TlvCodec.parse(encoded))
    }
}
