package hu.matepazy.menetrendgo

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** One published run of a decorated vehicle. [date] null with [daily] runs every day of the vehicle's season. */
data class LightTrip(val trip: String, val date: LocalDate?, val daily: Boolean, val departure: LocalTime?, val arrival: LocalTime?) {
    val key = lightTripKey(trip)
}

/** A seasonal, festively lit vehicle (fényjármű) as MÁV announces it: who it is, when it runs, which runs it takes. */
data class LightVehicle(val id: String, val name: String, val mode: String, val kind: String, val description: String,
    val from: LocalDate, val until: LocalDate, val vehicleIds: List<String>, val trips: List<LightTrip>,
    /** Words MÁV uses for this vehicle in its trip notices ("Fénymozdony."), compared without accents or case. */
    val alertWords: List<String> = emptyList()) {
    fun inSeason(day: LocalDate) = !day.isBefore(from) && !day.isAfter(until)
}

/** How we know, strongest first: the provider reported the decorated vehicle itself, MÁV's notice on the trip
 * names it, or only the roster MÁV announced on its website plans it. */
enum class LightEvidence { Vehicle, Notice, Roster }

data class LightMatch(val vehicle: LightVehicle, val evidence: LightEvidence) {
    val confirmed get() = evidence == LightEvidence.Vehicle
}

/** The bundled or downloaded fényjármű list. Matching is pure so JVM tests can cover it. */
data class LightCatalog(val updated: LocalDate?, val vehicles: List<LightVehicle>) {
    companion object {
        const val SCHEMA = 1
        val Empty = LightCatalog(null, emptyList())
        /** Words a rider may type on the live map to find every decorated vehicle at once. */
        val searchWords = listOf("fényjárművek", "fényvonatok", "fénybuszok", "fények", "karácsonyi", "ünnepi", "mikulás")

        fun parse(text: String): LightCatalog {
            val root = JSONObject(text)
            require(root.optInt("schema") == SCHEMA) { "Unsupported fényjármű schema" }
            return LightCatalog(root.optString("updated").takeIf { it.isNotBlank() }?.let(LocalDate::parse),
                root.array("vehicles").map { v ->
                    LightVehicle(v.getString("id"), v.getString("name"), v.optString("mode"), v.optString("kind"),
                        v.optString("description"), LocalDate.parse(v.getString("from")), LocalDate.parse(v.getString("until")),
                        v.optJSONArray("vehicleIds")?.let { ids -> (0 until ids.length()).map { lightVehicleKey(ids.getString(it)) } }
                            .orEmpty().filter { it.length >= 4 },
                        v.array("trips").map { t ->
                            LightTrip(t.getString("trip"), t.optString("date").takeIf { it.isNotBlank() }?.let(LocalDate::parse),
                                t.optBoolean("daily"), t.optString("dep").takeIf { it.isNotBlank() }?.let(::lightTime),
                                t.optString("arr").takeIf { it.isNotBlank() }?.let(::lightTime))
                        },
                        v.optJSONArray("alertWords")?.let { words -> (0 until words.length()).map { lightWordKey(words.getString(it)) } }
                            .orEmpty().filter { it.length >= 4 })
                })
        }
    }

    /** A live map vehicle at [now]. The decorated vehicle's own number wins over the roster: when it is
     * known and the provider reports a different vehicle on a rostered run, that run was swapped. */
    fun match(vehicle: Vehicle, now: Instant): LightMatch? =
        match(vehicle.mode, vehicle.name, vehicle.registration, vehicle.uicCode, now)

    /** A planned journey leg: the live vehicle on it, then MÁV's notices on the trip, then the roster by trip number. */
    fun match(leg: Leg, live: Vehicle?): LightMatch? {
        val at = Instant.ofEpochMilli(leg.start)
        val identified = match(leg.mode, "", live?.registration.orEmpty(), live?.uicCode.orEmpty(), at)
        return identified ?: notice(leg.mode, leg.alerts.flatMap { listOf(it.header, it.description) }, at)
            ?: match(leg.mode, leg.tripShortName.ifBlank { leg.route }, live?.registration.orEmpty(), live?.uicCode.orEmpty(), at)
    }

    /** MÁV marks decorated runs with trip notices such as "Fénymozdony.". A vehicle's own words name it;
     * a general "fény…" word picks the in-season vehicle of the same kind. */
    fun notice(mode: String, texts: List<String>, at: Instant): LightMatch? {
        val text = texts.joinToString(" ") { lightWordKey(it) }
        if ("feny" !in text && "mikulas" !in text) return null
        val day = at.atZone(Budapest).toLocalDate()
        val current = vehicles.filter { (it.inSeason(day) || it.inSeason(day.minusDays(1))) && sameModeFamily(it.mode, mode) }
        current.firstOrNull { v -> v.alertWords.any { it in text } }?.let { return LightMatch(it, LightEvidence.Notice) }
        if (!Regex("feny ?(mozdony|vonat|motorvonat|busz|autobusz|hev|jarmu)").containsMatchIn(text)) return null
        return current.firstOrNull()?.let { LightMatch(it, LightEvidence.Notice) }
    }

    /** A departure-board row: its label is the provider's trip short name. */
    fun match(departure: StopDeparture): LightMatch? =
        match(departure.leg.mode, departure.leg.route, "", "", Instant.ofEpochMilli(departure.time.scheduled))

    fun match(mode: String, tripName: String, registration: String, uicCode: String, at: Instant): LightMatch? {
        if (vehicles.isEmpty()) return null
        val day = at.atZone(Budapest).toLocalDate()
        val plate = lightVehicleKey(registration)
        val uic = uicCode.filter(Char::isDigit)
        fun identifies(v: LightVehicle) = v.vehicleIds.any { id -> id == plate || (id.all(Char::isDigit) && id.length >= 6 && id in uic) }
        vehicles.firstOrNull { v -> (v.inSeason(day) || v.inSeason(day.minusDays(1))) && identifies(v) }?.let { return LightMatch(it, LightEvidence.Vehicle) }
        val key = lightTripKey(tripName)
        if (key.isEmpty()) return null
        val reported = plate.isNotEmpty() || uic.isNotEmpty()
        return vehicles.firstOrNull { v ->
            sameModeFamily(v.mode, mode) && !(reported && v.vehicleIds.isNotEmpty()) &&
                v.trips.any { it.key == key && runs(v, it, at) }
        }?.let { LightMatch(it, LightEvidence.Roster) }
    }

    /** Extra live-map search fields for a matched vehicle: its name, its kind and the season's words. */
    fun searchLabels(match: LightMatch): List<String> = listOf(match.vehicle.name, match.vehicle.kind) + searchWords

    /** True while a run's service day or the night after it covers [at], with room for delays. */
    private fun runs(vehicle: LightVehicle, trip: LightTrip, at: Instant): Boolean {
        val day = at.atZone(Budapest).toLocalDate()
        return listOf(day, day.minusDays(1)).any { service ->
            val scheduled = trip.date?.let { it == service } ?: (trip.daily && vehicle.inSeason(service))
            if (!scheduled) return@any false
            val dep = trip.departure ?: return@any service == day
            val arr = trip.arrival ?: dep
            val start = service.atTime(dep).atZone(Budapest).toInstant().minusSeconds(90 * 60)
            val endDay = if (arr.isBefore(dep)) service.plusDays(1) else service
            val end = endDay.atTime(arr).atZone(Budapest).toInstant().plusSeconds(3 * 3600)
            !at.isBefore(start) && !at.isAfter(end)
        }
    }
}

/** "2617 személyvonat" → 2617, "318/0044" → 318/44, "H1328 HÉV" → H1328: the run number without words or padding. */
internal fun lightTripKey(name: String): String {
    val match = Regex("^\\s*([A-Za-z]?)0*(\\d+)(?:\\s*/\\s*0*(\\d+))?").find(name) ?: return ""
    val (prefix, number, run) = match.destructured
    return prefix.uppercase() + number + if (run.isNotEmpty()) "/$run" else ""
}

/** Notice words compare without accents, case or punctuation: "Fény-Bz" → "feny bz". */
internal fun lightWordKey(value: String): String = stationSearchKey(value).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

/** Plates and vehicle numbers compare without spaces, dashes or case. */
internal fun lightVehicleKey(value: String): String = value.uppercase().filter(Char::isLetterOrDigit)

private fun lightTime(value: String): LocalTime {
    val (h, m) = value.split(':').map(String::toInt)
    return LocalTime.of(h % 24, m)
}

private fun sameModeFamily(a: String, b: String): Boolean {
    fun family(mode: String) = when (mode) {
        "RAIL", "TRAMTRAIN" -> "rail"
        "COACH", "BUS", "RAIL_REPLACEMENT_BUS", "TROLLEYBUS" -> "bus"
        else -> mode
    }
    return a.isBlank() || b.isBlank() || family(a) == family(b)
}
