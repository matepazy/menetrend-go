package hu.matepazy.menetrendgo

/** Székesfehérvár local buses that take contactless bank cards on board (Pay&Go), known by plate:
 * the articulated Mercedes buses (RVY-xxx) and the electric Ikarus 120e buses (AA CM-5xx).
 * Pay&Go is the city's own fare system, so a listed bus counts only while it is in Székesfehérvár. */
internal object PayAndGo {
    /** Plates added by hand beyond the two series (currently none), written as on the bus: "ABC-123". */
    val PAY_AND_GO_EXTRA: Set<String> = emptySet()
    private val series = listOf(Regex("RVY\\d{3}"), Regex("AACM5\\d{2}"))
    private val extra = PAY_AND_GO_EXTRA.map(::lightVehicleKey).toSet()
    /** Words a rider may type on the live map to find every Pay&Go bus. */
    val searchWords = listOf("Pay&Go", "paygo", "bankkártya", "bankkártyás fizetés")

    fun plate(registration: String): Boolean {
        val key = lightVehicleKey(registration)
        return key.isNotEmpty() && (key in extra || series.any { it.matches(key) })
    }

    fun inSzekesfehervar(lat: Double, lon: Double) = lat in 47.12..47.26 && lon in 18.30..18.53

    fun supports(vehicle: Vehicle): Boolean =
        (vehicle.mode == "BUS" || vehicle.mode == "COACH") && inSzekesfehervar(vehicle.lat, vehicle.lon) && plate(vehicle.registration)

    /** A journey leg on a bus serving Székesfehérvár, whose vehicle reported [registration]. */
    fun supports(leg: Leg, registration: String?): Boolean =
        (leg.mode == "BUS" || leg.mode == "COACH") && !registration.isNullOrBlank() && plate(registration) &&
            listOf(leg.from, leg.to).any { inSzekesfehervar(it.lat, it.lon) }

    /** The leg's provider services, with Pay&Go added as an onboard facility when its vehicle takes cards. */
    fun services(leg: Leg, registration: String?): List<MavService> =
        if (supports(leg, registration)) leg.services + MavService(SERVICE_NAME, null, "MenetrendGO", null, null,
            leg.from.name, leg.to.name, icon = R.drawable.ic_pay_and_go) else leg.services

    const val SERVICE_NAME = "Pay&Go: a járművön érintéses bankkártyával is fizethetsz"

    fun searchLabels(vehicle: Vehicle): List<String> = if (supports(vehicle)) searchWords else emptyList()
}
