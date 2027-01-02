package dev.sagor.mika.data.radio

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import dev.sagor.mika.model.RadioStation
import dev.sagor.mika.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

@Immutable
data class OfflineRadioRecording(
    val id: String,
    val stationUuid: String,
    val stationName: String,
    val country: String,
    val genre: String,
    val logoUrl: String,
    val filePath: String,
    val mimeType: String,
    val recordedAtMs: Long,
    val durationMs: Long,
    val sizeBytes: Long
) {
    fun toLocalSong(): Song {
        val stableId = -((id.hashCode().toLong() and 0x3FFFFFFFL) + 5_000_000L)
        return Song(
            id = stableId,
            title = stationName.ifBlank { "Recorded Radio" },
            artist = if (country.isNotBlank()) "Offline Radio · $country" else "Offline Radio",
            album = genre.ifBlank { "Saved Broadcast" },
            albumId = -2L,
            artistId = -2L,
            durationMs = durationMs.coerceAtLeast(1_000L),
            contentUri = Uri.fromFile(File(filePath)).toString(),
            filePath = filePath,
            folderPath = File(filePath).parent.orEmpty(),
            folderName = "Offline Radio",
            mimeType = mimeType.ifBlank { "audio/mpeg" },
            sizeBytes = sizeBytes,
            dateAddedSec = recordedAtMs / 1000L,
            dateModifiedSec = recordedAtMs / 1000L,
            genre = genre,
            isLiveStream = false,
            streamLogoUrl = logoUrl,
            radioStationUuid = stationUuid
        )
    }
}

object OfflineRadioManager {
    private const val DIR_NAME = "offline_radio"
    private const val RECORDINGS_INDEX = "recordings.json"
    private const val MAX_RECORDING_BYTES = 128L * 1024L * 1024L // 128 MB safety cap per clip

    private fun baseDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun indexFile(context: Context): File =
        File(baseDir(context), RECORDINGS_INDEX)

    private fun stationCacheFile(context: Context, filterId: String): File =
        File(baseDir(context), "cache_${filterId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.json")

    fun loadRecordings(context: Context): List<OfflineRadioRecording> {
        val file = indexFile(context)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val path = obj.optString("filePath")
                    val audioFile = File(path)
                    if (!audioFile.exists() || audioFile.length() <= 0L) continue
                    add(
                        OfflineRadioRecording(
                            id = obj.optString("id"),
                            stationUuid = obj.optString("stationUuid"),
                            stationName = obj.optString("stationName", "Recorded Radio"),
                            country = obj.optString("country"),
                            genre = obj.optString("genre"),
                            logoUrl = obj.optString("logoUrl"),
                            filePath = path,
                            mimeType = obj.optString("mimeType", "audio/mpeg"),
                            recordedAtMs = obj.optLong("recordedAtMs"),
                            durationMs = obj.optLong("durationMs"),
                            sizeBytes = audioFile.length()
                        )
                    )
                }
            }.sortedByDescending { it.recordedAtMs }
        }.getOrDefault(emptyList())
    }

    private fun saveRecordings(context: Context, list: List<OfflineRadioRecording>) {
        val arr = JSONArray()
        list.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("id", rec.id)
                    put("stationUuid", rec.stationUuid)
                    put("stationName", rec.stationName)
                    put("country", rec.country)
                    put("genre", rec.genre)
                    put("logoUrl", rec.logoUrl)
                    put("filePath", rec.filePath)
                    put("mimeType", rec.mimeType)
                    put("recordedAtMs", rec.recordedAtMs)
                    put("durationMs", rec.durationMs)
                    put("sizeBytes", rec.sizeBytes)
                }
            )
        }
        runCatching { indexFile(context).writeText(arr.toString()) }
    }

    fun deleteRecording(context: Context, id: String): List<OfflineRadioRecording> {
        val current = loadRecordings(context)
        val target = current.firstOrNull { it.id == id }
        if (target != null) {
            runCatching { File(target.filePath).delete() }
        }
        val updated = current.filterNot { it.id == id }
        saveRecordings(context, updated)
        return updated
    }

    suspend fun recordStream(
        context: Context,
        station: RadioStation,
        isCancelled: () -> Boolean,
        onProgress: (elapsedMs: Long, bytesWritten: Long) -> Unit
    ): Result<OfflineRadioRecording> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        var outFile: File? = null
        val startMs = System.currentTimeMillis()

        try {
            val cleanUrl = station.streamUrl.trim()
            require(cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)) {
                "Invalid stream URL."
            }

            var currentUrl = cleanUrl
            var redirects = 0
            while (redirects < 5) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    setRequestProperty("User-Agent", "MikaPlayer/1.0")
                    setRequestProperty("Icy-MetaData", "0")
                }
                conn.connect()
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location").orEmpty()
                    conn.disconnect()
                    if (loc.isBlank()) error("Stream redirect missing location.")
                    currentUrl = loc
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    conn.disconnect()
                    error("Stream server returned HTTP $code.")
                }
                connection = conn
                break
            }

            val activeConn = connection ?: error("Could not connect to radio stream.")
            val contentType = activeConn.contentType.orEmpty().lowercase()
            val (ext, mime) = when {
                contentType.contains("aac") || station.codec.equals("AAC", true) -> "aac" to "audio/aac"
                contentType.contains("ogg") || contentType.contains("opus") || station.codec.equals("OGG", true) -> "ogg" to "audio/ogg"
                contentType.contains("flac") -> "flac" to "audio/flac"
                else -> "mp3" to "audio/mpeg"
            }

            val id = UUID.randomUUID().toString()
            val destFile = File(baseDir(context), "rec_${System.currentTimeMillis()}.$ext")
            outFile = destFile

            var totalBytes = 0L
            var lastUiUpdateMs = 0L
            val buffer = ByteArray(16 * 1024)

            activeConn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    while (!isCancelled() && totalBytes < MAX_RECORDING_BYTES) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        totalBytes += read
                        val now = System.currentTimeMillis()
                        if (now - lastUiUpdateMs >= 400L) {
                            onProgress(now - startMs, totalBytes)
                            lastUiUpdateMs = now
                        }
                    }
                    output.flush()
                }
            }

            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1_000L)
            if (totalBytes < 4_096L) {
                destFile.delete()
                return@withContext Result.failure(IllegalStateException("Recording too short — no audio captured."))
            }

            val recording = OfflineRadioRecording(
                id = id,
                stationUuid = station.stationUuid,
                stationName = station.name.ifBlank { "Live Radio" },
                country = station.country,
                genre = station.primaryGenre,
                logoUrl = station.faviconUrl,
                filePath = destFile.absolutePath,
                mimeType = mime,
                recordedAtMs = System.currentTimeMillis(),
                durationMs = elapsedMs,
                sizeBytes = totalBytes
            )
            val updated = listOf(recording) + loadRecordings(context)
            saveRecordings(context, updated)
            Result.success(recording)
        } catch (e: Exception) {
            if (outFile != null && outFile.exists() && outFile.length() >= 4_096L && isCancelled()) {
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1_000L)
                val recording = OfflineRadioRecording(
                    id = UUID.randomUUID().toString(),
                    stationUuid = station.stationUuid,
                    stationName = station.name.ifBlank { "Live Radio" },
                    country = station.country,
                    genre = station.primaryGenre,
                    logoUrl = station.faviconUrl,
                    filePath = outFile.absolutePath,
                    mimeType = "audio/mpeg",
                    recordedAtMs = System.currentTimeMillis(),
                    durationMs = elapsedMs,
                    sizeBytes = outFile.length()
                )
                saveRecordings(context, listOf(recording) + loadRecordings(context))
                Result.success(recording)
            } else {
                outFile?.delete()
                Result.failure(e)
            }
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    fun cacheStations(context: Context, filterId: String, stations: List<RadioStation>) {
        if (stations.isEmpty()) return
        val arr = JSONArray()
        stations.take(60).forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("stationUuid", s.stationUuid)
                    put("name", s.name)
                    put("streamUrl", s.streamUrl)
                    put("country", s.country)
                    put("countryCode", s.countryCode)
                    put("tags", s.tags)
                    put("faviconUrl", s.faviconUrl)
                    put("bitrate", s.bitrate)
                    put("codec", s.codec)
                    put("homepage", s.homepage)
                    put("votes", s.votes)
                }
            )
        }
        runCatching { stationCacheFile(context, filterId).writeText(arr.toString()) }
    }

    fun loadCachedStations(context: Context, filterId: String): List<RadioStation> {
        val file = stationCacheFile(context, filterId)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        RadioStation(
                            stationUuid = o.optString("stationUuid"),
                            name = o.optString("name"),
                            streamUrl = o.optString("streamUrl"),
                            country = o.optString("country"),
                            countryCode = o.optString("countryCode"),
                            tags = o.optString("tags"),
                            faviconUrl = o.optString("faviconUrl"),
                            bitrate = o.optInt("bitrate"),
                            codec = o.optString("codec"),
                            homepage = o.optString("homepage"),
                            votes = o.optInt("votes")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
