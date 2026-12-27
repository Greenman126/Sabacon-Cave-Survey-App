package cavesurvey.core.live

import cavesurvey.core.LogEntry
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.ByteCallback
import cavesurvey.core.instrument.ByteLink
import cavesurvey.core.instrument.Cancellable
import cavesurvey.core.instrument.Cavway
import cavesurvey.core.instrument.CavwayDriver
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.DistoX
import cavesurvey.core.instrument.DistoXDriver
import cavesurvey.core.instrument.GattCallback
import cavesurvey.core.instrument.GattLink
import cavesurvey.core.instrument.InstrumentDriver
import cavesurvey.core.instrument.InstrumentHost
import cavesurvey.core.instrument.InstrumentReading
import cavesurvey.core.instrument.LinkState
import cavesurvey.core.instrument.NewestReading
import cavesurvey.core.instrument.SaveOutcome
import cavesurvey.core.instrument.Sap
import cavesurvey.core.instrument.Sap5Driver
import cavesurvey.core.instrument.Sap6Driver
import cavesurvey.core.store.ShotLog
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A pretend instrument that keeps each packet until it is acknowledged and sends it again
 * every [RESEND_MS], as the DistoX, the Cavway and the SAP6 do. Subclasses say how a packet
 * goes out and what acknowledges it. Time comes from the test's [ManualLoop].
 */
abstract class AckingInstrument(protected val loop: ManualLoop) {
    /** Packets not yet acknowledged; the first is the one being sent. */
    val queue = ArrayDeque<ByteArray>()
    /** Acknowledgements lost on the way, as when the link is poor. */
    var loseAcks = 0
    /** Each time a packet went out (first sending and repeats). */
    var sent = 0
        private set
    /** Packets taken off the queue because they were acknowledged. */
    val acknowledged = ArrayList<ByteArray>()
    private var timer: Cancellable? = null

    abstract val linked: Boolean
    protected abstract fun transmit(p: ByteArray)
    protected abstract fun acknowledges(head: ByteArray, ack: ByteArray): Boolean

    fun take(p: ByteArray) {
        queue += p
        if (queue.size == 1) sendHead()
    }

    /** Called when a link comes up: the waiting packet goes out at once. */
    protected fun linkedUp() = sendHead()

    protected fun sendHead() {
        timer?.cancel()
        val p = queue.firstOrNull() ?: return
        if (linked) { sent++; transmit(p) }
        timer = loop.postDelayed(RESEND_MS) { sendHead() }
    }

    protected fun gotAck(ack: ByteArray) {
        if (loseAcks > 0) { loseAcks--; return }
        val head = queue.firstOrNull() ?: return
        if (!acknowledges(head, ack)) return
        acknowledged += queue.removeFirst()
        timer?.cancel()
        sendHead()
    }

    companion object { const val RESEND_MS = 5000L }
}

/** A pretend DistoX X310 over a serial link: a measurement and then a vector packet per shot, sent in pieces. */
class SimulatedDistoX(loop: ManualLoop) : AckingInstrument(loop), ByteLink {
    private var cb: ByteCallback? = null
    private var seq = 0
    var failOpens = 0
    val commands = ArrayList<Int>()
    override val linked get() = cb != null
    private val random = Random(7)

    override fun open(callback: ByteCallback, waitForDevice: Boolean) {
        if (failOpens > 0) { failOpens--; callback.onLost("out of range"); return }
        cb = callback
        callback.onReady()
        linkedUp()
    }

    override fun write(value: ByteArray) {
        if (value.size == 1 && (value[0].toInt() and 0x7f) == 0x55) gotAck(value)
        else value.forEach { commands += it.toInt() and 0xff }
    }

    override fun close() { cb = null }
    fun dropLink() { val c = cb ?: return; cb = null; c.onLost("link lost") }

    override fun transmit(p: ByteArray) {
        // Serial data arrives in whatever pieces Bluetooth hands over.
        val cut = 3
        cb?.onBytes(p.copyOfRange(0, cut))
        cb?.onBytes(p.copyOfRange(cut, p.size))
    }

    override fun acknowledges(head: ByteArray, ack: ByteArray) = (ack[0].toInt() and 0x80) == (head[0].toInt() and 0x80)

    fun shoot(d: Double = 5.0, az: Double = 120.0, cl: Double = -10.0) {
        val n = { random.nextDouble(-0.005, 0.005) }
        take(DistoX.encodeMeasurement(seq, d + n(), az + n() * 10, cl + n() * 10, roll = 45.0))
        seq = seq xor 1
        take(byteArrayOf((seq shl 7 or DistoX.TYPE_VECTOR).toByte(), 1, 2, 3, 4, 0x00, 0xE0.toByte(), 9))
        seq = seq xor 1
    }
}

/** A pretend BLE instrument: the Cavway or the SAP6, chosen by the packets and characteristics given. */
class SimulatedBle(
    loop: ManualLoop,
    private val notifyOn: UUID,
    private val writeTo: UUID,
    private val chars: Set<UUID>,
    private val isAck: (ByteArray) -> Boolean,
    private val ackFits: (head: ByteArray, ack: ByteArray) -> Boolean,
    /** Notification size: 20 bytes is Bluetooth's usual one. */
    private val chunk: Int = 20,
) : AckingInstrument(loop), GattLink {
    private var cb: GattCallback? = null
    val commands = ArrayList<ByteArray>()
    val writeTimes = ArrayList<Long>()
    var mtuAsked = 0
    override val linked get() = cb != null

    override fun open(callback: GattCallback, waitForDevice: Boolean) { cb = callback; callback.onReady(chars) }
    override fun subscribe(service: UUID, characteristic: UUID) { if (characteristic == notifyOn) linkedUp() }
    override fun requestMtu(bytes: Int) { mtuAsked = bytes }
    override fun write(service: UUID, characteristic: UUID, value: ByteArray) {
        if (characteristic != writeTo) return
        writeTimes += loop.now
        if (isAck(value)) gotAck(value) else commands += value
    }
    override fun close() { cb = null }
    fun dropLink() { val c = cb ?: return; cb = null; c.onLost("link lost") }

    override fun transmit(p: ByteArray) {
        var at = 0
        while (at < p.size) { cb?.onValue(notifyOn, p.copyOfRange(at, minOf(p.size, at + chunk))); at += chunk }
    }

    override fun acknowledges(head: ByteArray, ack: ByteArray) = ackFits(head, ack)
}

class NewInstrumentDriverTest {
    private val dir: File = Files.createTempDirectory("instr").toFile().resolve("s")
    private val survey = SurveyFolder.create(dir, SurveyInfo("Instrument test", LocalDate.parse("2026-12-27")))
    private val loop = ManualLoop()
    private val notices = ArrayList<String>()
    /** Raw packets in the order the host reported them saved; each was on disk at that moment. */
    private val savedOnDisk = ArrayList<String>()
    private fun host(folder: SurveyFolder = survey) = SurveyInstrumentHost(folder,
        onRecorded = { r ->
            if (r.outcome == SaveOutcome.SAVED) {
                val raw = r.shot!!.raw!!
                val onDisk = ShotLog(File(dir, SurveyFolder.LOG)).read().entries
                    .filterIsInstance<LogEntry.Reading>().any { it.raw == raw }
                assertTrue(onDisk, "reading reported saved before it was in shots.log")
                savedOnDisk += raw
            }
        },
        stateChanged = { },
        notice = { notices += it })

    private fun reopened() = SurveyFolder.open(dir)
    private fun connect(d: InstrumentDriver) { d.connect(); loop.runDue() }

    // ------------------------------------------------------------------ DistoX

    @Test
    fun distoxShotsBecomeALegAndEachIsAcknowledgedOnlyOnceOnDisk() {
        val sim = SimulatedDistoX(loop)
        val driver = DistoXDriver("DistoX-2412", sim, host(), loop)
        connect(driver)
        assertEquals(LinkState.Connected("DistoX-2412"), driver.state)
        repeat(3) { sim.shoot(); loop.advance(100) }
        val shots = reopened().shots
        assertEquals(3, shots.size, "vector packets are not stored")
        assertTrue(shots.all { it.isLeg && it.from == "0" && it.to == "1" && it.source == "distox-2412" })
        assertTrue(shots.all { it.roll != null && it.raw != null })
        assertEquals(6, sim.acknowledged.size, "every packet, vectors too, was acknowledged")
        assertTrue(sim.queue.isEmpty())
        assertEquals(5.0, shots[0].distance, 0.01)
    }

    @Test
    fun distoxRepeatAfterALostAcknowledgementIsStoredOnce() {
        val sim = SimulatedDistoX(loop)
        val driver = DistoXDriver("DistoX-2412", sim, host(), loop)
        connect(driver)
        sim.loseAcks = 1
        sim.shoot()
        loop.runDue()
        assertEquals(1, survey.shots.size)
        loop.advance(AckingInstrument.RESEND_MS + 100)   // the DistoX sends it again
        loop.advance(1000)
        assertEquals(1, reopened().shots.size, "the repeat is not stored")
        assertTrue(sim.queue.isEmpty(), "and is acknowledged")
    }

    @Test
    fun distoxShotsTakenWhileTheLinkIsDownArriveAfterwardsOnce() {
        val sim = SimulatedDistoX(loop)
        val driver = DistoXDriver("DistoX-2412", sim, host(), loop)
        connect(driver)
        sim.shoot(); loop.runDue()
        // The acknowledgement for the second measurement is lost with the link.
        sim.loseAcks = 1
        sim.shoot(d = 7.0)
        loop.runDue()
        sim.dropLink()
        loop.runDue()
        sim.failOpens = 2
        sim.shoot(d = 9.0); sim.shoot(d = 11.0)
        loop.advance(60_000)
        val shots = reopened().shots
        assertEquals(listOf(5.0, 7.0, 9.0, 11.0), shots.map { Math.round(it.distance * 10) / 10.0 })
        assertTrue(sim.queue.isEmpty())
    }

    @Test
    fun distoxRepeatAfterTheAppRestartsIsStoredOnce() {
        val sim = SimulatedDistoX(loop)
        val first = DistoXDriver("DistoX-2412", sim, host(), loop)
        connect(first)
        sim.loseAcks = 1
        sim.shoot(); loop.runDue()
        // The app stops before the acknowledgement arrives.
        first.disconnect(); loop.runDue()
        val again = reopened()
        val second = DistoXDriver("DistoX-2412", sim, host(again), loop)
        connect(second)
        loop.advance(1000)
        assertEquals(1, reopened().shots.size)
        assertTrue(sim.queue.isEmpty())
    }

    @Test
    fun distoxRemoteCommands() {
        val sim = SimulatedDistoX(loop)
        val driver = DistoXDriver("DistoX-2412", sim, host(), loop)
        connect(driver)
        assertTrue(driver.send(Command.SHOT)); assertTrue(driver.send(Command.LASER)); assertTrue(driver.send(Command.POWER_OFF))
        assertEquals(false, driver.send(Command.SCAN))
        loop.runDue()
        assertEquals(listOf(0x38, 0x36, 0x34), sim.commands)
    }

    @Test
    fun distoxCalibrationShotsAreAcknowledgedAndNotStored() {
        val sim = SimulatedDistoX(loop)
        val driver = DistoXDriver("DistoX-2412", sim, host(), loop)
        connect(driver)
        sim.take(byteArrayOf(0x02, 1, 0, 2, 0, 3, 0, 1))
        sim.take(byteArrayOf(0x83.toByte(), 1, 0, 2, 0, 3, 0, 1))
        loop.advance(100)
        assertTrue(survey.shots.isEmpty())
        assertTrue(sim.queue.isEmpty())
        assertEquals(1, notices.count { "calibration" in it })
    }

    // ------------------------------------------------------------------ an instrument that can't save yet

    @Test
    fun aReadingThatCouldNotBeSavedIsNotAcknowledged() {
        val sim = SimulatedDistoX(loop)
        val held = ArrayList<InstrumentReading>()
        var disk = false
        val fake = object : InstrumentHost {
            override fun record(reading: InstrumentReading): SaveOutcome { held += reading; return SaveOutcome.NOT_SAVED_YET }
            override fun newestReading(source: String) = held.lastOrNull()?.let { NewestReading(it.raw, onDisk = disk) }
            override fun lastSavedTime(source: String, beforeIndex: Long?): ByteArray? = null
            override fun onState(state: LinkState) {}
            override fun onNotice(text: String) {}
        }
        val driver = DistoXDriver("DistoX-2412", sim, fake, loop)
        connect(driver)
        sim.shoot(); loop.runDue()
        assertEquals(1, held.size)
        assertEquals(1, sim.queue.size - 1, "the measurement is still waiting on the DistoX")
        loop.advance(AckingInstrument.RESEND_MS + 10)
        assertEquals(1, held.size, "the repeat is not handed over twice")
        assertEquals(2, sim.queue.size)
        disk = true // the save went through in the meantime
        loop.advance(AckingInstrument.RESEND_MS + 10)
        assertEquals(1, held.size)
        assertTrue(sim.queue.isEmpty(), "acknowledged once on disk, and then the vector packet too")
    }

    // ------------------------------------------------------------------ Cavway

    private fun cavway() = SimulatedBle(loop, Cavway.READ, Cavway.WRITE, setOf(Cavway.READ, Cavway.WRITE),
        // Commands (0x30 to 0x38) never have all of 0x55's bits set; acknowledgements always do.
        isAck = { v -> v.size == 9 && v[6].toInt() and 0x55 == 0x55 },
        ackFits = { head, ack -> (ack[6].toInt() and 0xff) == Cavway.ackByte(head) })

    @Test
    fun cavwayShotsScansMarksAndCalibration() {
        val sim = cavway()
        val driver = CavwayDriver("CavwayX1-0002", sim, host(), loop)
        connect(driver)
        assertEquals(247, sim.mtuAsked)
        repeat(3) { sim.take(Cavway.encodeShot(6.0 + it * 0.001, 45.0, 3.0, timestamp = 1000L + it)) }
        sim.take(Cavway.encodeShot(2.0, 100.0, 0.0, flags = 0x9F, timestamp = 2000))
        sim.take(Cavway.encodeShot(2.5, 110.0, 0.0, flags = 0xBF, timestamp = 2001))
        sim.take(Cavway.encodeShot(3.0, 10.0, 0.0, flags = 0xF5, timestamp = 2002))
        sim.take(Cavway.encodeShot(0.0, 0.0, 0.0, flags = 0xFE).also { it[0] = Cavway.TYPE_CALIBRATION.toByte() })
        loop.advance(500)
        val shots = reopened().shots
        assertEquals(6, shots.size, "calibration samples are not stored")
        assertTrue(shots.take(3).all { it.isLeg && it.to == "1" && it.source == "cavway-x1-0002" })
        assertEquals(2, shots.count { it.kind == ShotKind.SCAN })
        assertEquals("Backsight", shots.last().comment)
        assertTrue(sim.queue.isEmpty(), "everything acknowledged")
        assertEquals(7, sim.acknowledged.size)
    }

    @Test
    fun cavwayRepeatAfterALostAcknowledgementIsStoredOnce() {
        val sim = cavway()
        val driver = CavwayDriver("CavwayX1-0002", sim, host(), loop)
        connect(driver)
        sim.loseAcks = 1
        sim.take(Cavway.encodeShot(6.0, 45.0, 3.0, timestamp = 5))
        loop.advance(AckingInstrument.RESEND_MS + 100)
        sim.dropLink(); loop.advance(5000)
        assertEquals(1, reopened().shots.size)
        assertTrue(sim.queue.isEmpty())
    }

    @Test
    fun cavwayWarningsGoInTheComment() {
        val sim = cavway()
        val driver = CavwayDriver("CavwayX1-0002", sim, host(), loop)
        connect(driver)
        sim.take(Cavway.encodeShot(6.0, 45.0, 3.0, errors = 0xBF))
        loop.advance(100)
        assertEquals("Cavway warning: the two magnetic sensors disagree", reopened().shots.single().comment)
    }

    @Test
    fun cavwayShotTurnsTheLaserOnFirst() {
        val sim = cavway()
        val driver = CavwayDriver("CavwayX1-0002", sim, host(), loop)
        connect(driver)
        driver.send(Command.SHOT)
        loop.advance(1000)
        assertEquals(listOf(Cavway.frame(0x36).toList(), Cavway.frame(0x38).toList()), sim.commands.map { it.toList() })
    }

    // ------------------------------------------------------------------ SAP6

    private fun sap6() = SimulatedBle(loop, Sap.SAP6_LEG, Sap.SAP6_COMMAND, setOf(Sap.SAP6_LEG, Sap.SAP6_COMMAND, Sap.SAP6_NAME),
        isAck = { v -> v.size == 1 && (v[0].toInt() == 0x55 || v[0].toInt() == 0x56) },
        ackFits = { head, ack -> ack[0].toInt() == 0x55 + (head[0].toInt() and 1) })

    @Test
    fun sap6LegsAreStoredAndAcknowledged() {
        val sim = sap6()
        val driver = Sap6Driver("SAP6_AB", sim, host(), loop)
        connect(driver)
        for (i in 0 until 3) sim.take(Sap.encodeLeg(i and 1, 200.0 + i * 0.05, -5.0, 10.0, 8.0 + i * 0.002))
        loop.advance(2000)
        val shots = reopened().shots
        assertEquals(3, shots.size)
        assertTrue(shots.all { it.isLeg && it.source == "sap6-ab" })
        assertTrue(sim.queue.isEmpty())
    }

    @Test
    fun sap6RepeatIsStoredOnceAndWritesAreSpacedOut() {
        val sim = sap6()
        val driver = Sap6Driver("SAP6_AB", sim, host(), loop)
        connect(driver)
        sim.loseAcks = 1
        sim.take(Sap.encodeLeg(0, 10.0, 1.0, 0.0, 3.0))
        driver.send(Command.LASER)
        loop.advance(AckingInstrument.RESEND_MS + 1000)
        assertEquals(1, reopened().shots.size)
        assertTrue(sim.queue.isEmpty())
        val gaps = sim.writeTimes.zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { it >= Sap6Driver.WRITE_GAP_MS }, "writes $gaps ms apart")
        assertEquals(listOf(listOf(Sap.LASER_ON.toByte())), sim.commands.map { it.toList() })
    }

    // ------------------------------------------------------------------ SAP5

    @Test
    fun sap5ShotsAreStoredWithoutAcknowledgements() {
        val writes = ArrayList<ByteArray>()
        var cb: GattCallback? = null
        val link = object : GattLink {
            override fun open(callback: GattCallback, waitForDevice: Boolean) { cb = callback; callback.onReady(setOf(Sap.SAP5_TX)) }
            override fun subscribe(service: UUID, characteristic: UUID) {}
            override fun write(service: UUID, characteristic: UUID, value: ByteArray) { writes += value }
            override fun close() { cb = null }
        }
        val driver = Sap5Driver("Shetland_HG", link, host(), loop)
        connect(driver)
        // 40 m, with the SAP5's bit 16 set; sequence 0. Then the same packet again, then a new one.
        val far = byteArrayOf(0x41, 0x40, 0x9C.toByte(), 0x00, 0xC0.toByte(), 0x00, 0x20, 0x00)
        cb!!.onValue(Sap.SAP5_TX, far); loop.runDue()
        cb!!.onValue(Sap.SAP5_TX, far); loop.runDue()
        cb!!.onValue(Sap.SAP5_TX, DistoX.encodeMeasurement(1, 3.0, 10.0, 0.0)); loop.runDue()
        val shots = reopened().shots
        assertEquals(listOf(40.0, 3.0), shots.map { Math.round(it.distance * 1000) / 1000.0 })
        assertEquals(270.0, shots[0].azimuth, 1e-6)
        assertEquals("sap5-hg", shots[0].source)
        assertTrue(writes.isEmpty(), "the SAP5 is never written to")
        assertEquals(false, driver.send(Command.SHOT))
    }
}
