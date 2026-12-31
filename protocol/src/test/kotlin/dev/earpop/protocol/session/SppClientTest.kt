package dev.earpop.protocol.session

import dev.earpop.protocol.command.BatterySlot
import dev.earpop.protocol.command.BatteryState
import dev.earpop.protocol.command.NoiseLevel
import dev.earpop.protocol.command.NoiseMode
import dev.earpop.protocol.command.NoiseState
import dev.earpop.protocol.device.CommandResult
import dev.earpop.protocol.device.FreeBuds6iClient
import dev.earpop.protocol.frame.LinkFrame
import dev.earpop.protocol.frame.Tlv
import dev.earpop.protocol.hex
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet
import dev.earpop.protocol.toHex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class SppClientTest {
    private val batteryQuery = "5A0009000108010002000300FBB9"
    private val batteryReply = hex("5A001B000108010164020364646403030000000402140A0502010106010A5607")
    private val noiseQuery = "5A0005002B2A0100427E"

    @Test
    fun `read battery over chunked reply with junk prefix`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            val garbage = hex("00112233")
            fake.onWrite = { request ->
                assertEquals(batteryQuery, request.toHex())
                val stream = garbage + batteryReply
                fake.reply(stream.copyOfRange(0, 12), stream.copyOfRange(12, 23), stream.copyOfRange(23, stream.size))
            }
            val spp = SppClient(fake, requestTimeoutMillis = 2000, maxAttempts = 1)
            spp.connect()
            val result = FreeBuds6iClient(spp).readBattery()
            assertTrue(result is CommandResult.Ok)
            val state = (result as CommandResult.Ok).value
            assertEquals(BatteryState(BatterySlot(100, false), BatterySlot(100, false), BatterySlot(100, false)), state)
            spp.close()
        }

    @Test
    fun `read noise state pairs by command id`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            fake.onWrite = { request ->
                assertEquals(noiseQuery, request.toHex())
                fake.reply(hex("5A0007002B2A010203015043"))
            }
            val spp = SppClient(fake, requestTimeoutMillis = 2000, maxAttempts = 1)
            spp.connect()
            val result = FreeBuds6iClient(spp).readNoiseState()
            assertTrue(result is CommandResult.Ok)
            val state = (result as CommandResult.Ok).value
            assertEquals(NoiseState(NoiseMode.CANCELLATION, 3), state)
            assertEquals(NoiseLevel.ADAPTIVE, state.cancellationLevel)
            spp.close()
        }

    @Test
    fun `times out to NoReply`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            val spp = SppClient(fake, requestTimeoutMillis = 120, maxAttempts = 1)
            spp.connect()
            val result = FreeBuds6iClient(spp).readBattery()
            assertEquals(CommandResult.NoReply, result)
            spp.close()
        }

    @Test
    fun `retries and succeeds on second attempt`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            fake.onWrite = { request ->
                assertEquals(batteryQuery, request.toHex())
                if (fake.requests.size == 2) {
                    fake.reply(batteryReply)
                }
            }
            val spp = SppClient(fake, requestTimeoutMillis = 150, maxAttempts = 2)
            spp.connect()
            val result = FreeBuds6iClient(spp).readBattery()
            assertTrue(result is CommandResult.Ok)
            assertEquals(2, fake.requests.size)
            spp.close()
        }

    @Test
    fun `emits unsolicited packet and still reports NoReply`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            fake.onWrite = { fake.reply(hex("5A0007002B2A010203015043")) }
            val spp = SppClient(fake, requestTimeoutMillis = 150, maxAttempts = 1)
            spp.connect()
            val unsolicited = CompletableDeferred<Packet>()
            val collector =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    unsolicited.complete(spp.unsolicitedPackets.first())
                }
            val result = FreeBuds6iClient(spp).readBattery()
            assertEquals(CommandResult.NoReply, result)
            val packet = withTimeout(1000) { unsolicited.await() }
            assertEquals(CommandId(0x2B, 0x2A), packet.id)
            collector.cancel()
            spp.close()
        }

    @Test
    fun `non success status maps to Rejected`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            fake.onWrite = {
                fake.reply(
                    LinkFrame.encode(
                        0x01,
                        0x08,
                        listOf(Tlv.of(0x7F, 0x00, 0x01, 0x86, 0xA3)),
                    ),
                )
            }
            val spp = SppClient(fake, requestTimeoutMillis = 1000, maxAttempts = 1)
            spp.connect()
            val result = FreeBuds6iClient(spp).readBattery()
            assertTrue(result is CommandResult.Rejected)
            assertEquals(100003L, (result as CommandResult.Rejected).status)
            spp.close()
        }

    @Test
    fun `missing battery tlv maps to Malformed`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            fake.onWrite = {
                fake.reply(LinkFrame.encode(0x01, 0x08, listOf(Tlv.of(3, 0, 0, 0))))
            }
            val spp = SppClient(fake, requestTimeoutMillis = 1000, maxAttempts = 1)
            spp.connect()
            val result = FreeBuds6iClient(spp).readBattery()
            assertEquals(CommandResult.Malformed, result)
            spp.close()
        }

    @Test
    fun `write frames used by client remain the captured queries`() =
        runBlocking {
            val fake = FakeEarbudsTransport()
            fake.onWrite = { fake.reply(batteryReply) }
            val spp = SppClient(fake, requestTimeoutMillis = 1000, maxAttempts = 1)
            spp.connect()
            FreeBuds6iClient(spp).readBattery()
            assertEquals(batteryQuery, fake.requests.single().toHex())
            spp.close()
        }

    private class FakeEarbudsTransport : RfcommTransport {
        private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        val requests: MutableList<ByteArray> = Collections.synchronizedList(ArrayList())
        var onWrite: (ByteArray) -> Unit = {}

        override suspend fun open() = Unit

        override suspend fun read(buffer: ByteArray): Int {
            val chunk = incoming.receiveCatching().getOrNull() ?: return -1
            require(chunk.size <= buffer.size) { "fake chunk larger than buffer" }
            chunk.copyInto(buffer, 0, 0, chunk.size)
            return chunk.size
        }

        override suspend fun write(data: ByteArray) {
            requests += data.copyOf()
            onWrite(data)
        }

        override suspend fun close() {
            incoming.close()
        }

        fun reply(vararg chunks: ByteArray) {
            for (chunk in chunks) {
                incoming.trySend(chunk)
            }
        }
    }
}
