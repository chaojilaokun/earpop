package dev.earpop.protocol.command

import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet

/** Gesture side codes: 01 left, 02 right. */
enum class EarSide(
    val code: Int,
) {
    LEFT(0x01),
    RIGHT(0x02),
}

enum class TapKind(
    val readId: CommandId,
    val writeId: CommandId,
) {
    DOUBLE(CommandId(0x01, 0x20), CommandId(0x01, 0x1F)),
    TRIPLE(CommandId(0x01, 0x26), CommandId(0x01, 0x25)),
}

data class TapState(
    val left: Int,
    val right: Int,
    val inCall: Int? = null,
)

data class LongPressState(
    val left: Int?,
    val right: Int?,
    val inCall: Int?,
)

/**
 * FreeBuds 6i gesture commands from captures:
 * - double tap: read 01/20, write 01/1F, write layout `<side> 01 <action>`
 * - triple tap: read 01/26, write 01/25, same layout
 * - long press: read 2B/17, write 2B/16, TLV type = 1 left / 2 right / 4 in-call, value = action
 *
 * 6i action codes: double tap {01 play/pause, 02 next}; triple tap {02 next, 07 previous, FF none};
 * long press sides {00 assistant (conflicting evidence), 0A noise cycle, FF none};
 * long press in-call {00 reject/answer, FF none}.
 */
object Gestures6i {
    const val PLAY_PAUSE = 0x01
    const val NEXT = 0x02
    const val PREVIOUS = 0x07
    const val NONE = 0xFF
    const val VOICE_ASSISTANT = 0x00
    const val NOISE_CYCLE = 0x0A

    val DOUBLE_TAP_ACTIONS = setOf(PLAY_PAUSE, NEXT)
    val TRIPLE_TAP_ACTIONS = setOf(NEXT, PREVIOUS, NONE)
    val LONG_PRESS_SIDE_ACTIONS = setOf(VOICE_ASSISTANT, NOISE_CYCLE, NONE)
    val LONG_PRESS_IN_CALL_ACTIONS = setOf(VOICE_ASSISTANT, NONE)

    val LONG_PRESS_READ = CommandId(0x2B, 0x17)
    val LONG_PRESS_WRITE = CommandId(0x2B, 0x16)
    const val LONG_PRESS_LEFT = 0x01
    const val LONG_PRESS_RIGHT = 0x02
    const val LONG_PRESS_IN_CALL = 0x04
    val LONG_PRESS_SLOTS = setOf(LONG_PRESS_LEFT, LONG_PRESS_RIGHT, LONG_PRESS_IN_CALL)

    fun tapReadRequest(kind: TapKind): Packet = Packet.read(kind.readId, 1, 2)

    fun tapWriteRequest(
        kind: TapKind,
        side: EarSide,
        action: Int,
    ): Packet {
        val allowed = if (kind == TapKind.DOUBLE) DOUBLE_TAP_ACTIONS else TRIPLE_TAP_ACTIONS
        require(action in allowed) { "action ${"%02X".format(action)} is not allowed for $kind on 6i" }
        return tapWriteRaw(kind, side, action)
    }

    /** Rollback helper: writes the previously reported action even if it is outside our 6i table. */
    fun tapWriteRaw(
        kind: TapKind,
        side: EarSide,
        action: Int,
    ): Packet = Packet(kind.writeId, listOf(Tlv(side.code, byteArrayOf(action.toByte()))))

    fun parseTap(
        packet: Packet,
        kind: TapKind,
    ): TapState? {
        if (packet.id != kind.readId) return null
        val left = packet.tlv(1)?.singleByte() ?: return null
        val right = packet.tlv(2)?.singleByte() ?: return null
        val inCall = packet.tlv(4)?.singleByte()
        return TapState(left = left, right = right, inCall = inCall)
    }

    fun longPressReadRequest(): Packet = Packet.read(LONG_PRESS_READ, 1, 2)

    fun longPressWriteRequest(
        slotType: Int,
        action: Int,
    ): Packet {
        require(slotType in LONG_PRESS_SLOTS) { "not a long-press slot: $slotType" }
        val allowed =
            if (slotType == LONG_PRESS_IN_CALL) {
                LONG_PRESS_IN_CALL_ACTIONS
            } else {
                LONG_PRESS_SIDE_ACTIONS
            }
        require(action in allowed) { "action ${"%02X".format(action)} is not allowed for slot $slotType" }
        return longPressWriteRaw(slotType, action)
    }

    fun longPressWriteRaw(
        slotType: Int,
        action: Int,
    ): Packet = Packet(LONG_PRESS_WRITE, listOf(Tlv(slotType, byteArrayOf(action.toByte()))))

    fun parseLongPress(packet: Packet): LongPressState? {
        if (packet.id != LONG_PRESS_READ) return null
        val left = packet.tlv(1)?.singleByte()
        val right = packet.tlv(2)?.singleByte()
        val inCall = packet.tlv(4)?.singleByte()
        if (left == null && right == null && inCall == null) return null
        return LongPressState(left = left, right = right, inCall = inCall)
    }

    private fun ByteArray.singleByte(): Int? = singleOrNull()?.let { it.toInt() and 0xFF }
}
