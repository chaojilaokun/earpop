package dev.earpop.protocol.session

import dev.earpop.protocol.frame.FrameReassembler
import dev.earpop.protocol.frame.MalformedFrameException
import dev.earpop.protocol.frame.RxEvent
import dev.earpop.protocol.packet.CommandId
import dev.earpop.protocol.packet.Packet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

sealed interface RequestResult {
    class Ok(
        val packet: Packet,
    ) : RequestResult

    data object NoReply : RequestResult
}

/**
 * Single-flight request/response engine over an [RfcommTransport].
 *
 * - Writes are serialised by a mutex; at most one request is in flight.
 * - Replies are paired by (service, command), not by arrival order.
 * - Every incoming byte goes through [FrameReassembler] (length + CRC16/XMODEM verification).
 * - Packets that do not match the in-flight request are emitted on [unsolicitedPackets].
 * - A request is retried [maxAttempts] times, each attempt waiting [requestTimeoutMillis].
 */
class SppClient(
    private val transport: RfcommTransport,
    private val requestTimeoutMillis: Long = 3000,
    private val maxAttempts: Int = 2,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val requestMutex = Mutex()
    private val reassembler = FrameReassembler()
    private val pending = AtomicReference<Pending?>(null)
    private var readJob: Job? = null
    private var closed = false

    private val _unsolicitedPackets =
        MutableSharedFlow<Packet>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val unsolicitedPackets: SharedFlow<Packet> = _unsolicitedPackets

    suspend fun connect() {
        check(!closed) { "client is closed" }
        check(readJob == null) { "already connected" }
        transport.open()
        readJob = scope.launch { readLoop() }
    }

    suspend fun request(
        packet: Packet,
        timeoutMillis: Long = requestTimeoutMillis,
        attempts: Int = maxAttempts,
    ): RequestResult =
        requestMutex.withLock {
            check(readJob != null) { "connect() must be called before request()" }
            val frame = packet.toFrame()
            val tries = attempts.coerceAtLeast(1)
            repeat(tries) {
                val deferred = CompletableDeferred<Packet>()
                val entry = Pending(packet.id, single = deferred)
                pending.set(entry)
                try {
                    transport.write(frame)
                    val response = withTimeoutOrNull(timeoutMillis) { deferred.await() }
                    if (response != null) {
                        pending.compareAndSet(entry, null)
                        return@withLock RequestResult.Ok(response)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Transport failure: fall through to the next attempt or NoReply.
                } finally {
                    pending.compareAndSet(entry, null)
                }
            }
            RequestResult.NoReply
        }

    suspend fun close() {
        closed = true
        readJob?.cancel()
        readJob = null
        runCatching { transport.close() }
        pending.getAndSet(null)?.cancel()
        scope.cancel()
    }

    /** Sends a packet without waiting for a reply (serialised with [request]). */
    suspend fun send(packet: Packet) {
        requestMutex.withLock {
            check(readJob != null) { "connect() must be called before send()" }
            transport.write(packet.toFrame())
        }
    }

    /**
     * Sends a request and collects every reply that carries the same (service, command) until
     * [stopWhen] returns true or no more replies arrive for [quietMillis] (bounded by
     * [timeoutMillis] total). The first reply may take up to the full timeout. Returns an empty
     * list when nothing arrives.
     */
    suspend fun collect(
        packet: Packet,
        timeoutMillis: Long = requestTimeoutMillis,
        quietMillis: Long = 150,
        stopWhen: (List<Packet>) -> Boolean = { false },
    ): List<Packet> =
        requestMutex.withLock {
            check(readJob != null) { "connect() must be called before collect()" }
            val collector = Channel<Packet>(Channel.UNLIMITED)
            val entry = Pending(packet.id, collector = collector)
            pending.set(entry)
            val received = ArrayList<Packet>()
            try {
                transport.write(packet.toFrame())
                val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
                val first = withTimeoutOrNull(timeoutMillis) { collector.receive() }
                if (first != null) {
                    received += first
                    while (!stopWhen(received)) {
                        val remainingMillis = (deadline - System.nanoTime()) / 1_000_000L
                        if (remainingMillis <= 0) break
                        val next =
                            withTimeoutOrNull(minOf(quietMillis, remainingMillis)) {
                                collector.receive()
                            } ?: break
                        received += next
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Link closed or transport failure: return what was collected so far.
            } finally {
                pending.compareAndSet(entry, null)
                collector.close()
            }
            received
        }

    private suspend fun readLoop() {
        val buffer = ByteArray(4096)
        try {
            while (currentCoroutineContext().isActive) {
                val count = transport.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                val events = reassembler.feed(buffer.copyOf(count))
                for (event in events) {
                    if (event is RxEvent.Payload) {
                        dispatchPayload(event.bytes)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Link dropped; pending request falls through to its timeout/retry.
        } finally {
            pending.getAndSet(null)?.fail(LinkClosedException())
        }
    }

    private fun dispatchPayload(bytes: ByteArray) {
        val packet =
            try {
                Packet.parse(bytes)
            } catch (_: MalformedFrameException) {
                return
            }
        val entry = pending.get()
        if (entry != null && entry.commandId == packet.id) {
            if (!entry.offer(packet)) {
                _unsolicitedPackets.tryEmit(packet)
            }
        } else {
            _unsolicitedPackets.tryEmit(packet)
        }
    }

    private class Pending(
        val commandId: CommandId,
        val single: CompletableDeferred<Packet>? = null,
        val collector: Channel<Packet>? = null,
    ) {
        fun offer(packet: Packet): Boolean =
            when {
                single != null -> single.complete(packet)
                collector != null -> collector.trySend(packet).isSuccess
                else -> false
            }

        fun fail(cause: Throwable) {
            single?.completeExceptionally(cause)
            collector?.close(cause)
        }

        fun cancel() {
            single?.cancel()
            collector?.close()
        }
    }

    private class LinkClosedException : Exception("link closed")
}
