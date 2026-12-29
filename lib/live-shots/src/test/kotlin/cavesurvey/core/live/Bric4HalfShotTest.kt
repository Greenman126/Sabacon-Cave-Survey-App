package cavesurvey.core.live

import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.Bric4
import cavesurvey.core.instrument.Bric4Driver
import cavesurvey.core.instrument.GattCallback
import cavesurvey.core.instrument.GattLink
import cavesurvey.core.instrument.SimulatedBric4
import cavesurvey.core.store.SurveyFolder
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The link drops after a shot's first packet: what arrived is kept at once, without its shot
 * number. When the link comes back and the BRIC4's memory sends the shot again whole, the
 * stored shot must end up with its number and roll, and be stored only once.
 */
class Bric4HalfShotTest {
    /** Passes everything through to the simulator, but can cut the link just after a primary packet. */
    private class CuttingLink(val sim: SimulatedBric4) : GattLink {
        var cutAfterPrimary = false
        private var cb: GattCallback? = null
        override fun open(callback: GattCallback, waitForDevice: Boolean) {
            cb = callback
            sim.open(object : GattCallback {
                override fun onReady(characteristics: Set<UUID>) { if (cb === callback) callback.onReady(characteristics) }
                override fun onValue(characteristic: UUID, value: ByteArray) {
                    if (cb !== callback) return
                    callback.onValue(characteristic, value)
                    if (cutAfterPrimary && characteristic == Bric4.PRIMARY) {
                        cutAfterPrimary = false
                        cb = null
                        callback.onLost("link lost")
                    }
                }
                override fun onLost(reason: String) { if (cb === callback) callback.onLost(reason) }
            }, waitForDevice)
        }
        override fun subscribe(service: UUID, characteristic: UUID) = sim.subscribe(service, characteristic)
        override fun write(service: UUID, characteristic: UUID, value: ByteArray) = sim.write(service, characteristic, value)
        override fun close() { cb = null; sim.close() }
    }

    @Test
    fun aShotCutOffAfterItsFirstPacketIsCompletedFromMemory() {
        val dir = Files.createTempDirectory("half").toFile().resolve("s")
        val survey = SurveyFolder.create(dir, SurveyInfo("half", LocalDate.parse("2026-12-22")))
        val loop = ManualLoop()
        val sim = SimulatedBric4("BRIC4_1234")
        val link = CuttingLink(sim)
        val host = SurveyInstrumentHost(survey, onRecorded = {}, stateChanged = {}, notice = {})
        val driver = Bric4Driver("BRIC4_1234", link, host, loop)
        driver.connect(); loop.runDue()
        repeat(2) { sim.takeShot(); loop.runDue() }
        link.cutAfterPrimary = true
        sim.takeShot(); loop.runDue()         // shot 3: only its first packet arrives
        loop.advance(30_000)                  // reconnects and catches up from memory
        sim.takeShot(); loop.runDue()         // shot 4 shows nothing is missing
        loop.advance(10_000)
        val shots = SurveyFolder.open(dir).shots.filter { !it.deleted }
        assertEquals(4, shots.size, "each shot once: ${shots.map { it.index }}")
        val third = shots[2]
        assertEquals(3L, third.index, "the cut-off shot got its number from memory")
        assertNotNull(third.roll, "and its roll")
    }
}
