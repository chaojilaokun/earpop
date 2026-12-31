package dev.earpop.app.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import dev.earpop.app.diagnostics.DiagnosticsLog
import dev.earpop.protocol.beacon.Beacon
import dev.earpop.protocol.beacon.FdeeBeacon
import java.util.UUID

/**
 * Experimental filtered BLE scan for the 0xFDEE case beacon (default off). Registered only while
 * the user enables the experimental switch; 6i beacon content is not verified by capture, so
 * callers must treat any result as a hint and keep the ACL_CONNECTED path as the main trigger.
 */
class BeaconScanner(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val serviceUuid = UUID.fromString(FdeeBeacon.SERVICE_UUID)
    private var scanner: BluetoothLeScanner? = null
    private var active = false

    var onBeacon: (Beacon, BluetoothDevice, Int) -> Unit = { _, _, _ -> }

    private val callback =
        object : ScanCallback() {
            override fun onScanResult(
                callbackType: Int,
                result: ScanResult,
            ) {
                if (callbackType == ScanSettings.CALLBACK_TYPE_MATCH_LOST) return
                val data = result.scanRecord?.getServiceData(ParcelUuid(serviceUuid)) ?: return
                val beacon = FdeeBeacon.parse(data) ?: return
                onBeacon(beacon, result.device, result.rssi)
            }

            override fun onScanFailed(errorCode: Int) {
                active = false
                DiagnosticsLog.log("ble scan failed code=$errorCode")
            }
        }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (active) return true
        val manager = appContext.getSystemService(BluetoothManager::class.java) ?: return false
        val adapter = manager.adapter ?: return false
        val leScanner = adapter.bluetoothLeScanner ?: return false
        val filter =
            ScanFilter
                .Builder()
                .setServiceData(ParcelUuid(serviceUuid), byteArrayOf(), byteArrayOf())
                .build()
        val settings =
            ScanSettings
                .Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .build()
        return try {
            leScanner.startScan(listOf(filter), settings, callback)
            scanner = leScanner
            active = true
            DiagnosticsLog.log("ble scan started")
            true
        } catch (_: SecurityException) {
            DiagnosticsLog.log("ble scan not started: no scan permission")
            false
        } catch (_: IllegalStateException) {
            DiagnosticsLog.log("ble scan not started: bluetooth off")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!active) return
        active = false
        val leScanner = scanner
        scanner = null
        if (leScanner != null) {
            runCatching { leScanner.stopScan(callback) }
        }
        DiagnosticsLog.log("ble scan stopped")
    }
}
