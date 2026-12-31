package dev.earpop.protocol.command

import dev.earpop.protocol.frame.LinkFrame
import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Gestures6iTest {
    @Test
    fun `tap read requests match 6i queries`() {
        assertEquals("5A000700012001000200E897", Gestures6i.tapReadRequest(TapKind.DOUBLE).toFrame().toHex())
        assertEquals("5A0007000126010002002512", Gestures6i.tapReadRequest(TapKind.TRIPLE).toFrame().toHex())
    }

    @Test
    fun `double and triple tap writes match captured 6i matrix`() {
        assertEquals(
            "5A000600011F01010203C1",
            Gestures6i.tapWriteRequest(TapKind.DOUBLE, EarSide.LEFT, Gestures6i.NEXT).toFrame().toHex(),
        )
        assertEquals(
            "5A000600011F0201016AF2",
            Gestures6i.tapWriteRequest(TapKind.DOUBLE, EarSide.RIGHT, Gestures6i.PLAY_PAUSE).toFrame().toHex(),
        )
        assertEquals(
            "5A00060001250101071726",
            Gestures6i.tapWriteRequest(TapKind.TRIPLE, EarSide.LEFT, Gestures6i.PREVIOUS).toFrame().toHex(),
        )
        assertEquals(
            "5A00060001250201021ED3",
            Gestures6i.tapWriteRequest(TapKind.TRIPLE, EarSide.RIGHT, Gestures6i.NEXT).toFrame().toHex(),
        )
    }

    @Test
    fun `rejects actions outside the 6i tap table`() {
        assertThrows(IllegalArgumentException::class.java) {
            Gestures6i.tapWriteRequest(TapKind.DOUBLE, EarSide.LEFT, Gestures6i.PREVIOUS)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Gestures6i.tapWriteRequest(TapKind.TRIPLE, EarSide.LEFT, Gestures6i.PLAY_PAUSE)
        }
    }

    @Test
    fun `raw tap write keeps a previously reported value for rollback`() {
        assertEquals(
            "5A000600011F0101046307",
            Gestures6i.tapWriteRaw(TapKind.DOUBLE, EarSide.LEFT, 0x04).toFrame().toHex(),
        )
    }

    @Test
    fun `parses tap readback tlvs`() {
        val packet =
            Packet(
                TapKind.DOUBLE.readId,
                listOf(Tlv.of(1, 0x02), Tlv.of(2, 0x01), Tlv.of(4, 0x00)),
            )
        assertEquals(TapState(left = 0x02, right = 0x01, inCall = 0x00), Gestures6i.parseTap(packet, TapKind.DOUBLE))
        assertEquals(null, Gestures6i.parseTap(packet, TapKind.TRIPLE))
    }

    @Test
    fun `long press frames match real device dumps`() {
        assertEquals("5A0007002B170100020030A7", Gestures6i.longPressReadRequest().toFrame().toHex())
        assertEquals(
            "5A0006002B16040100751E",
            Gestures6i.longPressWriteRequest(Gestures6i.LONG_PRESS_IN_CALL, 0x00).toFrame().toHex(),
        )
        assertEquals(
            "5A0006002B160401FF6BEE",
            Gestures6i.longPressWriteRequest(Gestures6i.LONG_PRESS_IN_CALL, Gestures6i.NONE).toFrame().toHex(),
        )
    }

    @Test
    fun `parses long press dump from OpenFreebuds`() {
        val dump =
            "5a0024002b1701010a02010a030f000102030405060708090a0e0f11ff040100050100060200ffb3d9"
        val packet = Packet.fromFrame(LinkFrame.decode(hex(dump)))
        assertEquals(
            LongPressState(left = 0x0A, right = 0x0A, inCall = 0x00),
            Gestures6i.parseLongPress(packet),
        )
    }

    @Test
    fun `rejects invalid long press slots and actions`() {
        assertThrows(IllegalArgumentException::class.java) {
            Gestures6i.longPressWriteRequest(3, Gestures6i.NONE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Gestures6i.longPressWriteRequest(Gestures6i.LONG_PRESS_IN_CALL, Gestures6i.NOISE_CYCLE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Gestures6i.longPressWriteRequest(Gestures6i.LONG_PRESS_LEFT, 0x02)
        }
    }
}
