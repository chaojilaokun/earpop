package dev.earpop.protocol.session

/**
 * Byte-stream transport underneath [SppClient]. On Android the implementation wraps a
 * BluetoothSocket obtained with createRfcommSocketToServiceRecord(SPP_UUID), i.e. SDP
 * resolution is done by the platform and no RFCOMM channel is hard-coded.
 */
interface RfcommTransport {
    /** Opens the transport (SDP lookup + connect on Android). */
    suspend fun open()

    /** Reads up to buffer.size bytes, suspending until data is available; -1 on EOF. */
    suspend fun read(buffer: ByteArray): Int

    suspend fun write(data: ByteArray)

    suspend fun close()
}
