package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.frame.u8
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet

enum class NoiseMode(
    val code: Int,
) {
    OFF(0),
    CANCELLATION(1),
    TRANSPARENCY(2),
}

enum class NoiseLevel(
    val code: Int,
) {
    BALANCED(0),
    LIGHT(1),
    DEEP(2),
    ADAPTIVE(3),
}

enum class TransparencySubMode(
    val code: Int,
) {
    VOICE(1),
    STANDARD(2),
}

/**
 * State as reported by the earbuds: TLV 01 = [subMode, mode].
 * For CANCELLATION subMode is a [NoiseLevel] code, for TRANSPARENCY a [TransparencySubMode] code.
 */
data class NoiseState(
    val mode: NoiseMode,
    val subMode: Int,
) {
    val cancellationLevel: NoiseLevel?
        get() =
            if (mode == NoiseMode.CANCELLATION) {
                NoiseLevel.entries.firstOrNull { it.code == subMode }
            } else {
                null
            }

    val transparencySubMode: TransparencySubMode?
        get() =
            if (mode == NoiseMode.TRANSPARENCY) {
                TransparencySubMode.entries.firstOrNull { it.code == subMode }
            } else {
                null
            }
}

/**
 * FreeBuds 6i noise control. Read: 2B/2A, TLV 01 (empty) -> TLV 01 = [subMode, mode].
 * Write: 2B/04, TLV 01 = [mode, subMode]. The single-byte sub-mode 0xFF is only a transition
 * used when entering CANCELLATION/TRANSPARENCY from OFF.
 */
object NoiseControl6i {
    val READ = CommandId(0x2B, 0x2A)
    val WRITE = CommandId(0x2B, 0x04)
    const val TRANSITION_SUB_MODE = 0xFF

    fun readRequest(): Packet = Packet.read(READ, 1)

    fun parseState(packet: Packet): NoiseState? {
        if (packet.id != READ) return null
        val value = packet.tlv(1)?.takeIf { it.size == 2 } ?: return null
        val subMode = value[0].u8()
        val mode = NoiseMode.entries.firstOrNull { it.code == value[1].u8() } ?: return null
        return when (mode) {
            NoiseMode.OFF -> if (subMode == 0) NoiseState(mode, subMode) else null
            NoiseMode.CANCELLATION ->
                if (NoiseLevel.entries.any { it.code == subMode }) {
                    NoiseState(mode, subMode)
                } else {
                    null
                }
            NoiseMode.TRANSPARENCY ->
                if (TransparencySubMode.entries.any { it.code == subMode }) {
                    NoiseState(mode, subMode)
                } else {
                    null
                }
        }
    }

    fun offRequest(): Packet = writeRequest(NoiseMode.OFF.code, 0x00)

    fun cancellationRequest(level: NoiseLevel): Packet = writeRequest(NoiseMode.CANCELLATION.code, level.code)

    fun cancelEnterTransitionRequest(): Packet = writeRequest(NoiseMode.CANCELLATION.code, TRANSITION_SUB_MODE)

    fun transparencyRequest(subMode: TransparencySubMode): Packet = writeRequest(NoiseMode.TRANSPARENCY.code, subMode.code)

    fun transparencyEnterTransitionRequest(): Packet = writeRequest(NoiseMode.TRANSPARENCY.code, TRANSITION_SUB_MODE)

    private fun writeRequest(
        modeCode: Int,
        subMode: Int,
    ): Packet = Packet(WRITE, listOf(Tlv(1, byteArrayOf(modeCode.toByte(), subMode.toByte()))))
}
