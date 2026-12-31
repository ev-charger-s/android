package com.mobulum.evchargers.data

import android.content.Context
import com.mobulum.evchargers.model.CountryPackInfo
import com.mobulum.evchargers.model.InstalledPack
import com.mobulum.evchargers.model.PackManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

class PackManager(
    context: Context,
    private val manifestUrl: String,
    private val onPackChanged: (code: String) -> Unit = {},
) {
    private val packsDir = File(context.filesDir, "packs").apply { mkdirs() }
    private val registryFile = File(packsDir, "installed_packs.json")

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _installedPacks = MutableStateFlow<Map<String, InstalledPack>>(loadInstalled())
    val installedPacks: StateFlow<Map<String, InstalledPack>> = _installedPacks.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val _manifest = MutableStateFlow<PackManifest?>(null)
    val manifest: StateFlow<PackManifest?> = _manifest.asStateFlow()

    fun getPackFile(code: String): File = File(packsDir, "${code.lowercase()}.sqlite")

    fun listInstalledFiles(): Map<String, File> =
        _installedPacks.value.keys
            .map { it to getPackFile(it) }
            .filter { it.second.exists() && it.second.length() > 0L }
            .toMap()

    suspend fun refreshManifest(): Result<PackManifest> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(manifestUrl).get().build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val text = resp.body?.string()
                    ?: return@withContext Result.failure(IllegalStateException("Empty manifest"))
                val parsed = PackManifestParser.parse(text)
                _manifest.value = parsed
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadPack(pack: CountryPackInfo): Result<InstalledPack> = withContext(Dispatchers.IO) {
        val baseUrl = manifestUrl.substringBeforeLast('/')
        val packUrl = "$baseUrl/${pack.file}"
        val tmpFile = File(packsDir, ".${pack.code}.sqlite.tmp")
        val targetFile = getPackFile(pack.code)

        updateProgress(pack.code, 0f)
        try {
            val request = Request.Builder().url(packUrl).get().build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code} downloading ${pack.file}")
                }
                val body = resp.body ?: throw IllegalStateException("Empty pack body")
                val expectedBytes = pack.sqliteBytes.coerceAtLeast(1L)
                val digest = MessageDigest.getInstance("SHA-256")
                var writtenBytes = 0L

                GZIPInputStream(body.byteStream()).use { gzIn ->
                    DigestInputStream(gzIn, digest).use { dis ->
                        FileOutputStream(tmpFile).use { fos ->
                            val buffer = ByteArray(16 * 1024)
                            var read: Int
                            while (dis.read(buffer).also { read = it } != -1) {
                                fos.write(buffer, 0, read)
                                writtenBytes += read
                                val pct = (writtenBytes.toFloat() / expectedBytes.toFloat()).coerceIn(0f, 0.99f)
                                updateProgress(pack.code, pct)
                            }
                            fos.flush()
                        }
                    }
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (actualSha != pack.sha256.lowercase()) {
                    tmpFile.delete()
                    throw IllegalStateException("SHA-256 mismatch for ${pack.code}")
                }

                onPackChanged(pack.code)
                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }

                val installed = InstalledPack(
                    code = pack.code,
                    generatedAt = pack.generatedAt,
                    sha256 = pack.sha256.lowercase(),
                    stations = pack.stations,
                    sqliteBytes = targetFile.length(),
                )
                val nextMap = _installedPacks.value.toMutableMap()
                nextMap[pack.code] = installed
                _installedPacks.value = nextMap
                saveInstalled(nextMap)
                onPackChanged(pack.code)
                Result.success(installed)
            }
        } catch (e: Exception) {
            tmpFile.delete()
            Result.failure(e)
        } finally {
            clearProgress(pack.code)
        }
    }

    suspend fun deletePack(code: String) = withContext(Dispatchers.IO) {
        val cc = code.lowercase()
        onPackChanged(cc)
        val file = getPackFile(cc)
        if (file.exists()) file.delete()
        val nextMap = _installedPacks.value.toMutableMap()
        nextMap.remove(cc)
        _installedPacks.value = nextMap
        saveInstalled(nextMap)
    }

    private fun updateProgress(code: String, value: Float) {
        val next = _downloadProgress.value.toMutableMap()
        next[code] = value
        _downloadProgress.value = next
    }

    private fun clearProgress(code: String) {
        val next = _downloadProgress.value.toMutableMap()
        next.remove(code)
        _downloadProgress.value = next
    }

    private fun loadInstalled(): Map<String, InstalledPack> {
        if (!registryFile.exists()) return emptyMap()
        return try {
            val arr = JSONArray(registryFile.readText())
            val map = mutableMapOf<String, InstalledPack>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val code = obj.optString("code").lowercase()
                if (code.length != 2 || !getPackFile(code).exists()) continue
                map[code] = InstalledPack(
                    code = code,
                    generatedAt = obj.optString("generated_at"),
                    sha256 = obj.optString("sha256").lowercase(),
                    stations = obj.optInt("stations", 0),
                    sqliteBytes = obj.optLong("sqlite_bytes", 0L),
                )
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun saveInstalled(map: Map<String, InstalledPack>) {
        val arr = JSONArray()
        for (item in map.values.sortedBy { it.code }) {
            arr.put(
                JSONObject().apply {
                    put("code", item.code)
                    put("generated_at", item.generatedAt)
                    put("sha256", item.sha256)
                    put("stations", item.stations)
                    put("sqlite_bytes", item.sqliteBytes)
                },
            )
        }
        registryFile.writeText(arr.toString())
    }
}
