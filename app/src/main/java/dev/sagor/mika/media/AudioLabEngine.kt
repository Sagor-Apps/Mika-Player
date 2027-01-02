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
