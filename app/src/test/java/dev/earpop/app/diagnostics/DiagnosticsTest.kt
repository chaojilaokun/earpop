package dev.earpop.app.diagnostics

import dev.earpop.app.session.BudsSessionState
import dev.earpop.app.ui.model.BatteryUi
import dev.earpop.app.ui.model.BudsConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {
    @Test
    fun `redact removes mac addresses and serial fields`() {
        val text = "peer 11:22:33:44:55:66 and 11-22-33-44-55-77; \"serial\":\"SN12345678\" \"serialNumber\":\"X\""
        val out = Diagnostics.redact(text)
        assertFalse(out.contains("11:22:33:44:55:66"))
        assertFalse(out.contains("11-22-33-44-55-77"))
        assertFalse(out.contains("SN12345678"))
        assertTrue(out.contains("\"serial\":\"<redacted>\""))
        assertTrue(out.contains("\"serialNumber\":\"<redacted>\""))
    }

    @Test
    fun `masked serial shows only the last four characters`() {
        assertEquals("未获取", maskSerial(null))
        assertEquals("未获取", maskSerial(""))
        assertEquals("••••5678", maskSerial("SN12345678"))
        assertEquals("••••", maskSerial("SN12"))
    }

    @Test
    fun `report contains battery and mode but no address alias or serial`() {
        DiagnosticsLog.clear()
        DiagnosticsLog.log("connected from 11:22:33:44:55:66")
        val session =
            BudsSessionState(
                name = "HUAWEI FreeBuds 6i",
                alias = "私有别名",
                connection = BudsConnection.CONNECTED,
                left = BatteryUi(86),
                right = BatteryUi(78),
                case = BatteryUi(64, charging = true),
                address = "11:22:33:44:55:66",
                serialNumber = "SN12345678",
            )
        val report = Diagnostics.buildReport(session, "0.1.0", 35, nowMillis = 1700000000000)
        assertTrue(report.contains("\"percent\": 86"))
        assertTrue(report.contains("\"charging\": true"))
        assertTrue(report.contains("\"connection\": \"CONNECTED\""))
        assertFalse(report.contains("11:22:33:44:55:66"))
        assertFalse(report.contains("SN12345678"))
        assertFalse(report.contains("私有别名"))
        assertTrue(report.contains("connected from <mac>"))
        assertTrue(report.contains("\"events\": ["))
    }
}
