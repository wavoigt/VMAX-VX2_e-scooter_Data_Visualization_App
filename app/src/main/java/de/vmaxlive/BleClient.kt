package de.vmaxlive

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.UUID

/**
 * Sucht den Scooter, verbindet sich, abonniert alle Notify-/Indicate-Characteristics
 * und meldet Verbindungsaufbau (onReady) und -verlust (onLost).
 * Nach einem Verlust (Scooter ausgeschaltet) wird automatisch neu gesucht.
 * Berechtigungen (BLUETOOTH_SCAN/CONNECT) muessen vorher erteilt sein.
 */
@SuppressLint("MissingPermission")
class BleClient(
    private val ctx: Context,
    private val onLink: (Link) -> Unit,
    private val onReady: () -> Unit,
    private val onLost: () -> Unit,
    private val onData: (UUID, ByteArray) -> Unit,
    private val onLog: (String) -> Unit,
    private val onEvent: (String) -> Unit = {},
) {
    private val adapter: BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val handler = Handler(Looper.getMainLooper())
    private val cccd: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private var gatt: BluetoothGatt? = null
    private var scanning = false
    private var running = false
    private var ready = false
    private val pending = ArrayDeque<Pair<BluetoothGattDescriptor, ByteArray>>()

    /** Diagnose-Ereignisse der aktuellen Verbindung (Status der Abonnements, Schreibzugriffe) fuer die Rohdaten-Datei. */
    var diagLog: String = ""
        private set
    private var writeCount = 0

    private fun ev(text: String) {
        diagLog += "# $text\r\n"
        onEvent(text)
    }

    /** Liste aller Services/Characteristics der aktuellen Verbindung (fuer die Rohdaten-Datei). */
    var serviceDump: String = ""
        private set

    fun start() {
        running = true
        startScan()
    }

    /** Sofort neu suchen/verbinden (z. B. nach "Weiter"), falls gerade keine Verbindung besteht. */
    fun kick() {
        if (running && !ready && gatt == null) {
            handler.removeCallbacksAndMessages(null)
            stopScan()
            startScan()
        }
    }

    fun stop() {
        running = false
        stopScan()
        handler.removeCallbacksAndMessages(null)
        gatt?.let {
            try { it.disconnect() } catch (_: Exception) { }
            it.close()
        }
        gatt = null
        ready = false
    }

    // ---------- Scan ----------

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device
            val name = result.scanRecord?.deviceName ?: dev.name
            val match = dev.address.equals(AppConfig.deviceMac, ignoreCase = true) ||
                (AppConfig.deviceName.isNotBlank() && name == AppConfig.deviceName)
            if (match) {
                stopScan()
                connect(dev)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            onLog(ctx.getString(R.string.ble_scan_failed, errorCode))
            retryScan(3000)
        }
    }

    private fun retryScan(delayMs: Long) {
        if (running) handler.postDelayed({ startScan() }, delayMs)
    }

    private fun startScan() {
        if (!running || scanning) return
        val scanner = adapter?.bluetoothLeScanner
        if (adapter == null || !adapter.isEnabled || scanner == null) {
            onLog(ctx.getString(R.string.ble_off))
            onLink(Link.IDLE)
            retryScan(3000)
            return
        }
        // Mit Filtern laeuft der Scan auch bei ausgeschaltetem Bildschirm weiter.
        val filters = mutableListOf<ScanFilter>()
        if (AppConfig.deviceName.isNotBlank()) {
            filters += ScanFilter.Builder().setDeviceName(AppConfig.deviceName).build()
        }
        if (BluetoothAdapter.checkBluetoothAddress(AppConfig.deviceMac)) {
            filters += ScanFilter.Builder().setDeviceAddress(AppConfig.deviceMac).build()
        }
        if (filters.isEmpty()) {
            onLog(ctx.getString(R.string.ble_no_target))
            onLink(Link.IDLE)
            retryScan(3000)
            return
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanning = true
        onLink(Link.SCANNING)
        onLog("")
        scanner.startScan(filters, settings, scanCb)
    }

    private fun stopScan() {
        if (scanning) {
            try { adapter?.bluetoothLeScanner?.stopScan(scanCb) } catch (_: Exception) { }
            scanning = false
        }
    }

    // ---------- Verbindung ----------

    private var discoveryStarted = false

    private fun startDiscovery(g: BluetoothGatt) {
        if (discoveryStarted || gatt !== g) return
        discoveryStarted = true
        g.discoverServices()
    }

    private fun connect(dev: BluetoothDevice) {
        onLink(Link.CONNECTING)
        diagLog = ""
        writeCount = 0
        gatt = dev.connectGatt(ctx, false, gattCb, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                ev("Verbindungsstatus status=$status newState=$newState")
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    discoveryStarted = false
                    // Wie die Original-App: erst MTU 251 aushandeln, dann Services suchen (mit Zeitlimit als Rueckfall).
                    if (g.requestMtu(251)) handler.postDelayed({ startDiscovery(g) }, 2000) else startDiscovery(g)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val wasReady = ready
                    ready = false
                    pending.clear()
                    g.close()
                    if (gatt === g) gatt = null
                    if (wasReady) onLost()
                    retryScan(1000)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            handler.post {
                ev("MTU $mtu status=$status")
                startDiscovery(g)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    g.disconnect()
                    return@post
                }
                serviceDump = buildDump(g)
                ev("Services entdeckt status=$status")
                enableAllNotifications(g)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post {
                ev("Abonnement ${d.characteristic.uuid} status=$status")
                writeNext(g)
            }
        }

        // Android 13+
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val uuid = c.uuid
            handler.post { onData(uuid, value) }
        }

        // Android 12/12L
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) {
                val v = c.value?.copyOf() ?: return
                val uuid = c.uuid
                handler.post { onData(uuid, v) }
            }
        }
    }

    private fun buildDump(g: BluetoothGatt): String {
        val sb = StringBuilder()
        for (s in g.services) {
            sb.append("# Service ").append(s.uuid).append("\r\n")
            for (c in s.characteristics) {
                val p = c.properties
                val flags = buildList {
                    if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("READ")
                    if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("WRITE")
                    if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("WRITE_NR")
                    if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("NOTIFY")
                    if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("INDICATE")
                }
                sb.append("#   Characteristic ").append(c.uuid).append(" ").append(flags.joinToString("|")).append("\r\n")
            }
        }
        return sb.toString()
    }

    private fun enableAllNotifications(g: BluetoothGatt) {
        pending.clear()
        for (s in g.services) {
            for (c in s.characteristics) {
                val p = c.properties
                val notify = p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
                val indicate = p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0
                if (!notify && !indicate) continue
                g.setCharacteristicNotification(c, true)
                val d = c.getDescriptor(cccd) ?: continue
                val v = if (notify) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                pending.add(d to v)
            }
        }
        writeNext(g)
    }

    @Suppress("DEPRECATION")
    private fun writeNext(g: BluetoothGatt) {
        val next = pending.removeFirstOrNull()
        if (next == null) {
            if (!ready && gatt === g) {
                ready = true
                onLink(Link.CONNECTED)
                onReady()
            }
            return
        }
        val (d, v) = next
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, v)
        } else {
            d.value = v
            g.writeDescriptor(d)
        }
    }

    // ---------- Schreiben (fuer Anfragen/Handshake) ----------

    @Suppress("DEPRECATION")
    fun write(servicePrefix: String, characteristicPrefix: String, data: ByteArray) {
        val g = gatt ?: return
        val c = g.services
            .filter { it.uuid.toString().startsWith(servicePrefix, ignoreCase = true) }
            .flatMap { it.characteristics }
            .firstOrNull { it.uuid.toString().startsWith(characteristicPrefix, ignoreCase = true) } ?: return
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val result: String = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, data, type).toString()   // 0 = Erfolg
        } else {
            c.writeType = type
            c.value = data
            g.writeCharacteristic(c).toString()               // true = Erfolg
        }
        if (writeCount++ < 3) {
            ev("Schreiben ${c.uuid} ${data.joinToString(" ") { String.format("%02X", it) }} -> $result")
        }
    }
}
