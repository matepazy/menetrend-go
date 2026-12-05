package hu.matepazy.menetrendgo

import org.junit.Assert.*
import org.junit.Test

class StopNamingTest {
    // Tatabánya around 47.58 N 18.40 E, Budapest far to the east; three lower-case "vasútállomás" stops teach the casing.
    private val index = MavStopIndex.parse(("""
        R	1:005501131	Tatabánya	4758000	1840000
        R	1:005503731	Mór	4736900	1818900
        B	669001_1	Tatabánya, Ady Endre utca	4758500	1840500
        B	669001_2	Tatabánya, Ady Endre utca	4758520	1840530
        B	669002_1	Tatabánya, Szent Borbála tér	4758800	1840800
        B	669003_1	Tatabánya (Felsőgalla), Fő tér	4757000	1838000
        B	669004_1	Tatabánya, vasútállomás bejárati út	4758050	1840050
        B	665586_1	Mór, Kapucinus tér	4737400	1820300
        B	665595_1	Mór, vasútállomás bejárati út	4737000	1819200
        B	111111_1	Budapest, Népliget	4747600	1909500
        B	111112_1	Budapest, Ráday utca	4748600	1906200
        B	900001_1	Aváros, vasútállomás	4600000	1700000
        B	900002_1	Bváros, vasútállomás	4610000	1710000
        B	900003_1	Cváros, vasútállomás	4620000	1720000
        B	900004_1	Dváros, vasútállomás bejárati út	4630000	1730000
    """.trimIndent()).reader())

    private fun stop(id: String, name: String, lat: Double, lon: Double, station: Boolean = false, parent: String = "") =
        StopNaming.Stop(id, name, lat, lon, station, parent)

    @Test fun indexKnowsTownsAndCasing() {
        assertEquals(15, index.size)
        assertEquals("hkir:hkir_669001_1", index.ids[2])
        assertTrue(index.rail[0])
        assertTrue("tatabanya" in index.towns && "mor" in index.towns)
        assertTrue("vasutallomas" in index.lowercase)
        assertFalse("ady endre utca" in index.lowercase)
    }

    @Test fun feedStationBecomesMavStationAndItsPlatformsGetTheTown() {
        val station = stop("SA8987", "Vasútállomás", 47.5801, 18.4001, station = true)
        val platform = stop("SP17519", "Vasútállomás", 47.5802, 18.4002, parent = "SA8987")
        val added = StopNaming.apply(listOf(station, platform), index)
        assertTrue(added.isEmpty())
        assertEquals("1:005501131", station.id); assertEquals("Tatabánya", station.name)
        assertEquals("SP17519", platform.id); assertEquals("Tatabánya, vasútállomás", platform.name)
        assertEquals("SA8987", platform.parent)
    }

    @Test fun loneRailwayStopsBecomePlatformsOfAnAddedMavStation() {
        val south = stop("rail_s", "Vasútállomás", 47.3691, 18.1893)
        val north = stop("rail_n", "Vasútállomás", 47.3692, 18.1890)
        val road = stop("rail_road", "Vasútállomás bejárati út", 47.3700, 18.1920)
        val added = StopNaming.apply(listOf(south, north, road), index)
        assertEquals(listOf("1:005503731"), added.map { it.id }); assertEquals("Mór", added.single().name)
        assertEquals("1:005503731", south.parent); assertEquals("1:005503731", north.parent)
        assertEquals("Mór, vasútállomás", south.name)
        // The access road is a street stop: it takes the MÁVPlusz stop's id, not a place in the station.
        assertEquals("", road.parent); assertEquals("hkir:hkir_665595_1", road.id)
        assertEquals("Mór, vasútállomás bejárati út", road.name)
    }

    @Test fun streetStopsTakeTheNearestSameNamedMavStop() {
        val east = stop("e", "Ady Endre u.", 47.58521, 18.40531)
        val west = stop("w", "Ady Endre u.", 47.58501, 18.40501)
        val far = stop("far", "Szent Borbála tér", 47.5900, 18.4200)   // over 150 m away
        val other = stop("other", "Kapucinus tér", 47.5885, 18.4085)   // a different name close by
        StopNaming.apply(listOf(east, west, far, other), index)
        assertEquals("hkir:hkir_669001_2", east.id); assertEquals("hkir:hkir_669001_1", west.id)
        assertEquals("Tatabánya, Ady Endre u.", east.name)
        assertEquals("far", far.id); assertEquals("Tatabánya, Szent Borbála tér", far.name)
        assertEquals("other", other.id)
    }

    @Test fun namesThatAlreadyNameATownStay() {
        val town = "Tatabánya"
        assertEquals("Tatabánya - Bánhida", StopNaming.named("Tatabánya - Bánhida", town, index))
        assertEquals("Mór, Kapucinus tér", StopNaming.named("Mór, Kapucinus tér", town, index))
        assertEquals("Tatabánya (Felsőgalla), vasútállomás", StopNaming.named("Felsőgalla, vasútállomás", "Tatabánya (Felsőgalla)", index))
        assertEquals("Tatabánya, Kossuth utca", StopNaming.named("Kossuth utca", town, index))
        assertEquals("Kossuth utca", StopNaming.named("Kossuth utca", null, index))
        assertEquals("Tatabányai temető", StopNaming.named("Tatabányai temető", town, index))
        assertEquals("Tatabánya (Felsőgalla), vasútállomás", StopNaming.named("Felsőgalla vasútállomás", "Tatabánya (Felsőgalla)", index))
        assertEquals("Tatabánya (Felsőgalla)", StopNaming.named("Felsőgalla", "Tatabánya (Felsőgalla)", index))
    }

    @Test fun abbreviatedHaltsAreRailwayStops() {
        val halt = stop("h", "Alsógalla v. mh.", 47.5801, 18.4001)
        StopNaming.apply(listOf(halt), index)
        assertEquals("1:005501131", halt.parent)
    }

    @Test fun budapestKeepsItsNamesButStillMatchesIds() {
        val stop = stop("bkk1", "Népliget", 47.47601, 19.09501)
        val keleti = stop("bkk2", "Keleti pályaudvar M", 47.4760, 19.0950)
        StopNaming.apply(listOf(stop, keleti), index)
        assertEquals("Népliget", stop.name); assertEquals("hkir:hkir_111111_1", stop.id)
        assertEquals("Keleti pályaudvar M", keleti.name); assertEquals("", keleti.parent)
    }

    @Test fun stopsWithMavIdsAreLeftAlone() {
        val volan = stop("hkir:hkir_669999_1", "Ady Endre utca", 47.5850, 18.4050)
        StopNaming.apply(listOf(volan), index)
        assertEquals("Ady Endre utca", volan.name); assertEquals("hkir:hkir_669999_1", volan.id)
    }

    @Test fun compactedFeedCarriesTownsAndMavStation() {
        val files = SampleGtfs.files + ("stops.txt" to "stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station,platform_code\n" +
            "A,Vasútállomás,47.5801,18.4001,1,,\nA_1,Vasútállomás,47.5801,18.4001,0,A,1\nB,Ady Endre u.,47.585,18.405,0,,\n" +
            "C,Vasútállomás,47.3691,18.1893,0,,\nD,Kapucinus tér,47.374,18.203,0,,\n")
        val table = GtfsCompactor.compact({ name -> files[name]?.byteInputStream() }, "t", "Teszt", SampleGtfs.today, stopIndex = index)
        val stops = (0 until table.stopCount).associate { table.text(table.stopId[it]) to table.text(table.stopName[it]) }
        assertEquals("Tatabánya", stops["1:005501131"])
        assertEquals("Tatabánya, vasútállomás", stops["A_1"])
        assertEquals("Tatabánya, Ady Endre u.", stops["hkir:hkir_669001_1"])
        assertEquals("Mór, vasútállomás", stops["C"]); assertEquals("Mór", stops["1:005503731"])
        assertEquals("Mór, Kapucinus tér", stops["hkir:hkir_665586_1"])
        val c = (0 until table.stopCount).first { table.text(table.stopId[it]) == "C" }
        assertEquals("1:005503731", table.text(table.stopId[table.stopParent[c]]))

        // A timetable stored before stop naming, renamed on the first launch after the update, ends up the same.
        val stored = GtfsCompactor.compact({ name -> files[name]?.byteInputStream() }, "t", "Teszt", SampleGtfs.today)
        val bytes = java.io.ByteArrayOutputStream().also { stored.write(it) }.toByteArray()
        val upgraded = StopNaming.rename(OfflineTimetable.read(bytes.inputStream()), index)
        fun describe(t: OfflineTimetable) = (0 until t.stopCount).map {
            Triple(t.text(t.stopId[it]), t.text(t.stopName[it]), if (t.stopParent[it] >= 0) t.text(t.stopId[t.stopParent[it]]) else "")
        }
        assertEquals(describe(table), describe(upgraded))
        val departures = OfflineNetwork(listOf(upgraded)).departures(
            Station("mav:1:005501131", "Tatabánya", 0.0, 0.0), OfflineNetwork.epoch(SampleGtfs.today, 0))
        assertTrue(departures.isNotEmpty())
    }
}
