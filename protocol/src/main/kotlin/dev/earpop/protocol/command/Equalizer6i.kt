package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet

data class EqPreset(
    val id: Int,
    val name: String,
    val gains: List<Int>,
)

data class EqualizerState(
    val supported: Boolean,
    val selectedId: Int,
    val builtInIds: List<Int>,
    val bandCount: Int,
    val selectedName: String?,
    val selectedGains: List<Int>?,
    val customPresets: List<EqPreset>,
) {
    val selectedCustom: EqPreset?
        get() = customPresets.firstOrNull { it.id == selectedId }
}

/**
 * FreeBuds 6i equalizer (2B/4A read, 2B/49 write).
 *
 * Built-in presets: 1 default, 2 bass boost, 3 treble boost, 9 clear voice.
 * Custom presets use three slots 0x64..0x66, each with ten signed gains in -60..60 and a
 * UTF-8 name. The custom write operation is 0x01 for 6i (0x00 on FreeBuds 7i).
 */
object Equalizer6i {
    val READ = CommandId(0x2B, 0x4A)
    val WRITE = CommandId(0x2B, 0x49)
    const val BAND_COUNT = 10
    val GAIN_RANGE = -60..60
    const val CUSTOM_RECORD_SIZE = 36
    const val NAME_FIELD_SIZE = 24
    const val MAX_WRITE_NAME_BYTES = 24
    const val OP_SAVE = 0x01
    val BUILT_IN_IDS = listOf(0x01, 0x02, 0x03, 0x09)
    val CUSTOM_SLOTS = listOf(0x64, 0x65, 0x66)

    fun stateRequest(): Packet = Packet.read(READ, 2)

    fun builtInPresetRequest(presetId: Int): Packet {
        require(presetId in BUILT_IN_IDS) { "not a 6i built-in preset id: $presetId" }
        return Packet(WRITE, listOf(Tlv.of(1, presetId)))
    }

    fun customPresetRequest(
        slot: Int,
        name: String,
        gains: List<Int>,
        operation: Int = OP_SAVE,
    ): Packet {
        require(slot in CUSTOM_SLOTS) { "slot out of range: $slot" }
        require(operation in 0..255) { "operation out of range: $operation" }
        require(gains.size == BAND_COUNT) { "expected $BAND_COUNT gains, got ${gains.size}" }
        require(gains.all { it in GAIN_RANGE }) { "gain out of range: $gains" }
        val nameBytes = name.trim().toByteArray(Charsets.UTF_8)
        require(nameBytes.isNotEmpty() && nameBytes.size <= MAX_WRITE_NAME_BYTES) {
            "name must be 1..$MAX_WRITE_NAME_BYTES UTF-8 bytes"
        }
        val tlv2 = ByteArray(1) { BAND_COUNT.toByte() }
        val tlv3 = ByteArray(gains.size) { gains[it].toByte() }
        val tlvs =
            listOf(
                Tlv.of(1, slot),
                Tlv(2, tlv2),
                Tlv.of(5, operation),
                Tlv(3, tlv3),
                Tlv(4, nameBytes),
            )
        return Packet(WRITE, tlvs)
    }

    fun parseState(packet: Packet): EqualizerState? {
        if (packet.id != READ) return null
        val supported = packet.tlv(1)?.singleByte() == 1
        if (!supported) return null
        val selectedId = packet.tlv(2)?.singleByte() ?: return null
        val custom = parseCustomPresets(packet.tlv(8)) ?: return null
        val bandCount =
            packet.tlv(5)?.singleByte()?.takeIf { it == BAND_COUNT }
                ?: packet.tlv(6)?.size?.takeIf { it == BAND_COUNT }
                ?: BAND_COUNT
        val selectedCustom = custom.firstOrNull { it.id == selectedId }
        val curve = packet.tlv(6)?.takeIf { it.size == bandCount }?.map { it.toInt() }
        val selectedName = selectedCustom?.name ?: packet.tlv(7)?.decodePaddedUtf8()
        return EqualizerState(
            supported = true,
            selectedId = selectedId,
            builtInIds = packet.tlv(3)?.map { it.toInt() and 0xFF }.orEmpty(),
            bandCount = bandCount,
            selectedName = selectedName,
            selectedGains = selectedCustom?.gains ?: curve,
            customPresets = custom,
        )
    }

    private fun parseCustomPresets(bytes: ByteArray?): List<EqPreset>? {
        if (bytes == null || bytes.isEmpty()) return emptyList()
        if (bytes.size % CUSTOM_RECORD_SIZE != 0) return null
        val out = ArrayList<EqPreset>()
        var offset = 0
        while (offset < bytes.size) {
            val record = bytes.copyOfRange(offset, offset + CUSTOM_RECORD_SIZE)
            val id = record[0].toInt() and 0xFF
            val bands = record[1].toInt() and 0xFF
            if (id !in CUSTOM_SLOTS || bands != BAND_COUNT) return null
            val gains = record.copyOfRange(2, 2 + BAND_COUNT).map { it.toInt() }
            if (gains.any { it !in GAIN_RANGE }) return null
            val name = record.copyOfRange(12, CUSTOM_RECORD_SIZE).decodePaddedUtf8()
            out += EqPreset(id = id, name = name, gains = gains)
            offset += CUSTOM_RECORD_SIZE
        }
        return out
    }

    private fun ByteArray.singleByte(): Int? = singleOrNull()?.let { it.toInt() and 0xFF }

    private fun ByteArray.decodePaddedUtf8(): String {
        val end = indexOfLast { it.toInt() != 0 } + 1
        if (end <= 0) return ""
        return String(this, 0, end, Charsets.UTF_8)
    }
}
