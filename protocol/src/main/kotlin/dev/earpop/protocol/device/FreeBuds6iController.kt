package dev.earpop.protocol.device

import dev.earpop.protocol.command.DeviceInfo
import dev.earpop.protocol.command.DeviceInfo6i
import dev.earpop.protocol.command.DualConnect6i
import dev.earpop.protocol.command.EarSide
import dev.earpop.protocol.command.Equalizer6i
import dev.earpop.protocol.command.EqualizerState
import dev.earpop.protocol.command.FindEarbuds6i
import dev.earpop.protocol.command.FindSide
import dev.earpop.protocol.command.FindStatus
import dev.earpop.protocol.command.Gestures6i
import dev.earpop.protocol.command.HostAction
import dev.earpop.protocol.command.HostCollector
import dev.earpop.protocol.command.HostRow
import dev.earpop.protocol.command.LongPressState
import dev.earpop.protocol.command.LowLatency6i
import dev.earpop.protocol.command.Multipoint6i
import dev.earpop.protocol.command.NoiseControl6i
import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.command.TapKind
import dev.earpop.protocol.command.TapState
import dev.earpop.protocol.command.TransparencySubMode
import dev.earpop.protocol.command.WearDetection6i
import dev.earpop.protocol.packet.HuaweiStatus
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.session.RequestResult
import dev.earpop.protocol.session.SppClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * FreeBuds 6i control operations (P2).
 *
 * Every stateful write follows: write -> wait for the write reply (optional Status) -> read the
 * state back -> compare with the target. If the readback does not match, the previous state is
 * restored with a best-effort write and the failure is surfaced. Low latency is the only
 * write-only control: its result reflects the write acknowledgement, not a device state.
 */
class FreeBuds6iController(
    private val spp: SppClient,
) {
    private val reader = FreeBuds6iClient(spp)

    /** Last value whose low-latency write was acknowledged. Not a device-reported state. */
    var lowLatencyDesired: Boolean? = null
        private set

    suspend fun readBattery(): CommandResult<dev.earpop.protocol.command.BatteryState> = reader.readBattery()

    suspend fun readNoiseState(): CommandResult<NoiseState> = reader.readNoiseState()

    suspend fun readDeviceInfo(): CommandResult<DeviceInfo> = request(DeviceInfo6i.request(), DeviceInfo6i::parse)

    suspend fun readEqualizerState(): CommandResult<EqualizerState> = request(Equalizer6i.stateRequest(), Equalizer6i::parseState)

    suspend fun readTapState(kind: TapKind): CommandResult<TapState> =
        request(Gestures6i.tapReadRequest(kind)) { Gestures6i.parseTap(it, kind) }

    suspend fun readLongPressState(): CommandResult<LongPressState> = request(Gestures6i.longPressReadRequest(), Gestures6i::parseLongPress)

    suspend fun readWearDetection(): CommandResult<Boolean> = request(WearDetection6i.readRequest(), WearDetection6i::parse)

    suspend fun readDualConnect(): CommandResult<Boolean> = request(DualConnect6i.readRequest(), DualConnect6i::parse)

    suspend fun readFindStatus(side: FindSide): CommandResult<FindStatus> =
        request(FindEarbuds6i.statusRequest(side), FindEarbuds6i::parseStatus)

    // ---------------------------------------------------------------- noise control

    suspend fun setNoiseState(target: NoiseState): CommandResult<NoiseState> {
        if (!isValidNoiseTarget(target)) return CommandResult.Malformed
        val prevResult = readNoiseState()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        if (prev == target) return prevResult
        val writes = ArrayList<Packet>()
        when (target.mode) {
            NoiseMode.OFF -> writes += NoiseControl6i.offRequest()
            NoiseMode.CANCELLATION -> {
                if (prev.mode == NoiseMode.OFF) writes += NoiseControl6i.cancelEnterTransitionRequest()
                val level = NoiseLevel.entries.first { it.code == target.subMode }
                writes += NoiseControl6i.cancellationRequest(level)
            }
            NoiseMode.TRANSPARENCY -> {
                if (prev.mode == NoiseMode.OFF) writes += NoiseControl6i.transparencyEnterTransitionRequest()
                val sub = TransparencySubMode.entries.first { it.code == target.subMode }
                writes += NoiseControl6i.transparencyRequest(sub)
            }
        }
        return verifiedWrite(
            writes = writes,
            readBack = { readNoiseState() },
            matches = { it == target },
            rollback = { bestEffortWrite(noiseWriteFor(prev)) },
        )
    }

    // ---------------------------------------------------------------- equalizer

    suspend fun selectBuiltInPreset(presetId: Int): CommandResult<EqualizerState> {
        if (presetId !in Equalizer6i.BUILT_IN_IDS) return CommandResult.Malformed
        val prevResult = readEqualizerState()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        if (prev.selectedId == presetId) return prevResult
        return verifiedWrite(
            writes = listOf(Equalizer6i.builtInPresetRequest(presetId)),
            readBack = { readEqualizerState() },
            matches = { it.selectedId == presetId },
            rollback = { restoreEqualizerSelection(prev) },
        )
    }

    suspend fun selectCustomPreset(slot: Int): CommandResult<EqualizerState> {
        val prevResult = readEqualizerState()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        val preset = prev.customPresets.firstOrNull { it.id == slot } ?: return CommandResult.Malformed
        if (prev.selectedId == slot) return prevResult
        return verifiedWrite(
            writes = listOf(Equalizer6i.customPresetRequest(slot, preset.name, preset.gains)),
            readBack = { readEqualizerState() },
            matches = { it.selectedId == slot },
            rollback = { restoreEqualizerSelection(prev) },
        )
    }

    suspend fun saveCustomPreset(
        slot: Int,
        name: String,
        gains: List<Int>,
    ): CommandResult<EqualizerState> {
        val packet =
            try {
                Equalizer6i.customPresetRequest(slot, name, gains)
            } catch (_: IllegalArgumentException) {
                return CommandResult.Malformed
            }
        val cleanName = name.trim()
        val prevResult = readEqualizerState()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        return verifiedWrite(
            writes = listOf(packet),
            readBack = { readEqualizerState() },
            matches = { state ->
                state.selectedId == slot &&
                    state.customPresets.any {
                        it.id == slot && it.name == cleanName && it.gains == gains
                    }
            },
            rollback = {
                val old = prev.customPresets.firstOrNull { it.id == slot }
                if (old != null) {
                    bestEffortWrite(Equalizer6i.customPresetRequest(slot, old.name, old.gains))
                }
                restoreEqualizerSelection(prev)
            },
        )
    }

    /**
     * Applies the two OpenFreebuds "fake built-in" curves (classical symphony / Hi-Fi live):
     * reuse an existing custom preset with the same name and curve; otherwise overwrite a
     * same-named slot in place, else use the first free custom slot, and when all three custom
     * slots are occupied overwrite the oldest slot (the lowest custom slot id).
     */
    suspend fun applyCurvePreset(
        name: String,
        gains: List<Int>,
    ): CommandResult<EqualizerState> {
        val prevResult = readEqualizerState()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        val cleanName = name.trim()
        val existing = prev.customPresets.firstOrNull { it.name == cleanName && it.gains == gains }
        if (existing != null) return selectCustomPreset(existing.id)
        val sameName = prev.customPresets.firstOrNull { it.name == cleanName }
        val freeSlot = Equalizer6i.CUSTOM_SLOTS.firstOrNull { slot -> prev.customPresets.none { it.id == slot } }
        val targetSlot =
            sameName?.id
                ?: freeSlot
                ?: prev.customPresets.minByOrNull { it.id }?.id
                ?: return CommandResult.Malformed
        return saveCustomPreset(targetSlot, cleanName, gains)
    }

    // ---------------------------------------------------------------- gestures

    suspend fun writeTapAction(
        kind: TapKind,
        side: EarSide,
        action: Int,
    ): CommandResult<TapState> {
        val packet =
            try {
                Gestures6i.tapWriteRequest(kind, side, action)
            } catch (_: IllegalArgumentException) {
                return CommandResult.Malformed
            }
        val prevResult = readTapState(kind)
        val prev = prevResult.okValueOrNull() ?: return prevResult
        if (tapField(prev, side) == action) return prevResult
        return verifiedWrite(
            writes = listOf(packet),
            readBack = { readTapState(kind) },
            matches = { tapField(it, side) == action },
            rollback = { bestEffortWrite(Gestures6i.tapWriteRaw(kind, side, tapField(prev, side))) },
        )
    }

    suspend fun writeLongPressAction(
        slotType: Int,
        action: Int,
    ): CommandResult<LongPressState> {
        val packet =
            try {
                Gestures6i.longPressWriteRequest(slotType, action)
            } catch (_: IllegalArgumentException) {
                return CommandResult.Malformed
            }
        val prevResult = readLongPressState()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        val previousValue = longPressField(prev, slotType)
        if (previousValue == action) return prevResult
        return verifiedWrite(
            writes = listOf(packet),
            readBack = { readLongPressState() },
            matches = { longPressField(it, slotType) == action },
            rollback = {
                if (previousValue != null) {
                    bestEffortWrite(Gestures6i.longPressWriteRaw(slotType, previousValue))
                }
            },
        )
    }

    // ---------------------------------------------------------------- switches

    suspend fun setWearDetection(enabled: Boolean): CommandResult<Boolean> {
        val prevResult = readWearDetection()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        if (prev == enabled) return prevResult
        return verifiedWrite(
            writes = listOf(WearDetection6i.writeRequest(enabled)),
            readBack = { readWearDetection() },
            matches = { it == enabled },
            rollback = { bestEffortWrite(WearDetection6i.writeRequest(prev)) },
        )
    }

    suspend fun setDualConnect(enabled: Boolean): CommandResult<Boolean> {
        val prevResult = readDualConnect()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        if (prev == enabled) return prevResult
        return verifiedWrite(
            writes = listOf(DualConnect6i.writeRequest(enabled)),
            readBack = { readDualConnect() },
            matches = { it == enabled },
            rollback = { bestEffortWrite(DualConnect6i.writeRequest(prev)) },
        )
    }

    /** Write-only: there is no reliable low-latency status readback on 6i. */
    suspend fun setLowLatency(enabled: Boolean): CommandResult<Boolean> =
        when (val ack = writeAck(LowLatency6i.writeRequest(enabled))) {
            WriteAck.Accepted -> {
                lowLatencyDesired = enabled
                CommandResult.Ok(enabled)
            }
            is WriteAck.Rejected -> CommandResult.Rejected(ack.status)
            WriteAck.NoReply -> CommandResult.NoReply
        }

    // ---------------------------------------------------------------- find earbuds

    suspend fun setFindRinging(
        side: FindSide,
        ringing: Boolean,
    ): CommandResult<FindStatus> {
        val prevResult = readFindStatus(side)
        val prev = prevResult.okValueOrNull() ?: return prevResult
        if (prev.ringing == ringing) return prevResult
        try {
            spp.send(FindEarbuds6i.ringRequest(side, ringing))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return CommandResult.NoReply
        }
        var last: CommandResult<FindStatus> = CommandResult.NoReply
        repeat(3) {
            last = readFindStatus(side)
            val status = last.okValueOrNull()
            if (status != null && status.ringing == ringing) return last
            delay(120)
        }
        bestEffortWrite(FindEarbuds6i.ringRequest(side, prev.ringing))
        return if (last is CommandResult.Rejected) last else CommandResult.NoReply
    }

    // -------------------------------------------- dual-device host list (experimental on 6i)

    suspend fun listMultipointHosts(): CommandResult<List<HostRow>> {
        val packets =
            spp.collect(
                packet = Multipoint6i.enumerateRequest(),
                stopWhen = ::multipointHostsComplete,
            )
        if (packets.isEmpty()) return CommandResult.NoReply
        val collector = HostCollector()
        var complete: List<HostRow>? = null
        for (packet in packets) {
            val row = Multipoint6i.parseRow(packet) ?: continue
            val rows = collector.add(row)
            if (rows != null && complete == null) complete = rows
        }
        val rows = complete ?: collector.partial()
        if (rows.isEmpty()) return CommandResult.Malformed
        return CommandResult.Ok(rows)
    }

    suspend fun setPreferredHost(mac: String): CommandResult<List<HostRow>> {
        val packet =
            try {
                Multipoint6i.preferredRequest(mac)
            } catch (_: IllegalArgumentException) {
                return CommandResult.Malformed
            }
        val prevResult = listMultipointHosts()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        val target =
            prev.firstOrNull { it.mac.equals(mac, ignoreCase = true) } ?: return CommandResult.Malformed
        if (target.preferred) return prevResult
        val previousPreferred = prev.firstOrNull { it.preferred }?.mac
        if (fireAndForget(packet) != null) return CommandResult.NoReply
        val afterResult = listMultipointHosts()
        val after = afterResult.okValueOrNull()
        if (after != null && after.firstOrNull { it.mac.equals(mac, ignoreCase = true) }?.preferred == true) {
            return afterResult
        }
        if (previousPreferred != null) {
            bestEffortSend(Multipoint6i.preferredRequest(previousPreferred))
        }
        return if (afterResult is CommandResult.Rejected) afterResult else CommandResult.NoReply
    }

    suspend fun executeHostAction(
        action: HostAction,
        mac: String,
    ): CommandResult<List<HostRow>> {
        val packet =
            try {
                Multipoint6i.actionRequest(action, mac)
            } catch (_: IllegalArgumentException) {
                return CommandResult.Malformed
            }
        val prevResult = listMultipointHosts()
        val prev = prevResult.okValueOrNull() ?: return prevResult
        val target =
            prev.firstOrNull { it.mac.equals(mac, ignoreCase = true) } ?: return CommandResult.Malformed
        if (hostActionSatisfied(action, target)) return prevResult
        if (fireAndForget(packet) != null) return CommandResult.NoReply
        val afterResult = listMultipointHosts()
        val after = afterResult.okValueOrNull()
        val row = after?.firstOrNull { it.mac.equals(mac, ignoreCase = true) }
        if (row != null && hostActionSatisfied(action, row)) return afterResult
        bestEffortSend(Multipoint6i.actionRequest(rollbackHostAction(action), mac))
        return if (afterResult is CommandResult.Rejected) afterResult else CommandResult.NoReply
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun <T> request(
        packet: Packet,
        parse: (Packet) -> T?,
    ): CommandResult<T> =
        when (val result = spp.request(packet)) {
            is RequestResult.Ok -> checked(result.packet, parse)
            RequestResult.NoReply -> CommandResult.NoReply
        }

    private fun <T> checked(
        packet: Packet,
        parse: (Packet) -> T?,
    ): CommandResult<T> {
        val status = HuaweiStatus.parse(packet)
        if (status != null && status != HuaweiStatus.SUCCESS) return CommandResult.Rejected(status)
        val value = parse(packet) ?: return CommandResult.Malformed
        return CommandResult.Ok(value)
    }

    private suspend fun <T> verifiedWrite(
        writes: List<Packet>,
        readBack: suspend () -> CommandResult<T>,
        matches: (T) -> Boolean,
        rollback: suspend () -> Unit,
    ): CommandResult<T> {
        var ack: WriteAck = WriteAck.Accepted
        for (write in writes) {
            ack = writeAck(write)
            if (ack !is WriteAck.Accepted) break
        }
        val read = readBack()
        val value = read.okValueOrNull()
        if (value != null) {
            if (matches(value)) return read
            ignoreFailure { rollback() }
            return when (ack) {
                is WriteAck.Rejected -> CommandResult.Rejected(ack.status)
                WriteAck.NoReply -> CommandResult.NoReply
                WriteAck.Accepted -> CommandResult.Malformed
            }
        }
        return when (ack) {
            is WriteAck.Rejected -> CommandResult.Rejected(ack.status)
            WriteAck.NoReply -> CommandResult.NoReply
            WriteAck.Accepted -> read
        }
    }

    private suspend fun writeAck(write: Packet): WriteAck =
        when (val reply = spp.request(write)) {
            is RequestResult.Ok -> {
                val status = HuaweiStatus.parse(reply.packet)
                if (status != null && status != HuaweiStatus.SUCCESS) {
                    WriteAck.Rejected(status)
                } else {
                    WriteAck.Accepted
                }
            }
            RequestResult.NoReply -> WriteAck.NoReply
        }

    private suspend fun bestEffortWrite(packet: Packet) {
        try {
            spp.request(packet, timeoutMillis = 600, attempts = 1)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Rollback is best effort; the caller already reports the failed target write.
        }
    }

    /** Returns null when the packet was handed to the transport, NoReply when sending failed. */
    private suspend fun fireAndForget(packet: Packet): CommandResult.NoReply? =
        try {
            spp.send(packet)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CommandResult.NoReply
        }

    private suspend fun bestEffortSend(packet: Packet) {
        try {
            spp.send(packet)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Rollback is best effort.
        }
    }

    private fun multipointHostsComplete(packets: List<Packet>): Boolean {
        val collector = HostCollector()
        for (packet in packets) {
            val row = Multipoint6i.parseRow(packet) ?: continue
            if (collector.add(row) != null) return true
        }
        return false
    }

    private fun hostActionSatisfied(
        action: HostAction,
        row: HostRow,
    ): Boolean =
        when (action) {
            HostAction.CONNECT -> row.connected
            HostAction.DISCONNECT -> !row.connected
            HostAction.ENABLE_AUTO_CONNECT -> row.autoConnect == true
            HostAction.DISABLE_AUTO_CONNECT -> row.autoConnect == false
        }

    private fun rollbackHostAction(action: HostAction): HostAction =
        when (action) {
            HostAction.CONNECT -> HostAction.DISCONNECT
            HostAction.DISCONNECT -> HostAction.CONNECT
            HostAction.ENABLE_AUTO_CONNECT -> HostAction.DISABLE_AUTO_CONNECT
            HostAction.DISABLE_AUTO_CONNECT -> HostAction.ENABLE_AUTO_CONNECT
        }

    private suspend fun ignoreFailure(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Failure of the rollback does not change the failed-write result.
        }
    }

    private suspend fun restoreEqualizerSelection(prev: EqualizerState) {
        val packet =
            when {
                prev.selectedId in Equalizer6i.BUILT_IN_IDS ->
                    Equalizer6i.builtInPresetRequest(prev.selectedId)
                else ->
                    prev.selectedCustom?.let {
                        Equalizer6i.customPresetRequest(it.id, it.name, it.gains)
                    }
            }
        if (packet != null) bestEffortWrite(packet)
    }

    private fun isValidNoiseTarget(state: NoiseState): Boolean =
        when (state.mode) {
            NoiseMode.OFF -> state.subMode == 0
            NoiseMode.CANCELLATION -> NoiseLevel.entries.any { it.code == state.subMode }
            NoiseMode.TRANSPARENCY -> TransparencySubMode.entries.any { it.code == state.subMode }
        }

    private fun noiseWriteFor(state: NoiseState): Packet =
        when (state.mode) {
            NoiseMode.OFF -> NoiseControl6i.offRequest()
            NoiseMode.CANCELLATION ->
                NoiseControl6i.cancellationRequest(NoiseLevel.entries.first { it.code == state.subMode })
            NoiseMode.TRANSPARENCY ->
                NoiseControl6i.transparencyRequest(TransparencySubMode.entries.first { it.code == state.subMode })
        }

    private fun tapField(
        state: TapState,
        side: EarSide,
    ): Int = if (side == EarSide.LEFT) state.left else state.right

    private fun longPressField(
        state: LongPressState,
        slotType: Int,
    ): Int? =
        when (slotType) {
            Gestures6i.LONG_PRESS_LEFT -> state.left
            Gestures6i.LONG_PRESS_RIGHT -> state.right
            Gestures6i.LONG_PRESS_IN_CALL -> state.inCall
            else -> null
        }

    private sealed interface WriteAck {
        data object Accepted : WriteAck

        data class Rejected(
            val status: Long?,
        ) : WriteAck

        data object NoReply : WriteAck
    }
}

@Suppress("UNCHECKED_CAST")
private fun <T> CommandResult<T>.okValueOrNull(): T? = (this as? CommandResult.Ok<T>)?.value
