package cavesurvey.core.instrument

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The DistoX, Cavway and SAP packet readers, checked against bytes written out by hand from
 * each maker's description (see docs/INSTRUMENTS.md), not against the app's own writers.
 */
class NewInstrumentProtocolTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // ------------------------------------------------------------------ DistoX

    /**
     * Sequence bit 1, type 1; 12.345 m (0x3039); azimuth 0x4000 (east); inclination 0xF000
     * (-22.5°); roll high byte 0x40 (90°).
     */
    private val distoxShot = bytes(0x81, 0x39, 0x30, 0x00, 0x40, 0x00, 0xF0, 0x40)

    @Test
    fun distoxMeasurementFromTheProtocol() {
        assertEquals(DistoX.TYPE_MEASUREMENT, DistoX.type(distoxShot))
        assertEquals(1, DistoX.sequenceBit(distoxShot))
        assertEquals(12.345, DistoX.distanceMetres(DistoX.rawDistance(distoxShot)), 1e-9)
        assertEquals(90.0, DistoX.azimuth(distoxShot), 1e-9)
        assertEquals(-22.5, DistoX.clino(distoxShot), 1e-9)
        assertEquals(90.0, DistoX.rollHigh(distoxShot), 1e-9)
        // Straight down is 0xC000.
        assertEquals(-90.0, DistoX.clino(bytes(0x01, 1, 0, 0, 0, 0x00, 0xC0, 0)), 1e-9)
        // South is 0x8000.
        assertEquals(180.0, DistoX.azimuth(bytes(0x01, 1, 0, 0x00, 0x80, 0, 0, 0)), 1e-9)
    }

    @Test
    fun distoxAcknowledgementCarriesTheSequenceBit() {
        assertContentEquals(bytes(0xD5), DistoX.ack(distoxShot))
        assertContentEquals(bytes(0x55), DistoX.ack(bytes(0x04, 0, 0, 0, 0, 0, 0, 0)))
    }

    @Test
    fun distoxLongDistances() {
        // The 17th bit is bit 6 of byte 0: 0x1_86A0 is 100000, 100 m.
        val hundred = bytes(0x41, 0xA0, 0x86, 0, 0, 0, 0, 0)
        assertEquals(100_000, DistoX.rawDistance(hundred))
        assertEquals(100.0, DistoX.distanceMetres(100_000), 1e-9)
        // The protocol's own examples: 99999 is 99.999 m, 100001 is 100.010 m, 110000 is 200 m.
        assertEquals(99.999, DistoX.distanceMetres(99_999), 1e-9)
        assertEquals(100.010, DistoX.distanceMetres(100_001), 1e-9)
        assertEquals(200.0, DistoX.distanceMetres(110_000), 1e-9)
        assertEquals(65.536, DistoX.distanceMetres(DistoX.rawDistance(bytes(0x41, 0, 0, 0, 0, 0, 0, 0))), 1e-9)
    }

    @Test
    fun distoxWriterAgreesWithTheReader() {
        val p = DistoX.encodeMeasurement(1, 12.345, 90.0, -22.5, 90.0)
        assertContentEquals(distoxShot, p)
        val far = DistoX.encodeMeasurement(0, 150.0, 10.0, 5.0)
        assertEquals(150.0, DistoX.distanceMetres(DistoX.rawDistance(far)), 1e-9)
    }

    @Test
    fun distoxCommands() {
        assertEquals(0b00111000, DistoX.CMD_TRIGGER)
        assertEquals(0b00110110, DistoX.CMD_LASER_ON)
        assertEquals(0b00110100, DistoX.CMD_POWER_OFF)
    }

    // ------------------------------------------------------------------ SAP5

    /**
     * The SAP5 firmware's make_bt_packet: byte 0 = sequence << 7 | long bit << 6 | 1, where the
     * long bit is set for anything over 32767 mm; then the low 16 bits of the distance, and
     * compass and clino as degrees * 32768 / 180.
     */
    @Test
    fun sap5PacketsAndItsBit16() {
        // 40.000 m (0x9C40), compass 270° (0xC000), clino +45° (0x2000), sequence 0, long bit set.
        val p = bytes(0x41, 0x40, 0x9C, 0x00, 0xC0, 0x00, 0x20, 0x00)
        assertEquals(40.0, DistoX.sap5Distance(p), 1e-9)
        assertEquals(270.0, DistoX.azimuth(p), 1e-9)
        assertEquals(45.0, DistoX.clino(p), 1e-9)
        // Read as a DistoX the count would be 40000 + 65536, past 100 m and so in centimetres:
        // 155.36 m. That is the bug the SAP5 reader works round.
        assertEquals(105_536, DistoX.rawDistance(p))
        assertEquals(155.36, DistoX.distanceMetres(DistoX.rawDistance(p)), 1e-9)
        // Short ones have no long bit.
        assertEquals(2.5, DistoX.sap5Distance(bytes(0x81, 0xC4, 0x09, 0, 0, 0, 0, 0)), 1e-9)
    }

    // ------------------------------------------------------------------ SAP6

    /** "<Bffff": sequence 1, azimuth 123.5, inclination -10.25, roll 30.0, distance 4.75 m. */
    private val sap6Leg = bytes(
        0x01,
        0x00, 0x00, 0xF7, 0x42,
        0x00, 0x00, 0x24, 0xC1,
        0x00, 0x00, 0xF0, 0x41,
        0x00, 0x00, 0x98, 0x40,
    )

    @Test
    fun sap6LegFromTheCavebleLibrary() {
        val leg = assertNotNull(Sap.leg(sap6Leg))
        assertEquals(1, leg.seq)
        assertEquals(123.5, leg.azimuth, 1e-9)
        assertEquals(-10.25, leg.clino, 1e-9)
        assertEquals(30.0, leg.roll, 1e-9)
        assertEquals(4.75, leg.distance, 1e-9)
        assertContentEquals(sap6Leg, Sap.encodeLeg(1, 123.5, -10.25, 30.0, 4.75))
        assertNull(Sap.leg(sap6Leg.copyOf(16)))
    }

    @Test
    fun sap6AcknowledgementsAndCommands() {
        assertContentEquals(bytes(0x55), Sap.ack(0))
        assertContentEquals(bytes(0x56), Sap.ack(1))
        assertEquals(0x38, Sap.TAKE_SHOT)
        assertEquals(0x36, Sap.LASER_ON)
        assertEquals(0x34, Sap.DEVICE_OFF)
    }

    // ------------------------------------------------------------------ Cavway

    private fun cavwayRecord(flags: Int, d2: Int = 0x00, d3: Int = 0x39, d4: Int = 0x30): ByteArray {
        val r = ByteArray(64)
        r[0] = 0x01; r[1] = flags.toByte()
        r[2] = d2.toByte(); r[3] = d3.toByte(); r[4] = d4.toByte()
        r[5] = 0x00; r[6] = 0x40          // azimuth 90°
        r[7] = 0x00; r[8] = 0xC0.toByte() // inclination -90°
        r[9] = 0x00; r[10] = 0x80.toByte() // roll 180°
        r[15] = 0x00; r[16] = 0xE0.toByte() // dip -45°
        r[45] = 0xFF.toByte()
        return r
    }

    @Test
    fun cavwayDistanceAndAnglesFromTheProtocol() {
        // The protocol's example: bytes 00 39 30 are 0x003039, 12345 mm.
        val r = cavwayRecord(0xFF)
        assertEquals(12345, Cavway.distanceMm(r))
        assertEquals(90.0, Cavway.azimuth(r), 1e-9)
        assertEquals(-90.0, Cavway.clino(r), 1e-9)
        assertEquals(180.0, Cavway.roll(r), 1e-9)
        assertEquals(-45.0, Cavway.dip(r), 1e-9)
        // Byte 2 holds bits 23 to 16.
        assertEquals(0x013039, Cavway.distanceMm(cavwayRecord(0xFF, d2 = 0x01)))
    }

    @Test
    fun cavwayAcknowledgementsFromTheProtocolTable() {
        // Flags byte and the acknowledgement the protocol lists for it.
        val table = listOf(0xFF to 0xFF, 0xF1 to 0xF5, 0xF3 to 0xF7, 0xF5 to 0xF5, 0xF7 to 0xF7,
            0x7F to 0x7F, 0x75 to 0x75, 0x9F to 0xDF, 0xBF to 0xFF, 0xFE to 0xFF)
        for ((flags, ack) in table) assertEquals(ack, Cavway.ackByte(cavwayRecord(flags)), "flags %02X".format(flags))
        // The complete request for the first point of a scan.
        assertContentEquals(bytes(0x64, 0x61, 0x74, 0x61, 0x3A, 0x01, 0xDF, 0x0D, 0x0A), Cavway.ack(cavwayRecord(0x9F)))
        // Laser on.
        assertContentEquals(bytes(0x64, 0x61, 0x74, 0x61, 0x3A, 0x01, 0x36, 0x0D, 0x0A), Cavway.frame(Cavway.CMD_LASER_ON))
        // The read request for the newest stored record.
        assertContentEquals(bytes(0x64, 0x61, 0x74, 0x61, 0x3A, 0x04, 0x3D, 0x00, 0x00, 0x40, 0x0D, 0x0A),
            Cavway.frame(0x3D, 0x00, 0x00, 0x40))
    }

    @Test
    fun cavwayFlagsAndMarks() {
        assertTrue(Cavway.isLeg(cavwayRecord(0x7F)))
        assertFalse(Cavway.isLeg(cavwayRecord(0xFF)))
        assertTrue(Cavway.isScan(cavwayRecord(0x9F)))
        assertTrue(Cavway.isScan(cavwayRecord(0xBF)))
        assertFalse(Cavway.isScan(cavwayRecord(0xFF)))
        assertTrue(Cavway.isCalibration(cavwayRecord(0xFE)))
        assertEquals("Backsight", Cavway.markWords(Cavway.mark(cavwayRecord(0xF5))))
        assertEquals("Feature", Cavway.markWords(Cavway.mark(cavwayRecord(0xF1))))
        assertNull(Cavway.markWords(Cavway.mark(cavwayRecord(0xFF))))
    }

    @Test
    fun cavwayWarnings() {
        // 0xAF clears bits 6 and 4: the magnetic sensors and the direction.
        val r = cavwayRecord(0xFF).also { it[45] = 0xAF.toByte() }
        assertEquals(listOf("the two magnetic sensors disagree", "the two sensor sets point different ways"), Cavway.problems(r))
        assertEquals(emptyList(), Cavway.problems(cavwayRecord(0xFF)))
    }

    @Test
    fun cavwayReadings() {
        val shot = assertNotNull(Cavway.reading(cavwayRecord(0xF5), "cavway-0002"))
        assertEquals(12.345, shot.distance, 1e-9)
        assertEquals(listOf("Backsight"), shot.notes)
        assertFalse(shot.scan)
        assertTrue(assertNotNull(Cavway.reading(cavwayRecord(0x9F), "cavway-0002")).scan)
        assertNull(Cavway.reading(cavwayRecord(0xFE), "cavway-0002"))
        val written = Cavway.encodeShot(12.345, 90.0, -90.0, 180.0)
        assertEquals(12345, Cavway.distanceMm(written))
        assertEquals(90.0, Cavway.azimuth(written), 1e-9)
    }

    @Test
    fun cavwayRecordsComeBackTogetherFromPieces() {
        val a = cavwayRecord(0xFF)
        val b = cavwayRecord(0x7F)
        val stream = byteArrayOf(0x00) + a + b
        val asm = CavwayAssembler()
        val out = ArrayList<ByteArray>()
        // 20-byte notifications, as with Bluetooth's usual packet size.
        for (i in stream.indices step 20) out += asm.add(stream.copyOfRange(i, minOf(stream.size, i + 20)))
        assertEquals(2, out.size)
        assertContentEquals(a, out[0])
        assertContentEquals(b, out[1])
        // A read reply is 4 bytes and then its count.
        val reply = bytes(0x3D, 0x00, 0x80, 0x04, 1, 2, 3, 4)
        assertContentEquals(reply, asm.add(reply).single())
    }

    // ------------------------------------------------------------------ finding them

    @Test
    fun namesPickTheRightInstrument() {
        assertEquals(InstrumentRegistry.DISTOX,
            InstrumentRegistry.identify("DistoX-2412", transport = InstrumentRegistry.Transport.CLASSIC))
        assertNull(InstrumentRegistry.identify("DistoX-2412"))
        assertEquals(InstrumentRegistry.SAP5, InstrumentRegistry.identify("Shetland_HG"))
        assertEquals(InstrumentRegistry.SAP6, InstrumentRegistry.identify("SAP6_AB"))
        assertEquals(InstrumentRegistry.SAP6, InstrumentRegistry.identify(null, listOf(Sap.SAP6_SERVICE)))
        assertEquals(InstrumentRegistry.CAVWAY, InstrumentRegistry.identify("CavwayX1-0002"))
        assertEquals(InstrumentRegistry.BRIC4, InstrumentRegistry.identify("BRIC4_0042"))
        // A device offering only the common UART service and no known name is left alone.
        assertNull(InstrumentRegistry.identify("Thermometer", listOf(Cavway.SERVICE)))
        assertNull(InstrumentRegistry.identify(null, listOf(Cavway.SERVICE)))
        assertEquals("distox-2412", DistoXDriverNames.source("DistoX-2412"))
        assertEquals("sap6-ab", PacketDriver.sourceFor("sap6", "SAP6_AB", listOf(Sap.SAP6_PREFIX)))
        assertEquals("sap5-hg", PacketDriver.sourceFor("sap5", "Shetland_HG", listOf(Sap.SAP5_PREFIX)))
        assertEquals("cavway-x1-0002", PacketDriver.sourceFor("cavway", "CavwayX1-0002", Cavway.NAME_PREFIXES))
    }

    private object DistoXDriverNames {
        fun source(name: String) = PacketDriver.sourceFor("distox", name, listOf(DistoX.NAME_PREFIX))
    }
}
