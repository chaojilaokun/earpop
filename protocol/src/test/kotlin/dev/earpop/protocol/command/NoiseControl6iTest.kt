package dev.earpop.protocol.command

import dev.earpop.protocol.frame.LinkFrame
import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoiseControl6iTest {
    private fun parseState(frameHex: String): NoiseState? = NoiseControl6i.parseState(Packet.fromFrame(LinkFrame.decode(hex(frameHex))))

    @Test
    fun `parses every verified 6i noise control state`() {
        val cases =
            mapOf(
                "5A0007002B2A010200001531" to NoiseState(NoiseMode.OFF, 0),
                "5A0007002B2A010201013621" to NoiseState(NoiseMode.CANCELLATION, 1),
                "5A0007002B2A010200010510" to NoiseState(NoiseMode.CANCELLATION, 0),
                "5A0007002B2A010202016372" to NoiseState(NoiseMode.CANCELLATION, 2),
                "5A0007002B2A010203015043" to NoiseState(NoiseMode.CANCELLATION, 3),
                "5A0007002B2A010201020642" to NoiseState(NoiseMode.TRANSPARENCY, 1),
                "5A0007002B2A010202025311" to NoiseState(NoiseMode.TRANSPARENCY, 2),
            )
        for ((frame, expected) in cases) {
            assertEquals(frame, expected, parseState(frame))
        }
    }

    @Test
    fun `maps 6i protocol values to semantic levels`() {
        assertEquals(NoiseLevel.LIGHT, NoiseState(NoiseMode.CANCELLATION, 1).cancellationLevel)
        assertEquals(NoiseLevel.BALANCED, NoiseState(NoiseMode.CANCELLATION, 0).cancellationLevel)
        assertEquals(NoiseLevel.DEEP, NoiseState(NoiseMode.CANCELLATION, 2).cancellationLevel)
        assertEquals(NoiseLevel.ADAPTIVE, NoiseState(NoiseMode.CANCELLATION, 3).cancellationLevel)
        assertEquals(
            TransparencySubMode.VOICE,
            NoiseState(NoiseMode.TRANSPARENCY, 1).transparencySubMode,
        )
        assertEquals(
            TransparencySubMode.STANDARD,
            NoiseState(NoiseMode.TRANSPARENCY, 2).transparencySubMode,
        )
        assertNull(NoiseState(NoiseMode.CANCELLATION, 1).transparencySubMode)
        assertNull(NoiseState(NoiseMode.TRANSPARENCY, 2).cancellationLevel)
    }

    @Test
    fun `rejects out of range sub modes`() {
        val offWithSub = NoiseControl6i.parseState(Packet(NoiseControl6i.READ, listOf(Tlv.of(1, 1, 0))))
        val cancelBad = NoiseControl6i.parseState(Packet(NoiseControl6i.READ, listOf(Tlv.of(1, 5, 1))))
        val transparencyBad =
            NoiseControl6i.parseState(
                Packet(NoiseControl6i.READ, listOf(Tlv.of(1, 3, 2))),
            )
        assertNull(offWithSub)
        assertNull(cancelBad)
        assertNull(transparencyBad)
    }

    @Test
    fun `rejects non noise packets and wrong length`() {
        val wrongId =
            Packet(
                dev.earpop.protocol.packet
                    .CommandId(0x01, 0x08),
                listOf(Tlv.of(1, 0, 0)),
            )
        val shortValue = Packet(NoiseControl6i.READ, listOf(Tlv.of(1, 0)))
        assertNull(NoiseControl6i.parseState(wrongId))
        assertNull(NoiseControl6i.parseState(shortValue))
    }

    @Test
    fun `read request frame matches capture`() {
        assertEquals("5A0005002B2A0100427E", NoiseControl6i.readRequest().toFrame().toHex())
    }

    @Test
    fun `write frames match verified 6i captures`() {
        assertEquals("5A0007002B0401020000D22D", NoiseControl6i.offRequest().toFrame().toHex())
        assertEquals(
            "5A0007002B04010201FFFFEC",
            NoiseControl6i.cancelEnterTransitionRequest().toFrame().toHex(),
        )
        assertEquals(
            "5A0007002B0401020103D17F",
            NoiseControl6i.cancellationRequest(NoiseLevel.ADAPTIVE).toFrame().toHex(),
        )
        assertEquals(
            "5A0007002B0401020101F13D",
            NoiseControl6i.cancellationRequest(NoiseLevel.LIGHT).toFrame().toHex(),
        )
        assertEquals(
            "5A0007002B0401020100E11C",
            NoiseControl6i.cancellationRequest(NoiseLevel.BALANCED).toFrame().toHex(),
        )
        assertEquals(
            "5A0007002B0401020102C15E",
            NoiseControl6i.cancellationRequest(NoiseLevel.DEEP).toFrame().toHex(),
        )
        assertEquals(
            "5A0007002B04010202FFAABF",
            NoiseControl6i.transparencyEnterTransitionRequest().toFrame().toHex(),
        )
        assertEquals(
            "5A0007002B0401020202940D",
            NoiseControl6i.transparencyRequest(TransparencySubMode.STANDARD).toFrame().toHex(),
        )
        assertEquals(
            "5A0007002B0401020201A46E",
            NoiseControl6i.transparencyRequest(TransparencySubMode.VOICE).toFrame().toHex(),
        )
    }
}
