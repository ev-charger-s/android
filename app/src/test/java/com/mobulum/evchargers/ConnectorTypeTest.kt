package com.mobulum.evchargers

import com.mobulum.evchargers.model.ConnectorType
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectorTypeTest {

    @Test
    fun mapsEipaInterfaceIdsToExpectedEnum() {
        assertEquals(ConnectorType.CCS2, ConnectorType.fromInterfaceId(29))
        assertEquals(ConnectorType.TYPE2, ConnectorType.fromInterfaceId(10))
        assertEquals(ConnectorType.TYPE2, ConnectorType.fromInterfaceId(17))
        assertEquals(ConnectorType.CHADEMO, ConnectorType.fromInterfaceId(11))
        assertEquals(ConnectorType.TESLA, ConnectorType.fromInterfaceId(25))
        assertEquals(ConnectorType.TYPE1_CCS1, ConnectorType.fromInterfaceId(30))
        assertEquals(ConnectorType.OTHER, ConnectorType.fromInterfaceId(6))
    }

    @Test
    fun formatsConnectorAndPowerSummary() {
        val mask = ConnectorType.CCS2.bit or ConnectorType.TYPE2.bit
        assertEquals("CCS2 / Type 2 · 150 kW", ConnectorType.formatSummary(mask, 150.0))
        assertEquals("Type 2 · 7.4 kW", ConnectorType.formatSummary(ConnectorType.TYPE2.bit, 7.4))
    }
}
