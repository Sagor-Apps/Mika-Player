package dev.sagor.mika.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

@Immutable
data class AudioLabResult(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String,
    val isRingtone: Boolean = false
)

object AudioLabEngine {
    private const val SAMPLE_RATE_TARGET = 44100
    private const val CHANNELS_TARGET = 2
    private const val TIMEOUT_US = 10_000L

    fun sanitizeFileName(raw: String, fallback: String = "audio_edit"): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .replace(Regex("\\s+"), " ")
            .trim('.', ' ')
        return cleaned.ifBlank { fallback }.take(64)
    }

    suspend fun trimAudio(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        startMs: Long,
        endMs: Long,
        isRingtone: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            val safeStartMs = startMs.coerceAtLeast(0L)
            val safeEndMs = max(safeStartMs + 500L, endMs)
            val suffix = if (isRingtone) "ringtone" else "trim"
            val baseName = sanitizeFileName("${outputTitle}_$suffix", "mika_$suffix")
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }

            onProgress(0.05f)
            val sourceMime = probeAudioMime(context, sourceUri)
            val tryDirectMux = sourceMime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)

            if (tryDirectMux) {
                val outFile = File(tempDir, "${baseName}_${System.currentTimeMillis()}.m4a")
                try {
                    val muxedDurationMs = muxTrimAac(
                        context = context,
                        sourceUri = sourceUri,
                        outFile = outFile,
                        startUs = safeStartMs * 1000L,
                        endUs = safeEndMs * 1000L,
                        onProgress = onProgress
                    )
                    if (outFile.exists() && outFile.length() > 1024L) {
                        val result = publishToMediaStore(
                            context = context,
                            sourceFile = outFile,
                            displayName = "$baseName.m4a",
                            mimeType = "audio/mp4",
                            durationMs = muxedDurationMs.coerceAtLeast(safeEndMs - safeStartMs),
                            isRingtone = isRingtone
                        )
                        onProgress(1f)
                        return@runCatching result
                    }
                } finally {
                    outFile.delete()
                }
            }

            // Universal MediaCodec PCM decode -> WAV fallback
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            try {
                val writtenDurationMs = decodeRangeToWav(
                    context = context,
                    sourceUri = sourceUri,
                    outWav = outWav,
                    startUs = safeStartMs * 1000L,
                    endUs = safeEndMs * 1000L,
                    fadeInMs = 0L,
                    fadeOutMs = 0L,
                    gainDb = 0f,
                    normalize = false,
                    onProgress = onProgress
                )
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = writtenDurationMs.coerceAtLeast(safeEndMs - safeStartMs),
                    isRingtone = isRingtone
                )
                onProgress(1f)
                result
            } finally {
                outWav.delete()
            }
        }
    }

    suspend fun splitAudio(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        splitMs: Long,
        totalDurationMs: Long,
        onProgress: (Float) -> Unit = {}
    ): Result<Pair<AudioLabResult, AudioLabResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeTotal = totalDurationMs.coerceAtLeast(2000L)
            val safeSplit = splitMs.coerceIn(500L, safeTotal - 500L)
            val part1 = trimAudio(
                context = context,
                sourceUri = sourceUri,
                outputTitle = "${outputTitle}_part1",
                startMs = 0L,
                endMs = safeSplit,
                isRingtone = false,
                onProgress = { p -> onProgress(p * 0.5f) }
            ).getOrThrow()
            val part2 = trimAudio(
                context = context,
                sourceUri = sourceUri,
                outputTitle = "${outputTitle}_part2",
                startMs = safeSplit,
                endMs = safeTotal,
                isRingtone = false,
                onProgress = { p -> onProgress(0.5f + p * 0.5f) }
            ).getOrThrow()
            Pair(part1, part2)
        }
    }

    suspend fun mergeAudios(
        context: Context,
        sourceUris: List<Uri>,
        outputTitle: String,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceUris.size >= 2) { "Select at least 2 tracks to merge." }
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }
            val baseName = sanitizeFileName("${outputTitle}_merged", "mika_merged")
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            var totalBytesWritten = 0L

            try {
                BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                    writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, 0L)
                    sourceUris.forEachIndexed { index, uri ->
                        currentCoroutineContext().ensureActive()
                        val bytes = decodeRangeToPcmStream(
                            context = context,
                            sourceUri = uri,
                            output = bos,
                            startUs = 0L,
                            endUs = Long.MAX_VALUE,
                            targetSampleRate = SAMPLE_RATE_TARGET,
                            targetChannels = CHANNELS_TARGET,
                            onProgress = { trackP ->
                                val overall = (index.toFloat() + trackP) / sourceUris.size.toFloat()
                                onProgress(overall * 0.94f)
                            }
                        )
                        totalBytesWritten += bytes
                    }
                }
                if (totalBytesWritten <= 0L) {
                    error("No decodable audio data found in the selected tracks.")
                }
                patchWavHeader(outWav, totalBytesWritten)
                val durationMs = pcmBytesToDurationMs(totalBytesWritten, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = durationMs,
                    isRingtone = false
                )
                onProgress(1f)
                result
            } finally {
                outWav.delete()
            }
        }
    }

    suspend fun enhanceAudio(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        startMs: Long,
        endMs: Long,
        fadeInMs: Long,
        fadeOutMs: Long,
        gainDb: Float,
        normalize: Boolean,
        isRingtone: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            val safeStartMs = startMs.coerceAtLeast(0L)
            val safeEndMs = max(safeStartMs + 500L, endMs)
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }
            val tag = if (isRingtone) "ringtone" else "enhanced"
            val baseName = sanitizeFileName("${outputTitle}_$tag", "mika_$tag")
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            try {
                val durationMs = decodeRangeToWav(
                    context = context,
                    sourceUri = sourceUri,
                    outWav = outWav,
                    startUs = safeStartMs * 1000L,
                    endUs = safeEndMs * 1000L,
                    fadeInMs = fadeInMs.coerceAtLeast(0L),
                    fadeOutMs = fadeOutMs.coerceAtLeast(0L),
                    gainDb = gainDb.coerceIn(-12f, 12f),
                    normalize = normalize,
                    onProgress = onProgress
                )
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = durationMs,
                    isRingtone = isRingtone
                )
                onProgress(1f)
                result
            } finally {
                outWav.delete()
            }
        }
    }

    suspend fun speedPitchAudio(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        speedFactor: Float,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            val safeSpeed = speedFactor.coerceIn(0.5f, 2.5f)
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }
            val tempPcm = File(tempDir, "spd_${System.nanoTime()}.pcm")
            val baseName = sanitizeFileName("${outputTitle}_speed_${String.format(java.util.Locale.US, "%.2fx", safeSpeed)}", "mika_speed")
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            try {
                val totalBytes = BufferedOutputStream(FileOutputStream(tempPcm), 64 * 1024).use { bos ->
                    decodeRangeToPcmStream(
                        context = context,
                        sourceUri = sourceUri,
                        output = bos,
                        startUs = 0L,
                        endUs = Long.MAX_VALUE,
                        targetSampleRate = SAMPLE_RATE_TARGET,
                        targetChannels = CHANNELS_TARGET,
                        onProgress = { p -> onProgress(p * 0.65f) }
                    )
                }
                if (totalBytes <= 0L) error("No decodable audio data found.")
                val bytesPerFrame = CHANNELS_TARGET * 2
                val srcFrames = (totalBytes / bytesPerFrame).toInt()
                val dstFrames = (srcFrames / safeSpeed).toInt().coerceAtLeast(1)
                val dstBytes = dstFrames.toLong() * bytesPerFrame

                RandomAccessFile(tempPcm, "r").use { raf ->
                    val srcData = ByteArray(srcFrames * bytesPerFrame)
                    raf.readFully(srcData)
                    val srcBb = ByteBuffer.wrap(srcData).order(ByteOrder.LITTLE_ENDIAN)
                    BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                        writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, dstBytes)
                        val chunkFrames = 4096
                        val outChunk = ByteArray(chunkFrames * bytesPerFrame)
                        val outBb = ByteBuffer.wrap(outChunk).order(ByteOrder.LITTLE_ENDIAN)
                        var outFrame = 0
                        while (outFrame < dstFrames) {
                            currentCoroutineContext().ensureActive()
                            val count = min(chunkFrames, dstFrames - outFrame)
                            outBb.clear()
                            for (i in 0 until count) {
                                val srcPos = (outFrame + i) * safeSpeed
                                val idx0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
                                val idx1 = (idx0 + 1).coerceIn(0, srcFrames - 1)
                                val frac = srcPos - idx0
                                val off0 = idx0 * bytesPerFrame
                                val off1 = idx1 * bytesPerFrame
                                for (ch in 0 until CHANNELS_TARGET) {
                                    val s0 = srcBb.getShort(off0 + ch * 2).toFloat()
                                    val s1 = srcBb.getShort(off1 + ch * 2).toFloat()
                                    val interp = s0 + (s1 - s0) * frac
                                    outBb.putShort(interp.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                                }
                            }
                            bos.write(outChunk, 0, count * bytesPerFrame)
                            outFrame += count
                            onProgress(0.65f + (outFrame.toFloat() / dstFrames.toFloat()).coerceIn(0f, 1f) * 0.30f)
                        }
                    }
                }
                val durationMs = pcmBytesToDurationMs(dstBytes, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = durationMs,
                    isRingtone = false
                )
                onProgress(1f)
                result
            } finally {
                tempPcm.delete()
                outWav.delete()
            }
        }
    }

    suspend fun reverseAudio(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }
            val tempPcm = File(tempDir, "rev_${System.nanoTime()}.pcm")
            val baseName = sanitizeFileName("${outputTitle}_reversed", "mika_reversed")
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            try {
                val totalBytes = BufferedOutputStream(FileOutputStream(tempPcm), 64 * 1024).use { bos ->
                    decodeRangeToPcmStream(
                        context = context,
                        sourceUri = sourceUri,
                        output = bos,
                        startUs = 0L,
                        endUs = Long.MAX_VALUE,
                        targetSampleRate = SAMPLE_RATE_TARGET,
                        targetChannels = CHANNELS_TARGET,
                        onProgress = { p -> onProgress(p * 0.60f) }
                    )
                }
                if (totalBytes <= 0L) error("No decodable audio data found.")
                val bytesPerFrame = CHANNELS_TARGET * 2
                val totalFrames = totalBytes / bytesPerFrame

                RandomAccessFile(tempPcm, "r").use { raf ->
                    BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                        writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, totalFrames * bytesPerFrame)
                        val chunkFrames = 4096
                        val inBuf = ByteArray(chunkFrames * bytesPerFrame)
                        val outBuf = ByteArray(chunkFrames * bytesPerFrame)
                        var remaining = totalFrames
                        while (remaining > 0L) {
                            currentCoroutineContext().ensureActive()
                            val count = min(chunkFrames.toLong(), remaining).toInt()
                            val startFrame = remaining - count
                            val byteLen = count * bytesPerFrame
                            raf.seek(startFrame * bytesPerFrame)
                            raf.readFully(inBuf, 0, byteLen)
                            for (i in 0 until count) {
                                val srcOff = (count - 1 - i) * bytesPerFrame
                                val dstOff = i * bytesPerFrame
                                System.arraycopy(inBuf, srcOff, outBuf, dstOff, bytesPerFrame)
                            }
                            bos.write(outBuf, 0, byteLen)
                            remaining -= count
                            if (totalFrames > 0L) {
                                onProgress(0.60f + ((totalFrames - remaining).toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f) * 0.36f)
                            }
                        }
                    }
                }
                val durationMs = pcmBytesToDurationMs(totalFrames * bytesPerFrame, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = durationMs,
                    isRingtone = false
                )
                onProgress(1f)
                result
            } finally {
                tempPcm.delete()
                outWav.delete()
            }
        }
    }

    suspend fun loopExtendAudio(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        loopCount: Int,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            val safeLoops = loopCount.coerceIn(2, 6)
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }
            val tempPcm = File(tempDir, "loop_${System.nanoTime()}.pcm")
            val baseName = sanitizeFileName("${outputTitle}_loop_${safeLoops}x", "mika_loop")
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            try {
                val singleBytes = BufferedOutputStream(FileOutputStream(tempPcm), 64 * 1024).use { bos ->
                    decodeRangeToPcmStream(
                        context = context,
                        sourceUri = sourceUri,
                        output = bos,
                        startUs = 0L,
                        endUs = Long.MAX_VALUE,
                        targetSampleRate = SAMPLE_RATE_TARGET,
                        targetChannels = CHANNELS_TARGET,
                        onProgress = { p -> onProgress(p * 0.55f) }
                    )
                }
                if (singleBytes <= 0L) error("No decodable audio data found.")
                val totalBytes = singleBytes * safeLoops
                BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                    writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, totalBytes)
                    val buf = ByteArray(32 * 1024)
                    repeat(safeLoops) { idx ->
                        currentCoroutineContext().ensureActive()
                        FileInputStream(tempPcm).use { fis ->
                            while (true) {
                                val r = fis.read(buf)
                                if (r <= 0) break
                                bos.write(buf, 0, r)
                            }
                        }
                        onProgress(0.55f + ((idx + 1).toFloat() / safeLoops.toFloat()) * 0.40f)
                    }
                }
                val durationMs = pcmBytesToDurationMs(totalBytes, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = durationMs,
                    isRingtone = false
                )
                onProgress(1f)
                result
            } finally {
                tempPcm.delete()
                outWav.delete()
            }
        }
    }

    suspend fun trimSilence(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        thresholdDb: Float = -38f,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }
            val tempPcm = File(tempDir, "sil_${System.nanoTime()}.pcm")
            val baseName = sanitizeFileName("${outputTitle}_trimmed_silence", "mika_no_silence")
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            try {
                val totalBytes = BufferedOutputStream(FileOutputStream(tempPcm), 64 * 1024).use { bos ->
                    decodeRangeToPcmStream(
                        context = context,
                        sourceUri = sourceUri,
                        output = bos,
                        startUs = 0L,
                        endUs = Long.MAX_VALUE,
                        targetSampleRate = SAMPLE_RATE_TARGET,
                        targetChannels = CHANNELS_TARGET,
                        onProgress = { p -> onProgress(p * 0.55f) }
                    )
                }
                if (totalBytes <= 0L) error("No decodable audio data found.")
                val bytesPerFrame = CHANNELS_TARGET * 2
                val totalFrames = totalBytes / bytesPerFrame
                val thresholdLinear = (10.0.pow(thresholdDb.toDouble() / 20.0) * Short.MAX_VALUE).toInt().coerceIn(50, 8000)

                // Scan head & tail silence bounds
                var firstActiveFrame = 0L
                var lastActiveFrame = totalFrames - 1L
                val scanBuf = ByteArray(16 * 1024)
                FileInputStream(tempPcm).use { fis ->
                    var framePos = 0L
                    var foundFirst = false
                    while (true) {
                        val read = fis.read(scanBuf)
                        if (read <= 0) break
                        val usable = (read / bytesPerFrame) * bytesPerFrame
                        val bb = ByteBuffer.wrap(scanBuf, 0, usable).order(ByteOrder.LITTLE_ENDIAN)
                        var off = 0
                        while (off < usable) {
                            val l = abs(bb.short.toInt())
                            val r = if (CHANNELS_TARGET >= 2) abs(bb.short.toInt()) else l
                            if (max(l, r) >= thresholdLinear) {
                                if (!foundFirst) {
                                    firstActiveFrame = framePos
                                    foundFirst = true
                                }
                                lastActiveFrame = framePos
                            }
                            framePos++
                            off += bytesPerFrame
                        }
                    }
                }
                val padFrames = (SAMPLE_RATE_TARGET * 0.08).toLong()
                val startFrame = (firstActiveFrame - padFrames).coerceAtLeast(0L)
                val endFrame = (lastActiveFrame + padFrames).coerceAtMost(totalFrames - 1L)
                if (endFrame <= startFrame) error("Track appears completely silent at this threshold.")
                val outBytes = (endFrame - startFrame + 1L) * bytesPerFrame

                RandomAccessFile(tempPcm, "r").use { raf ->
                    raf.seek(startFrame * bytesPerFrame)
                    BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                        writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, outBytes)
                        var rem = outBytes
                        while (rem > 0L) {
                            currentCoroutineContext().ensureActive()
                            val toRead = min(scanBuf.size.toLong(), rem).toInt()
                            val r = raf.read(scanBuf, 0, toRead)
                            if (r <= 0) break
                            bos.write(scanBuf, 0, r)
                            rem -= r
                            onProgress(0.55f + ((outBytes - rem).toFloat() / outBytes.toFloat()).coerceIn(0f, 1f) * 0.40f)
                        }
                    }
                }
                val durationMs = pcmBytesToDurationMs(outBytes, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = durationMs,
                    isRingtone = false
                )
                onProgress(1f)
                result
            } finally {
                tempPcm.delete()
                outWav.delete()
            }
        }
    }

    suspend fun bassTrebleTilt(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        bassGainDb: Float,
        trebleGainDb: Float,
        onProgress: (Float) -> Unit = {}
    ): Result<AudioLabResult> = withContext(Dispatchers.IO) {
        runCatching {
            val tempDir = File(context.cacheDir, "audio_lab_tmp").apply { mkdirs() }
            val tempPcm = File(tempDir, "eq_${System.nanoTime()}.pcm")
            val baseName = sanitizeFileName("${outputTitle}_eq_tone", "mika_eq")
            val outWav = File(tempDir, "${baseName}_${System.currentTimeMillis()}.wav")
            try {
                val totalBytes = BufferedOutputStream(FileOutputStream(tempPcm), 64 * 1024).use { bos ->
                    decodeRangeToPcmStream(
                        context = context,
                        sourceUri = sourceUri,
                        output = bos,
                        startUs = 0L,
                        endUs = Long.MAX_VALUE,
                        targetSampleRate = SAMPLE_RATE_TARGET,
                        targetChannels = CHANNELS_TARGET,
                        onProgress = { p -> onProgress(p * 0.55f) }
                    )
                }
                if (totalBytes <= 0L) error("No decodable audio data found.")
                val bassBoost = (10.0.pow(bassGainDb.coerceIn(-12f, 12f) / 20.0).toFloat() - 1f)
                val trebleBoost = (10.0.pow(trebleGainDb.coerceIn(-12f, 12f) / 20.0).toFloat() - 1f)
                val lpAlpha = 0.045f // ~320 Hz one-pole low-pass cutoff
                val lpState = FloatArray(CHANNELS_TARGET)

                BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                    writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, totalBytes)
                    FileInputStream(tempPcm).use { fis ->
                        val inBuf = ByteArray(16 * 1024)
                        val outBuf = ByteArray(16 * 1024)
                        var processed = 0L
                        val bytesPerFrame = CHANNELS_TARGET * 2
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = fis.read(inBuf)
                            if (read <= 0) break
                            val usable = (read / bytesPerFrame) * bytesPerFrame
                            val inBb = ByteBuffer.wrap(inBuf, 0, usable).order(ByteOrder.LITTLE_ENDIAN)
                            val outBb = ByteBuffer.wrap(outBuf, 0, usable).order(ByteOrder.LITTLE_ENDIAN)
                            var off = 0
                            while (off < usable) {
                                for (ch in 0 until CHANNELS_TARGET) {
                                    val x = inBb.short.toFloat()
                                    val low = lpState[ch] + lpAlpha * (x - lpState[ch])
                                    lpState[ch] = low
                                    val high = x - low
                                    val y = x + low * bassBoost + high * trebleBoost
                                    outBb.putShort(y.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                                }
                                off += bytesPerFrame
                            }
                            bos.write(outBuf, 0, usable)
                            processed += usable
                            onProgress(0.55f + (processed.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) * 0.40f)
                        }
                    }
                }
                val durationMs = pcmBytesToDurationMs(totalBytes, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
                val result = publishToMediaStore(
                    context = context,
                    sourceFile = outWav,
                    displayName = "$baseName.wav",
                    mimeType = "audio/wav",
                    durationMs = durationMs,
                    isRingtone = false
                )
                onProgress(1f)
                result
            } finally {
                tempPcm.delete()
                outWav.delete()
            }
        }
    }

    fun canWriteSystemSettings(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.System.canWrite(context)
        } else {
            true
        }
    }

    fun openWriteSettingsScreen(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun setAsDefaultRingtone(context: Context, uri: Uri): Boolean {
        if (!canWriteSystemSettings(context)) return false
        return runCatching {
            RingtoneManager.setActualDefaultRingtoneUri(
                context,
                RingtoneManager.TYPE_RINGTONE,
                uri
            )
            true
        }.getOrDefault(false)
    }

    private fun probeAudioMime(context: Context, uri: Uri): String {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) return mime
            }
            ""
        } catch (_: Exception) {
            ""
        } finally {
            runCatching { extractor.release() }
        }
    }

    private suspend fun muxTrimAac(
        context: Context,
        sourceUri: Uri,
        outFile: File,
        startUs: Long,
        endUs: Long,
        onProgress: (Float) -> Unit
    ): Long {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = fmt
                    break
                }
            }
            if (trackIndex < 0 || format == null) error("No audio track found.")
            extractor.selectTrack(trackIndex)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrack = muxer.addTrack(format)
            muxer.start()

            val buffer = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            val spanUs = (endUs - startUs).coerceAtLeast(1L)
            var basePtsUs = -1L
            var lastPtsUs = 0L

            while (true) {
                currentCoroutineContext().ensureActive()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val pts = extractor.sampleTime
                if (pts > endUs) break
                if (pts >= startUs - 50_000L) {
                    if (basePtsUs < 0L) basePtsUs = pts
                    val adjPts = (pts - basePtsUs).coerceAtLeast(0L)
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = adjPts
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxTrack, buffer, info)
                    lastPtsUs = adjPts
                    onProgress(0.1f + ((pts - startUs).coerceAtLeast(0L).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f) * 0.85f)
                }
                extractor.advance()
            }
            return lastPtsUs / 1000L
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun decodeRangeToWav(
        context: Context,
        sourceUri: Uri,
        outWav: File,
        startUs: Long,
        endUs: Long,
        fadeInMs: Long,
        fadeOutMs: Long,
        gainDb: Float,
        normalize: Boolean,
        onProgress: (Float) -> Unit
    ): Long {
        val tempPcm = File(outWav.parentFile, "raw_${System.nanoTime()}.pcm")
        var peakAbs = 0
        var totalBytes = 0L
        val needsProcessing = fadeInMs > 0L || fadeOutMs > 0L || abs(gainDb) > 0.05f || normalize

        try {
            if (!needsProcessing) {
                BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                    writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, 0L)
                    totalBytes = decodeRangeToPcmStream(
                        context = context,
                        sourceUri = sourceUri,
                        output = bos,
                        startUs = startUs,
                        endUs = endUs,
                        targetSampleRate = SAMPLE_RATE_TARGET,
                        targetChannels = CHANNELS_TARGET,
                        onProgress = { p -> onProgress(0.08f + p * 0.86f) }
                    )
                }
                if (totalBytes <= 0L) error("Could not decode audio samples.")
                patchWavHeader(outWav, totalBytes)
                return pcmBytesToDurationMs(totalBytes, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
            }

            // Pass 1: decode to raw PCM and capture peak amplitude
            BufferedOutputStream(FileOutputStream(tempPcm), 64 * 1024).use { bos ->
                totalBytes = decodeRangeToPcmStream(
                    context = context,
                    sourceUri = sourceUri,
                    output = bos,
                    startUs = startUs,
                    endUs = endUs,
                    targetSampleRate = SAMPLE_RATE_TARGET,
                    targetChannels = CHANNELS_TARGET,
                    onPeakSample = { s -> if (s > peakAbs) peakAbs = s },
                    onProgress = { p -> onProgress(0.05f + p * 0.55f) }
                )
            }
            if (totalBytes <= 0L) error("Could not decode audio samples.")

            // Compute linear gain
            val normGain = if (normalize && peakAbs > 100) {
                (30_800f / peakAbs.toFloat()).coerceIn(0.2f, 6.0f)
            } else 1f
            val manualGain = 10.0.pow(gainDb.toDouble() / 20.0).toFloat()
            val combinedGain = normGain * manualGain

            val totalFrames = totalBytes / (CHANNELS_TARGET * 2L)
            val fadeInFrames = ((fadeInMs * SAMPLE_RATE_TARGET) / 1000L).coerceIn(0L, totalFrames / 2L)
            val fadeOutFrames = ((fadeOutMs * SAMPLE_RATE_TARGET) / 1000L).coerceIn(0L, totalFrames / 2L)

            // Pass 2: apply gain, fades & write WAV
            BufferedOutputStream(FileOutputStream(outWav), 64 * 1024).use { bos ->
                writeWavHeader(bos, SAMPLE_RATE_TARGET, CHANNELS_TARGET, totalBytes)
                FileInputStream(tempPcm).use { fis ->
                    val inBuf = ByteArray(16 * 1024)
                    val outBuf = ByteArray(16 * 1024)
                    var frameIdx = 0L
                    val bytesPerFrame = CHANNELS_TARGET * 2

                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = fis.read(inBuf)
                        if (read <= 0) break
                        val usable = (read / bytesPerFrame) * bytesPerFrame
                        val inBb = ByteBuffer.wrap(inBuf, 0, usable).order(ByteOrder.LITTLE_ENDIAN)
                        val outBb = ByteBuffer.wrap(outBuf, 0, usable).order(ByteOrder.LITTLE_ENDIAN)
                        var offset = 0
                        while (offset < usable) {
                            var env = combinedGain
                            if (fadeInFrames > 0L && frameIdx < fadeInFrames) {
                                env *= (frameIdx.toFloat() / fadeInFrames.toFloat())
                            }
                            val remaining = totalFrames - frameIdx
                            if (fadeOutFrames > 0L && remaining <= fadeOutFrames) {
                                env *= (remaining.coerceAtLeast(0L).toFloat() / fadeOutFrames.toFloat())
                            }
                            for (ch in 0 until CHANNELS_TARGET) {
                                val sample = inBb.short.toFloat() * env
                                val clamped = sample.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                outBb.putShort(clamped.toShort())
                            }
                            frameIdx++
                            offset += bytesPerFrame
                        }
                        bos.write(outBuf, 0, usable)
                        if (totalFrames > 0L) {
                            onProgress(0.60f + (frameIdx.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f) * 0.36f)
                        }
                    }
                }
            }
            return pcmBytesToDurationMs(totalBytes, SAMPLE_RATE_TARGET, CHANNELS_TARGET)
        } finally {
            tempPcm.delete()
        }
    }

    private suspend fun decodeRangeToPcmStream(
        context: Context,
        sourceUri: Uri,
        output: OutputStream,
        startUs: Long,
        endUs: Long,
        targetSampleRate: Int,
        targetChannels: Int,
        onPeakSample: ((Int) -> Unit)? = null,
        onProgress: (Float) -> Unit = {}
    ): Long {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var bytesWritten = 0L

        try {
            extractor.setDataSource(context, sourceUri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = fmt
                    break
                }
            }
            if (trackIndex < 0 || format == null) error("No audio track found.")
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Unknown audio codec.")
            val fileDurationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val effectiveEndUs = if (endUs == Long.MAX_VALUE) {
                if (fileDurationUs > 0L) fileDurationUs else Long.MAX_VALUE
            } else {
                endUs
            }
            val spanUs = ((if (effectiveEndUs == Long.MAX_VALUE) fileDurationUs else effectiveEndUs) - startUs)
                .coerceAtLeast(1L)

            extractor.selectTrack(trackIndex)
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else targetSampleRate
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else targetChannels

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var localPeak = 0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val sampleTime = extractor.sampleTime
                            if (sampleSize < 0 || (effectiveEndUs != Long.MAX_VALUE && sampleTime > effectiveEndUs + 250_000L)) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, sampleSize, sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIndex >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIndex)
                        val pts = info.presentationTimeUs
                        if (outBuf != null && info.size > 0 && pts >= startUs && (effectiveEndUs == Long.MAX_VALUE || pts <= effectiveEndUs)) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val rawBytes = ByteArray(info.size)
                            outBuf.get(rawBytes)
                            val normalizedBytes = convertPcm16(
                                src = rawBytes,
                                srcRate = srcSampleRate,
                                srcCh = srcChannels.coerceAtLeast(1),
                                dstRate = targetSampleRate,
                                dstCh = targetChannels
                            )
                            if (onPeakSample != null) {
                                val bb = ByteBuffer.wrap(normalizedBytes).order(ByteOrder.LITTLE_ENDIAN)
                                while (bb.remaining() >= 2) {
                                    val s = abs(bb.short.toInt())
                                    if (s > localPeak) localPeak = s
                                }
                            }
                            output.write(normalizedBytes)
                            bytesWritten += normalizedBytes.size
                            if (spanUs > 1L) {
                                onProgress(((pts - startUs).coerceAtLeast(0L).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            onPeakSample?.invoke(localPeak)
            return bytesWritten
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun convertPcm16(
        src: ByteArray,
        srcRate: Int,
        srcCh: Int,
        dstRate: Int,
        dstCh: Int
    ): ByteArray {
        val bytesPerSrcFrame = srcCh * 2
        val srcFrames = src.size / bytesPerSrcFrame
        if (srcFrames <= 0) return ByteArray(0)
        if (srcRate == dstRate && srcCh == dstCh) return src

        val srcBb = ByteBuffer.wrap(src, 0, srcFrames * bytesPerSrcFrame).order(ByteOrder.LITTLE_ENDIAN)
        val dstFrames = if (srcRate == dstRate) {
            srcFrames
        } else {
            ((srcFrames.toLong() * dstRate.toLong()) / srcRate.toLong()).toInt().coerceAtLeast(1)
        }
        val out = ByteArray(dstFrames * dstCh * 2)
        val outBb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until dstFrames) {
            val srcPos = if (srcRate == dstRate) {
                i
            } else {
                ((i.toLong() * srcRate.toLong()) / dstRate.toLong()).toInt().coerceIn(0, srcFrames - 1)
            }
            val frameByteOffset = srcPos * bytesPerSrcFrame
            val left = srcBb.getShort(frameByteOffset)
            val right = if (srcCh >= 2) srcBb.getShort(frameByteOffset + 2) else left
            outBb.putShort(left)
            if (dstCh >= 2) outBb.putShort(right)
        }
        return out
    }

    private fun writeWavHeader(out: OutputStream, sampleRate: Int, channels: Int, pcmDataBytes: Long) {
        val byteRate = sampleRate * channels * 2
        val blockAlign = channels * 2
        val totalDataLen = pcmDataBytes + 36L
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen.toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // AudioFormat PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(16) // Bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmDataBytes.toInt())
        out.write(header.array())
    }

    private fun patchWavHeader(file: File, pcmDataBytes: Long) {
        RandomAccessFile(file, "rw").use { raf ->
            val totalDataLen = pcmDataBytes + 36L
            val le4 = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            raf.seek(4)
            le4.putInt(totalDataLen.toInt())
            raf.write(le4.array())

            raf.seek(40)
            le4.clear()
            le4.putInt(pcmDataBytes.toInt())
            raf.write(le4.array())
        }
    }

    private fun pcmBytesToDurationMs(bytes: Long, sampleRate: Int, channels: Int): Long {
        val bytesPerSec = (sampleRate * channels * 2).toLong().coerceAtLeast(1L)
        return (bytes * 1000L) / bytesPerSec
    }

    private fun publishToMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        durationMs: Long,
        isRingtone: Boolean
    ): AudioLabResult {
        val folderRelative = if (isRingtone) {
            "${Environment.DIRECTORY_RINGTONES}/Mika"
        } else {
            "${Environment.DIRECTORY_MUSIC}/Mika Audio Lab"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, folderRelative)
                put(MediaStore.Audio.Media.DURATION, durationMs)
                put(MediaStore.Audio.Media.IS_RINGTONE, if (isRingtone) 1 else 0)
                put(MediaStore.Audio.Media.IS_MUSIC, if (isRingtone) 0 else 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not save output file to MediaStore.")
            resolver.openOutputStream(inserted)?.use { dst ->
                sourceFile.inputStream().use { src -> src.copyTo(dst) }
            } ?: error("Failed to write output file.")
            val doneValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(inserted, doneValues, null, null)
            return AudioLabResult(
                uri = inserted,
                displayName = displayName,
                durationMs = durationMs,
                sizeBytes = sourceFile.length(),
                mimeType = mimeType,
                isRingtone = isRingtone
            )
        } else {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStoragePublicDirectory(
                if (isRingtone) Environment.DIRECTORY_RINGTONES else Environment.DIRECTORY_MUSIC
            )
            val subDir = File(root, if (isRingtone) "Mika" else "Mika Audio Lab").apply { mkdirs() }
            val destFile = File(subDir, displayName)
            sourceFile.copyTo(destFile, overwrite = true)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            return AudioLabResult(
                uri = Uri.fromFile(destFile),
                displayName = displayName,
                durationMs = durationMs,
                sizeBytes = destFile.length(),
                mimeType = mimeType,
                isRingtone = isRingtone
            )
        }
    }
}
