package cavesurvey.app.instrument

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import cavesurvey.core.instrument.GattCallback
import cavesurvey.core.instrument.GattLink
import cavesurvey.core.instrument.bleUuid
import java.util.UUID

/**
 * The Android Bluetooth Low Energy link, shared by every BLE instrument. Android's Bluetooth
 * stack takes one operation at a time and loses any sent while another is running, so
 * subscriptions and writes wait in a queue and each has a time limit. Everything runs on one
 * thread of its own; Android's callbacks are moved onto it.
 *
 * Permissions are checked by [InstrumentController] before a link is made.
 */
@SuppressLint("MissingPermission")
class AndroidBleLink(private val context: Context, private val device: BluetoothDevice) : GattLink {

    private sealed class Op {
        data class Subscribe(val service: UUID, val chr: UUID) : Op()
        class Write(val service: UUID, val chr: UUID, val value: ByteArray) : Op()
        data class Mtu(val bytes: Int) : Op()
    }

    private val thread = HandlerThread("ble-link").apply { start() }
    private val h = Handler(thread.looper)
    private var gatt: BluetoothGatt? = null
    private var callback: GattCallback? = null
    private val queue = ArrayDeque<Op>()
    private var busy: Op? = null
    private var timer: Runnable? = null
    /** Bumped on every open and close, so Android callbacks for an older link are ignored. */
    private var generation = 0
    /**
     * Writes without response on Android 12 and older that were moved on from before their
     * callback arrived. Android still calls back for each, in order, so those callbacks are
     * skipped rather than taken as the end of a later request.
     */
    private var lateWriteCallbacks = 0
    /** Times a write was refused because Android was still busy, for the request now running. */
    private var busyRetries = 0

    override fun open(callback: GattCallback, waitForDevice: Boolean) {
        h.post {
            closeGatt()
            val gen = ++generation
            this.callback = callback
            // A waiting open (Android's auto connect) has no time limit here: the driver ends it.
            if (!waitForDevice) arm(CONNECT_MS, "couldn't reach the instrument; is it switched on and nearby?")
            gatt = try {
                device.connectGatt(context, waitForDevice, gattCallback(gen), BluetoothDevice.TRANSPORT_LE)
            } catch (e: SecurityException) {
                null
            }
            if (gatt == null) lost("Bluetooth refused the connection")
        }
    }

    override fun subscribe(service: UUID, characteristic: UUID) {
        h.post { queue += Op.Subscribe(service, characteristic); next() }
    }

    override fun write(service: UUID, characteristic: UUID, value: ByteArray) {
        val copy = value.copyOf()
        h.post { queue += Op.Write(service, characteristic, copy); next() }
    }

    override fun requestMtu(bytes: Int) {
        h.post { queue += Op.Mtu(bytes); next() }
    }

    override fun close() {
        h.post {
            generation++
            callback = null
            closeGatt()
        }
    }

    /** Ends the link's thread. Call once the link won't be used again. */
    fun dispose() {
        close()
        h.post { thread.quitSafely() }
    }

    private fun closeGatt() {
        disarm()
        queue.clear()
        busy = null
        lateWriteCallbacks = 0
        busyRetries = 0
        gatt?.let { g ->
            try { g.disconnect() } catch (_: Exception) { }
            try { g.close() } catch (_: Exception) { }
        }
        gatt = null
    }

    /** The link is gone: tell the driver once, and forget this connection. */
    private fun lost(reason: String) {
        val cb = callback ?: return
        callback = null
        generation++
        closeGatt()
        cb.onLost(reason)
    }

    private fun next() {
        if (busy != null) return
        val g = gatt ?: return
        val op = queue.removeFirstOrNull() ?: return
        busy = op
        busyRetries = 0
        // Turning on notifications can make Android ask for a PIN (the SAP5's is 000000), and
        // the person needs time to type it. A bigger MTU is only a nicety: a device that never
        // answers the request keeps the usual size, and the link carries on.
        if (op is Op.Mtu) arm(OP_MS) { if (busy === op) opDone(true, "") }
        else arm(if (op is Op.Subscribe) SUBSCRIBE_MS else OP_MS, "the instrument stopped answering")
        val started = when (op) {
            is Op.Subscribe -> startSubscribe(g, op)
            is Op.Write -> startWrite(g, op)
            is Op.Mtu -> g.requestMtu(op.bytes)
        }
        if (!started) {
            // A bigger MTU is only a nicety; carry on without it.
            if (op is Op.Mtu) h.post { opDone(true, "") } else lost("Bluetooth refused a request to the instrument")
        }
    }

    private fun opDone(ok: Boolean, what: String) {
        if (busy == null) return
        disarm()
        busy = null
        if (!ok) lost(what) else next()
    }

    private fun startSubscribe(g: BluetoothGatt, op: Op.Subscribe): Boolean {
        val chr = g.getService(op.service)?.getCharacteristic(op.chr) ?: return false
        if (!g.setCharacteristicNotification(chr, true)) return false
        val desc = chr.getDescriptor(CCCD)
        if (desc == null) {
            // No descriptor to write: some devices notify without one.
            h.post { opDone(true, "") }
            return true
        }
        // Ask for indications when the characteristic offers them, otherwise notifications.
        val value = if (chr.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0)
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(desc, value) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            desc.value = value
            @Suppress("DEPRECATION")
            g.writeDescriptor(desc)
        }
    }

    private fun startWrite(g: BluetoothGatt, op: Op.Write): Boolean {
        val chr = g.getService(op.service)?.getCharacteristic(op.chr) ?: return false
        val withResponse = chr.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
        val type = if (withResponse) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        if (Build.VERSION.SDK_INT >= 33) {
            val code = g.writeCharacteristic(chr, op.value, type)
            if (code == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY && busyRetries < BUSY_RETRIES) {
                // Android hasn't finished sending the last write yet: try again in a moment,
                // rather than taking it as the link being gone.
                busyRetries++
                h.postDelayed({ if (busy === op) gatt?.let { if (!startWrite(it, op)) lost("Bluetooth refused a request to the instrument") } }, BUSY_RETRY_MS)
                return true
            }
            return code == BluetoothStatusCodes.SUCCESS
        }
        chr.writeType = type
        @Suppress("DEPRECATION")
        chr.value = op.value
        @Suppress("DEPRECATION")
        val ok = g.writeCharacteristic(chr)
        // Android 12 and older call back for a write without response too, once the packet is
        // on its way, and refuse the next request until then. Wait for that callback, but not
        // for long: if it is slow, move on and skip it when it comes.
        if (ok && !withResponse) {
            h.postDelayed({
                if (busy === op) { lateWriteCallbacks++; opDone(true, "") }
            }, NO_RESPONSE_WAIT_MS)
        }
        return ok
    }

    private fun arm(ms: Long, reason: String) = arm(ms) { lost(reason) }

    private fun arm(ms: Long, onTimeout: () -> Unit) {
        disarm()
        val t = Runnable { timer = null; onTimeout() }
        timer = t
        h.postDelayed(t, ms)
    }

    private fun disarm() {
        timer?.let { h.removeCallbacks(it) }
        timer = null
    }

    private fun gattCallback(gen: Int) = object : BluetoothGattCallback() {
        private fun on(block: () -> Unit) { h.post { if (gen == generation) block() } }

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = on {
            if (newState == BluetoothProfile.STATE_CONNECTED && status != BluetoothGatt.GATT_SUCCESS) {
                // Connected, but Android says something went wrong: nothing more will come, so
                // say so now rather than leave the link waiting.
                lost(describe(status))
            } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                // Connected: finding the services gets the usual time limit, waiting open or not.
                arm(CONNECT_MS, "couldn't read the instrument's services")
                try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) { }
                // A short pause before asking for services helps some Samsung tablets.
                h.postDelayed({ if (gen == generation && !g.discoverServices()) lost("couldn't read the instrument's services") }, 600)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                lost(describe(status))
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = on {
            if (status != BluetoothGatt.GATT_SUCCESS) { lost("couldn't read the instrument's services"); return@on }
            disarm()
            val chars = g.services.flatMap { s -> s.characteristics.map { it.uuid } }.toSet()
            callback?.onReady(chars)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = on {
            opDone(status == BluetoothGatt.GATT_SUCCESS, "the instrument refused notifications")
        }

        // A device that won't take a bigger MTU keeps the usual one; the driver copes with that.
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = on {
            if (busy is Op.Mtu) opDone(true, "")
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = on {
            if (lateWriteCallbacks > 0) {
                // The callback of a write without response that was already moved on from.
                lateWriteCallbacks--
                return@on
            }
            if (busy !is Op.Write) return@on
            opDone(status == BluetoothGatt.GATT_SUCCESS, "the instrument refused a command")
        }

        // Android 13 and later.
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val copy = value.copyOf()
            on { callback?.onValue(c.uuid, copy) }
        }

        // Android 12 and earlier. The value must be copied now: Android reuses the array.
        @Deprecated("Replaced in Android 13; still the one called on older versions")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val copy = c.value?.copyOf() ?: return
            on { callback?.onValue(c.uuid, copy) }
        }
    }

    companion object {
        val CCCD: UUID = bleUuid(0x2902)
        const val CONNECT_MS = 20_000L
        const val OP_MS = 6_000L
        const val SUBSCRIBE_MS = 45_000L
        /** How long to wait for Android's callback for a write without response (Android 12 and older). */
        const val NO_RESPONSE_WAIT_MS = 1_000L
        /** Android 13 and later: how often, and how far apart, a write refused as busy is tried again. */
        const val BUSY_RETRIES = 5
        const val BUSY_RETRY_MS = 40L

        fun describe(status: Int): String = when (status) {
            0 -> "the link closed"
            8 -> "the instrument went out of range"
            19 -> "the instrument closed the link (switched off?)"
            22 -> "Bluetooth on this device closed the link"
            62 -> "the connection couldn't be set up"
            133 -> "Bluetooth error 133"
            else -> "Bluetooth error $status"
        }
    }
}
