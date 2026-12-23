package com.niyantra.app

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.util.UUID

/** Bluetooth link to the Chaabi box. Everything runs on the main thread. */
@SuppressLint("MissingPermission") // MainActivity asks for permission before calling this
class BoxLink(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun onLinkStatus(text: String, ready: Boolean)
        fun onBoxMessage(msg: String, address: String)
        fun onSignal(rssi: Int)
    }

    private val main = Handler(Looper.getMainLooper())
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var wanted = false
    private var onlyAddress: String? = null
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var channel: BluetoothGattCharacteristic? = null
    private var ready = false

    // Android allows one Bluetooth operation at a time, so they wait in line
    private val queue = ArrayDeque<() -> Boolean>()
    private var busy = false

    fun connect(address: String?) {
        // Android blocks apps that restart scanning too often, so keep a search that is already right
        if (wanted && address == onlyAddress) return
        close()
        wanted = true
        onlyAddress = address
        scan()
    }

    fun close() {
        wanted = false
        main.removeCallbacksAndMessages(null)
        stopScan()
        gatt?.disconnect()
        dropGatt()
    }

    fun send(msg: String) {
        if (ready) enqueue { write(msg) }
    }

    private fun scan() {
        if (!wanted) return
        val s = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (s == null) {
            listener.onLinkStatus("Turn on Bluetooth", false)
            main.postDelayed(::scan, 3000)
            return
        }
        listener.onLinkStatus("Searching for Chaabi Box", false)
        scanner = s
        s.startScan(
            listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()),
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
            scanCallback,
        )
        main.postDelayed(scanTimeout, 20_000)
    }

    private val scanTimeout = Runnable {
        stopScan()
        listener.onLinkStatus("Box not found. Is it powered on?", false)
        main.postDelayed(::scan, 10_000)
    }

    private fun stopScan() {
        main.removeCallbacks(scanTimeout)
        if (adapter?.isEnabled == true) scanner?.stopScan(scanCallback)
        scanner = null
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) {
            if (scanner == null || gatt != null) return
            if (onlyAddress != null && !result.device.address.equals(onlyAddress, ignoreCase = true)) return
            stopScan()
            listener.onLinkStatus("Connecting", false)
            gatt = result.device.connectGatt(
                context, false, gattCallback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, main,
            )
        }

        override fun onScanFailed(errorCode: Int) {
            stopScan()
            val tooOften = errorCode == SCAN_FAILED_SCANNING_TOO_FREQUENTLY
            listener.onLinkStatus(if (tooOften) "Searched too often, trying again in 30 s" else "Bluetooth scan failed ($errorCode)", false)
            main.postDelayed(::scan, if (tooOften) 31_000 else 10_000)
        }
    }

    private fun dropGatt() {
        main.removeCallbacks(readSignal)
        ready = false
        channel = null
        queue.clear()
        busy = false
        gatt?.close()
        gatt = null
    }

    private fun enqueue(op: () -> Boolean) { queue.addLast(op); next() }

    private fun next() {
        while (!busy) {
            val op = queue.removeFirstOrNull() ?: return
            busy = op()
        }
    }

    private fun done() { busy = false; next() }

    @Suppress("DEPRECATION")
    private fun write(msg: String): Boolean {
        val g = gatt ?: return false
        val c = channel ?: return false
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        if (Build.VERSION.SDK_INT >= 33) {
            return g.writeCharacteristic(c, msg.toByteArray(), type) == BluetoothStatusCodes.SUCCESS
        }
        c.writeType = type
        c.value = msg.toByteArray()
        return g.writeCharacteristic(c)
    }

    @Suppress("DEPRECATION")
    private fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        val d = c.getDescriptor(CCCD) ?: return false
        g.setCharacteristicNotification(c, true)
        val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= 33) return g.writeDescriptor(d, on) == BluetoothStatusCodes.SUCCESS
        d.value = on
        return g.writeDescriptor(d)
    }

    private val readSignal = object : Runnable {
        override fun run() {
            if (!ready) return
            enqueue { gatt?.readRemoteRssi() == true }
            main.postDelayed(this, 1000)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                // PAIR and RESP do not fit in the default 20 bytes
                if (!g.requestMtu(247)) g.disconnect()
            } else {
                dropGatt()
                listener.onLinkStatus("Disconnected", false)
                if (wanted) main.postDelayed(::scan, 2000)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g === gatt && channel == null) g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            val c = g.getService(SERVICE)?.getCharacteristic(CHANNEL)
            if (c == null) { g.disconnect(); return }
            channel = c
            enqueue { enableNotify(g, c) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) { g.disconnect(); return }
            ready = true
            done()
            listener.onLinkStatus("Connected", true)
            main.post(readSignal)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (g === gatt) done()
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (g !== gatt) return
            done()
            if (status == BluetoothGatt.GATT_SUCCESS) listener.onSignal(rssi)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (g === gatt) listener.onBoxMessage(String(value), g.device.address)
        }

        @Deprecated("Used by Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33 && g === gatt) listener.onBoxMessage(String(c.value), g.device.address)
        }
    }

    private companion object {
        val SERVICE: UUID = UUID.fromString("7a1c0001-4b2e-4d8a-9f10-6e3c2b1a0001")
        val CHANNEL: UUID = UUID.fromString("7a1c0002-4b2e-4d8a-9f10-6e3c2b1a0001")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
