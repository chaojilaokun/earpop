package dev.earpop.app.diagnostics

import dev.earpop.app.session.BudsSessionState
import dev.earpop.app.ui.model.BatteryUi

/**
 * Small in-memory ring of protocol events. Events must never contain serial numbers; MAC
 * addresses are redacted again on export as a second line of defence.
 */
object DiagnosticsLog {
    private const val MAX_LINES = 200
    private val lines = ArrayDeque<String>()
    private val lock = Any()

    fun log(event: String) {
        val line = "[${System.currentTimeMillis()}] $event"
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    fun clear() {
        synchronized(lock) { lines.clear() }
    }
}

object Diagnostics {
    private val MAC = Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}")
    private val SERIAL_FIELD = Regex("\"(serial|serialNumber)\"\\s*:\\s*\"[^\"]*\"")

    /** Redacts MAC addresses and any serial/serialNumber JSON field. */
    fun redact(text: String): String =
        SERIAL_FIELD.replace(MAC.replace(text, "<mac>")) { m ->
            "\"${m.groupValues[1]}\":\"<redacted>\""
        }

    /**
     * Builds a JSON diagnostics report. By design it contains no device address, no serial
     * number and no alias: battery levels, modes, EQ ids, switch states and recent events only.
     */
    fun buildReport(
        session: BudsSessionState,
        appVersion: String,
        sdkInt: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val events = DiagnosticsLog.snapshot().joinToString(",\n") { "    \"${escape(it)}\"" }
        val report =
            buildString {
                appendLine("{")
                appendLine("  \"generatedAt\": $nowMillis,")
                appendLine("  \"appVersion\": \"${escape(appVersion)}\",")
                appendLine("  \"sdkInt\": $sdkInt,")
                appendLine("  \"connection\": \"${session.connection.name}\",")
                appendLine(
                    "  \"battery\": { \"left\": ${battery(
                        session.left,
                    )}, \"right\": ${battery(session.right)}, \"case\": ${battery(session.case)} },",
                )
                appendLine("  \"noise\": { \"mode\": \"${session.noise.mode.name}\", \"subMode\": ${session.noise.subMode} },")
                appendLine(
                    "  \"equalizer\": { \"selectedId\": ${session.equalizer?.selectedId ?: -1}, \"customCount\": ${session.equalizer?.customPresets?.size ?: 0} },",
                )
                appendLine("  \"lowLatencyDesired\": ${session.lowLatencyOn},")
                appendLine("  \"wearDetection\": ${session.wearDetection ?: "null"},")
                appendLine("  \"dualConnect\": ${session.dualConnect ?: "null"},")
                appendLine("  \"hostCount\": ${session.hosts.size},")
                appendLine("  \"protocolProfile\": { \"id\": \"huawei_freebuds_6i\", \"modelId\": \"${session.modelId ?: "unknown"}\" },")
                appendLine("  \"events\": [")
                append(events)
                appendLine()
                appendLine("  ]")
                appendLine("}")
            }
        return redact(report)
    }

    private fun battery(ui: BatteryUi): String = "{ \"percent\": ${ui.percent ?: "null"}, \"charging\": ${ui.charging} }"

    private fun escape(text: String): String =
        text
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
}

/** Local-only display helper: never shows more than the last four characters of a serial. */
fun maskSerial(serial: String?): String {
    if (serial.isNullOrBlank()) return "未获取"
    val visible = if (serial.length > 4) serial.takeLast(4) else ""
    return "••••$visible"
}
