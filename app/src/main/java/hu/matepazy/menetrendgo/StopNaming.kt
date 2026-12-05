package hu.matepazy.menetrendgo

import java.io.Reader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/** MÁVPlusz stops bundled in assets/offline/mav-stops.tsv (built by scripts/build_mav_stop_index.py from the
 * MÁV-family GTFS feeds): railway stations with their "1:…" ids and street stops with their "hkir:…" ids,
 * named the MÁVPlusz way ("Town, stop"). Coordinates are degrees × 1e5. */
class MavStopIndex(val ids: Array<String>, val names: Array<String>, val lat: IntArray, val lon: IntArray, val rail: BooleanArray) {
    val size get() = ids.size
    private val grid = HashMap<Long, MutableList<Int>>().also { grid ->
        for (i in ids.indices) grid.getOrPut(cell(lat[i], lon[i])) { ArrayList(4) } += i
    }
    /** Every town (the part before the comma, without a district in brackets), normalized. */
    internal val towns: Set<String> = names.mapNotNullTo(HashSet()) { name ->
        name.substringBefore(',', "").takeIf { it.isNotEmpty() }?.let { StopNaming.key(StopNaming.baseTown(it)) }
    }
    /** Stop names that MÁVPlusz writes in lower case after the town ("vasútállomás", "posta"), normalized. */
    internal val lowercase: Set<String> = HashMap<String, IntArray>().also { counts ->
        for (name in names) {
            val stop = name.substringAfter(", ", "").takeIf { it.isNotEmpty() } ?: continue
            counts.getOrPut(StopNaming.key(stop)) { IntArray(2) }[if (stop[0].isLowerCase()) 0 else 1]++
        }
    }.filterValues { it[0] >= 3 && it[0] > it[1] }.keys

    /** Index entries within [radius] metres, nearest first. */
    fun near(latitude: Double, longitude: Double, radius: Double): List<Pair<Int, Double>> {
        val la = (latitude * 1e5).toInt(); val lo = (longitude * 1e5).toInt()
        val span = (radius / CELL_METERS).toInt() + 1
        val cy = Math.floorDiv(la, CELL); val cx = Math.floorDiv(lo, CELL)
        val out = ArrayList<Pair<Int, Double>>()
        for (dy in -span..span) for (dx in -span..span) grid[key(cy + dy, cx + dx)]?.forEach { i ->
            val d = StopNaming.metres(latitude, longitude, lat[i] / 1e5, lon[i] / 1e5)
            if (d <= radius) out += i to d
        }
        return out.sortedBy { it.second }
    }

    private fun cell(la: Int, lo: Int) = key(Math.floorDiv(la, CELL), Math.floorDiv(lo, CELL))
    private fun key(y: Int, x: Int) = (y.toLong() shl 32) or (x.toLong() and 0xFFFFFFFFL)

    companion object {
        const val ASSET = "offline/mav-stops.tsv"
        private const val CELL = 1000 // 0.01°: about 1.1 km north–south and 0.75 km east–west here
        private const val CELL_METERS = 740.0

        fun parse(reader: Reader): MavStopIndex {
            val ids = ArrayList<String>(); val names = ArrayList<String>(); val rail = ArrayList<Boolean>()
            val lat = ArrayList<Int>(); val lon = ArrayList<Int>()
            reader.buffered().forEachLine { line ->
                val f = line.split('\t'); if (f.size < 5) return@forEachLine
                val la = f[3].toIntOrNull() ?: return@forEachLine; val lo = f[4].toIntOrNull() ?: return@forEachLine
                val isRail = f[0] == "R"
                ids += if (isRail) f[1] else "hkir:hkir_" + f[1]; names += f[2]; rail += isRail; lat += la; lon += lo
            }
            return MavStopIndex(ids.toTypedArray(), names.toTypedArray(), lat.toIntArray(), lon.toIntArray(), rail.toBooleanArray())
        }
    }
}

/** Gives stops of independent city feeds the MÁVPlusz form while a feed is compacted: "Vasútállomás" in a
 * Tatabánya feed becomes "Tatabánya, vasútállomás" and a platform of MÁV's Tatabánya station, and a street
 * stop named and placed like a MÁVPlusz stop takes its id, so offline results line up with live ones.
 * Stops that already carry MÁVPlusz ids (the MÁV and Volánbusz feeds) are left alone. Budapest stops keep
 * their familiar names. */
internal object StopNaming {
    class Stop(var id: String, var name: String, val lat: Double, val lon: Double, val station: Boolean, var parent: String)
    /** A MÁV railway station added as the parent of matched feed stops. */
    class Added(val id: String, val name: String, val lat: Double, val lon: Double)

    private const val TOWN_RADIUS = 3_000.0
    private const val TOWN_VOTES = 5
    private const val RAIL_RADIUS = 600.0
    private const val STOP_RADIUS = 150.0
    private const val CAPITAL = "Budapest"
    private val WHITESPACE = Regex("\\s+")
    /** "vasúti mh.", "v. mh.", "vmh." */
    private val RAIL_ABBREVIATION = Regex("(^| )(vasuti mh|v mh|vmh)( |$)")
    private val MAV_ID = Regex("^(hkir:hkir_\\d+(_\\d+)?|1:\\d{9})$")
    private val ABBREVIATIONS = mapOf("u" to "utca", "krt" to "korut", "ltp" to "lakotelep", "pu" to "palyaudvar")

    /** [table] with its stops renamed and re-identified, and the MÁV stations its railway stops now belong to
     * added after its own stops (pattern stop indexes stay valid). Used when compacting a feed and to update
     * timetables compacted before stop naming existed. */
    fun rename(table: OfflineTimetable, index: MavStopIndex): OfflineTimetable {
        val n = table.stopCount
        val stations = BooleanArray(n).also { s -> for (i in 0 until n) if (table.stopParent[i] >= 0) s[table.stopParent[i]] = true }
        val stops = List(n) { i ->
            Stop(table.text(table.stopId[i]), table.text(table.stopName[i]), table.lat(i), table.lon(i), stations[i],
                if (table.stopParent[i] >= 0) table.text(table.stopId[table.stopParent[i]]) else "")
        }
        val added = apply(stops, index)
        // Platforms name their parent by its old id, or by the MÁV id of a renamed or added station.
        val position = HashMap<String, Int>()
        for (i in 0 until n) position[table.text(table.stopId[i])] = i
        stops.forEachIndexed { i, stop -> position.putIfAbsent(stop.id, i) }
        added.forEachIndexed { k, station -> position.putIfAbsent(station.id, n + k) }
        val strings = table.strings.toMutableList()
        val stringIndex = HashMap<String, Int>(strings.size * 2).also { m -> strings.forEachIndexed { i, s -> m.putIfAbsent(s, i) } }
        fun text(value: String) = stringIndex.getOrPut(value) { strings += value; strings.size - 1 }
        val total = n + added.size
        val stopId = IntArray(total) { if (it < n) text(stops[it].id) else text(added[it - n].id) }
        val stopName = IntArray(total) { if (it < n) text(stops[it].name) else text(added[it - n].name) }
        val stopLat = IntArray(total) { if (it < n) table.stopLat[it] else (added[it - n].lat * 1e6).toInt() }
        val stopLon = IntArray(total) { if (it < n) table.stopLon[it] else (added[it - n].lon * 1e6).toInt() }
        val stopPlatform = IntArray(total) { if (it < n) table.stopPlatform[it] else -1 }
        val stopParent = IntArray(total) { if (it < n && stops[it].parent.isNotEmpty()) position[stops[it].parent] ?: -1 else -1 }
        return with(table) {
            OfflineTimetable(feedId, feedName, firstDay, dayCount, builtAt, sourceUpdated, strings.toTypedArray(), agencyName,
                routeId, routeShort, routeLong, routeType, routeColor, routeTextColor, routeAgency,
                stopId, stopName, stopLat, stopLon, stopPlatform, stopParent,
                patternRoute, patternStopStart, patternStops, patternStopFlags, patternTripStart,
                tripId, tripHeadsign, tripShortName, tripDays, tripTimes, times)
        }
    }

    /** Renames [stops] in place and returns the MÁV stations their railway stops now belong to. */
    fun apply(stops: List<Stop>, index: MavStopIndex): List<Added> {
        if (index.size == 0) return emptyList()
        val byId = stops.associateBy { it.id }
        val own = stops.filter { !MAV_ID.matches(it.id) }
        // Town per stop: platforms take their station's town so one station never splits across a border.
        val towns = HashMap<Stop, String?>()
        own.filter { it.parent.isEmpty() || byId[it.parent] == null }.forEach { towns[it] = townAt(index, it.lat, it.lon) }
        own.filter { it !in towns }.forEach { stop -> towns[stop] = byId[stop.parent]?.let { towns.getOrPut(it) { townAt(index, it.lat, it.lon) } } }
        for (stop in own) stop.name = named(stop.name, towns[stop], index)

        // Railway stations: the feed's station becomes MÁV's station; a lone stop becomes its platform.
        val added = LinkedHashMap<String, Added>()
        val claimed = stops.mapTo(HashSet()) { it.id }
        val railStops = HashSet<Stop>()
        for (stop in own.sortedByDescending { it.station }) {
            val town = towns[stop] ?: continue
            if (baseTown(town) == CAPITAL || !isRailStop(stop.name)) continue
            if (!stop.station && stop.parent.isNotEmpty() && byId[stop.parent] != null) continue
            val (rail, _) = index.near(stop.lat, stop.lon, RAIL_RADIUS).firstOrNull { index.rail[it.first] } ?: continue
            val mavId = index.ids[rail]
            railStops += stop
            if (stop.station && mavId !in claimed) {
                claimed += mavId; stop.id = mavId; stop.name = index.names[rail]
            } else if (!stop.station) {
                if (mavId !in claimed) {
                    claimed += mavId
                    added[mavId] = Added(mavId, index.names[rail], index.lat[rail] / 1e5, index.lon[rail] / 1e5)
                }
                stop.parent = mavId
            }
        }

        // Street stops: same name within a short walk; each MÁVPlusz stop goes to its nearest feed stop.
        val pairs = ArrayList<Triple<Stop, Int, Double>>()
        for (stop in own) {
            if (stop.station || stop in railStops) continue
            val wanted = matchKey(towns[stop]?.takeIf { baseTown(it) == CAPITAL && ',' !in stop.name }?.let { "$it, ${stop.name}" } ?: stop.name)
            index.near(stop.lat, stop.lon, STOP_RADIUS).forEach { (i, d) ->
                if (!index.rail[i] && matchKey(index.names[i]) == wanted) pairs += Triple(stop, i, d)
            }
        }
        val matched = HashSet<Stop>()
        for ((stop, i, _) in pairs.sortedBy { it.third }) {
            if (stop in matched || index.ids[i] in claimed) continue
            matched += stop; claimed += index.ids[i]; stop.id = index.ids[i]
        }
        return added.values.toList()
    }

    /** The town most of the nearby MÁVPlusz street stops name, nearer stops weighing more. */
    internal fun townAt(index: MavStopIndex, lat: Double, lon: Double): String? {
        val votes = HashMap<String, Double>()
        index.near(lat, lon, TOWN_RADIUS).asSequence().filter { !index.rail[it.first] && ',' in index.names[it.first] }
            .take(TOWN_VOTES).forEach { (i, d) -> votes.merge(index.names[i].substringBefore(',').trim(), 1.0 / (d + 50.0), Double::plus) }
        return votes.maxByOrNull { it.value }?.key
    }

    /** [name] with its [town] in front, unless it already names a town. */
    internal fun named(name: String, town: String?, index: MavStopIndex): String {
        if (town == null || name.isBlank()) return name
        val base = baseTown(town)
        val key = key(name)
        val baseKey = key(base)
        // "Szeged vasútállomás" and "Budaörsi temető" already say where they are.
        if (key == baseKey || key.startsWith("$baseKey ") || key.startsWith("${baseKey}i ")) return name
        val district = town.substringAfter('(', "").substringBefore(')').trim()
        val prefix = name.substringBefore(',', "").trim()
        if (prefix.isNotEmpty()) {
            if (district.isNotEmpty() && key(prefix) == key(district)) return withTown(town, name.substringAfter(',').trim(), index)
            if (key(baseTown(prefix)) in index.towns) return name
        }
        // "Kiskundorozsma vasútállomás" in Szeged (Kiskundorozsma): the district moves into the town part.
        if (district.isNotEmpty()) {
            val districtKey = key(district)
            if (key == districtKey || key.startsWith("$districtKey ")) {
                return withTown(town, name.trim().split(WHITESPACE).drop(districtKey.split(' ').size).joinToString(" "), index)
            }
        }
        if (base == CAPITAL) return name
        return withTown(town, name, index)
    }

    private fun withTown(town: String, stop: String, index: MavStopIndex): String {
        if (stop.isBlank()) return town
        return "$town, ${if (key(stop) in index.lowercase) stop.replaceFirstChar { it.lowercaseChar() } else stop}"
    }

    private fun isRailStop(name: String): Boolean {
        val key = key(name)
        if ("bejarati" in key || "kisvasut" in key || "busz" in key || "atjaro" in key) return false
        return "vasutallomas" in key || "vasuti megallo" in key || "palyaudvar" in key ||
            RAIL_ABBREVIATION.containsMatchIn(key)
    }

    fun baseTown(town: String) = town.substringBefore('(').trim()
    fun key(value: String) = OfflineNetwork.normalizedName(value)
    private fun matchKey(value: String) = key(value).split(' ').joinToString(" ") { ABBREVIATIONS[it] ?: it }

    fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val x = (lon2 - lon1) * cos((lat1 + lat2) / 2 * PI / 180); val y = lat2 - lat1
        return sqrt(x * x + y * y) * 111_195.0
    }
}
