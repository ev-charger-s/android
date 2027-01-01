package com.mobulum.evchargers.data

import android.content.Context
import com.mobulum.evchargers.model.CountryPackInfo
import com.mobulum.evchargers.model.InstalledPack
import com.mobulum.evchargers.model.PackManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PackManager(
    context: Context,
    private val manifestUrl: String,
    private val onPackChanged: (code: String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val packsDir = File(appContext.noBackupFilesDir, "packs")
    private val legacyPacksDir = File(appContext.filesDir, "packs")
    private val registryFile = File(packsDir, "installed_packs.json")
    private val registryTmpFile = File(packsDir, "installed_packs.json.tmp")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadMutex = Mutex()
    private val registryMutex = Mutex()
    @Volatile
    private var isLoaded = false
    private val activeDownloads = ConcurrentHashMap<String, Job>()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _installedPacks = MutableStateFlow<Map<String, InstalledPack>>(emptyMap())
    val installedPacks: StateFlow<Map<String, InstalledPack>> = _installedPacks.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val _manifest = MutableStateFlow<PackManifest?>(null)
    val manifest: StateFlow<PackManifest?> = _manifest.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    init {
        scope.launch {
            ensureLoaded()
        }
    }

    suspend fun ensureLoaded() {
        if (isLoaded) return
        loadMutex.withLock {
            if (isLoaded) return
            withContext(Dispatchers.IO) {
                if (!packsDir.exists()) {
                    packsDir.mkdirs()
                }
                migrateLegacyPacksIfNeeded()
                val loaded = loadInstalledFromDisk()
                registryMutex.withLock {
                    if (_installedPacks.value.isEmpty()) {
                        _installedPacks.value = loaded
                    }
                }
                isLoaded = true
            }
        }
    }

    fun clearError() {
        _lastError.value = null
    }

    fun hasAnyInstalledPack(): Boolean = _installedPacks.value.isNotEmpty()

    fun getPackFile(code: String): File = File(packsDir, "${code.lowercase()}.sqlite")

    fun listInstalledFiles(): Map<String, File> =
        _installedPacks.value.keys
            .map { it to getPackFile(it) }
            .filter { it.second.exists() && it.second.length() > 0L }
            .toMap()

    fun startDownload(pack: CountryPackInfo): Job {
        val code = pack.code.lowercase()
        activeDownloads[code]?.let { existing ->
            if (existing.isActive) return existing
        }
        _lastError.value = null
        val job = scope.launch {
            downloadPack(pack).onFailure { err ->
                _lastError.value = err.message ?: "Download failed"
            }
        }
        activeDownloads[code] = job
        job.invokeOnCompletion {
            activeDownloads.remove(code, job)
        }
        return job
    }

    suspend fun refreshManifest(): Result<PackManifest> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(manifestUrl).get().build()
            httpClient.newCall(request).awaitResponse().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val text = resp.body?.string()
                    ?: return@withContext Result.failure(IllegalStateException("Empty manifest"))
                val parsed = PackManifestParser.parse(text)
                _manifest.value = parsed
                Result.success(parsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadPack(pack: CountryPackInfo): Result<InstalledPack> = withContext(Dispatchers.IO) {
        ensureLoaded()
        if (pack.sqliteBytes <= 0L) {
            return@withContext Result.failure(IllegalStateException("Invalid pack size for ${pack.code}"))
        }
        val maxDecompressedBytes = maxOf((pack.sqliteBytes * 1.2).toLong(), 1024L * 1024L)
            .coerceAtMost(MAX_DECOMPRESSED_PACK_BYTES)

        val code = pack.code.lowercase()
        val baseUrl = manifestUrl.substringBeforeLast('/')
        val packUrl = "$baseUrl/${pack.file}"
        if (!packsDir.exists()) {
            packsDir.mkdirs()
        }
        val tmpFile = File(packsDir, ".$code.sqlite.tmp")
        val targetFile = getPackFile(code)

        updateProgress(code, 0f)
        try {
            val request = Request.Builder().url(packUrl).get().build()
            httpClient.newCall(request).awaitResponse().use { resp ->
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
                                currentCoroutineContext().ensureActive()
                                writtenBytes += read
                                if (writtenBytes > maxDecompressedBytes) {
                                    throw IllegalStateException(
                                        "Decompressed pack exceeded size limit for $code",
                                    )
                                }
                                fos.write(buffer, 0, read)
                                val pct = (writtenBytes.toFloat() / expectedBytes.toFloat()).coerceIn(0f, 0.99f)
                                updateProgress(code, pct)
                            }
                            fos.flush()
                        }
                    }
                }

                currentCoroutineContext().ensureActive()
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (actualSha != pack.sha256.lowercase()) {
                    tmpFile.delete()
                    throw IllegalStateException("SHA-256 mismatch for $code")
                }

                onPackChanged(code)
                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }

                val installed = InstalledPack(
                    code = code,
                    generatedAt = pack.generatedAt,
                    sha256 = pack.sha256.lowercase(),
                    stations = pack.stations,
                    sqliteBytes = targetFile.length(),
                )
                registryMutex.withLock {
                    val nextMap = _installedPacks.value.toMutableMap()
                    nextMap[code] = installed
                    saveInstalledAtomic(nextMap)
                    _installedPacks.value = nextMap
                }
                onPackChanged(code)
                Result.success(installed)
            }
        } catch (e: CancellationException) {
            tmpFile.delete()
            throw e
        } catch (e: Exception) {
            tmpFile.delete()
            Result.failure(e)
        } finally {
            clearProgress(code)
        }
    }

    suspend fun deletePack(code: String) = withContext(Dispatchers.IO) {
        ensureLoaded()
        val cc = code.lowercase()
        activeDownloads.remove(cc)?.cancel()
        onPackChanged(cc)
        val file = getPackFile(cc)
        if (file.exists()) file.delete()
        registryMutex.withLock {
            val nextMap = _installedPacks.value.toMutableMap()
            nextMap.remove(cc)
            saveInstalledAtomic(nextMap)
            _installedPacks.value = nextMap
        }
    }

    private fun updateProgress(code: String, value: Float) {
        _downloadProgress.update { current -> current + (code to value) }
    }

    private fun clearProgress(code: String) {
        _downloadProgress.update { current -> current - code }
    }

    private fun migrateLegacyPacksIfNeeded() {
        if (!legacyPacksDir.exists() || !legacyPacksDir.isDirectory) return
        val files = legacyPacksDir.listFiles().orEmpty()
        for (src in files) {
            if (!src.isFile || src.name.endsWith(".tmp")) {
                src.delete()
                continue
            }
            val dest = File(packsDir, src.name)
            if (!dest.exists()) {
                val moved = src.renameTo(dest)
                if (!moved) {
                    try {
                        src.copyTo(dest, overwrite = false)
                        src.delete()
                    } catch (_: Exception) {
                        Unit
                    }
                }
            } else {
                src.delete()
            }
        }
        legacyPacksDir.delete()
    }

    private fun loadInstalledFromDisk(): Map<String, InstalledPack> {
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

    private fun saveInstalledAtomic(map: Map<String, InstalledPack>) {
        if (!packsDir.exists()) {
            packsDir.mkdirs()
        }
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
        registryTmpFile.writeText(arr.toString())
        if (!registryTmpFile.renameTo(registryFile)) {
            registryTmpFile.copyTo(registryFile, overwrite = true)
            registryTmpFile.delete()
        }
    }

    private suspend fun Call.awaitResponse(): Response =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { cancel() }
            enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (cont.isActive) {
                            cont.resume(response)
                        } else {
                            response.close()
                        }
                    }
                },
            )
        }

    companion object {
        private const val MAX_DECOMPRESSED_PACK_BYTES: Long = 512L * 1024L * 1024L
    }
}
