package cavesurvey.core.instrument

import java.util.UUID

/**
 * Picks the driver for a device from the name it advertises, or the service it advertises
 * when it sends no name. Adding an instrument means adding one [Kind] here and its driver.
 *
 * Most instruments use Bluetooth Low Energy and are found by a BLE search. The DistoX X310
 * uses classic Bluetooth, so it is found among the paired devices and by a classic search.
 */
object InstrumentRegistry {
    enum class Transport { BLE, CLASSIC }

    class Kind(
        val label: String,
        val transport: Transport,
        val matches: (name: String?, services: List<UUID>) -> Boolean,
        /** Makes the driver over a BLE link; null for classic instruments. */
        val makeBle: ((name: String, link: GattLink, host: InstrumentHost, loop: DriverLoop) -> InstrumentDriver)? = null,
        /** Makes the driver over a classic serial link; null for BLE instruments. */
        val makeClassic: ((name: String, link: ByteLink, host: InstrumentHost, loop: DriverLoop) -> InstrumentDriver)? = null,
    ) {
        /** Kept for the BRIC4's tests and the practice instrument: makes a BLE driver. */
        val make: (name: String, link: GattLink, host: InstrumentHost, loop: DriverLoop) -> InstrumentDriver
            get() = makeBle ?: error("$label isn't a Bluetooth LE instrument")
    }

    private fun String?.startsWithAny(prefixes: List<String>) = this != null && prefixes.any { startsWith(it, ignoreCase = true) }

    val BRIC4 = Kind(
        label = "BRIC4",
        transport = Transport.BLE,
        matches = { name, services ->
            name?.startsWith(Bric4.NAME_PREFIX) == true ||
                // No name in the advert: the BRIC4 measurement service is enough.
                (name.isNullOrBlank() && Bric4.MEAS_SERVICE in services)
        },
        makeBle = { name, link, host, loop -> Bric4Driver(name, link, host, loop) },
    )

    val DISTOX = Kind(
        label = "DistoX",
        transport = Transport.CLASSIC,
        matches = { name, _ -> name.startsWithAny(listOf(DistoX.NAME_PREFIX)) },
        makeClassic = { name, link, host, loop -> DistoXDriver(name, link, host, loop) },
    )

    val CAVWAY = Kind(
        label = "Cavway",
        transport = Transport.BLE,
        // The Cavway's service is the common Nordic UART service, which many other devices
        // offer too (the SAP5 among them), so only the name tells it apart.
        matches = { name, _ -> name.startsWithAny(Cavway.NAME_PREFIXES) },
        makeBle = { name, link, host, loop -> CavwayDriver(name, link, host, loop) },
    )

    val SAP5 = Kind(
        label = "SAP5",
        transport = Transport.BLE,
        matches = { name, _ -> name.startsWithAny(listOf(Sap.SAP5_PREFIX)) },
        makeBle = { name, link, host, loop -> Sap5Driver(name, link, host, loop) },
    )

    val SAP6 = Kind(
        label = "SAP6",
        transport = Transport.BLE,
        matches = { name, services ->
            name.startsWithAny(listOf(Sap.SAP6_PREFIX)) || (name.isNullOrBlank() && Sap.SAP6_SERVICE in services)
        },
        makeBle = { name, link, host, loop -> Sap6Driver(name, link, host, loop) },
    )

    val kinds: List<Kind> = listOf(BRIC4, DISTOX, CAVWAY, SAP5, SAP6)

    /** The instrument [name] (and [services], for BLE) belongs to, among those using [transport]. */
    fun identify(name: String?, services: List<UUID> = emptyList(), transport: Transport = Transport.BLE): Kind? =
        kinds.firstOrNull { it.transport == transport && it.matches(name, services) }

    /** Every instrument kind the app knows, for "Switch the … on" messages. */
    val labels: String get() = "BRIC4, DistoX, Cavway or SAP"
}
