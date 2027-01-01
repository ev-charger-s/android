package com.mobulum.evchargers.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.mobulum.evchargers.model.BoundingBox
import com.mobulum.evchargers.model.ChargerStation
import com.mobulum.evchargers.model.ConnectorType
import com.mobulum.evchargers.model.GeoMath
import com.mobulum.evchargers.model.StationWithDistance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock

open class StationRepository(
    private val packManager: PackManager?,
) {
    private val openDbs = ConcurrentHashMap<String, SQLiteDatabase>()
    private val dbLocks = ConcurrentHashMap<String, ReentrantReadWriteLock>()
    private val rtreeUnavailable = ConcurrentHashMap<String, Boolean>()

    private fun lockFor(code: String): ReentrantReadWriteLock =
        dbLocks.computeIfAbsent(code) { ReentrantReadWriteLock() }

    fun invalidateDatabase(code: String) {
        val cc = code.lowercase()
        val lock = lockFor(cc)
        lock.writeLock().lock()
        try {
            rtreeUnavailable.remove(cc)
            val removed = openDbs.remove(cc)
            try {
                removed?.close()
            } catch (_: Exception) {
                Unit
            }
        } finally {
            lock.writeLock().unlock()
        }
    }

    private inline fun <T> withDatabase(code: String, file: File, block: (SQLiteDatabase) -> T): T? {
        val lock = lockFor(code)
        lock.readLock().lock()
        var db = openDbs[code]
        if (db == null || !db.isOpen) {
            lock.readLock().unlock()
            lock.writeLock().lock()
            try {
                db = openDbs[code]
                if (db == null || !db.isOpen) {
                    db = try {
                        SQLiteDatabase.openDatabase(
                            file.absolutePath,
                            null,
                            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                        )
                    } catch (_: Exception) {
                        null
                    }
                    if (db != null) {
                        openDbs[code] = db
                    }
                }
                lock.readLock().lock()
            } finally {
                lock.writeLock().unlock()
            }
        }
        try {
            val activeDb = db ?: return null
            return if (activeDb.isOpen) block(activeDb) else null
        } finally {
            lock.readLock().unlock()
        }
    }

    open fun hasAnyInstalledPack(): Boolean =
        packManager?.hasAnyInstalledPack() ?: false

    open suspend fun findNearby(
        lat: Double,
        lng: Double,
        connectorMask: Int = ConnectorType.ALL_MASK,
        minPowerKw: Double = 0.0,
        limit: Int = 6,
    ): List<StationWithDistance> = withContext(Dispatchers.IO) {
        packManager?.ensureLoaded()
        val files = packManager?.listInstalledFiles().orEmpty()
        if (files.isEmpty()) return@withContext emptyList()
        val effectiveMask = if (connectorMask == 0) ConnectorType.ALL_MASK else connectorMask

        val radii = listOf(15.0, 50.0, 150.0)
        for (radiusKm in radii) {
            val box = GeoMath.boundingBox(lat, lng, radiusKm)
            val candidates = queryBoundsAcrossPacks(
                files = files,
                box = box,
                connectorMask = effectiveMask,
                minPowerKw = minPowerKw,
                perPackLimit = 250,
            )
            val ranked = candidates
                .map { StationWithDistance(it, GeoMath.haversineMeters(lat, lng, it.lat, it.lng)) }
                .sortedBy { it.distanceMeters }
                .take(limit)
            if (ranked.size >= limit || radiusKm == radii.last()) {
                return@withContext ranked
            }
        }
        emptyList()
    }

    open suspend fun findInBounds(
        box: BoundingBox,
        connectorMask: Int = ConnectorType.ALL_MASK,
        minPowerKw: Double = 0.0,
        limit: Int = 400,
    ): List<ChargerStation> = withContext(Dispatchers.IO) {
        packManager?.ensureLoaded()
        val files = packManager?.listInstalledFiles().orEmpty()
        if (files.isEmpty()) return@withContext emptyList()
        val effectiveMask = if (connectorMask == 0) ConnectorType.ALL_MASK else connectorMask
        queryBoundsAcrossPacks(files, box, effectiveMask, minPowerKw, limit).take(limit)
    }

    open suspend fun search(
        query: String,
        connectorMask: Int = ConnectorType.ALL_MASK,
        minPowerKw: Double = 0.0,
        limit: Int = 20,
        anchorLat: Double? = null,
        anchorLng: Double? = null,
    ): List<StationWithDistance> = withContext(Dispatchers.IO) {
        packManager?.ensureLoaded()
        val files = packManager?.listInstalledFiles().orEmpty()
        val trimmed = query.trim().lowercase()
        if (files.isEmpty() || trimmed.isEmpty()) return@withContext emptyList()
        val effectiveMask = if (connectorMask == 0) ConnectorType.ALL_MASK else connectorMask
        val pattern = "%$trimmed%"
        val args = arrayOf(pattern, pattern, pattern, effectiveMask.toString(), minPowerKw.toString(), limit.toString())

        val results = mutableListOf<ChargerStation>()
        for ((code, file) in files) {
            withDatabase(code, file) { db ->
                try {
                    db.rawQuery(StationSqlQueries.searchQuery(), args).use { cursor ->
                        while (cursor.moveToNext()) {
                            results.add(readStation(cursor))
                        }
                    }
                } catch (_: SQLiteException) {
                    Unit
                }
            }
        }

        val mapped = results.map { st ->
            val dist = if (anchorLat != null && anchorLng != null) {
                GeoMath.haversineMeters(anchorLat, anchorLng, st.lat, st.lng)
            } else {
                0.0
            }
            StationWithDistance(st, dist)
        }

        if (anchorLat != null && anchorLng != null) {
            mapped.sortedBy { it.distanceMeters }.take(limit)
        } else {
            mapped.sortedByDescending { it.station.maxPowerKw }.take(limit)
        }
    }

    open suspend fun getById(source: String, id: Long): ChargerStation? = withContext(Dispatchers.IO) {
        packManager?.ensureLoaded()
        val files = packManager?.listInstalledFiles().orEmpty()
        val code = source.lowercase()
        val file = files[code] ?: return@withContext null
        withDatabase(code, file) { db ->
            try {
                db.rawQuery(StationSqlQueries.byIdQuery(), arrayOf(id.toString())).use { cursor ->
                    if (cursor.moveToFirst()) readStation(cursor) else null
                }
            } catch (_: SQLiteException) {
                null
            }
        }
    }

    open suspend fun getFavorites(
        favoriteKeys: Set<String>,
        anchorLat: Double? = null,
        anchorLng: Double? = null,
    ): List<StationWithDistance> = withContext(Dispatchers.IO) {
        packManager?.ensureLoaded()
        val files = packManager?.listInstalledFiles().orEmpty()
        if (files.isEmpty() || favoriteKeys.isEmpty()) return@withContext emptyList()

        val idsByCountry = mutableMapOf<String, LinkedHashSet<Long>>()
        for (key in favoriteKeys) {
            val parts = key.split(':')
            if (parts.size != 2) continue
            val code = parts[0].lowercase()
            val id = parts[1].toLongOrNull() ?: continue
            idsByCountry.getOrPut(code) { LinkedHashSet() }.add(id)
        }

        val result = mutableListOf<StationWithDistance>()
        for ((code, ids) in idsByCountry) {
            val file = files[code] ?: continue
            for (chunk in ids.chunked(FAVORITES_BATCH_SIZE)) {
                val args = chunk.map { it.toString() }.toTypedArray()
                val stations = withDatabase(code, file) { db ->
                    val found = mutableListOf<ChargerStation>()
                    try {
                        db.rawQuery(StationSqlQueries.byIdsQuery(chunk.size), args).use { cursor ->
                            while (cursor.moveToNext()) {
                                found.add(readStation(cursor))
                            }
                        }
                    } catch (_: SQLiteException) {
                        Unit
                    }
                    found
                }.orEmpty()

                for (station in stations) {
                    val dist = if (anchorLat != null && anchorLng != null) {
                        GeoMath.haversineMeters(anchorLat, anchorLng, station.lat, station.lng)
                    } else {
                        0.0
                    }
                    result.add(StationWithDistance(station, dist))
                }
            }
        }
        result.sortedBy { it.distanceMeters }
    }

    private fun queryBoundsAcrossPacks(
        files: Map<String, File>,
        box: BoundingBox,
        connectorMask: Int,
        minPowerKw: Double,
        perPackLimit: Int,
    ): List<ChargerStation> {
        val args = StationSqlQueries.boundsArgs(box, connectorMask, minPowerKw, perPackLimit)
        val out = mutableListOf<ChargerStation>()
        for ((code, file) in files) {
            val rows = withDatabase(code, file) { db ->
                querySingleDbBounds(code, db, args)
            }.orEmpty()
            out.addAll(rows)
        }
        return out
    }

    private fun querySingleDbBounds(code: String, db: SQLiteDatabase, args: Array<String>): List<ChargerStation> {
        val out = mutableListOf<ChargerStation>()
        if (rtreeUnavailable[code] != true) {
            try {
                db.rawQuery(StationSqlQueries.rtreeBoundsQuery(), args).use { cursor ->
                    while (cursor.moveToNext()) out.add(readStation(cursor))
                }
                return out
            } catch (e: SQLiteException) {
                if (e.message?.contains("rtree", ignoreCase = true) == true) {
                    rtreeUnavailable[code] = true
                }
            }
        }
        try {
            db.rawQuery(StationSqlQueries.btreeFallbackBoundsQuery(), args).use { cursor ->
                while (cursor.moveToNext()) out.add(readStation(cursor))
            }
        } catch (_: SQLiteException) {
            return emptyList()
        }
        return out
    }

    private fun readStation(c: Cursor): ChargerStation {
        val poolId = if (c.isNull(1)) null else c.getLong(1)
        val pointsJson = if (c.isNull(16)) null else c.getString(16)
        return ChargerStation(
            id = c.getLong(0),
            poolId = poolId,
            source = c.getString(2),
            lat = c.getDouble(3),
            lng = c.getDouble(4),
            city = if (c.isNull(5)) null else c.getString(5),
            province = if (c.isNull(6)) null else c.getString(6),
            postalCode = if (c.isNull(7)) null else c.getString(7),
            street = if (c.isNull(8)) null else c.getString(8),
            streetNumber = if (c.isNull(9)) null else c.getString(9),
            operatorName = if (c.isNull(10)) null else c.getString(10),
            maxPowerKw = c.getDouble(11),
            connectorMask = c.getInt(12),
            connectorIds = StationSqlQueries.parseIntCsv(if (c.isNull(13)) null else c.getString(13)),
            chargingModes = StationSqlQueries.parseIntCsv(if (c.isNull(14)) null else c.getString(14)),
            pointsCount = c.getInt(15),
            points = StationSqlQueries.parsePointsJson(pointsJson),
        )
    }

    companion object {
        private const val FAVORITES_BATCH_SIZE = 500
    }
}
