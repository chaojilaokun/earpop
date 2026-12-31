package dev.earpop.protocol.beacon

/** Battery byte from a 0xFDEE beacon: bit 7 = charging, bits 0-6 = percent. */
data class BeaconBattery(
    val percent: Int,
    val charging: Boolean,
) {
    companion object {
        fun decode(value: Int): BeaconBattery = BeaconBattery(percent = value and 0x7F, charging = value and 0x80 != 0)
    }
}

enum class BeaconFormat {
    /** TLV records, sent in pairing mode and on some events (business id 01 01 / 01 00). */
    CLOSE_RANGE,

    /** The everyday frame, sent also with the lid closed (business id 01 02). */
    COMPACT,
}

enum class LidState {
    CLOSED,
    OPEN,
    BUDS_OUT,
    TRANSITIONAL,
}

/**
 * Proximity beacon carried as BLE service data under UUID 0xFDEE (parsed from the librebuds
 * protocol description; not yet verified against a FreeBuds 6i capture).
 */
data class Beacon(
    val businessType: Int,
    val businessFlags: Int,
    val closeRangeEnabled: Boolean,
    val reconnectEnabled: Boolean,
    val modelId: String?,
    val subModelId: Int?,
    val total: BeaconBattery?,
    val left: BeaconBattery?,
    val right: BeaconBattery?,
    val case: BeaconBattery?,
    val referenceRssi: Int?,
    val advPower: Int?,
    val format: BeaconFormat,
    val flags: Int? = null,
    val lid: LidState? = null,
    val state: Int? = null,
    val tail: List<Int> = emptyList(),
) {
    /** Only true for a compact beacon sent with the lid open (flags 03FF). */
    val caseOpen: Boolean
        get() = lid == LidState.OPEN
}

object FdeeBeacon {
    const val SERVICE_UUID = "0000fdee-0000-1000-8000-00805f9b34fb"
    const val MODEL_ID_FREEBUDS_6I = "000153"

    private const val BUSINESS = 1
    private const val DEVICE_ID = 5
    private const val CUSTOM = 0xFF
    private const val COMPACT_BUSINESS = 0x02
    private const val COMPACT_HEAD_BITS = 0x1F
    private const val COMPACT_HEAD_LENGTH = 13
    private const val COMPACT_CASE = 0x20
    private const val COMPACT_LEFT = 0x40
    private const val COMPACT_RIGHT = 0x80
    private const val COMPACT_TAIL_1 = 0x100
    private const val COMPACT_TAIL_2 = 0x200
    private const val COMPACT_TAIL = COMPACT_TAIL_1 or COMPACT_TAIL_2

    private val VALUE_LENGTHS =
        mapOf(
            1 to 2,
            2 to 1,
            3 to 3,
            4 to 1,
            5 to 2,
            6 to 1,
            7 to 1,
            8 to 1,
            9 to 1,
            10 to 2,
            11 to 1,
            12 to 1,
            13 to 1,
            14 to 1,
            15 to 1,
            16 to 1,
            17 to 1,
            18 to 4,
        )

    /**
     * Decodes 0xFDEE service data. `01 02` selects the compact frame, everything else goes
     * through the close-range TLV walk (which requires the business record and returns null on
     * truncation or duplicate non-device-id records).
     */
    fun parse(serviceData: ByteArray): Beacon? {
        if (serviceData.size >= 2 && serviceData[0].u8() == 0x01 && serviceData[1].u8() == COMPACT_BUSINESS) {
            return parseCompact(serviceData)
        }
        return parseCloseRange(serviceData)
    }

    private fun parseCompact(data: ByteArray): Beacon? {
        if (data.size < COMPACT_HEAD_LENGTH) return null
        val flags = (data[2].u8() shl 8) or data[3].u8()
        if (flags and COMPACT_HEAD_BITS != COMPACT_HEAD_BITS) return null
        if (data[5].u8() != 0x00 || data[10].u8() != 0x03 || data[12].u8() != 0xAB) return null
        val optionalBits = listOf(COMPACT_CASE, COMPACT_LEFT, COMPACT_RIGHT, COMPACT_TAIL_1, COMPACT_TAIL_2)
        if (data.size < COMPACT_HEAD_LENGTH + optionalBits.count { flags and it != 0 }) return null
        var index = COMPACT_HEAD_LENGTH

        fun optional(bit: Int): Int? = if (flags and bit == 0) null else data[index++].u8()
        val case = optional(COMPACT_CASE)
        val left = optional(COMPACT_LEFT)
        val right = optional(COMPACT_RIGHT)
        val tail = listOfNotNull(optional(COMPACT_TAIL_1), optional(COMPACT_TAIL_2))
        val lid =
            when {
                flags and COMPACT_TAIL != 0 && flags and COMPACT_CASE != 0 -> LidState.OPEN
                flags and COMPACT_TAIL != 0 -> LidState.BUDS_OUT
                flags and (COMPACT_LEFT or COMPACT_RIGHT) != 0 -> LidState.TRANSITIONAL
                else -> LidState.CLOSED
            }
        return Beacon(
            businessType = COMPACT_BUSINESS,
            businessFlags = 0,
            closeRangeEnabled = false,
            reconnectEnabled = false,
            modelId = data.copyOfRange(6, 9).toHexUpper(),
            subModelId = data[9].u8(),
            total = null,
            left = left?.let(::compactBattery),
            right = right?.let(::compactBattery),
            case = case?.let(::compactBattery),
            referenceRssi = null,
            advPower = null,
            format = BeaconFormat.COMPACT,
            flags = flags,
            lid = lid,
            state = data[11].u8(),
            tail = tail,
        )
    }

    private fun compactBattery(value: Int): BeaconBattery? = BeaconBattery.decode(value).takeIf { value != 0 && it.percent <= 100 }

    private fun parseCloseRange(serviceData: ByteArray): Beacon? {
        val fields = LinkedHashMap<Int, ByteArray>()
        var index = 0
        while (index < serviceData.size) {
            val type = serviceData[index].u8()
            if (type == CUSTOM) break
            val length = VALUE_LENGTHS[type] ?: break
            val end = index + 1 + length
            if (end > serviceData.size) return null
            val value = serviceData.copyOfRange(index + 1, end)
            val previous = fields[type]
            fields[type] =
                when {
                    previous == null -> value
                    type == DEVICE_ID -> previous + value
                    else -> return null
                }
            index = end
        }
        val business = fields[BUSINESS] ?: return null
        val businessType = business[0].u8()
        val flags = business[1].u8()
        val closeRange = businessType == 1
        return Beacon(
            businessType = businessType,
            businessFlags = flags,
            closeRangeEnabled = closeRange && flags and 0x01 != 0,
            reconnectEnabled = closeRange && flags and 0x02 != 0,
            modelId = fields[3]?.toHexUpper(),
            subModelId = fields[4]?.singleOrNull()?.u8(),
            total = fields[11]?.battery(),
            left = fields[12]?.battery(),
            right = fields[13]?.battery(),
            case = fields[14]?.battery(),
            referenceRssi = fields[2]?.firstOrNull()?.toInt(),
            advPower = fields[17]?.firstOrNull()?.toInt(),
            format = BeaconFormat.CLOSE_RANGE,
        )
    }

    private fun ByteArray.battery(): BeaconBattery = BeaconBattery.decode(this[0].u8())

    private fun ByteArray.toHexUpper(): String = joinToString("") { "%02X".format(it.u8()) }

    private fun Byte.u8(): Int = toInt() and 0xFF
}
