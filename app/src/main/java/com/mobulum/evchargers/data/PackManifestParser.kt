package com.mobulum.evchargers.data

import com.mobulum.evchargers.model.BoundingBox
import com.mobulum.evchargers.model.CountryPackInfo
import com.mobulum.evchargers.model.InstalledPack
import com.mobulum.evchargers.model.PackManifest
import org.json.JSONArray
import org.json.JSONObject

object PackManifestParser {

    fun parse(jsonText: String): PackManifest {
        val root = JSONObject(jsonText)
        val schemaVersion = root.optInt("schema_version", 1)
        val generatedAt = root.optString("generated_at", "")
        val countriesArr = root.optJSONArray("countries") ?: JSONArray()

        val countries = mutableListOf<CountryPackInfo>()
        for (i in 0 until countriesArr.length()) {
            val item = countriesArr.optJSONObject(i) ?: continue
            val code = item.optString("code", "").trim().lowercase()
            val file = item.optString("file", "").trim()
            val sha256 = item.optString("sha256", "").trim().lowercase()
            if (code.length != 2 || file.isEmpty() || sha256.isEmpty()) continue

            val bboxArr = item.optJSONArray("bbox")
            val bbox = if (bboxArr != null && bboxArr.length() == 4) {
                BoundingBox(
                    minLng = bboxArr.optDouble(0, -180.0),
                    minLat = bboxArr.optDouble(1, -90.0),
                    maxLng = bboxArr.optDouble(2, 180.0),
                    maxLat = bboxArr.optDouble(3, 90.0),
                )
            } else {
                BoundingBox(-180.0, -90.0, 180.0, 90.0)
            }

            countries.add(
                CountryPackInfo(
                    code = code,
                    name = item.optString("name", code.uppercase()),
                    registry = item.optString("registry", "Unknown"),
                    hasLiveStatus = item.optBoolean("has_live_status", false),
                    generatedAt = item.optString("generated_at", ""),
                    file = file,
                    stations = item.optInt("stations", 0),
                    sqliteBytes = item.optLong("sqlite_bytes", 0L),
                    gzipBytes = item.optLong("gzip_bytes", 0L),
                    sha256 = sha256,
                    gzipSha256 = item.optString("gzip_sha256", "").trim().lowercase(),
                    bbox = bbox,
                ),
            )
        }

        return PackManifest(
            schemaVersion = schemaVersion,
            generatedAt = generatedAt,
            countries = countries.sortedBy { it.name },
        )
    }

    fun hasUpdate(remote: CountryPackInfo, installed: InstalledPack?): Boolean {
        if (installed == null) return false
        return installed.sha256 != remote.sha256
    }

    /**
     * Suggest country packs whose bbox covers (lat, lng), ordered by tightest bbox area first
     * so packs with overseas territories or noisy outlier coords don't shadow local registries.
     */
    fun suggestForLocation(
        countries: List<CountryPackInfo>,
        lat: Double,
        lng: Double,
    ): List<CountryPackInfo> {
        return countries
            .filter { it.bbox.contains(lat, lng) && it.bbox.approxArea < 1000.0 }
            .sortedBy { it.bbox.approxArea }
    }
}
