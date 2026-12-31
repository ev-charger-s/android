package com.mobulum.evchargers.model

data class ChargerConnector(
    val interfaceId: Int,
    val powerKw: Double?,
)

data class ChargerPoint(
    val id: Long,
    val name: String? = null,
    val status: String? = null,
    val price: String? = null,
    val priceDetails: String? = null,
    val connectors: List<ChargerConnector> = emptyList(),
)

data class ChargerStation(
    val id: Long,
    val poolId: Long? = null,
    val source: String,
    val lat: Double,
    val lng: Double,
    val city: String? = null,
    val province: String? = null,
    val postalCode: String? = null,
    val street: String? = null,
    val streetNumber: String? = null,
    val operatorName: String? = null,
    val maxPowerKw: Double,
    val connectorMask: Int,
    val connectorIds: List<Int>,
    val chargingModes: List<Int>,
    val pointsCount: Int,
    val points: List<ChargerPoint>,
) {
    val favoriteKey: String
        get() = "$source:$id"

    val displayName: String
        get() = operatorName?.takeIf { it.isNotBlank() }
            ?: street?.takeIf { it.isNotBlank() }
            ?: city?.takeIf { it.isNotBlank() }
            ?: "EV #$id"

    val formattedAddress: String
        get() {
            val streetLine = listOfNotNull(
                street?.takeIf { it.isNotBlank() },
                streetNumber?.takeIf { it.isNotBlank() },
            ).joinToString(" ")
            val cityLine = listOfNotNull(
                postalCode?.takeIf { it.isNotBlank() },
                city?.takeIf { it.isNotBlank() },
            ).joinToString(" ")
            return listOf(streetLine, cityLine)
                .filter { it.isNotBlank() }
                .joinToString(", ")
                .ifBlank { String.format("%.4f, %.4f", lat, lng) }
        }
}

data class StationWithDistance(
    val station: ChargerStation,
    val distanceMeters: Double,
)

enum class AvailabilityStatus {
    AVAILABLE,
    OCCUPIED,
    OUT_OF_ORDER,
    UNKNOWN;

    companion object {
        fun parse(raw: String?): AvailabilityStatus = when (raw?.uppercase()) {
            "AVAILABLE" -> AVAILABLE
            "OCCUPIED" -> OCCUPIED
            "OUT_OF_ORDER" -> OUT_OF_ORDER
            else -> UNKNOWN
        }
    }
}

data class LivePointStatus(
    val status: AvailabilityStatus,
    val price: String? = null,
    val priceDetails: String? = null,
    val updatedAt: String? = null,
)

data class LiveAvailability(
    val available: Int,
    val occupied: Int,
    val outOfOrder: Int,
    val total: Int,
    val samplePrice: String?,
) {
    companion object {
        fun summarize(station: ChargerStation, statuses: Map<Long, LivePointStatus>): LiveAvailability? {
            if (station.points.isEmpty()) return null
            var available = 0
            var occupied = 0
            var outOfOrder = 0
            var matched = 0
            var price: String? = null
            for (pt in station.points) {
                val live = statuses[pt.id] ?: continue
                matched++
                when (live.status) {
                    AvailabilityStatus.AVAILABLE -> available++
                    AvailabilityStatus.OCCUPIED -> occupied++
                    AvailabilityStatus.OUT_OF_ORDER -> outOfOrder++
                    AvailabilityStatus.UNKNOWN -> Unit
                }
                if (price == null && !live.price.isNullOrBlank()) {
                    price = live.price
                }
            }
            if (matched == 0) return null
            return LiveAvailability(
                available = available,
                occupied = occupied,
                outOfOrder = outOfOrder,
                total = station.points.size,
                samplePrice = price,
            )
        }
    }
}

data class VehicleProfile(
    val connectorMask: Int = ConnectorType.CCS2.bit,
    val minPowerKw: Double = 50.0,
    val dcOnly: Boolean = false,
) {
    val effectiveConnectorMask: Int
        get() {
            val base = if (connectorMask == 0) ConnectorType.ALL_MASK else connectorMask
            return if (dcOnly) {
                val dcFiltered = base and ConnectorType.DC_MASK
                if (dcFiltered == 0) ConnectorType.DC_MASK else dcFiltered
            } else {
                base
            }
        }
}

enum class CarFilterPreset {
    PROFILE,
    FAST_50,
    ULTRA_150,
    FAVORITES,
    ALL;

    fun next(): CarFilterPreset {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

data class CountryPackInfo(
    val code: String,
    val name: String,
    val registry: String,
    val hasLiveStatus: Boolean,
    val generatedAt: String,
    val file: String,
    val stations: Int,
    val sqliteBytes: Long,
    val gzipBytes: Long,
    val sha256: String,
    val gzipSha256: String,
    val bbox: BoundingBox,
) {
    val isOfficialRegistry: Boolean
        get() = registry != "OpenChargeMap"
}

data class PackManifest(
    val schemaVersion: Int,
    val generatedAt: String,
    val countries: List<CountryPackInfo>,
)

data class InstalledPack(
    val code: String,
    val generatedAt: String,
    val sha256: String,
    val stations: Int,
    val sqliteBytes: Long,
)
