package com.mobulum.evchargers

import com.mobulum.evchargers.data.StationSqlQueries
import com.mobulum.evchargers.model.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationSqlQueriesTest {

    @Test
    fun generatesExpectedRtreeAndFallbackSql() {
        val rtree = StationSqlQueries.rtreeBoundsQuery()
        val fallback = StationSqlQueries.btreeFallbackBoundsQuery()
        assertTrue(rtree.contains("stations_rtree"))
        assertTrue(rtree.contains("connector_mask & ?"))
        assertTrue(fallback.contains("FROM stations s"))
        val args = StationSqlQueries.boundsArgs(BoundingBox(20.0, 52.0, 22.0, 53.0), 1, 50.0, 6)
        assertEquals(7, args.size)
        assertEquals("6", args[6])
    }

    @Test
    fun parsesCompactPointsJsonAndCsvInts() {
        val pts = StationSqlQueries.parsePointsJson(
            """[{"id":5001,"n":"Fast A","s":"AVAILABLE","p":"2.49 PLN/kWh","c":[{"i":29,"kw":150}]}]""",
        )
        assertEquals(1, pts.size)
        assertEquals(5001L, pts[0].id)
        assertEquals("Fast A", pts[0].name)
        assertEquals("AVAILABLE", pts[0].status)
        assertEquals(29, pts[0].connectors[0].interfaceId)
        assertEquals(150.0, pts[0].connectors[0].powerKw!!, 0.001)

        assertEquals(listOf(29, 11), StationSqlQueries.parseIntCsv("29,11"))
        assertTrue(StationSqlQueries.parsePointsJson("bad json").isEmpty())
    }
}
