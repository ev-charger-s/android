package com.mobulum.evchargers.data

import com.mobulum.evchargers.model.AvailabilityStatus
import com.mobulum.evchargers.model.LivePointStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class LiveStatusClient(
    private val baseUrl: String,
    private val httpClient: OkHttpClient = defaultClient(),
    private val cacheTtlMs: Long = 60_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private data class CachedEntry(val value: LivePointStatus, val expiresAtMs: Long)

    private val cache = ConcurrentHashMap<String, CachedEntry>()

    suspend fun fetchStatuses(
        countryCode: String,
        pointIds: List<Long>,
    ): Map<Long, LivePointStatus> = withContext(Dispatchers.IO) {
        val cc = countryCode.trim().lowercase()
        if (cc.length != 2 || pointIds.isEmpty()) return@withContext emptyMap()

        val now = clockMs()
        val result = mutableMapOf<Long, LivePointStatus>()
        val missing = mutableListOf<Long>()

        for (id in pointIds.distinct().take(MAX_BATCH)) {
            val cached = cache["$cc:$id"]
            if (cached != null && cached.expiresAtMs > now) {
                result[id] = cached.value
            } else {
                missing.add(id)
            }
        }

        if (missing.isEmpty()) return@withContext result

        val cleanBase = baseUrl.trimEnd('/')
        val url = "$cleanBase/v1/status?country=$cc&pointIds=${missing.joinToString(",")}"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext result
                val body = response.body?.string() ?: return@withContext result
                val root = JSONObject(body)
                if (!root.optBoolean("live", false)) return@withContext result
                val statusesObj = root.optJSONObject("statuses") ?: return@withContext result
                val expiresAt = now + cacheTtlMs

                val keys = statusesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val pointId = key.toLongOrNull() ?: continue
                    val item = statusesObj.optJSONObject(key) ?: continue
                    val parsed = LivePointStatus(
                        status = AvailabilityStatus.parse(item.optString("status")),
                        price = item.optString("price").takeIf { it.isNotBlank() },
                        priceDetails = item.optString("price_details").takeIf { it.isNotBlank() },
                        updatedAt = item.optString("updated_at").takeIf { it.isNotBlank() },
                    )
                    cache["$cc:$pointId"] = CachedEntry(parsed, expiresAt)
                    result[pointId] = parsed
                }
            }
        } catch (_: Exception) {
            // Non-blocking graceful offline fallback: return whatever was cached
        }

        result
    }

    companion object {
        const val MAX_BATCH: Int = 100

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }
}
