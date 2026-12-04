package hu.matepazy.menetrendgo

import org.json.JSONArray
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter

val Budapest: ZoneId = ZoneId.of("Europe/Budapest")
fun timeLabel(millis: Long): String = Instant.ofEpochMilli(millis).atZone(Budapest).format(DateTimeFormatter.ofPattern("HH:mm"))
fun dayLabel(millis: Long, today: LocalDate = LocalDate.now(Budapest)): String {
    val date=Instant.ofEpochMilli(millis).atZone(Budapest).toLocalDate()
    return when(date) {today->"";today.plusDays(1)->"Holnap";else->date.format(DateTimeFormatter.ofPattern("yyyy. MM. dd."))}
}
fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.array(key: String): List<JSONObject> = optJSONArray(key)?.objects().orEmpty()
/** Station ids carry their source: "mav:<MÁVPlusz gtfsId>", "gtfs:<offline feed stop id>", "osm:<place>";
 * "" is a plain coordinate. A bare id is a MÁVPlusz id stored before namespacing. */
internal object StationIds {
    private val sources = setOf("mav", "gtfs", "osm", "utas")
    fun source(id: String): String? = when {
        id.isBlank() -> null
        id.substringBefore(':', "") in sources -> id.substringBefore(':')
        else -> "mav"
    }
    /** The id the source itself uses. */
    fun local(id: String): String = if (id.substringBefore(':', "") in sources) id.substringAfter(':') else id
    fun mav(id: String): String = if (id.isBlank()) "" else "mav:$id"
    fun gtfs(id: String): String = if (id.isBlank()) "" else "gtfs:$id"
    /** Schema 1 → 2: bare ids become MÁVPlusz ids; namespaced ids and coordinates stay. */
    fun migrate(id: String): String = if (id.isBlank() || id.substringBefore(':', "") in sources) id else mav(id)
}

data class Station(val id: String, val name: String, val lat: Double, val lon: Double,
    val type: String = "", val modes: List<String> = emptyList(), val platform: String = "",
    // Monotonic time for a one-shot current location. Never persisted with saved stops.
    val currentLocationCalculatedAt: Long? = null,
    // Secondary line for OpenStreetMap places (kind · town, street); empty for provider stops.
    val detail: String = "") {
    val source get() = StationIds.source(id)
    /** The id the station's own source uses, for requests to that source. */
    val localId get() = StationIds.local(id)
    val townName get() = name.substringBefore(',').trim()
    val stopName get() = name.substringAfter(',', "").trim()
    fun json() = JSONObject().put("id", id).put("name", name).put("lat", lat).put("lon", lon)
        .put("type", type).put("modes", JSONArray(modes)).put("platformCode", platform)
        .apply { if (detail.isNotBlank()) put("detail", detail) }
    companion object {
    /** A station from MÁVPlusz JSON, whose ids are bare provider ids. */
    fun parseMav(o: JSONObject): Station = parse(o).let { it.copy(id = StationIds.mav(it.id)) }
    /** A station as the app stores it: the id is kept as written. */
    fun parse(o: JSONObject): Station {
        val modes=o.optJSONArray("modes")
        return Station(o.optString("id").ifBlank {o.optString("gtfsId").ifBlank { o.optJSONObject("stop")?.optString("gtfsId").orEmpty() }}, o.getString("name"), o.getDouble("lat"), o.getDouble("lon"),
            o.optString("type"), if(modes==null) emptyList() else (0 until modes.length()).map {modes.getString(it)},
            (o.optJSONObject("stop") ?: o).optString("platformCode").trim().takeUnless {it.equals("null",ignoreCase=true)}.orEmpty(),
            detail=o.optString("detail"))
    } }
}
data class Recent(val from: Station, val to: Station) {
    fun json() = JSONObject().put("from", from.json()).put("to", to.json())
}
data class Vehicle(val id: String, val name: String, val headsign: String, val mode: String, val lat: Double, val lon: Double,
    val routeColor: String = "", val category: String = "", val routeLongName: String = "",
    val heading: Double? = null, val model: String = "", val registration: String = "", val uicCode: String = "",
    val routeShortName: String = "", val vehicleId: String = "", val agencyName: String = "", val routeLogo: RouteLogo? = null,
    val positionUpdatedSeconds: Long? = null, val speedMetersPerSecond: Double? = null,
    val sources: Int = VehicleSources.MAV, val utasTrip: UtasTripRef? = null) {
    val mavTripId: String? get() = id.takeUnless { it.isBlank() || it.startsWith("utas:") }
        ?: utasTrip?.id?.let(::utasOtpTripId)
    val hasTimetable: Boolean get() = mavTripId != null || utasTrip != null
    val modelAndRegistration: String get() {
        val modelName=model.trim()
        val plate=registration.trim()
        return when {
            modelName.isEmpty() -> plate
            plate.isEmpty() -> modelName
            else -> "$modelName ($plate)"
        }
    }
    fun badgeLeg(): Leg {
        val point = Station("", "", lat, lon)
        return Leg(mode, 0, 0, point, point, name, id, true, 0, emptyList(), "", routeColor, category, headsign, routeLongName,
            routeLogo=routeLogo, routeShortName=routeShortName)
    }
}
data class UtasTripRef(val id: String, val serviceDate: LocalDate?, val vehicleId: String)
data class Leg(val mode: String, val start: Long, val end: Long, val from: Station, val to: Station,
    val route: String, val tripId: String, val realTime: Boolean, val departureDelay: Int,
    val intermediate: List<Station>, val geometry: String,
    val routeColor: String = "", val category: String = "", val headsign: String = "", val routeLongName: String = "", val agencyName: String = "", val arrivalDelay: Int = 0,
    val services: List<MavService> = emptyList(), val routeLogo: RouteLogo? = null, val alerts: List<MavAlert> = emptyList(),
    val routeShortName: String = "",
    // The provider's run number ("2617 személyvonat", "318/44"); a bus route name alone does not identify the run.
    val tripShortName: String = "") {
    val walking get() = mode == "WALK"
    val departureTime get() = ServiceTime.fromEstimate(start, departureDelay, realTime && !walking)
    val arrivalTime get() = ServiceTime.fromEstimate(end, arrivalDelay, realTime && !walking)
    companion object {
        /** [namespacedIds]: the JSON was written by the app with namespaced station ids (idSchema 2);
         * otherwise it is a MÁVPlusz itinerary with bare ids. */
        fun parse(o: JSONObject, namespacedIds: Boolean = false): Leg {
            val station: (JSONObject) -> Station = if (namespacedIds) Station::parse else Station::parseMav
            val route = o.optJSONObject("route") ?: JSONObject()
            val trip = o.optJSONObject("trip") ?: JSONObject()
            return Leg(o.optString("mode"), o.getLong("startTime"), o.getLong("endTime"),
                station(o.getJSONObject("from")), station(o.getJSONObject("to")),
                route.optString("shortName").ifBlank { trip.optString("tripShortName").ifBlank { o.optString("mode") } },
                trip.optString("gtfsId"), o.optBoolean("realTime"), o.optInt("departureDelay"),
                o.array("intermediateStops").map(station), o.optJSONObject("legGeometry")?.optString("points").orEmpty(),
                route.optString("color"), trip.optString("trainCategoryName"), trip.optString("tripHeadsign"), route.optString("longName"), route.optJSONObject("agency")?.optString("name").orEmpty(),o.optInt("arrivalDelay"),MavService.parseAll(o),RouteLogo.parse(route),
                MavAlert.parseAll(o, o.getLong("startTime"), o.getLong("endTime")),
                tripShortName = trip.optString("tripShortName").takeUnless { it == "null" }.orEmpty())
        }
    }
}
data class Journey(val duration: Int, val legs: List<Leg>, val rawGraphQl: String? = null,
    val providerFilters: Set<SearchFilter> = emptySet(), val fetchedAt: Long = 0L,
    // The provider itinerary after normalization, kept so a saved journey can be restored in full.
    val itineraryJson: String? = null,
    // Planned on the device from downloaded timetables: scheduled times only, no provider services or alerts.
    val offline: Boolean = false) {
    val minutes get() = (duration+59)/60
    val start get() = legs.first().start
    val end get() = legs.last().end
    // Result endpoints describe boarding/alighting, excluding access and egress walks.
    val boardingLeg get() = legs.firstOrNull { !it.walking } ?: legs.first()
    val alightingLeg get() = legs.lastOrNull { !it.walking } ?: legs.last()
    val serviceMinutes get() = ((alightingLeg.end - boardingLeg.start + 59_999) / 60_000).toInt()
    val key get() = legs.joinToString("|") { "${it.tripId}:${it.departureTime.scheduled}:${it.from.name}" }
    val changes get() = (legs.count { !it.walking } - 1).coerceAtLeast(0)
    companion object {
        /** Station ids in app-written itineraries ([ID_SCHEMA]) are kept; MÁVPlusz itineraries get the "mav:" namespace. */
        const val ID_SCHEMA = 2
        fun parse(o: JSONObject): Journey {
            val namespaced = o.optInt("idSchema") >= ID_SCHEMA
            return Journey(o.optInt("duration"), o.array("legs").map { Leg.parse(it, namespaced) })
        }
    }
}
data class Pass(val id: String, val county: String?, val starts: LocalDate, val expires: LocalDate,
                val localCity: String? = null, val thirtyDays: Boolean = expires == starts.plusDays(29)) {
    val name get() = localCity?.let { "$it · helyi bérlet" } ?: county?.let { "$it megyebérlet" } ?: "Országbérlet"
    fun json() = JSONObject().put("id", id).put("county", county ?: "").put("starts", starts.toString()).put("expires", expires.toString())
        .put("localCity", localCity ?: "").put("thirtyDays", thirtyDays)
    fun validAt(millis: Long): Boolean {
        val day = Instant.ofEpochMilli(millis).atZone(Budapest).toLocalDate()
        return !day.isBefore(starts) && !day.isAfter(expires)
    }
    companion object {
        fun parse(o: JSONObject): Pass {
            val starts = LocalDate.parse(o.getString("starts"))
            val expires = LocalDate.parse(o.getString("expires"))
            return Pass(o.getString("id"), o.optString("county").ifBlank { null }, starts, expires,
                o.optString("localCity").ifBlank { null }, o.optBoolean("thirtyDays", expires == starts.plusDays(29)))
        }
    }
}
data class PassAdvice(val title: String, val detail: String, val confirmed: Boolean = false)

