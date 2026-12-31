package dev.earpop.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import dev.earpop.protocol.session.RfcommTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/**
 * Android RFCOMM transport. The socket is created with the standard SPP UUID, so the platform
 * performs the SDP lookup and resolves the RFCOMM channel; no channel number is hard-coded.
 */
class BluetoothRfcommTransport(
    private val device: BluetoothDevice,
    private val serviceUuid: UUID = SPP_UUID,
) : RfcommTransport {
    @Volatile
    private var socket: BluetoothSocket? = null

    @SuppressLint("MissingPermission")
    override suspend fun open() {
        withContext(Dispatchers.IO) {
            val s = device.createRfcommSocketToServiceRecord(serviceUuid)
            try {
                s.connect()
                socket = s
            } catch (e: SecurityException) {
                runCatching { s.close() }
                throw e
            } catch (e: IOException) {
                runCatching { s.close() }
                throw e
            }
        }
    }

    override suspend fun read(buffer: ByteArray): Int {
        return withContext(Dispatchers.IO) {
            val s = socket ?: return@withContext -1
            try {
                s.inputStream.read(buffer)
            } catch (_: IOException) {
                -1
            }
        }
    }

    override suspend fun write(data: ByteArray) {
        withContext(Dispatchers.IO) {
            val s = socket ?: throw IOException("RFCOMM transport is not open")
            s.outputStream.write(data)
            s.outputStream.flush()
        }
    }

    override suspend fun close() {
        withContext(Dispatchers.IO) {
            val s = socket
            socket = null
            runCatching { s?.close() }
        }
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
