package hu.matepazy.menetrendgo

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.system.measureTimeMillis

/** The outcome of one developer check: [ok] null means skipped; [detail] says what was measured or what failed. */
internal data class DevCheckResult(val title: String, val ok: Boolean?, val detail: String, val millis: Long? = null)

/** One service the app reaches, probed with the cheapest request it answers. */
internal data class DevEndpoint(val title: String, val url: String, val body: String? = null, val headers: Map<String, String> = emptyMap())

/** On-device checks for Fejlesztői beállítások › Tesztek. Every request goes through [HttpTransport.Default], so the
 * simulations and the network log apply to them as to the rest of the app. */
internal object DevChecks {
    private val mavHeaders = mapOf("Accept" to "application/json", "Origin" to "https://mavplusz.hu", "Referer" to "https://mavplusz.hu/")
    private const val MavRoot = "https://mavplusz.hu/otp2-backend/otp/routers/default"

    val endpoints = listOf(
        DevEndpoint("MÁVPlusz GraphQL", "$MavRoot/index/graphql", """{"query":"{__typename}"}""", mavHeaders),
        DevEndpoint("MÁVPlusz állomáskereső", "$MavRoot/geocode/stations?q=Budapest&limit=1", headers = mavHeaders),
        DevEndpoint("utas.hu járművek", UtasClient.PROBE_URL, headers = mapOf("Accept" to "application/json", "Origin" to "https://utas.hu", "Referer" to "https://utas.hu/")),
        DevEndpoint("Állapotoldal", "https://status.matepazy.com/api/status-page/default"),
        DevEndpoint("GitHub kiadások", "https://api.github.com/repos/matepazy/menetrend-go/releases?per_page=1", headers = mapOf("Accept" to "application/vnd.github+json")),
        DevEndpoint("Transitous feedlista", OfflineFeedCatalog.SOURCE_URL),
        DevEndpoint("Photon helykereső", "https://photon.komoot.io/api/?q=Budapest&limit=1"),
        DevEndpoint("Wikimedia Commons", "https://commons.wikimedia.org/w/api.php?action=query&meta=siteinfo&format=json"),
    )

    suspend fun endpoints(): List<DevCheckResult> = coroutineScope {
        if (OfflineStatus.forced) return@coroutineScope endpoints.map { DevCheckResult(it.title, null, "Offline mód: kihagyva") }
        endpoints.map { endpoint -> async(Dispatchers.IO) { probe(endpoint) } }.awaitAll()
    }

    private fun probe(endpoint: DevEndpoint): DevCheckResult {
        val started = System.nanoTime()
        return try {
            val response = HttpTransport.Default.execute(HttpRequest(endpoint.url, endpoint.headers, endpoint.body, 8_000, 15_000))
            val millis = (System.nanoTime() - started) / 1_000_000
            DevCheckResult(endpoint.title, response.ok,
                if (response.ok) "HTTP ${response.code} · ${NetLogFormat.size(response.body.length.toLong())}" else "HTTP ${response.code}", millis)
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            DevCheckResult(endpoint.title, false, e.message ?: e.javaClass.simpleName, (System.nanoTime() - started) / 1_000_000)
        }
    }

    /** Loads every installed timetable, then asks each for departures at one stop and a journey between two of its stops. */
    suspend fun offline(): List<DevCheckResult> = withContext(Dispatchers.Default) {
        if (OfflineSchedules.installed.isEmpty()) return@withContext listOf(DevCheckResult("Letöltött menetrendek", null, "Nincs letöltött menetrend."))
        var network: OfflineNetwork? = null
        val load = try { measureTimeMillis { network = OfflineSchedules.network() } } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return@withContext listOf(DevCheckResult("Betöltés", false, e.message ?: e.javaClass.simpleName))
        }
        val net = network ?: return@withContext listOf(DevCheckResult("Betöltés", false, "A menetrendek nem tölthetők be.", load))
        val now = AppClock.millis()
        buildList {
            add(DevCheckResult("Betöltés", true, "${net.feeds.size} menetrend, ${net.feeds.sumOf { it.stopCount }} megálló, ${net.feeds.sumOf { it.tripCount }} menet", load))
            net.feeds.forEach { feed ->
                val last = feed.lastServiceDay
                if (feed.stopCount < 2) { add(DevCheckResult(feed.feedName, null, "Túl kevés megálló a próbához.")); return@forEach }
                val names = listOf(feed.stopCount / 3, feed.stopCount * 2 / 3).map { feed.strings[feed.stopName[it]] }
                try {
                    val stations = names.map { name -> net.searchStops(name, 1).firstOrNull() }
                    val from = stations[0]; val to = stations[1]
                    if (from == null || to == null) { add(DevCheckResult(feed.feedName, false, "A mintamegálló nem kereshető: ${names.joinToString(", ")}")); return@forEach }
                    var departures = 0; var journeys = 0
                    val time = measureTimeMillis {
                        departures = net.departures(from, now).size
                        journeys = net.plan(from, to, AppClock.dateTime(), false).size
                    }
                    val expired = last != null && last.isBefore(AppClock.today())
                    val validity = last?.let { if (expired) " · lejárt: $it" else " · utolsó nap: $it" }.orEmpty()
                    // An expired timetable or a stop without any departure answers nothing a rider could use.
                    add(DevCheckResult(feed.feedName, !expired && departures > 0, "${from.name}: $departures indulás · ${from.name} → ${to.name}: $journeys útvonal$validity", time))
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { add(DevCheckResult(feed.feedName, false, e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    private class Smoke(val title: String, val block: () -> Unit)
    private fun expect(value: Boolean, message: () -> String) { if (!value) throw AssertionError(message()) }
    private fun <T> equal(actual: T, expected: T) = expect(actual == expected) { "Várt: $expected, kapott: $actual" }

    private val smokes = listOf(
        Smoke("GraphQL szövegidézés") { equal(MavQueries.quote("a\"b\\c\n"), "\"a\\\"b\\\\c\\n\"") },
        Smoke("GraphQL koordinátaellenőrzés") {
            expect(runCatching { MavQueries.nearbyStops(91.0, 19.0, 500) }.isFailure) { "Érvénytelen szélesség elfogadva" }
        },
        Smoke("Hibanapló: helyadatok szűrése") {
            val text = ErrorLogFormat.scrub("47.49791, 19.04023 https://mavplusz.hu/a?lat=47.4")
            expect("47.497" !in text && text.endsWith("/a?…")) { text }
        },
        Smoke("Hibanapló: ismétlések összevonása") {
            val e = ErrorLogFormat.entry(1, false, "Teszt", "hiba", null)
            equal(ErrorLogFormat.append(ErrorLogFormat.append(emptyList(), e), e.copy(time = 2)).single().count, 2)
        },
        Smoke("Állapotoldal: MÁV leállás piros") {
            val page = """{"publicGroupList":[{"monitorList":[{"id":7,"name":"MÁV Live GraphQL API"}]}]}"""
            val beats = """{"heartbeatList":{"7":[{"status":1},{"status":0}]}}"""
            equal(ServiceStatus.parse(page, beats).firstOrNull()?.severity, StatusSeverity.Major)
        },
        Smoke("Állapotoldal: Markdown szövegként") { equal(ServiceStatus.plain("## Cím\n**Félkövér** [link](https://x.hu)"), "Cím Félkövér link") },
        Smoke("Járműösszevonás rendszám szerint") {
            val mav = Vehicle("m1", "12", "Teszt", "BUS", 47.5, 19.0, registration = "ABC-123")
            val utas = Vehicle("utas:1", "12", "Teszt", "BUS", 47.5001, 19.0001, registration = "ABC123", model = "Teszt típus", sources = VehicleSources.UTAS)
            val merged = mergeVehicleSources(listOf(mav), listOf(utas), System.currentTimeMillis() / 1000)
            expect(merged.size == 1 && merged[0].id == "m1") { "${merged.size} jármű: ${merged.map { it.id }}" }
        },
        Smoke("Offline lejárat szakaszai") {
            val today = java.time.LocalDate.of(2026, 1, 10)
            equal(listOf(offlineExpiryStage(today.minusDays(1), today), offlineExpiryStage(today.plusDays(2), today), offlineExpiryStage(today.plusDays(10), today)),
                listOf(OfflineExpiryStage.Expired, OfflineExpiryStage.Soon, null))
        },
        Smoke("Indulási visszaszámlálás") { equal(listOf(departureCountdown(30_000, 0), departureCountdown(61_000, 0)), listOf("Most", "2 perc")) },
        Smoke("Szimulált késés és törlés") {
            val leg = sampleLeg()
            val list = (0 until 4).map { StopDeparture("t$it", "Teszt", ServiceTime(it * 60_000L, it * 60_000L, false), "", false, leg) }
            val out = DevSimulation.departures(list, DevSettings(delayMinutes = 5, cancelEvery = 2))
            expect(out[0].time.estimate == 300_000L && out[0].time.realtime && out[1].cancelled && !out[2].cancelled && out[3].cancelled) { out.toString() }
        },
        Smoke("Szimulált hibák szolgáltatónként") {
            equal(listOf(DevSimulation.fault(DevSettings(mavDown = true), DevHost.Mav, 99), DevSimulation.fault(DevSettings(mavDown = true), DevHost.Utas, 99),
                DevSimulation.fault(DevSettings(errorPercent = 30), DevHost.Other, 29)), listOf(DevFault.Unreachable, null, DevFault.ServerError))
        },
    )

    private fun sampleLeg() = Station("dev:a", "A", 47.5, 19.0).let { stop ->
        Leg("BUS", 0, 600_000, stop, stop.copy(id = "dev:b", name = "B", lat = 47.51), "1", "trip", false, 0, emptyList(), "")
    }

    val smokeCount get() = smokes.size

    suspend fun smoke(): List<DevCheckResult> = withContext(Dispatchers.Default) {
        smokes.map { test ->
            val started = System.nanoTime()
            val error = try { test.block(); null } catch (e: CancellationException) { throw e } catch (e: Throwable) { e }
            DevCheckResult(test.title, error == null, error?.let { it.message ?: it.javaClass.simpleName } ?: "Rendben", (System.nanoTime() - started) / 1_000_000)
        }
    }

    /** Every function the native side calls on the Leaflet page (NearbyScreen, LeafletMapSurface); the check reports
     * which exist and runs the harmless ones with empty data. */
    val mapFunctions = listOf("setMapType", "setStopsEnabled", "updateStops", "setVehicleMotionEnabled", "updateVehiclePaths", "resizeMap",
        "setRouteMode", "updateVehicles", "setBottomInset", "setAppTheme", "setLiveBottomInset", "setTopInset", "centerOn", "returnFromFocus",
        "focusVehicle", "updateLocation", "updateDestinationAlert", "updateRoute")

    val mapScript = """
        (function(){
          var calls={
            setAppTheme:function(){window.setAppTheme(-1,-1,-16777216,-16024624)},
            resizeMap:function(){window.resizeMap()},
            setStopsEnabled:function(){window.setStopsEnabled(true)},
            updateStops:function(){window.updateStops([])},
            setVehicleMotionEnabled:function(){window.setVehicleMotionEnabled(false)},
            updateVehicles:function(){window.updateVehicles([])},
            updateVehiclePaths:function(){window.updateVehiclePaths({})},
            setRouteMode:function(){window.setRouteMode(false)},
            setBottomInset:function(){window.setBottomInset(0)},
            setTopInset:function(){window.setTopInset(0)},
            setLiveBottomInset:function(){window.setLiveBottomInset(0)},
            centerOn:function(){window.centerOn(47.498,19.04)},
            updateLocation:function(){window.updateLocation(47.498,19.04,false)},
            updateRoute:function(){window.updateRoute([])},
            setMapType:function(){window.setMapType('standard')}
          };
          var out={};
          ${mapFunctions.joinToString(",", "[", "]") { "'$it'" }}.forEach(function(n){
            var r={exists:typeof window[n]==='function'};
            if(r.exists && calls[n]){try{calls[n]();r.ran=true}catch(e){r.error=String(e&&e.message||e)}}
            out[n]=r;
          });
          return JSON.stringify(out);
        })()
    """.trimIndent()

    /** Turns the page's answer into rows; [callbacks] counts NativeMap calls the page made during the check. */
    fun mapResults(json: String, callbacks: Map<String, Int>): List<DevCheckResult> {
        // evaluateJavascript wraps a returned string in JSON quotes once more.
        val text = runCatching { org.json.JSONTokener(json).nextValue() as? String }.getOrNull() ?: json
        val o = runCatching { org.json.JSONObject(text) }.getOrNull()
            ?: return listOf(DevCheckResult("Térképoldal", false, "Érvénytelen válasz: ${text.take(120)}"))
        return mapFunctions.map { name ->
            val r = o.optJSONObject(name)
            when {
                r == null || !r.optBoolean("exists") -> DevCheckResult("window.$name", false, "Hiányzik a térképoldalról")
                r.has("error") -> DevCheckResult("window.$name", false, "Hiba: ${r.optString("error")}")
                r.optBoolean("ran") -> DevCheckResult("window.$name", true, "Megvan, mintaadattal lefutott")
                else -> DevCheckResult("window.$name", true, "Megvan (nem hívtuk: adatot igényel)")
            }
        } + DevCheckResult("NativeMap visszahívások", callbacks.values.sum() > 0,
            if (callbacks.isEmpty()) "A térképoldal nem hívta vissza az alkalmazást." else callbacks.entries.joinToString(" · ") { "${it.key} ×${it.value}" })
    }
}
