package com.mobulum.evchargers

import com.mobulum.evchargers.data.PackManifestParser
import com.mobulum.evchargers.model.InstalledPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackManifestParserTest {

    private val sampleManifest = """
        {
          "schema_version": 1,
          "generated_at": "2026-12-31T14:00:00Z",
          "countries": [
            {
              "code": "pl",
              "name": "Poland",
              "registry": "EIPA",
              "has_live_status": true,
              "generated_at": "2026-12-31T10:00:00Z",
              "file": "pl.sqlite.gz",
              "stations": 6055,
              "sqlite_bytes": 3149824,
              "gzip_bytes": 754590,
              "sha256": "abc123",
              "gzip_sha256": "def456",
              "bbox": [14.1, 49.0, 24.1, 54.9]
            },
            {
              "code": "nl",
              "name": "Netherlands",
              "registry": "NDW",
              "has_live_status": false,
              "generated_at": "2026-12-31T10:00:00Z",
              "file": "nl.sqlite.gz",
              "stations": 76061,
              "sqlite_bytes": 25387008,
              "gzip_bytes": 9854959,
              "sha256": "999888",
              "gzip_sha256": "777666",
              "bbox": [-95.6, 0.0, 135.0, 90.0]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesManifestDetectsUpdatesAndIgnoresHugeNoisyBboxes() {
        val manifest = PackManifestParser.parse(sampleManifest)
        assertEquals(2, manifest.countries.size)
        val pl = manifest.countries.first { it.code == "pl" }
        assertTrue(pl.hasLiveStatus)
        assertTrue(pl.isOfficialRegistry)

        val upToDate = InstalledPack("pl", "", "abc123", 6055, 3149824)
        val outdated = InstalledPack("pl", "", "oldsha", 6000, 3000000)
        assertFalse(PackManifestParser.hasUpdate(pl, upToDate))
        assertTrue(PackManifestParser.hasUpdate(pl, outdated))

        val suggested = PackManifestParser.suggestForLocation(manifest.countries, 52.23, 21.01)
        assertEquals(listOf("pl"), suggested.map { it.code })
    }
}
