package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Multipoint6iTest {
    @Test
    fun `enumerate request is an empty tlv read`() {
        assertEquals("2B310100", Multipoint6i.enumerateRequest().payload().toHex())
    }

    @Test
    fun `parses host row and reverses wire mac`() {
        val packet =
            Packet(
                Multipoint6i.ENUMERATE,
                listOf(
                    Tlv.of(2, 2),
                    Tlv.of(3, 0),
                    Tlv(4, hex("665544332211")),
                    Tlv.of(5, 9),
                    Tlv.of(7, 1),
                    Tlv.of(8, 1),
                    Tlv(9, "Phone".toByteArray()),
                ),
            )
        val row = Multipoint6i.parseRow(packet)!!
        assertEquals(
            HostRow(
                index = 0,
                count = 2,
                mac = "11:22:33:44:55:66",
                name = "Phone",
                connection = 9,
                preferred = true,
                autoConnect = true,
            ),
            row,
        )
        assertTrue(row.connected)
        assertTrue(row.playing)
    }

    @Test
    fun `rejects wrong command or malformed row`() {
        assertNull(Multipoint6i.parseRow(Packet(Multipoint6i.PREFERRED, emptyList())))
        val missingMac =
            Packet(
                Multipoint6i.ENUMERATE,
                listOf(Tlv.of(2, 1), Tlv.of(3, 0), Tlv(4, hex("1122334455"))),
            )
        assertNull(Multipoint6i.parseRow(missingMac))
    }

    @Test
    fun `preferred and action requests reverse mac to wire order`() {
        assertEquals("2B320106665544332211", Multipoint6i.preferredRequest("11:22:33:44:55:66").payload().toHex())
        assertEquals(
            "2B330206665544332211",
            Multipoint6i.actionRequest(HostAction.DISCONNECT, "11:22:33:44:55:66").payload().toHex(),
        )
        assertEquals(
            "2B330106665544332211",
            Multipoint6i.actionRequest(HostAction.CONNECT, "11:22:33:44:55:66").payload().toHex(),
        )
    }

    @Test
    fun `rejects malformed mac strings`() {
        for (bad in listOf("11:22:33:44:55", "GG:22:33:44:55:66", "1:22:33:44:55:66", "11-22-33-44-55-66")) {
            assertThrows(IllegalArgumentException::class.java) { Multipoint6i.preferredRequest(bad) }
        }
    }

    @Test
    fun `collector completes sorted list then resets for the next burst`() {
        val collector = HostCollector()
        val row1 =
            HostRow(1, 2, "11:22:33:44:55:77", "Laptop", 0, preferred = false, autoConnect = true)
        val row0 =
            HostRow(0, 2, "11:22:33:44:55:66", "Phone", 5, preferred = true, autoConnect = true)
        assertNull(collector.add(row1))
        assertEquals(listOf(row0, row1), collector.add(row0))
        val single = collector.add(row0.copy(count = 1))
        assertEquals(listOf(row0.copy(count = 1)), single)
    }

    @Test
    fun `collector overwrites duplicate index and drops out of range rows`() {
        val collector = HostCollector()
        val row0 = HostRow(0, 2, "11:22:33:44:55:66", null, 0, preferred = false, autoConnect = null)
        assertNull(collector.add(row0))
        assertNull(collector.add(row0.copy(name = "Updated")))
        assertEquals(1, collector.partial().size)
        assertEquals("Updated", collector.partial().single().name)
        assertNull(collector.add(row0.copy(index = 2)))
        assertNull(collector.add(row0.copy(count = 0)))
    }

    @Test
    fun `collector starts a new burst when count changes`() {
        val collector = HostCollector()
        assertNull(collector.add(HostRow(0, 2, "11:22:33:44:55:66", null, 0, false, null)))
        assertNull(collector.add(HostRow(1, 3, "11:22:33:44:55:77", null, 0, false, null)))
        assertEquals(listOf(1), collector.partial().map { it.index })
    }
}
