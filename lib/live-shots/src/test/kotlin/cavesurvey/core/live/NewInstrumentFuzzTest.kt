package cavesurvey.core.live

import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.Cavway
import cavesurvey.core.instrument.CavwayDriver
import cavesurvey.core.instrument.InstrumentDriver
import cavesurvey.core.instrument.Sap
import cavesurvey.core.instrument.Sap6Driver
import cavesurvey.core.instrument.DistoXDriver
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Shots taken on a DistoX, a Cavway and a SAP6 while acknowledgements are lost, the link
 * drops and the app stops and starts again at random. Every shot must end up in the survey
 * exactly once.
 */
class NewInstrumentFuzzTest {

    private class Run(val seed: Int) {
        val dir: File = Files.createTempDirectory("fuzz").toFile().resolve("s")
        val loop = ManualLoop()
        val random = Random(seed)
        init { SurveyFolder.create(dir, SurveyInfo("Fuzz", LocalDate.parse("2026-12-27"))) }
        fun host() = SurveyInstrumentHost(SurveyFolder.open(dir), onRecorded = {}, stateChanged = {}, notice = {})
    }

    private fun fuzz(
        seed: Int,
        sim: (ManualLoop) -> AckingInstrument,
        driver: (AckingInstrument, Run) -> InstrumentDriver,
        shoot: (AckingInstrument, Int) -> Unit,
        drop: (AckingInstrument) -> Unit,
        measurementsPerShot: Int,
    ) {
        val run = Run(seed)
        val s = sim(run.loop)
        var d = driver(s, run)
        d.connect(); run.loop.runDue()
        val shots = 60
        for (i in 0 until shots) {
            if (run.random.nextInt(4) == 0) s.loseAcks++
            shoot(s, i)
            run.loop.advance(run.random.nextLong(10, 3000))
            when (run.random.nextInt(10)) {
                0 -> { drop(s); run.loop.advance(run.random.nextLong(0, 20_000)) }
                1 -> {
                    // The app stops and starts again with the survey read back from disk.
                    d.disconnect(); run.loop.runDue()
                    d = driver(s, run)
                    d.connect(); run.loop.runDue()
                }
            }
        }
        s.loseAcks = 0
        run.loop.advance(120_000)
        assertTrue(s.queue.isEmpty(), "seed $seed: the instrument still holds ${s.queue.size} packets")
        val stored = SurveyFolder.open(run.dir).shots
        assertEquals(shots, stored.size, "seed $seed: every shot stored once")
        assertEquals(stored.size, stored.mapNotNull { it.raw }.toSet().size, "seed $seed: nothing stored twice")
        assertTrue(measurementsPerShot >= 1)
    }

    @Test
    fun distox() {
        for (seed in 1..8) fuzz(seed,
            sim = { SimulatedDistoX(it) },
            driver = { s, run -> DistoXDriver("DistoX-0042", s as SimulatedDistoX, run.host(), run.loop) },
            shoot = { s, i -> (s as SimulatedDistoX).shoot(d = 2.0 + i, az = (i * 37.0) % 360) },
            drop = { (it as SimulatedDistoX).dropLink() },
            measurementsPerShot = 1)
    }

    @Test
    fun cavway() {
        for (seed in 1..8) fuzz(seed,
            sim = {
                SimulatedBle(it, Cavway.READ, Cavway.WRITE, setOf(Cavway.READ, Cavway.WRITE),
                    isAck = { v -> v.size == 9 && v[6].toInt() and 0x55 == 0x55 },
                    ackFits = { head, ack -> (ack[6].toInt() and 0xff) == Cavway.ackByte(head) })
            },
            driver = { s, run -> CavwayDriver("CavwayX1-0002", s as SimulatedBle, run.host(), run.loop) },
            shoot = { s, i -> s.take(Cavway.encodeShot(2.0 + i, (i * 37.0) % 360, 1.0, timestamp = 1000L + i)) },
            drop = { (it as SimulatedBle).dropLink() },
            measurementsPerShot = 1)
    }

    @Test
    fun sap6() {
        for (seed in 1..8) {
            var seq = 0
            fuzz(seed,
                sim = {
                    SimulatedBle(it, Sap.SAP6_LEG, Sap.SAP6_COMMAND, setOf(Sap.SAP6_LEG, Sap.SAP6_COMMAND),
                        isAck = { v -> v.size == 1 && (v[0].toInt() == 0x55 || v[0].toInt() == 0x56) },
                        ackFits = { head, ack -> ack[0].toInt() == 0x55 + (head[0].toInt() and 1) })
                },
                driver = { s, run -> Sap6Driver("SAP6_AB", s as SimulatedBle, run.host(), run.loop) },
                shoot = { s, i -> s.take(Sap.encodeLeg(seq, (i * 37.0) % 360, 1.0, 0.0, 2.0 + i)); seq = seq xor 1 },
                drop = { (it as SimulatedBle).dropLink() },
                measurementsPerShot = 1)
        }
    }
}
