package cavesurvey.core.instrument

import java.util.UUID

/**
 * The Cavway X1, written from its maker's "Cavway X1 Communication Protocol" (version 1.1).
 * See docs/INSTRUMENTS.md, "The Cavway protocol".
 *
 * Over Bluetooth LE the Cavway offers the Nordic UART service: the app writes to ...0002 and
 * gets notifications on ...0003. Each shot is a 64-byte record (type 0x01 shot, 0x02
 * calibration sample), sent again until acknowledged. The app's requests are wrapped as
 * "data:", a length byte, the payload, then CR LF; the Cavway's own packets come unwrapped.
 */
object Cavway {
    val SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    val WRITE: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val READ: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")

    /** Names the app takes as a Cavway, compared ignoring case. */
    val NAME_PREFIXES = listOf("Cavway", "CVWY")

    const val RECORD_BYTES = 64
    const val TYPE_SHOT = 0x01
    const val TYPE_CALIBRATION = 0x02
    /** A reply to a read request: 3D, address (2 bytes), count, then that many bytes. */
    const val TYPE_READ_REPLY = 0x3D

    const val CMD_EXIT_CALIBRATION = 0x30
    const val CMD_ENTER_CALIBRATION = 0x31
    const val CMD_POWER_OFF = 0x34
    const val CMD_LASER_ON = 0x36
    const val CMD_LASER_OFF = 0x37
    const val CMD_TRIGGER = 0x38

    private val PREFIX = "data:".toByteArray(Charsets.US_ASCII)

    /** A request: "data:", the payload's length as one byte, the payload, CR LF. */
    fun frame(vararg payload: Int): ByteArray {
        val out = ByteArray(PREFIX.size + 1 + payload.size + 2)
        PREFIX.copyInto(out)
        out[PREFIX.size] = payload.size.toByte()
        payload.forEachIndexed { i, v -> out[PREFIX.size + 1 + i] = v.toByte() }
        out[out.size - 2] = 0x0D
        out[out.size - 1] = 0x0A
        return out
    }

    /** The acknowledgement payload: the record's flags byte with 0x55 set in. */
    fun ackByte(record: ByteArray): Int = PacketDriver.u8(record, 1) or 0x55
    fun ack(record: ByteArray): ByteArray = frame(ackByte(record))

    /** Flags (byte 1). Leg, scan, first and calibration are active low. */
    fun isCalibration(r: ByteArray) = PacketDriver.u8(r, 1) and 0x01 == 0
    fun isLeg(r: ByteArray) = PacketDriver.u8(r, 1) and 0x80 == 0
    fun isScan(r: ByteArray) = PacketDriver.u8(r, 1) and 0x40 == 0
    fun mark(r: ByteArray): Int = (PacketDriver.u8(r, 1) shr 1) and 0x07

    fun markWords(code: Int): String? = when (code) {
        0 -> "Feature"
        1 -> "Ridge"
        2 -> "Backsight"
        3 -> "Generic"
        else -> null
    }

    /** 24-bit millimetres: byte 2 holds bits 23 to 16, byte 3 bits 7 to 0, byte 4 bits 15 to 8. */
    fun distanceMm(r: ByteArray): Int =
        (PacketDriver.u8(r, 2) shl 16) or (PacketDriver.u8(r, 4) shl 8) or PacketDriver.u8(r, 3)

    fun azimuth(r: ByteArray) = PacketDriver.angle(PacketDriver.u16(r, 5))
    fun clino(r: ByteArray) = PacketDriver.angle(PacketDriver.s16(r, 7))
    fun roll(r: ByteArray) = PacketDriver.angle(PacketDriver.u16(r, 9))
    fun dip(r: ByteArray) = PacketDriver.angle(PacketDriver.s16(r, 15))

    /**
     * Byte 45 holds the accuracy warnings, active low, in bits 7 to 4: the two sensor sets
     * disagree on gravity, on the magnetic field, on dip, or on the direction they point.
     */
    fun problems(r: ByteArray): List<String> {
        val flags = PacketDriver.u8(r, 45)
        val words = listOf(
            "the two gravity sensors disagree",
            "the two magnetic sensors disagree",
            "the two sensor sets disagree on dip",
            "the two sensor sets point different ways",
        )
        return words.filterIndexed { i, _ -> flags and (0x80 shr i) == 0 }
    }

    /** A shot record as a reading, or null when it is a calibration sample or has no distance. */
    fun reading(r: ByteArray, source: String): InstrumentReading? {
        if (r.size < RECORD_BYTES || isCalibration(r)) return null
        val d = distanceMm(r) / 1000.0
        if (d <= Bric4Assembler.MIN_DISTANCE_M) return null
        return InstrumentReading(
            source = source, index = null, deviceTime = null,
            distance = d, azimuth = azimuth(r), clino = clino(r), roll = roll(r), dip = dip(r),
            scan = isScan(r), problems = problems(r), raw = PacketDriver.hex(r.copyOf(RECORD_BYTES)),
            instrument = "Cavway", notes = listOfNotNull(markWords(mark(r))),
        )
    }

    /** A shot record for tests and the practice instrument; everything not given is "no warning". */
    fun encodeShot(distanceM: Double, azimuth: Double, clino: Double, roll: Double = 0.0, flags: Int = 0xFF,
                   timestamp: Long = 0, errors: Int = 0xFF): ByteArray {
        val r = ByteArray(RECORD_BYTES)
        r[0] = TYPE_SHOT.toByte()
        r[1] = flags.toByte()
        val mm = Math.round(distanceM * 1000).toInt()
        r[2] = (mm shr 16).toByte(); r[3] = mm.toByte(); r[4] = (mm shr 8).toByte()
        fun put16(at: Int, v: Int) { r[at] = v.toByte(); r[at + 1] = (v shr 8).toByte() }
        put16(5, Math.round(PacketDriver.bearing(azimuth) * 65536 / 360).toInt())
        put16(7, Math.round(clino * 65536 / 360).toInt())
        put16(9, Math.round(PacketDriver.bearing(roll) * 65536 / 360).toInt())
        for (i in 0 until 4) r[17 + i] = (timestamp shr (8 * i)).toByte()
        r[45] = errors.toByte()
        return r
    }
}

/**
 * Puts the Cavway's 64-byte records back together from notifications of any size. A byte
 * that can't start a packet is skipped, so the stream finds its feet again.
 */
class CavwayAssembler {
    private var buf = ByteArray(0)

    fun reset() { buf = ByteArray(0) }

    /** Adds [chunk]; returns every whole packet now complete (records and read replies). */
    fun add(chunk: ByteArray): List<ByteArray> {
        buf += chunk
        val out = ArrayList<ByteArray>()
        while (buf.isNotEmpty()) {
            val need = when (PacketDriver.u8(buf, 0)) {
                Cavway.TYPE_SHOT, Cavway.TYPE_CALIBRATION -> Cavway.RECORD_BYTES
                Cavway.TYPE_READ_REPLY -> if (buf.size < 4) break else 4 + PacketDriver.u8(buf, 3)
                else -> { buf = buf.copyOfRange(1, buf.size); continue }
            }
            if (buf.size < need) break
            out += buf.copyOfRange(0, need)
            buf = buf.copyOfRange(need, buf.size)
        }
        return out
    }
}

/**
 * The Cavway X1 driver. Shots, legs and scan points are stored and acknowledged once on
 * disk; the Cavway then sends the next record it holds. Calibration samples are acknowledged
 * and not stored. The Cavway's own leg flag is not used: the app makes legs from agreeing
 * shots as for every instrument. A mark picked on the Cavway (Feature, Ridge, Backsight,
 * Generic) goes into the shot's comment.
 */
class CavwayDriver(
    deviceName: String,
    private val link: GattLink,
    host: InstrumentHost,
    loop: DriverLoop,
) : PacketDriver(deviceName, host, loop) {

    override val label = "Cavway"
    override val source: String = sourceFor("cavway", deviceName, Cavway.NAME_PREFIXES)
    override val capabilities = setOf(Capability.SHOT, Capability.LASER, Capability.POWER_OFF)

    private val assembler = CavwayAssembler()
    private var toldCalibration = false

    override fun openLink(events: PacketDriverEvents, waitForDevice: Boolean) = link.open(gattEvents(events), waitForDevice)
    override fun closeLink() = link.close()
    override fun resetPackets() = assembler.reset()

    override fun linkReady(characteristics: Set<UUID>): String? {
        if (Cavway.READ !in characteristics || Cavway.WRITE !in characteristics)
            return "$deviceName doesn't offer the Cavway's data channel"
        toldCalibration = false
        // A record is 64 bytes; ask for room for it in one notification.
        link.requestMtu(MTU)
        link.subscribe(Cavway.SERVICE, Cavway.READ)
        return null
    }

    override fun received(characteristic: UUID?, value: ByteArray) {
        if (characteristic != Cavway.READ) return
        for (p in assembler.add(value)) packet(p)
    }

    private fun packet(p: ByteArray) {
        if (PacketDriver.u8(p, 0) == Cavway.TYPE_READ_REPLY) return  // never asked for; needs no acknowledgement
        val ack = { link.write(Cavway.SERVICE, Cavway.WRITE, Cavway.ack(p)) }
        if (Cavway.isCalibration(p) || PacketDriver.u8(p, 0) == Cavway.TYPE_CALIBRATION) {
            if (!toldCalibration) notice("$deviceName is calibrating. Calibration shots aren't stored in the survey.")
            toldCalibration = true
            ack()
            return
        }
        val r = Cavway.reading(p, source)
        if (r == null) { notice("A Cavway shot gave no distance. Take it again."); ack(); return }
        deliver(r, ack)
    }

    override fun sendCommand(command: Command) {
        when (command) {
            Command.LASER -> write(Cavway.CMD_LASER_ON)
            Command.POWER_OFF -> write(Cavway.CMD_POWER_OFF)
            // The Cavway takes a normal shot with the laser on, so turn it on first.
            Command.SHOT -> {
                write(Cavway.CMD_LASER_ON)
                loop.postDelayed(LASER_TO_SHOT_MS) { if (connected) write(Cavway.CMD_TRIGGER) }
            }
            Command.SCAN -> Unit
        }
    }

    private fun write(cmd: Int) = link.write(Cavway.SERVICE, Cavway.WRITE, Cavway.frame(cmd))

    companion object {
        const val MTU = 247
        const val LASER_TO_SHOT_MS = 500L
    }
}
