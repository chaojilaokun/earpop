package dev.earpop.protocol.device

import dev.earpop.protocol.command.DualConnect6i
import dev.earpop.protocol.command.EqPreset
import dev.earpop.protocol.command.Equalizer6i
import dev.earpop.protocol.command.EqualizerState
import dev.earpop.protocol.command.FindEarbuds6i
import dev.earpop.protocol.command.FindSide
import dev.earpop.protocol.command.Gestures6i
import dev.earpop.protocol.command.HostAction
import dev.earpop.protocol.command.HostRow
import dev.earpop.protocol.command.LongPressState
import dev.earpop.protocol.command.LowLatency6i
import dev.earpop.protocol.command.Multipoint6i
import dev.earpop.protocol.command.NoiseControl6i
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.command.TapKind
import dev.earpop.protocol.command.TapState
import dev.earpop.protocol.command.WearDetection6i
import dev.earpop.protocol.frame.LinkFrame
import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.session.RfcommTransport
import kotlinx.coroutines.channels.Channel
import java.util.Collections

/**
 * In-memory FreeBuds 6i responder for controller tests. It understands the 6i frames used by
 * [FreeBuds6iController] and keeps just enough state to verify write -> readback -> rollback.
 */
internal class Fake6iDevice : RfcommTransport {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    val requests: MutableList<Packet> = Collections.synchronizedList(ArrayList())

    var noise = NoiseState(NoiseMode.OFF, 0)
    var eq =
        EqualizerState(
            supported = true,
            selectedId = 0x01,
            builtInIds = listOf(0x01, 0x02, 0x03, 0x09),
            bandCount = 10,
            selectedName = null,
            selectedGains = null,
            customPresets = emptyList(),
        )
    var doubleTap = TapState(left = Gestures6i.PLAY_PAUSE, right = Gestures6i.PLAY_PAUSE)
    var tripleTap = TapState(left = Gestures6i.NEXT, right = Gestures6i.NEXT)
    var longPress = LongPressState(left = Gestures6i.NOISE_CYCLE, right = Gestures6i.NOISE_CYCLE, inCall = Gestures6i.NONE)
    var wear = false
    var dualConnect = false
    val ringing = mutableMapOf(FindSide.LEFT to false, FindSide.RIGHT to false)
    val lowLatencyWrites = ArrayList<Boolean>()
    val hosts: MutableList<HostRow> =
        mutableListOf(
            HostRow(0, 2, "11:22:33:44:55:66", "Phone", 5, preferred = true, autoConnect = true),
            HostRow(1, 2, "11:22:33:44:55:77", "Laptop", 0, preferred = false, autoConnect = true),
        )

    /** Next write is rejected with Status 100003 and leaves state unchanged. */
    var rejectNextWriteOnce = false

    /** Next write gets no reply and leaves state unchanged. */
    var ignoreNextWriteOnce = false

    /** Next write is acknowledged but not applied (readback mismatch path). */
    var ackWithoutApplyOnce = false

    /** Next 2B/33 host action is ignored (verification mismatch path). */
    var ignoreNextHostActionOnce = false

    override suspend fun open() = Unit

    override suspend fun read(buffer: ByteArray): Int {
        val chunk = incoming.receiveCatching().getOrNull() ?: return -1
        require(chunk.size <= buffer.size) { "fake chunk larger than buffer" }
        chunk.copyInto(buffer, 0, 0, chunk.size)
        return chunk.size
    }

    override suspend fun write(data: ByteArray) {
        handle(data)
    }

    override suspend fun close() {
        incoming.close()
    }

    private fun handle(raw: ByteArray) {
        val packet = Packet.fromFrame(LinkFrame.decode(raw))
        requests += packet
        val id = packet.id
        if (id in WRITE_IDS) {
            if (rejectNextWriteOnce) {
                rejectNextWriteOnce = false
                reply(ackFor(id, rejected = true))
                return
            }
            if (ignoreNextWriteOnce) {
                ignoreNextWriteOnce = false
                return
            }
            if (ackWithoutApplyOnce) {
                ackWithoutApplyOnce = false
                reply(ackFor(id, rejected = false))
                return
            }
        }
        when (id) {
            CommandId(0x01, 0x08) -> reply(hex(BATTERY_REPLY))
            NoiseControl6i.READ -> reply(noiseReply())
            NoiseControl6i.WRITE -> {
                applyNoiseWrite(packet)
                reply(ackTlv2(id))
            }
            Equalizer6i.READ -> reply(LinkFrame.encode(0x2B, 0x4A, eqTlvs()))
            Equalizer6i.WRITE -> {
                applyEqWrite(packet)
                reply(ackStatus(id))
            }
            TapKind.DOUBLE.readId -> reply(LinkFrame.encode(0x01, 0x20, tapTlvs(doubleTap)))
            TapKind.DOUBLE.writeId -> {
                val tlv = packet.tlvs.single()
                val action = tlv.value[0].toInt() and 0xFF
                doubleTap =
                    if (tlv.type == 1) {
                        doubleTap.copy(left = action)
                    } else {
                        doubleTap.copy(right = action)
                    }
                reply(ackStatus(id))
            }
            TapKind.TRIPLE.readId -> reply(LinkFrame.encode(0x01, 0x26, tapTlvs(tripleTap)))
            TapKind.TRIPLE.writeId -> {
                val tlv = packet.tlvs.single()
                val action = tlv.value[0].toInt() and 0xFF
                tripleTap =
                    if (tlv.type == 1) {
                        tripleTap.copy(left = action)
                    } else {
                        tripleTap.copy(right = action)
                    }
                reply(ackStatus(id))
            }
            Gestures6i.LONG_PRESS_READ -> reply(LinkFrame.encode(0x2B, 0x17, longPressTlvs()))
            Gestures6i.LONG_PRESS_WRITE -> {
                val tlv = packet.tlvs.single()
                val action = tlv.value[0].toInt() and 0xFF
                longPress =
                    when (tlv.type) {
                        Gestures6i.LONG_PRESS_LEFT -> longPress.copy(left = action)
                        Gestures6i.LONG_PRESS_RIGHT -> longPress.copy(right = action)
                        else -> longPress.copy(inCall = action)
                    }
                reply(ackStatus(id))
            }
            WearDetection6i.READ -> reply(LinkFrame.encode(0x2B, 0x11, listOf(Tlv.of(1, if (wear) 1 else 0))))
            WearDetection6i.WRITE -> {
                wear = boolValue(packet)
                reply(ackTlv2(id))
            }
            DualConnect6i.READ -> reply(LinkFrame.encode(0x2B, 0x2F, listOf(Tlv.of(1, if (dualConnect) 1 else 0))))
            DualConnect6i.WRITE -> {
                dualConnect = boolValue(packet)
                reply(ackTlv2(id))
            }
            LowLatency6i.WRITE -> {
                lowLatencyWrites += boolValue(packet)
                reply(ackTlv2(id))
            }
            FindEarbuds6i.RING -> {
                val value = packet.tlv(1)!!
                val side = FindSide.entries.first { it.code == (value[0].toInt() and 0xFF) }
                ringing[side] = (value[1].toInt() and 0xFF) == 0
            }
            FindEarbuds6i.STATUS -> {
                val side = FindSide.entries.first { it.code == (packet.tlv(1)!![0].toInt() and 0xFF) }
                val on = ringing[side] ?: false
                reply(LinkFrame.encode(0x2B, 0x5E, listOf(Tlv.of(2, side.code, if (on) 0 else 1))))
            }
            Multipoint6i.ENUMERATE -> replyHosts()
            Multipoint6i.PREFERRED -> applyPreferredHost(packet)
            Multipoint6i.EXECUTE -> {
                if (ignoreNextHostActionOnce) {
                    ignoreNextHostActionOnce = false
                } else {
                    applyHostAction(packet)
                }
            }
            else -> Unit
        }
    }

    private fun replyHosts() {
        for (host in hosts.sortedBy { it.index }) {
            val tlvs = ArrayList<Tlv>()
            tlvs += Tlv.of(2, host.count)
            tlvs += Tlv.of(3, host.index)
            tlvs += Tlv(4, macWire(host.mac))
            tlvs += Tlv.of(5, host.connection)
            tlvs += Tlv.of(7, if (host.preferred) 1 else 0)
            host.autoConnect?.let { tlvs += Tlv.of(8, if (it) 1 else 0) }
            host.name?.let { tlvs += Tlv(9, it.toByteArray(Charsets.UTF_8)) }
            reply(LinkFrame.encode(0x2B, 0x31, tlvs))
        }
    }

    private fun applyPreferredHost(packet: Packet) {
        val mac = macText(packet.tlv(1)!!)
        hosts.replaceAll { it.copy(preferred = it.mac.equals(mac, ignoreCase = true)) }
    }

    private fun applyHostAction(packet: Packet) {
        val tlv = packet.tlvs.single()
        val mac = macText(tlv.value)
        val index = hosts.indexOfFirst { it.mac.equals(mac, ignoreCase = true) }
        if (index < 0) return
        val host = hosts[index]
        val updated =
            when (tlv.type) {
                HostAction.CONNECT.code -> host.copy(connection = if (host.connection > 0) host.connection else 5)
                HostAction.DISCONNECT.code -> host.copy(connection = 0)
                HostAction.ENABLE_AUTO_CONNECT.code -> host.copy(autoConnect = true)
                HostAction.DISABLE_AUTO_CONNECT.code -> host.copy(autoConnect = false)
                else -> host
            }
        hosts[index] = updated
    }

    private fun macWire(mac: String): ByteArray =
        mac
            .split(":")
            .map { it.toInt(16).toByte() }
            .reversed()
            .toByteArray()

    private fun macText(wire: ByteArray): String = wire.reversedArray().joinToString(":") { "%02X".format(it.toInt() and 0xFF) }

    private fun boolValue(packet: Packet): Boolean = (packet.tlv(1)!![0].toInt() and 0xFF) == 1

    private fun applyNoiseWrite(packet: Packet) {
        val value = packet.tlv(1)!!
        val mode = value[0].toInt() and 0xFF
        val sub = value[1].toInt() and 0xFF
        noise =
            when (mode) {
                NoiseMode.OFF.code -> NoiseState(NoiseMode.OFF, 0)
                NoiseMode.CANCELLATION.code -> NoiseState(NoiseMode.CANCELLATION, sub)
                NoiseMode.TRANSPARENCY.code -> NoiseState(NoiseMode.TRANSPARENCY, sub)
                else -> noise
            }
    }

    private fun noiseReply(): ByteArray =
        LinkFrame.encode(
            0x2B,
            0x2A,
            listOf(Tlv(1, byteArrayOf(noise.subMode.toByte(), noise.mode.code.toByte()))),
        )

    private fun applyEqWrite(packet: Packet) {
        val presetId = packet.tlv(1)!![0].toInt() and 0xFF
        val gainsTlv = packet.tlv(3)
        if (gainsTlv == null) {
            eq = eq.copy(selectedId = presetId)
            return
        }
        val gains = gainsTlv.map { it.toInt() }
        val name = String(packet.tlv(4)!!, Charsets.UTF_8).trimEnd('\u0000')
        val preset = EqPreset(id = presetId, name = name, gains = gains)
        val list = (eq.customPresets.filterNot { it.id == presetId } + preset).sortedBy { it.id }
        eq =
            eq.copy(
                selectedId = presetId,
                selectedName = name,
                selectedGains = gains,
                customPresets = list,
            )
    }

    private fun eqTlvs(): List<Tlv> {
        val tlvs = ArrayList<Tlv>()
        tlvs += Tlv.of(1, 1)
        tlvs += Tlv.of(2, eq.selectedId)
        tlvs += Tlv(3, ByteArray(eq.builtInIds.size) { eq.builtInIds[it].toByte() })
        tlvs += Tlv.of(5, eq.bandCount)
        eq.selectedGains?.takeIf { it.size == eq.bandCount }?.let { gains ->
            tlvs += Tlv(6, ByteArray(gains.size) { gains[it].toByte() })
        }
        eq.selectedName?.let { tlvs += Tlv(7, it.toByteArray(Charsets.UTF_8)) }
        if (eq.customPresets.isNotEmpty()) {
            val records = ByteArray(eq.customPresets.size * 36)
            eq.customPresets.forEachIndexed { index, preset ->
                val base = index * 36
                records[base] = preset.id.toByte()
                records[base + 1] = 10
                preset.gains.forEachIndexed { band, gain -> records[base + 2 + band] = gain.toByte() }
                val nameBytes = preset.name.toByteArray(Charsets.UTF_8)
                nameBytes.copyInto(records, base + 12, 0, minOf(24, nameBytes.size))
            }
            tlvs += Tlv(8, records)
        }
        return tlvs
    }

    private fun tapTlvs(state: TapState): List<Tlv> = listOf(Tlv.of(1, state.left), Tlv.of(2, state.right))

    private fun longPressTlvs(): List<Tlv> {
        val tlvs = ArrayList<Tlv>()
        longPress.left?.let { tlvs += Tlv.of(1, it) }
        longPress.right?.let { tlvs += Tlv.of(2, it) }
        longPress.inCall?.let { tlvs += Tlv.of(4, it) }
        return tlvs
    }

    private fun reply(frame: ByteArray) {
        incoming.trySend(frame)
    }

    private fun ackTlv2(id: CommandId): ByteArray = LinkFrame.encode(id.service, id.command, listOf(Tlv.of(2, 0)))

    private fun ackStatus(id: CommandId): ByteArray = LinkFrame.encode(id.service, id.command, listOf(Tlv.of(0x7F, 0x00, 0x01, 0x86, 0xA0)))

    private fun ackFor(
        id: CommandId,
        rejected: Boolean,
    ): ByteArray =
        if (rejected) {
            LinkFrame.encode(id.service, id.command, listOf(Tlv.of(0x7F, 0x00, 0x01, 0x86, 0xA3)))
        } else if (id == Equalizer6i.WRITE || id in STATUS_ACK_IDS) {
            ackStatus(id)
        } else {
            ackTlv2(id)
        }

    private companion object {
        val WRITE_IDS =
            setOf(
                NoiseControl6i.WRITE,
                Equalizer6i.WRITE,
                TapKind.DOUBLE.writeId,
                TapKind.TRIPLE.writeId,
                Gestures6i.LONG_PRESS_WRITE,
                WearDetection6i.WRITE,
                DualConnect6i.WRITE,
                LowLatency6i.WRITE,
            )
        val STATUS_ACK_IDS = setOf(TapKind.DOUBLE.writeId, TapKind.TRIPLE.writeId, Gestures6i.LONG_PRESS_WRITE)
        const val BATTERY_REPLY = "5A001B000108010164020364646403030000000402140A0502010106010A5607"
    }
}
