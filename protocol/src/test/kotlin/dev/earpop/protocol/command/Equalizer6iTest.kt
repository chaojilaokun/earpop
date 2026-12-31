package dev.earpop.protocol.command

import dev.earpop.protocol.frame.LinkFrame
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class Equalizer6iTest {
    private val stateFrame =
        "5A00A9002B4A01010102016403040102030904010105010A060A28140A000A2319000A14" +
            "0718E585A8E9A291E6A0A1E58786000000000000000000000000086C640A28140A000A" +
            "2319000A14E585A8E9A291E6A0A1E58786000000000000000000000000650A2314EC0A" +
            "0AECEC00323CE6B581E8A18CE9A38EE59091000000000000000000000000660A0A0A0A" +
            "0A00F1F1001414E59D87E8A1A1E4BABAE5A3B0000000000000000000000000CA62"

    private fun parseState(): EqualizerState = Equalizer6i.parseState(Packet.fromFrame(LinkFrame.decode(hex(stateFrame))))!!

    @Test
    fun `parses verified 6i custom equalizer state`() {
        val state = parseState()
        assertEquals(true, state.supported)
        assertEquals(0x64, state.selectedId)
        assertEquals(listOf(0x01, 0x02, 0x03, 0x09), state.builtInIds)
        assertEquals(10, state.bandCount)
        assertEquals("全频校准", state.selectedName)
        assertEquals(listOf(40, 20, 10, 0, 10, 35, 25, 0, 10, 20), state.selectedGains)
        assertEquals(listOf(0x64, 0x65, 0x66), state.customPresets.map { it.id })
        assertEquals(listOf("全频校准", "流行风向", "均衡人声"), state.customPresets.map { it.name })
    }

    @Test
    fun `state request frame matches capture`() {
        assertEquals("5A0005002B4A02008C46", Equalizer6i.stateRequest().toFrame().toHex())
    }

    @Test
    fun `built in preset frames match captures`() {
        val expected =
            mapOf(
                0x01 to "5A0006002B490101012F1A",
                0x02 to "5A0006002B490101021F79",
                0x03 to "5A0006002B490101030F58",
                0x09 to "5A0006002B49010109AE12",
            )
        for ((id, frame) in expected) {
            assertEquals(frame, Equalizer6i.builtInPresetRequest(id).toFrame().toHex())
        }
    }

    @Test
    fun `custom save frame matches verified 6i capture`() {
        val gains = listOf(40, 20, 10, 0, 10, 35, 25, 0, 10, 20)
        val packet = Equalizer6i.customPresetRequest(0x64, "全频校准", gains)
        assertEquals(
            "5A0026002B4901016402010A050101030A28140A000A2319000A14040CE585A8E9A291E6A0A1E58786A9A9",
            packet.toFrame().toHex(),
        )
    }

    @Test
    fun `rejects invalid custom arguments`() {
        val gains = List(10) { 0 }
        assertThrows(IllegalArgumentException::class.java) {
            Equalizer6i.customPresetRequest(0x67, "x", gains)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Equalizer6i.customPresetRequest(0x64, "x", List(9) { 0 })
        }
        assertThrows(IllegalArgumentException::class.java) {
            Equalizer6i.customPresetRequest(0x64, "x", List(10) { 0 }.toMutableList().also { it[0] = 61 })
        }
        assertThrows(IllegalArgumentException::class.java) {
            Equalizer6i.customPresetRequest(0x64, "a".repeat(25), gains)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Equalizer6i.customPresetRequest(0x64, "   ", gains)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Equalizer6i.builtInPresetRequest(0x05)
        }
    }

    @Test
    fun `empty custom tlv means no custom presets`() {
        val packet =
            Packet(
                Equalizer6i.READ,
                listOf(
                    dev.earpop.protocol.frame.Tlv
                        .of(1, 1),
                    dev.earpop.protocol.frame.Tlv
                        .of(2, 0x01),
                    dev.earpop.protocol.frame.Tlv
                        .of(3, 1, 2, 3, 9),
                    dev.earpop.protocol.frame.Tlv
                        .of(5, 10),
                ),
            )
        val state = Equalizer6i.parseState(packet)
        assertNotNull(state)
        assertEquals(emptyList<EqPreset>(), state!!.customPresets)
        assertEquals(0x01, state.selectedId)
    }

    @Test
    fun `rejects unsupported or wrong command packets`() {
        assertEquals(
            null,
            Equalizer6i.parseState(
                Packet(
                    dev.earpop.protocol.packet
                        .CommandId(0x2B, 0x2A),
                    emptyList(),
                ),
            ),
        )
        assertEquals(
            null,
            Equalizer6i.parseState(
                Packet(
                    Equalizer6i.READ,
                    listOf(
                        dev.earpop.protocol.frame.Tlv
                            .of(1, 0),
                        dev.earpop.protocol.frame.Tlv
                            .of(2, 1),
                    ),
                ),
            ),
        )
    }
}
