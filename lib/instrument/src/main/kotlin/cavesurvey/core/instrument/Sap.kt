package cavesurvey.core.instrument

import java.util.UUID

/**
 * The Shetland Attack Pony, written from its open firmware (Phil Underwood's SAP5 repository,
 * and the caveble library the SAP6 runs). See docs/INSTRUMENTS.md, "The SAP protocols".
 */
object Sap {
    // ---------------------------------------------------------------- SAP5

    /** SAP5s advertise "Shetland_" and a two-letter code. */
    const val SAP5_PREFIX = "Shetland"

    /** The SAP5's Bluetooth module offers the Nordic UART service. */
    val SAP5_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    /** The SAP5 notifies on ...0002 (its firmware calls this one TX). */
    val SAP5_TX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")

    // ---------------------------------------------------------------- SAP6

    /** SAP6s advertise "SAP6_" and a two-letter code, and the survey service below. */
    const val SAP6_PREFIX = "SAP6"

    val SAP6_SERVICE: UUID = UUID.fromString("137c4435-8a64-4bcb-93f1-3792c6bdc965")
    val SAP6_NAME: UUID = UUID.fromString("137c4435-8a64-4bcb-93f1-3792c6bdc966")
    val SAP6_COMMAND: UUID = UUID.fromString("137c4435-8a64-4bcb-93f1-3792c6bdc967")
    val SAP6_LEG: UUID = UUID.fromString("137c4435-8a64-4bcb-93f1-3792c6bdc968")

    const val SAP6_LEG_BYTES = 17
    const val ACK0 = 0x55
    const val ACK1 = 0x56
    const val STOP_CAL = 0x30
    const val START_CAL = 0x31
    const val DEVICE_OFF = 0x34
    const val LASER_ON = 0x36
    const val LASER_OFF = 0x37
    const val TAKE_SHOT = 0x38

    /** A SAP6 leg: sequence bit, then azimuth, inclination, roll (degrees) and distance (m) as little-endian floats. */
    data class Leg(val seq: Int, val azimuth: Double, val clino: Double, val roll: Double, val distance: Double)

    fun leg(p: ByteArray): Leg? {
        if (p.size < SAP6_LEG_BYTES) return null
        return Leg(PacketDriver.u8(p, 0) and 1, PacketDriver.f32(p, 1), PacketDriver.f32(p, 5),
            PacketDriver.f32(p, 9), PacketDriver.f32(p, 13))
    }

    /** ACK0 for a leg with sequence bit 0, ACK1 for 1. */
    fun ack(seq: Int): ByteArray = byteArrayOf((if (seq and 1 == 0) ACK0 else ACK1).toByte())

    fun encodeLeg(seq: Int, azimuth: Double, clino: Double, roll: Double, distance: Double): ByteArray {
        val b = java.nio.ByteBuffer.allocate(SAP6_LEG_BYTES).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put((seq and 1).toByte()).putFloat(azimuth.toFloat()).putFloat(clino.toFloat())
            .putFloat(roll.toFloat()).putFloat(distance.toFloat())
        return b.array()
    }
}

/**
 * The SAP5 driver. It sends DistoX-style 8-byte measurement packets as notifications and
 * wants no acknowledgement, so a reading taken while the link is down is not sent later, and
 * nothing can be sent to it from the app. A packet repeated with the same sequence bit is
 * dropped. Its firmware sets the distance's bit 16 for anything over 32.767 m;
 * [DistoX.sap5Distance] reads it the way it is meant.
 */
class Sap5Driver(
    deviceName: String,
    private val link: GattLink,
    host: InstrumentHost,
    loop: DriverLoop,
) : PacketDriver(deviceName, host, loop) {

    override val label = "SAP5"
    override val source: String = sourceFor("sap5", deviceName, listOf(Sap.SAP5_PREFIX))
    override val capabilities = emptySet<Capability>()
    private val pending = java.io.ByteArrayOutputStream()

    override fun openLink(events: PacketDriverEvents, waitForDevice: Boolean) = link.open(gattEvents(events), waitForDevice)
    override fun closeLink() = link.close()
    override fun resetPackets() = pending.reset()

    override fun linkReady(characteristics: Set<UUID>): String? {
        if (Sap.SAP5_TX !in characteristics) return "$deviceName doesn't offer the SAP5's data channel"
        link.subscribe(Sap.SAP5_SERVICE, Sap.SAP5_TX)
        return null
    }

    override fun received(characteristic: UUID?, value: ByteArray) {
        if (characteristic != Sap.SAP5_TX) return
        pending.write(value)
        val all = pending.toByteArray()
        var at = 0
        while (all.size - at >= DistoX.PACKET_BYTES) {
            val p = all.copyOfRange(at, at + DistoX.PACKET_BYTES)
            at += DistoX.PACKET_BYTES
            if (DistoX.type(p) != DistoX.TYPE_MEASUREMENT) continue
            val r = DistoX.reading(p, source, label, distance = DistoX.sap5Distance(p), roll = null)
            if (r == null) notice("A $label shot gave no distance. Take it again.") else deliver(r, ack = null)
        }
        pending.reset()
        pending.write(all, at, all.size - at)
    }
}

/**
 * The SAP6 driver: one 17-byte leg per notification, acknowledged with ACK0 or ACK1 once on
 * disk. The SAP6 sends a leg again every 5 seconds until it is acknowledged, and keeps up to
 * 20 legs while the link is down.
 *
 * The SAP6 reads its command characteristic about every 100 ms and only sees the newest
 * value, so writes to it are spaced [WRITE_GAP_MS] apart; otherwise a command written just
 * after an acknowledgement could hide it.
 */
class Sap6Driver(
    deviceName: String,
    private val link: GattLink,
    host: InstrumentHost,
    loop: DriverLoop,
) : PacketDriver(deviceName, host, loop) {

    override val label = "SAP6"
    override val source: String = sourceFor("sap6", deviceName, listOf(Sap.SAP6_PREFIX))
    override val capabilities = setOf(Capability.SHOT, Capability.LASER, Capability.POWER_OFF)

    private val writes = ArrayDeque<ByteArray>()
    private var writing = false

    override fun openLink(events: PacketDriverEvents, waitForDevice: Boolean) = link.open(gattEvents(events), waitForDevice)
    override fun closeLink() = link.close()
    override fun resetPackets() { writes.clear() }

    override fun linkReady(characteristics: Set<UUID>): String? {
        if (Sap.SAP6_LEG !in characteristics || Sap.SAP6_COMMAND !in characteristics)
            return "$deviceName doesn't offer the SAP6 survey service"
        link.subscribe(Sap.SAP6_SERVICE, Sap.SAP6_LEG)
        return null
    }

    override fun received(characteristic: UUID?, value: ByteArray) {
        if (characteristic != Sap.SAP6_LEG) return
        val leg = Sap.leg(value) ?: return
        val numbers = doubleArrayOf(leg.distance, leg.azimuth, leg.clino)
        val ack = { write(Sap.ack(leg.seq)) }
        if (numbers.any { !it.isFinite() } || leg.distance <= Bric4Assembler.MIN_DISTANCE_M) {
            notice("A $label shot gave no distance. Take it again.")
            ack()
            return
        }
        deliver(InstrumentReading(
            source = source, index = null, deviceTime = null,
            distance = leg.distance, azimuth = PacketDriver.bearing(leg.azimuth), clino = leg.clino,
            roll = leg.roll.takeIf { it.isFinite() }, dip = null, scan = false, problems = emptyList(),
            raw = hex(value.copyOf(Sap.SAP6_LEG_BYTES)), instrument = label,
        ), ack)
    }

    override fun sendCommand(command: Command) {
        val b = when (command) {
            Command.SHOT -> Sap.TAKE_SHOT
            Command.LASER -> Sap.LASER_ON
            Command.POWER_OFF -> Sap.DEVICE_OFF
            Command.SCAN -> return
        }
        write(byteArrayOf(b.toByte()))
    }

    private fun write(b: ByteArray) {
        writes += b
        if (!writing) next()
    }

    private fun next() {
        val b = writes.removeFirstOrNull() ?: run { writing = false; return }
        writing = true
        link.write(Sap.SAP6_SERVICE, Sap.SAP6_COMMAND, b)
        loop.postDelayed(WRITE_GAP_MS) {
            if (connected) next() else writing = false
            Unit
        }
    }

    companion object {
        const val WRITE_GAP_MS = 250L
    }
}

/** Passes a [GattLink]'s callbacks on to a [PacketDriver]. */
internal fun gattEvents(events: PacketDriverEvents): GattCallback = object : GattCallback {
    override fun onReady(characteristics: Set<UUID>) = events.ready(characteristics)
    override fun onValue(characteristic: UUID, value: ByteArray) = events.data(characteristic, value)
    override fun onLost(reason: String) = events.lost(reason)
}
