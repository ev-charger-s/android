package com.mobulum.evchargers.model

/**
 * Connector bitmask matching scripts/lib/connector-mask.mjs in ev-charger-s/web.
 */
enum class ConnectorType(
    val bit: Int,
    val label: String,
    val isDc: Boolean,
    val interfaceIds: Set<Int>,
) {
    CCS2(bit = 1, label = "CCS2", isDc = true, interfaceIds = setOf(29)),
    TYPE2(bit = 2, label = "Type 2", isDc = false, interfaceIds = setOf(10, 17)),
    CHADEMO(bit = 4, label = "CHAdeMO", isDc = true, interfaceIds = setOf(11)),
    TESLA(bit = 8, label = "Tesla", isDc = true, interfaceIds = setOf(25, -2)),
    TYPE1_CCS1(bit = 16, label = "Type 1 / CCS1", isDc = false, interfaceIds = setOf(19, 20, 30, -7)),
    OTHER(bit = 32, label = "Other", isDc = false, interfaceIds = emptySet());

    companion object {
        const val ALL_MASK: Int = 1 or 2 or 4 or 8 or 16 or 32
        const val DC_MASK: Int = 1 or 4 or 8

        fun fromInterfaceId(interfaceId: Int): ConnectorType = when (interfaceId) {
            in CCS2.interfaceIds -> CCS2
            in TYPE2.interfaceIds -> TYPE2
            in CHADEMO.interfaceIds -> CHADEMO
            in TESLA.interfaceIds -> TESLA
            in TYPE1_CCS1.interfaceIds -> TYPE1_CCS1
            else -> OTHER
        }

        fun labelsForMask(mask: Int): List<String> =
            entries.filter { (mask and it.bit) != 0 }.map { it.label }

        fun formatSummary(mask: Int, maxPowerKw: Double): String {
            val labels = labelsForMask(mask).take(2).joinToString(" / ")
            val powerText = if (maxPowerKw > 0) {
                val rounded = if (maxPowerKw % 1.0 == 0.0) {
                    maxPowerKw.toInt().toString()
                } else {
                    String.format("%.1f", maxPowerKw)
                }
                "$rounded kW"
            } else {
                ""
            }
            return when {
                labels.isNotEmpty() && powerText.isNotEmpty() -> "$labels · $powerText"
                powerText.isNotEmpty() -> powerText
                labels.isNotEmpty() -> labels
                else -> "EV"
            }
        }
    }
}
