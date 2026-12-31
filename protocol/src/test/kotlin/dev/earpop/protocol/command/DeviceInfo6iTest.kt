package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceInfo6iTest {
    @Test
    fun `request includes the documented tlv types`() {
        val payload = DeviceInfo6i.request().payload().toHex()
        assertEquals("0107", payload.substring(0, 4))
        for (type in listOf(0x01, 0x02, 0x03, 0x07, 0x09, 0x0A, 0x0F, 0x18, 0x19, 0x1B)) {
            assertEquals("tlv %02X".format(type), true, ("%02X00".format(type)) in payload)
        }
    }

    @Test
    fun `parses device fields and reverses mac`() {
        val packet =
            Packet(
                DeviceInfo6i.GET,
                listOf(
                    Tlv(3, "harmony".toByteArray()),
                    Tlv(7, "1.0.0.100".toByteArray()),
                    Tlv(9, "SN12345678".toByteArray()),
                    Tlv(10, "ZAAK-000153".toByteArray()),
                    Tlv(15, "ZAAK".toByteArray()),
                    Tlv.of(25, 0x0B),
                    Tlv(27, hex("665544332211")),
                ),
            )
        val info = DeviceInfo6i.parse(packet)!!
        assertEquals("harmony", info.platform)
        assertEquals("1.0.0.100", info.firmware)
        assertEquals("SN12345678", info.serial)
        assertEquals("ZAAK", info.sku)
        assertEquals("000153", info.modelId)
        assertEquals("11:22:33:44:55:66", info.macAddress)
        assertEquals(0x0B, info.subModelId)
    }

    @Test
    fun `falls back to tlv 15 and tolerates missing fields`() {
        val packet = Packet(DeviceInfo6i.GET, listOf(Tlv(15, "ZAAK".toByteArray()), Tlv(10, "ZAAK".toByteArray())))
        val info = DeviceInfo6i.parse(packet)!!
        assertEquals("ZAAK", info.sku)
        assertNull(info.modelId)
        assertNull(info.firmware)
        assertNull(info.serial)
        assertNull(info.macAddress)
        assertNull(info.subModelId)
    }

    @Test
    fun `rejects other commands`() {
        assertNull(DeviceInfo6i.parse(Packet(DeviceInfo6i.GET.copy(command = 0x08), emptyList())))
    }
}
