package com.mobulum.evchargers.data

import com.mobulum.evchargers.model.BoundingBox
import com.mobulum.evchargers.model.ChargerConnector
import com.mobulum.evchargers.model.ChargerPoint
import org.json.JSONArray

object StationSqlQueries {

    const val STATION_COLUMNS: String =
        "s.id, s.pool_id, s.source, s.lat, s.lng, s.city, s.province, s.postal_code, " +
            "s.street, s.street_number, s.operator_name, s.max_power_kw, " +
            "s.connector_mask, s.connector_ids, s.charging_modes, s.points_count, s.points_json"

    fun rtreeBoundsQuery(): String =
        """
        SELECT $STATION_COLUMNS
        FROM stations_rtree r
        JOIN stations s ON s.id = r.id
        WHERE r.min_lng >= ? AND r.max_lng <= ? AND r.min_lat >= ? AND r.max_lat <= ?
          AND (s.connector_mask & ?) != 0
          AND s.max_power_kw >= ?
        ORDER BY s.max_power_kw DESC
        LIMIT ?
        """.trimIndent()

    fun btreeFallbackBoundsQuery(): String =
        """
        SELECT $STATION_COLUMNS
        FROM stations s
        WHERE s.lng >= ? AND s.lng <= ? AND s.lat >= ? AND s.lat <= ?
          AND (s.connector_mask & ?) != 0
          AND s.max_power_kw >= ?
        ORDER BY s.max_power_kw DESC
        LIMIT ?
        """.trimIndent()

    fun searchQuery(): String =
        """
        SELECT $STATION_COLUMNS
        FROM stations s
        WHERE (
            LOWER(COALESCE(s.city, '')) LIKE ?
            OR LOWER(COALESCE(s.street, '')) LIKE ?
            OR LOWER(COALESCE(s.operator_name, '')) LIKE ?
        )
          AND (s.connector_mask & ?) != 0
          AND s.max_power_kw >= ?
        ORDER BY s.max_power_kw DESC
        LIMIT ?
        """.trimIndent()

    fun byIdQuery(): String =
        """
        SELECT $STATION_COLUMNS
        FROM stations s
        WHERE s.id = ?
        LIMIT 1
        """.trimIndent()

    fun byIdsQuery(count: Int): String {
        val placeholders = List(count) { "?" }.joinToString(",")
        return """
            SELECT $STATION_COLUMNS
            FROM stations s
            WHERE s.id IN ($placeholders)
        """.trimIndent()
    }

    fun boundsArgs(
        box: BoundingBox,
        connectorMask: Int,
        minPowerKw: Double,
        limit: Int,
    ): Array<String> = arrayOf(
        box.minLng.toString(),
        box.maxLng.toString(),
        box.minLat.toString(),
        box.maxLat.toString(),
        connectorMask.toString(),
        minPowerKw.toString(),
        limit.toString(),
    )

    fun parseIntCsv(csv: String?): List<Int> {
        if (csv.isNullOrBlank()) return emptyList()
        return csv.split(',').mapNotNull { it.trim().toIntOrNull() }
    }

    fun parsePointsJson(raw: String?): List<ChargerPoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<ChargerPoint>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val connArr = obj.optJSONArray("c")
                val connectors = if (connArr != null) {
                    val cList = ArrayList<ChargerConnector>(connArr.length())
                    for (j in 0 until connArr.length()) {
                        val c = connArr.optJSONObject(j) ?: continue
                        val ifaceId = c.optInt("i", 0)
                        val kw = if (c.has("kw") && !c.isNull("kw")) c.optDouble("kw") else null
                        cList.add(ChargerConnector(interfaceId = ifaceId, powerKw = kw))
                    }
                    cList
                } else {
                    emptyList()
                }
                list.add(
                    ChargerPoint(
                        id = obj.optLong("id", 0L),
                        name = obj.optString("n").takeIf { it.isNotBlank() },
                        status = obj.optString("s").takeIf { it.isNotBlank() },
                        price = obj.optString("p").takeIf { it.isNotBlank() },
                        priceDetails = obj.optString("pd").takeIf { it.isNotBlank() },
                        connectors = connectors,
                    ),
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}
