package cavesurvey.core.instrument

/**
 * A classic Bluetooth serial link (the Serial Port Profile) to one device: a plain stream of
 * bytes each way. The DistoX X310 uses it. The Android version is an RFCOMM socket; tests use
 * a simulated device.
 *
 * Calls return at once; results arrive on [ByteCallback], from any thread.
 */
interface ByteLink {
    /**
     * Connects. [ByteCallback.onReady] follows. With [waitForDevice] true it keeps trying,
     * quietly, until the device answers or [close] is called; with it false it tries once and
     * reports [ByteCallback.onLost] if the device can't be reached.
     */
    fun open(callback: ByteCallback, waitForDevice: Boolean = false)
    fun write(value: ByteArray)
    /** Disconnects. No more callbacks after this. */
    fun close()
}

interface ByteCallback {
    fun onReady()
    /** Bytes as they arrive: a packet may come in pieces, or several in one go. */
    fun onBytes(value: ByteArray)
    fun onLost(reason: String)
}
