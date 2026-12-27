package cavesurvey.core.instrument

import java.util.UUID

/**
 * What the DistoX, Cavway and SAP drivers share: connecting, reconnecting after drops, and
 * handing readings to the [InstrumentHost] so that none is lost or stored twice.
 *
 * These instruments send each reading as one packet. The DistoX, Cavway and SAP6 keep a
 * reading and send it again until it is acknowledged, so a reading is acknowledged only once
 * the host says it is on disk ([deliver]). If the acknowledgement is lost on the way, the
 * instrument sends the same packet again; it is recognised by being identical to the newest
 * reading from that instrument in the survey, and acknowledged without being stored a
 * second time. The SAP5 sends each reading once and wants no acknowledgement.
 *
 * Reconnecting works as for the BRIC4 (see [Bric4Driver]): three quick tries after a drop,
 * then a low-power background wait with one quick try every [WAIT_MS].
 *
 * Every method runs on [loop]'s thread.
 */
/** What a link reports to a [PacketDriver]; the driver passes its link's callbacks on to these. */
interface PacketDriverEvents {
    fun ready(characteristics: Set<UUID>)
    /** [characteristic] is null on a serial link, which has no characteristics. */
    fun data(characteristic: UUID?, value: ByteArray)
    fun lost(reason: String)
}

abstract class PacketDriver(
    final override val deviceName: String,
    protected val host: InstrumentHost,
    protected val loop: DriverLoop,
) : InstrumentDriver {

    /** The kind of instrument in words, for messages and comments: "DistoX". */
    abstract val label: String

    /** Opens the link; its callbacks go to [events]. */
    protected abstract fun openLink(events: PacketDriverEvents, waitForDevice: Boolean)
    protected abstract fun closeLink()
    /** The link is up: subscribe and so on. Returns why the device can't be used, or null. */
    protected abstract fun linkReady(characteristics: Set<UUID>): String?
    protected abstract fun received(characteristic: UUID?, value: ByteArray)
    /** Sends [command]; only called for commands in [capabilities], while connected. */
    protected open fun sendCommand(command: Command) {}
    /** A link starts or ends: forget any packet half received. */
    protected open fun resetPackets() {}

    private var wanted = false
    @Volatile protected var connected = false
        private set
    private var attempt = 0
    private var retryTimer: Cancellable? = null
    private var waitTimer: Cancellable? = null
    /** Bumped on every open, so callbacks from an older link are ignored. */
    private var generation = 0

    var state: LinkState = LinkState.Off
        private set

    override fun connect() = loop.post {
        if (wanted) return@post
        wanted = true
        attempt = 0
        open()
    }

    override fun disconnect() = loop.post {
        wanted = false
        retryTimer?.cancel()
        waitTimer?.cancel()
        generation++
        connected = false
        closeLink()
        resetPackets()
        setState(LinkState.Off)
    }

    override fun send(command: Command): Boolean {
        if (!connected || capabilityFor(command) !in capabilities) return false
        loop.post { if (connected) sendCommand(command) }
        return true
    }

    /** These instruments keep unacknowledged readings themselves; there is no memory to ask. */
    override fun fetchMissed(): Boolean = false

    private fun open(waitForDevice: Boolean = false) {
        waitTimer?.cancel()
        val gen = ++generation
        connected = false
        resetPackets()
        setState(if (attempt == 0) LinkState.Connecting(deviceName) else state)
        openLink(object : PacketDriverEvents {
            override fun ready(characteristics: Set<UUID>) = loop.post { if (gen == generation) linkUp(characteristics) }
            override fun data(characteristic: UUID?, value: ByteArray) {
                val copy = value.copyOf()
                loop.post { if (gen == generation && connected) received(characteristic, copy) }
            }
            override fun lost(reason: String) = loop.post { if (gen == generation) linkLost(reason) }
        }, waitForDevice)
        if (waitForDevice) {
            waitTimer = loop.postDelayed(WAIT_MS) {
                if (gen == generation && wanted && !connected) { closeLink(); open(waitForDevice = false) }
            }
        }
    }

    private fun linkUp(chars: Set<UUID>) {
        // Packets may arrive as soon as notifications are on, so count as connected first.
        connected = true
        val problem = linkReady(chars)
        if (problem != null) {
            wanted = false
            connected = false
            generation++
            closeLink()
            setState(LinkState.Failed(deviceName, problem))
            return
        }
        attempt = 0
        waitTimer?.cancel()
        setState(LinkState.Connected(deviceName))
    }

    private fun linkLost(reason: String) {
        connected = false
        resetPackets()
        if (!wanted) return
        attempt++
        waitTimer?.cancel()
        val quick = attempt <= RETRY_MS.size
        val pause = if (quick) RETRY_MS[attempt - 1] else WAIT_RETRY_MS
        setState(LinkState.Reconnecting(deviceName, reason))
        retryTimer?.cancel()
        retryTimer = loop.postDelayed(pause) { if (wanted) { closeLink(); open(waitForDevice = !quick) } }
    }

    /**
     * Gives [reading] to the host, then runs [ack] (if the instrument wants one) once it is on
     * disk. A reading identical to the newest one from this instrument is a repeat: it is
     * acknowledged if that one is on disk, and not stored again. A reading that could not be
     * written yet is not acknowledged, so the instrument keeps it and sends it again; by then
     * it may be on disk ([InstrumentHost.newestReading] tries again first).
     */
    protected fun deliver(reading: InstrumentReading, ack: (() -> Unit)?) {
        val newest = try { host.newestReading(reading.source) } catch (e: Exception) { null }
        if (newest != null && newest.raw == reading.raw) {
            if (newest.onDisk) ack?.invoke()
            return
        }
        val outcome = try { host.record(reading) } catch (e: Exception) { SaveOutcome.NOT_SAVED_YET }
        if (outcome != SaveOutcome.NOT_SAVED_YET) ack?.invoke()
    }

    protected fun notice(text: String) = host.onNotice(text)

    private fun setState(s: LinkState) {
        if (s == state) return
        state = s
        host.onState(s)
    }

    companion object {
        val RETRY_MS = Bric4Driver.RETRY_MS
        const val WAIT_RETRY_MS = Bric4Driver.WAIT_RETRY_MS
        const val WAIT_MS = Bric4Driver.WAIT_MS

        fun capabilityFor(c: Command): Capability = when (c) {
            Command.SHOT -> Capability.SHOT
            Command.SCAN -> Capability.SCAN
            Command.LASER -> Capability.LASER
            Command.POWER_OFF -> Capability.POWER_OFF
        }

        /** "DistoX-1234" with prefix "distox" gives "distox-1234": the `src` written into shots.log. */
        fun sourceFor(prefix: String, name: String, knownPrefixes: List<String>): String {
            var rest = name
            for (p in knownPrefixes) if (rest.startsWith(p, ignoreCase = true)) { rest = rest.substring(p.length); break }
            rest = rest.trim('_', '-', ' ').ifBlank { name }
            val clean = rest.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
            return "$prefix-$clean"
        }

        /** Little-endian helpers for packets. */
        fun u8(b: ByteArray, at: Int) = b[at].toInt() and 0xff
        fun u16(b: ByteArray, at: Int) = u8(b, at) or (u8(b, at + 1) shl 8)
        fun s16(b: ByteArray, at: Int) = u16(b, at).toShort().toInt()
        fun f32(b: ByteArray, at: Int): Double =
            java.lang.Float.intBitsToFloat(u16(b, at) or (u16(b, at + 2) shl 16)).toDouble()

        /** Degrees from a 16-bit angle where a full turn is 65536. */
        fun angle(raw: Int): Double = raw * 360.0 / 65536.0

        /** Angles wrapped into 0 up to 360. */
        fun bearing(deg: Double): Double { val a = deg % 360.0; return if (a < 0) a + 360.0 else a }

        fun hex(b: ByteArray) = Bric4Assembler.hex(b)
    }
}
