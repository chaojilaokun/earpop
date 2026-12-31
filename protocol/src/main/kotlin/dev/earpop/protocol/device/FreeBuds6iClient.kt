package dev.earpop.protocol.device

import dev.earpop.protocol.command.Battery
import dev.earpop.protocol.command.BatteryState
import dev.earpop.protocol.command.NoiseControl6i
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.packet.HuaweiStatus
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.session.RequestResult
import dev.earpop.protocol.session.SppClient

sealed interface CommandResult<out T> {
    data class Ok<T>(
        val value: T,
    ) : CommandResult<T>

    data class Rejected(
        val status: Long?,
    ) : CommandResult<Nothing>

    data object NoReply : CommandResult<Nothing>

    data object Malformed : CommandResult<Nothing>
}

/**
 * Read-only FreeBuds 6i operations for P1: battery and noise-control state.
 */
class FreeBuds6iClient(
    private val spp: SppClient,
) {
    suspend fun readBattery(): CommandResult<BatteryState> =
        when (val result = spp.request(Battery.readRequest())) {
            is RequestResult.Ok -> checked(result.packet, Battery::parse6i)
            RequestResult.NoReply -> CommandResult.NoReply
        }

    suspend fun readNoiseState(): CommandResult<NoiseState> =
        when (val result = spp.request(NoiseControl6i.readRequest())) {
            is RequestResult.Ok -> checked(result.packet, NoiseControl6i::parseState)
            RequestResult.NoReply -> CommandResult.NoReply
        }

    private inline fun <T> checked(
        packet: Packet,
        parse: (Packet) -> T?,
    ): CommandResult<T> {
        val status = HuaweiStatus.parse(packet)
        if (status != null && status != HuaweiStatus.SUCCESS) {
            return CommandResult.Rejected(status)
        }
        val value = parse(packet) ?: return CommandResult.Malformed
        return CommandResult.Ok(value)
    }
}
