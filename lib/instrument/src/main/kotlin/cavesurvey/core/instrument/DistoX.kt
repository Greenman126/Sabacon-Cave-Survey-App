package cavesurvey.core.instrument

import java.util.UUID

/**
 * The DistoX (the DistoX2 built on a Leica X310, and the older A3 DistoX), written from Beat
 * Heeb's published description of its protocol ("Inside DistoX2", the communication section).
 * See docs/INSTRUMENTS.md, "The DistoX protocol".
 *
 * The link is classic Bluetooth's Serial Port Profile. Every packet is 8 bytes. Byte 0 holds
 * the packet type in bits 0 to 5 and a sequence bit in bit 7, which flips for each new packet.
 * The DistoX sends a packet again every 5 seconds until the app acknowledges it with one byte:
 * the packet's sequence bit, then 1010101 (0x55).
 */
object DistoX {
    /** The Serial Port Profile's service. */
    val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")

    /** DistoXs show up as "DistoX-1234" (the X310 ones) or "DistoX1234". */
    const val NAME_PREFIX = "DistoX"

    const val PACKET_BYTES = 8

    const val TYPE_MEASUREMENT = 0x01
    const val TYPE_CAL_G = 0x02
    const val TYPE_CAL_M = 0x03
    const val TYPE_VECTOR = 0x04
    const val TYPE_MEMORY_REPLY = 0x38

    // One-byte commands. Laser on, laser off and trigger need firmware 2.3 or later.
    const val CMD_STOP_CALIBRATION = 0x30
    const val CMD_START_CALIBRATION = 0x31
    const val CMD_POWER_OFF = 0x34
    const val CMD_LASER_ON = 0x36
    const val CMD_LASER_OFF = 0x37
    const val CMD_TRIGGER = 0x38

    fun type(p: ByteArray): Int = p[0].toInt() and 0x3f
    fun sequenceBit(p: ByteArray): Int = (p[0].toInt() shr 7) and 1

    /** The acknowledgement for packet [p]: its sequence bit and 1010101. */
    fun ack(p: ByteArray): ByteArray = byteArrayOf(((p[0].toInt() and 0x80) or 0x55).toByte())

    /** The 17-bit distance count: bit 6 of byte 0 is bit 16, then bytes 1 and 2. */
    fun rawDistance(p: ByteArray): Int = ((p[0].toInt() and 0x40) shl 10) or PacketDriver.u16(p, 1)

    /**
     * Millimetres up to 100 m; above that the count is in centimetres past 100 m
     * (100000 is 100 m, 100001 is 100.01 m, 110000 is 200 m).
     */
    fun distanceMetres(raw: Int): Double = (if (raw > 100_000) (raw - 90_000) * 10 else raw) / 1000.0

    /** Declination (azimuth): 0 north, 0x4000 east, a full turn 65536. */
    fun azimuth(p: ByteArray): Double = PacketDriver.angle(PacketDriver.u16(p, 3))

    /** Inclination: 0 level, 0x4000 straight up, 0xC000 straight down (signed). */
    fun clino(p: ByteArray): Double = PacketDriver.angle(PacketDriver.s16(p, 5))

    /** Roll from the measurement packet's byte 7, the high byte of the roll angle. */
    fun rollHigh(p: ByteArray): Double = PacketDriver.u8(p, 7) * 360.0 / 256.0

    /** A vector packet's dip (bytes 5 and 6): positive in the southern hemisphere. */
    fun vectorDip(p: ByteArray): Double = PacketDriver.angle(PacketDriver.s16(p, 5))

    /** The SAP5 sends DistoX measurement packets but sets bit 16 for anything over 32.767 m. */
    fun sap5Distance(p: ByteArray): Double {
        val low = PacketDriver.u16(p, 1)
        val bit16 = p[0].toInt() and 0x40 != 0
        return (if (bit16 && low < 0x8000) low + 0x10000 else low) / 1000.0
    }

    /** A measurement packet for tests and the practice instrument. */
    fun encodeMeasurement(seq: Int, distanceM: Double, azimuth: Double, clino: Double, roll: Double = 0.0): ByteArray {
        val mm = Math.round(distanceM * 1000).toInt()
        val raw = if (mm > 100_000) 90_000 + Math.round(mm / 10.0).toInt() else mm
        val az = Math.round(PacketDriver.bearing(azimuth) * 65536.0 / 360.0).toInt() and 0xffff
        val cl = Math.round(clino * 65536.0 / 360.0).toInt() and 0xffff
        val rl = Math.round(PacketDriver.bearing(roll) * 256.0 / 360.0).toInt() and 0xff
        return byteArrayOf(
            ((seq and 1 shl 7) or ((raw shr 10) and 0x40) or TYPE_MEASUREMENT).toByte(),
            raw.toByte(), (raw shr 8).toByte(), az.toByte(), (az shr 8).toByte(), cl.toByte(), (cl shr 8).toByte(), rl.toByte(),
        )
    }

    /** A measurement packet as a reading, or null if it gave no distance. */
    fun reading(p: ByteArray, source: String, instrument: String, distance: Double = distanceMetres(rawDistance(p)),
                roll: Double? = rollHigh(p)): InstrumentReading? {
        if (distance <= Bric4Assembler.MIN_DISTANCE_M) return null
        return InstrumentReading(
            source = source, index = null, deviceTime = null,
            distance = distance, azimuth = azimuth(p), clino = clino(p),
            roll = roll, dip = null, scan = false, problems = emptyList(),
            raw = PacketDriver.hex(p), instrument = instrument,
        )
    }
}

/**
 * The DistoX X310 driver, over a classic Bluetooth serial link. Packets come as a stream of
 * bytes and are cut into eights. Measurements are stored and acknowledged once on disk;
 * vector packets (which follow each measurement on the X310) and calibration packets are
 * acknowledged and not stored.
 */
class DistoXDriver(
    deviceName: String,
    private val link: ByteLink,
    host: InstrumentHost,
    loop: DriverLoop,
) : PacketDriver(deviceName, host, loop) {

    override val label = "DistoX"
    override val source: String = sourceFor("distox", deviceName, listOf(DistoX.NAME_PREFIX))
    override val capabilities = setOf(Capability.SHOT, Capability.LASER, Capability.POWER_OFF)

    private val pending = java.io.ByteArrayOutputStream()
    private var toldCalibration = false

    override fun openLink(events: PacketDriverEvents, waitForDevice: Boolean) {
        link.open(object : ByteCallback {
            override fun onReady() = events.ready(emptySet())
            override fun onBytes(value: ByteArray) = events.data(null, value)
            override fun onLost(reason: String) = events.lost(reason)
        }, waitForDevice)
    }

    override fun closeLink() = link.close()
    override fun linkReady(characteristics: Set<UUID>): String? { toldCalibration = false; return null }
    override fun resetPackets() = pending.reset()

    override fun received(characteristic: UUID?, value: ByteArray) {
        pending.write(value)
        val all = pending.toByteArray()
        var at = 0
        while (all.size - at >= DistoX.PACKET_BYTES) {
            packet(all.copyOfRange(at, at + DistoX.PACKET_BYTES))
            at += DistoX.PACKET_BYTES
        }
        pending.reset()
        pending.write(all, at, all.size - at)
    }

    private fun packet(p: ByteArray) {
        val ack = { link.write(DistoX.ack(p)) }
        when (DistoX.type(p)) {
            DistoX.TYPE_MEASUREMENT -> {
                val r = DistoX.reading(p, source, label)
                if (r == null) { notice("A $label shot gave no distance. Take it again."); ack(); return }
                deliver(r, ack)
            }
            DistoX.TYPE_CAL_G, DistoX.TYPE_CAL_M -> {
                if (!toldCalibration) notice("$deviceName is in calibration mode. Calibration shots aren't stored in the survey.")
                toldCalibration = true
                ack()
            }
            DistoX.TYPE_VECTOR -> ack()
            // A memory reply answers a request the app never makes, and needs no acknowledgement.
            DistoX.TYPE_MEMORY_REPLY -> Unit
            else -> ack()
        }
    }

    override fun sendCommand(command: Command) {
        val b = when (command) {
            Command.SHOT -> DistoX.CMD_TRIGGER
            Command.LASER -> DistoX.CMD_LASER_ON
            Command.POWER_OFF -> DistoX.CMD_POWER_OFF
            Command.SCAN -> return
        }
        link.write(byteArrayOf(b.toByte()))
    }
}
