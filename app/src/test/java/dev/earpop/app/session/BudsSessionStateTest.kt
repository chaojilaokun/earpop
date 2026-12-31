package dev.earpop.app.session

import dev.earpop.app.ui.model.BatteryUi
import dev.earpop.app.ui.model.BudsColor
import dev.earpop.app.ui.model.BudsConnection
import dev.earpop.protocol.command.BatterySlot
import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsSessionStateTest {
    @Test
    fun `battery slot maps percent and charging`() {
        val ui = BatterySlot(88, charging = true).toBatteryUi()
        assertEquals(BatteryUi(88, true), ui)
    }

    @Test
    fun `absent battery slot becomes unknown`() {
        val ui = (null as BatterySlot?).toBatteryUi()
        assertNull(ui.percent)
        assertFalse(ui.charging)
    }

    @Test
    fun `session snapshot maps to card ui`() {
        val session =
            BudsSessionState(
                name = "HUAWEI FreeBuds 6i",
                connection = BudsConnection.CONNECTED,
                left = BatteryUi(86),
                right = BatteryUi(78),
                case = BatteryUi(64, charging = true),
                noise = NoiseState(NoiseMode.CANCELLATION, NoiseLevel.DEEP.code),
                lowLatencySupported = true,
                lowLatencyOn = true,
                ringingLeft = true,
                message = "demo",
            )
        val card = session.toCardUi()
        assertEquals("HUAWEI FreeBuds 6i", card.name)
        assertEquals(BudsConnection.CONNECTED, card.connection)
        assertEquals(BudsColor.SKY_WHITE, card.color)
        assertTrue(card.caseOpen)
        assertEquals(BatteryUi(86), card.left)
        assertEquals(BatteryUi(64, charging = true), card.case)
        assertEquals(NoiseLevel.DEEP, card.cancellationLevel)
        assertTrue(card.lowLatencyOn)
        assertTrue(card.ringingLeft)
        assertEquals("demo", card.message)
    }

    @Test
    fun `default snapshot is disconnected with unknown batteries`() {
        val card = BudsSessionState().toCardUi()
        assertEquals(BudsConnection.DISCONNECTED, card.connection)
        assertNull(card.left.percent)
        assertNull(card.right.percent)
        assertNull(card.case.percent)
        assertFalse(card.controlledByOther)
    }
}
