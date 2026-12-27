package cavesurvey.app.instrument

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import cavesurvey.core.instrument.ByteCallback
import cavesurvey.core.instrument.ByteLink
import cavesurvey.core.instrument.DistoX
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The classic Bluetooth serial link (an RFCOMM socket on the Serial Port Profile), for the
 * DistoX X310. Connecting and writing run on one thread; reading runs on its own, as a
 * socket read blocks until bytes come.
 *
 * Connecting to a DistoX that Android hasn't paired with makes Android ask for its PIN
 * (0000 on a DistoX2), then connect.
 *
 * Permissions are checked by [InstrumentController] before a link is made.
 */
@SuppressLint("MissingPermission")
class AndroidRfcommLink(private val adapter: BluetoothAdapter?, private val device: BluetoothDevice) : ByteLink {

    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "rfcomm-link").apply { isDaemon = true } }
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var callback: ByteCallback? = null
    /** Bumped on every open and close, so an older link's reader stops reporting. */
    @Volatile private var generation = 0

    override fun open(callback: ByteCallback, waitForDevice: Boolean) {
        val gen = ++generation
        this.callback = callback
        exec.execute { connect(gen, waitForDevice) }
    }

    private fun connect(gen: Int, waitForDevice: Boolean) {
        while (gen == generation) {
            closeSocket()
            try { adapter?.cancelDiscovery() } catch (_: Exception) { }
            val s = try {
                // Kept in [socket] while connecting, so [close] can break off a connect that is waiting.
                device.createRfcommSocketToServiceRecord(DistoX.SPP).also { socket = it; it.connect() }
            } catch (e: IOException) {
                null
            } catch (e: SecurityException) {
                lost(gen, "Bluetooth refused the connection")
                return
            }
            if (gen != generation) { try { s?.close() } catch (_: IOException) { }; return }
            if (s != null) {
                callback?.onReady()
                startReading(gen, s)
                return
            }
            // Not answering: either report it, or keep trying quietly until the driver gives up.
            if (!waitForDevice) { lost(gen, "couldn't reach the instrument; is it switched on and nearby?"); return }
            try { Thread.sleep(WAIT_RETRY_MS) } catch (_: InterruptedException) { return }
        }
    }

    private fun startReading(gen: Int, s: BluetoothSocket) {
        Thread({
            val buf = ByteArray(256)
            try {
                val input = s.inputStream
                while (gen == generation) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0 && gen == generation) callback?.onBytes(buf.copyOf(n))
                }
                lost(gen, "the instrument closed the link (switched off?)")
            } catch (e: IOException) {
                lost(gen, "the instrument went out of range")
            }
        }, "rfcomm-read").apply { isDaemon = true }.start()
    }

    override fun write(value: ByteArray) {
        val copy = value.copyOf()
        val gen = generation
        exec.execute {
            val s = socket ?: return@execute
            try {
                s.outputStream.write(copy)
                s.outputStream.flush()
            } catch (e: IOException) {
                lost(gen, "the instrument stopped answering")
            }
        }
    }

    override fun close() {
        generation++
        callback = null
        // Straight away, not on the link's thread: that thread may be waiting in connect().
        closeSocket()
    }

    /** Ends the link's thread. Call once the link won't be used again. */
    fun dispose() {
        close()
        exec.shutdown()
    }

    @Synchronized
    private fun closeSocket() {
        socket?.let { try { it.close() } catch (_: IOException) { } }
        socket = null
    }

    /** The link is gone: tell the driver once. */
    private fun lost(gen: Int, reason: String) {
        if (gen != generation) return
        val cb = callback ?: return
        callback = null
        generation++
        closeSocket()
        cb.onLost(reason)
    }

    companion object {
        const val WAIT_RETRY_MS = 5_000L
    }
}
