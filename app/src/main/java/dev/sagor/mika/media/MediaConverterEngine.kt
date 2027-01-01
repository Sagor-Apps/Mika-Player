package dev.sagor.mika.media

import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import dev.sagor.mika.model.Song
import dev.sagor.mika.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class AudioOutputFormat(
    val label: String,
    val shortLabel: String,
    val extension: String,
    val mimeType: String,
    val supportsBitrate: Boolean,
    val description: String
) {
    ORIGINAL_COPY(
        label = "Original Audio (Copy)",
        shortLabel = "COPY",
        extension = "m4a",
        mimeType = "audio/mp4",
        supportsBitrate = false,
        description = "Instant lossless extract (AAC)"
    ),
    M4A_AAC(
        label = "M4A (AAC)",
        shortLabel = "M4A",
        extension = "m4a",
        mimeType = "audio/mp4",
        supportsBitrate = true,
        description = "Universal, compact & fast"
    ),
    WAV_PCM(
        label = "WAV (PCM)",
        shortLabel = "WAV",
        extension = "wav",
        mimeType = "audio/wav",
        supportsBitrate = false,
        description = "Uncompressed 16-bit lossless"
    ),
    OPUS_OGG(
        label = "OGG (Opus)",
        shortLabel = "OGG",
        extension = "ogg",
        mimeType = "audio/ogg",
        supportsBitrate = true,
        description = "High quality at small size"
    )
}

@Immutable
data class MediaConverterTarget(
    val contentUri: String,
    val title: String,
    val subtitle: String,
    val durationMs: Long,
    val sourceMimeType: String,
    val sizeBytes: Long,
    val isVideo: Boolean
) {
    companion object {
        fun fromSong(song: Song): MediaConverterTarget = MediaConverterTarget(
            contentUri = song.contentUri,
            title = song.title.ifBlank { "Untitled Audio" },
            subtitle = song.artist.ifBlank { "Unknown Artist" },
            durationMs = song.durationMs.coerceAtLeast(0L),
            sourceMimeType = song.mimeType,
            sizeBytes = song.sizeBytes.coerceAtLeast(0L),
            isVideo = false
        )

        fun fromVideo(video: VideoItem): MediaConverterTarget = MediaConverterTarget(
            contentUri = video.contentUri,
            title = video.title.ifBlank { "Untitled Video" },
            subtitle = video.folderName.ifBlank { "Videos" },
            durationMs = video.durationMs.coerceAtLeast(0L),
            sourceMimeType = video.mimeType,
            sizeBytes = video.sizeBytes.coerceAtLeast(0L),
            isVideo = true
        )
    }
}

@Immutable
data class SourceAudioInfo(
    val trackIndex: Int,
    val mimeType: String,
    val sampleRate: Int,
    val channelCount: Int,
    val durationUs: Long,
    val bitRate: Int
)

@Immutable
data class ConversionResult(
    val outputUri: Uri,
    val displayName: String,
    val relativeLocation: String,
    val format: AudioOutputFormat,
    val sizeBytes: Long
)

object MediaConverterEngine {

    const val CONVERTED_SUBFOLDER = "Mika Converted"
    const val CONVERTED_RELATIVE_PATH = "Music/$CONVERTED_SUBFOLDER"
    val SUPPORTED_BITRATES_KBPS = listOf(128, 192, 256, 320)
    private const val WAV_HEADER_SIZE = 44
    private const val CODEC_TIMEOUT_US = 10_000L
    private const val OPUS_SAMPLE_RATE = 48_000
    private const val MAX_BASE_NAME_LENGTH = 100

    fun sanitizeOutputBaseName(raw: String, fallback: String = "converted_audio"): String {
        val trimmed = raw
            .replace("..", "")
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("_+"), "_")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.', '_')
        val stripped = if (trimmed.length > MAX_BASE_NAME_LENGTH) {
            trimmed.substring(0, MAX_BASE_NAME_LENGTH).trim(' ', '.', '_')
        } else {
            trimmed
        }
        return stripped.ifBlank { fallback }
    }

    fun buildOutputFileName(
        baseName: String,
        format: AudioOutputFormat,
        duplicateIndex: Int = 0
    ): String {
        val safeBase = sanitizeOutputBaseName(baseName)
        return if (duplicateIndex <= 0) {
            "$safeBase.${format.extension}"
        } else {
            "$safeBase ($duplicateIndex).${format.extension}"
        }
    }

    fun isDirectCopyCompatibleMime(mime: String?): Boolean {
        if (mime.isNullOrBlank()) return false
        return mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)
    }

    fun availableOutputFormats(
        isVideo: Boolean,
        sourceMime: String?,
        apiLevel: Int = Build.VERSION.SDK_INT,
        hasOpusEncoder: Boolean = hasOpusEncoder()
    ): List<AudioOutputFormat> = buildList {
        if (isVideo && isDirectCopyCompatibleMime(sourceMime)) {
            add(AudioOutputFormat.ORIGINAL_COPY)
        }
        add(AudioOutputFormat.M4A_AAC)
        add(AudioOutputFormat.WAV_PCM)
        if (apiLevel >= Build.VERSION_CODES.Q && hasOpusEncoder) {
            add(AudioOutputFormat.OPUS_OGG)
        }
    }

    fun estimateOutputSizeBytes(
        durationMs: Long,
        format: AudioOutputFormat,
        bitrateKbps: Int,
        sampleRate: Int = 44_100,
        channelCount: Int = 2,
        sourceBitrateBps: Int = 192_000
    ): Long {
        if (durationMs <= 0L) return 0L
        val seconds = durationMs / 1000.0
        return when (format) {
            AudioOutputFormat.WAV_PCM -> {
                val safeRate = sampleRate.coerceAtLeast(8_000)
                val safeChannels = channelCount.coerceIn(1, 8)
                WAV_HEADER_SIZE.toLong() + (seconds * safeRate * safeChannels * 2).roundToLong()
            }
            AudioOutputFormat.ORIGINAL_COPY -> {
                val bps = sourceBitrateBps.takeIf { it > 0 } ?: 192_000
                ((seconds * bps) / 8.0 * 1.02).roundToLong()
            }
            AudioOutputFormat.M4A_AAC,
            AudioOutputFormat.OPUS_OGG -> {
                val safeBitrate = bitrateKbps.coerceIn(32, 512)
                ((seconds * safeBitrate * 1000.0) / 8.0 * 1.02).roundToLong()
            }
        }
    }

    fun formatCodecLabel(mime: String?): String {
        val normalized = mime?.lowercase().orEmpty()
        return when {
            normalized.contains("mp4a") || normalized.contains("aac") -> "AAC"
            normalized.contains("mpeg") || normalized.contains("mp3") -> "MP3"
            normalized.contains("flac") -> "FLAC"
            normalized.contains("opus") -> "Opus"
            normalized.contains("vorbis") -> "Vorbis"
            normalized.contains("wav") || normalized.contains("raw") -> "PCM"
            normalized.contains("mp4") -> "MP4"
            normalized.contains("matroska") || normalized.contains("mkv") -> "MKV"
            normalized.contains("webm") -> "WebM"
            normalized.contains("3gpp") -> "3GP"
            normalized.isBlank() -> "Unknown"
            else -> normalized.substringAfterLast('/').uppercase()
        }
    }

    fun buildWavHeader(
        pcmDataSize: Long,
        sampleRate: Int,
        channelCount: Int,
        bitsPerSample: Int = 16
    ): ByteArray {
        val safeChannels = channelCount.coerceIn(1, 8)
        val safeRate = sampleRate.coerceAtLeast(8_000)
        val safeBits = bitsPerSample.coerceIn(8, 32)
        val byteRate = safeRate.toLong() * safeChannels * (safeBits / 8)
        val blockAlign = safeChannels * (safeBits / 8)
        val dataSizeClamped = pcmDataSize.coerceIn(0L, 0xFFFF_FFFFL - 36L)
        val riffChunkSize = dataSizeClamped + 36L

        val buffer = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        // RIFF header
        buffer.put('R'.code.toByte())
        buffer.put('I'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.putInt(riffChunkSize.toInt())
        buffer.put('W'.code.toByte())
        buffer.put('A'.code.toByte())
        buffer.put('V'.code.toByte())
        buffer.put('E'.code.toByte())
        // fmt sub-chunk
        buffer.put('f'.code.toByte())
        buffer.put('m'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put(' '.code.toByte())
        buffer.putInt(16) // PCM sub-chunk size
        buffer.putShort(1.toShort()) // PCM format = 1
        buffer.putShort(safeChannels.toShort())
        buffer.putInt(safeRate)
        buffer.putInt(byteRate.toInt())
        buffer.putShort(blockAlign.toShort())
        buffer.putShort(safeBits.toShort())
        // data sub-chunk
        buffer.put('d'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.putInt(dataSizeClamped.toInt())
        return buffer.array()
    }

    fun hasOpusEncoder(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            codecList.codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any {
                    it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    suspend fun inspectAudioTrack(context: Context, uriString: String): SourceAudioInfo? =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriString)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        val sampleRate = format.getIntOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44_100)
                        val channels = format.getIntOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2)
                        val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, 0L)
                        val bitRate = format.getIntOrDefault(MediaFormat.KEY_BIT_RATE, 0)
                        return@withContext SourceAudioInfo(
                            trackIndex = i,
                            mimeType = mime,
                            sampleRate = sampleRate,
                            channelCount = channels,
                            durationUs = durationUs,
                            bitRate = bitRate
                        )
                    }
                }
                null
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { extractor.release() }
            }
        }

    suspend fun convert(
        context: Context,
        target: MediaConverterTarget,
        format: AudioOutputFormat,
        bitrateKbps: Int,
        outputBaseName: String,
        onProgress: (Float) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        val uri = Uri.parse(target.contentUri)
        val cacheDir = File(context.cacheDir, "converter").apply { mkdirs() }
        val tempFile = File(cacheDir, "mika_conv_${System.currentTimeMillis()}.${format.extension}")
        val safeBase = sanitizeOutputBaseName(
            outputBaseName,
            fallback = sanitizeOutputBaseName(target.title, fallback = "converted_audio")
        )
        try {
            onProgress(0.01f)
            val sourceInfo = inspectAudioTrack(context, target.contentUri)
                ?: throw IllegalStateException("No compatible audio track found in this file.")

            when (format) {
                AudioOutputFormat.ORIGINAL_COPY -> {
                    if (!isDirectCopyCompatibleMime(sourceInfo.mimeType)) {
                        throw IllegalStateException("This track cannot be direct-copied. Choose M4A or WAV.")
                    }
                    remuxOriginalAudio(context, uri, sourceInfo, tempFile, onProgress)
                }
                AudioOutputFormat.WAV_PCM -> {
                    decodeToWav(context, uri, sourceInfo, tempFile, onProgress)
                }
                AudioOutputFormat.M4A_AAC -> {
                    transcodeAudio(
                        context = context,
                        sourceUri = uri,
                        sourceInfo = sourceInfo,
                        outputFile = tempFile,
                        outputMime = MediaFormat.MIMETYPE_AUDIO_AAC,
                        muxerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                        bitrateBps = bitrateKbps.coerceIn(64, 320) * 1000,
                        targetSampleRate = sourceInfo.sampleRate.coerceIn(8_000, 48_000),
                        onProgress = onProgress
                    )
                }
                AudioOutputFormat.OPUS_OGG -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        throw IllegalStateException("OGG (Opus) export requires Android 10 or newer.")
                    }
                    transcodeAudio(
                        context = context,
                        sourceUri = uri,
                        sourceInfo = sourceInfo,
                        outputFile = tempFile,
                        outputMime = MediaFormat.MIMETYPE_AUDIO_OPUS,
                        muxerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG,
                        bitrateBps = bitrateKbps.coerceIn(64, 320) * 1000,
                        targetSampleRate = OPUS_SAMPLE_RATE,
                        onProgress = onProgress
                    )
                }
            }

            currentCoroutineContext().ensureActive()
            if (!tempFile.exists() || tempFile.length() <= 0L) {
                throw IllegalStateException("Conversion produced an empty file.")
            }

            val published = publishConvertedAudio(
                context = context,
                tempFile = tempFile,
                baseName = safeBase,
                format = format,
                title = safeBase,
                artist = if (target.isVideo) "Extracted from ${target.title}" else target.subtitle,
                durationMs = target.durationMs.takeIf { it > 0L } ?: (sourceInfo.durationUs / 1000L)
            )
            onProgress(1f)
            published
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private suspend fun remuxOriginalAudio(
        context: Context,
        sourceUri: Uri,
        sourceInfo: SourceAudioInfo,
        outputFile: File,
        onProgress: (Float) -> Unit
    ) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            extractor.setDataSource(context, sourceUri, null)
            extractor.selectTrack(sourceInfo.trackIndex)
            val trackFormat = extractor.getTrackFormat(sourceInfo.trackIndex)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrackIndex = muxer.addTrack(trackFormat)
            muxer.start()
            muxerStarted = true

            val maxInput = trackFormat.getIntOrDefault(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024)
                .coerceIn(64 * 1024, 1024 * 1024)
            val buffer = ByteBuffer.allocate(maxInput)
            val info = MediaCodec.BufferInfo()
            val durationUs = max(sourceInfo.durationUs, 1L)
            var lastPtsUs = -1L

            while (true) {
                currentCoroutineContext().ensureActive()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val rawPts = extractor.sampleTime.coerceAtLeast(0L)
                val safePts = if (rawPts <= lastPtsUs) lastPtsUs + 1L else rawPts
                lastPtsUs = safePts
                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = safePts
                info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                muxer.writeSampleData(outTrackIndex, buffer, info)
                extractor.advance()
                onProgress((safePts.toFloat() / durationUs.toFloat()).coerceIn(0.01f, 0.96f))
            }
        } finally {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun decodeToWav(
        context: Context,
        sourceUri: Uri,
        sourceInfo: SourceAudioInfo,
        outputFile: File,
        onProgress: (Float) -> Unit
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var pcmBytesWritten = 0L
        var actualSampleRate = sourceInfo.sampleRate.coerceAtLeast(8_000)
        var actualChannels = sourceInfo.channelCount.coerceIn(1, 8)
        var actualPcmEncoding = AudioFormat.ENCODING_PCM_16BIT

        try {
            extractor.setDataSource(context, sourceUri, null)
            extractor.selectTrack(sourceInfo.trackIndex)
            val inputFormat = extractor.getTrackFormat(sourceInfo.trackIndex)
            decoder = MediaCodec.createDecoderByType(sourceInfo.mimeType)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            FileOutputStream(outputFile).use { fos ->
                // Reserve 44-byte header, patched after all PCM data is written.
                fos.write(ByteArray(WAV_HEADER_SIZE))

                val bufferInfo = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                val durationUs = max(sourceInfo.durationUs, 1L)

                while (!outputDone) {
                    currentCoroutineContext().ensureActive()
                    if (!inputDone) {
                        val inputIndex = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                        if (inputIndex >= 0) {
                            val inputBuffer = decoder.getInputBuffer(inputIndex)
                            if (inputBuffer != null) {
                                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                                if (sampleSize < 0) {
                                    decoder.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    val pts = extractor.sampleTime.coerceAtLeast(0L)
                                    decoder.queueInputBuffer(inputIndex, 0, sampleSize, pts, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    when (val outIndex = decoder.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)) {
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = decoder.outputFormat
                            actualSampleRate = outFmt.getIntOrDefault(MediaFormat.KEY_SAMPLE_RATE, actualSampleRate)
                            actualChannels = outFmt.getIntOrDefault(MediaFormat.KEY_CHANNEL_COUNT, actualChannels)
                            actualPcmEncoding = outFmt.getIntOrDefault(
                                MediaFormat.KEY_PCM_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT
                            )
                        }
                        else -> if (outIndex >= 0) {
                            val outBuf = decoder.getOutputBuffer(outIndex)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val pcm16 = convertBufferToPcm16Bytes(outBuf, bufferInfo.size, actualPcmEncoding)
                                fos.write(pcm16)
                                pcmBytesWritten += pcm16.size.toLong()
                                onProgress((bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0.01f, 0.96f))
                            }
                            decoder.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                fos.flush()
            }

            if (pcmBytesWritten <= 0L) {
                throw IllegalStateException("Decoded audio stream was empty.")
            }

            val header = buildWavHeader(
                pcmDataSize = pcmBytesWritten,
                sampleRate = actualSampleRate,
                channelCount = actualChannels,
                bitsPerSample = 16
            )
            RandomAccessFile(outputFile, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header)
            }
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun transcodeAudio(
        context: Context,
        sourceUri: Uri,
        sourceInfo: SourceAudioInfo,
        outputFile: File,
        outputMime: String,
        muxerFormat: Int,
        bitrateBps: Int,
        targetSampleRate: Int,
        onProgress: (Float) -> Unit
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var outTrackIndex = -1

        try {
            extractor.setDataSource(context, sourceUri, null)
            extractor.selectTrack(sourceInfo.trackIndex)
            val inputFormat = extractor.getTrackFormat(sourceInfo.trackIndex)

            decoder = MediaCodec.createDecoderByType(sourceInfo.mimeType)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val targetChannels = sourceInfo.channelCount.coerceIn(1, 2)
            val encodeFormat = MediaFormat.createAudioFormat(outputMime, targetSampleRate, targetChannels).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                if (outputMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                }
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }

            encoder = MediaCodec.createEncoderByType(outputMime)
            encoder.configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, muxerFormat)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val durationUs = max(sourceInfo.durationUs, 1L)

            var decoderInputDone = false
            var decoderOutputDone = false
            var encoderInputDone = false
            var encoderOutputDone = false

            var decodedSampleRate = sourceInfo.sampleRate.coerceAtLeast(8_000)
            var decodedChannels = sourceInfo.channelCount.coerceIn(1, 8)
            var decodedPcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var totalSamplesSent = 0L
            var lastEncodedPtsUs = -1L

            var pendingPcm = ByteArray(0)
            var pendingPcmOffset = 0

            fun drainEncoder() {
                while (true) {
                    val encOutIndex = encoder.dequeueOutputBuffer(encInfo, 0L)
                    when {
                        encOutIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                        encOutIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                outTrackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        encOutIndex >= 0 -> {
                            val encBuf = encoder.getOutputBuffer(encOutIndex)
                            val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (!isConfig && encBuf != null && encInfo.size > 0 && muxerStarted) {
                                encBuf.position(encInfo.offset)
                                encBuf.limit(encInfo.offset + encInfo.size)
                                val safePts = if (encInfo.presentationTimeUs <= lastEncodedPtsUs) {
                                    lastEncodedPtsUs + 1L
                                } else {
                                    encInfo.presentationTimeUs
                                }
                                lastEncodedPtsUs = safePts
                                encInfo.presentationTimeUs = safePts
                                muxer.writeSampleData(outTrackIndex, encBuf, encInfo)
                                onProgress((safePts.toFloat() / durationUs.toFloat()).coerceIn(0.01f, 0.96f))
                            }
                            encoder.releaseOutputBuffer(encOutIndex, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderOutputDone = true
                                return
                            }
                        }
                    }
                }
            }

            fun feedPendingPcmToEncoder() {
                while (pendingPcmOffset < pendingPcm.size) {
                    val encInIndex = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (encInIndex < 0) {
                        drainEncoder()
                        return
                    }
                    val encInBuf = encoder.getInputBuffer(encInIndex) ?: return
                    encInBuf.clear()
                    val remaining = pendingPcm.size - pendingPcmOffset
                    val frameSize = targetChannels * 2
                    val maxWritable = (encInBuf.capacity() / frameSize) * frameSize
                    val toCopy = minOf(remaining, maxWritable)
                    if (toCopy <= 0) return
                    encInBuf.put(pendingPcm, pendingPcmOffset, toCopy)
                    val ptsUs = (totalSamplesSent * 1_000_000L) / targetSampleRate
                    encoder.queueInputBuffer(encInIndex, 0, toCopy, ptsUs, 0)
                    totalSamplesSent += (toCopy / frameSize).toLong()
                    pendingPcmOffset += toCopy
                    drainEncoder()
                }
                if (pendingPcmOffset >= pendingPcm.size) {
                    pendingPcm = ByteArray(0)
                    pendingPcmOffset = 0
                }
            }

            while (!encoderOutputDone) {
                currentCoroutineContext().ensureActive()

                if (!decoderInputDone) {
                    val decInIndex = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (decInIndex >= 0) {
                        val decInBuf = decoder.getInputBuffer(decInIndex)
                        if (decInBuf != null) {
                            val sampleSize = extractor.readSampleData(decInBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    decInIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                decoderInputDone = true
                            } else {
                                decoder.queueInputBuffer(
                                    decInIndex,
                                    0,
                                    sampleSize,
                                    extractor.sampleTime.coerceAtLeast(0L),
                                    0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                if (pendingPcmOffset < pendingPcm.size) {
                    feedPendingPcmToEncoder()
                } else if (!decoderOutputDone) {
                    val decOutIndex = decoder.dequeueOutputBuffer(decInfo, CODEC_TIMEOUT_US)
                    when {
                        decOutIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        decOutIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = decoder.outputFormat
                            decodedSampleRate = outFmt.getIntOrDefault(MediaFormat.KEY_SAMPLE_RATE, decodedSampleRate)
                            decodedChannels = outFmt.getIntOrDefault(MediaFormat.KEY_CHANNEL_COUNT, decodedChannels)
                            decodedPcmEncoding = outFmt.getIntOrDefault(
                                MediaFormat.KEY_PCM_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT
                            )
                        }
                        decOutIndex >= 0 -> {
                            val outBuf = decoder.getOutputBuffer(decOutIndex)
                            if (outBuf != null && decInfo.size > 0) {
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                val pcm16 = convertBufferToPcm16Bytes(outBuf, decInfo.size, decodedPcmEncoding)
                                val normalizedChannels = remapChannelsPcm16(pcm16, decodedChannels, targetChannels)
                                pendingPcm = if (decodedSampleRate != targetSampleRate) {
                                    resamplePcm16Linear(
                                        input = normalizedChannels,
                                        channels = targetChannels,
                                        srcRate = decodedSampleRate,
                                        dstRate = targetSampleRate
                                    )
                                } else {
                                    normalizedChannels
                                }
                                pendingPcmOffset = 0
                            }
                            decoder.releaseOutputBuffer(decOutIndex, false)
                            if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                decoderOutputDone = true
                            }
                            feedPendingPcmToEncoder()
                        }
                    }
                } else if (!encoderInputDone && pendingPcmOffset >= pendingPcm.size) {
                    val encInIndex = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (encInIndex >= 0) {
                        val ptsUs = (totalSamplesSent * 1_000_000L) / targetSampleRate
                        encoder.queueInputBuffer(
                            encInIndex,
                            0,
                            0,
                            ptsUs,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                        encoderInputDone = true
                    }
                }

                drainEncoder()
            }
        } finally {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun publishConvertedAudio(
        context: Context,
        tempFile: File,
        baseName: String,
        format: AudioOutputFormat,
        title: String,
        artist: String,
        durationMs: Long
    ): ConversionResult {
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fileName = resolveUniqueMediaStoreDisplayName(context, baseName, format)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.MIME_TYPE, format.mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "$CONVERTED_RELATIVE_PATH/")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
                if (durationMs > 0L) {
                    put(MediaStore.Audio.Media.DURATION, durationMs)
                }
            }
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val insertedUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Could not create destination file in Music/$CONVERTED_SUBFOLDER.")
            try {
                resolver.openOutputStream(insertedUri, "w")?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Unable to write converted audio file.")
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(insertedUri, finalizeValues, null, null)
                ConversionResult(
                    outputUri = insertedUri,
                    displayName = fileName,
                    relativeLocation = CONVERTED_RELATIVE_PATH,
                    format = format,
                    sizeBytes = tempFile.length()
                )
            } catch (t: Throwable) {
                runCatching { resolver.delete(insertedUri, null, null) }
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val destDir = File(musicDir, CONVERTED_SUBFOLDER).apply { mkdirs() }
            var index = 0
            var destFile = File(destDir, buildOutputFileName(baseName, format, index))
            while (destFile.exists()) {
                index++
                destFile = File(destDir, buildOutputFileName(baseName, format, index))
            }
            tempFile.copyTo(destFile, overwrite = false)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(format.mimeType),
                null
            )
            ConversionResult(
                outputUri = Uri.fromFile(destFile),
                displayName = destFile.name,
                relativeLocation = CONVERTED_RELATIVE_PATH,
                format = format,
                sizeBytes = destFile.length()
            )
        }
    }

    private fun resolveUniqueMediaStoreDisplayName(
        context: Context,
        baseName: String,
        format: AudioOutputFormat
    ): String {
        val resolver = context.contentResolver
        val existingNames = mutableSetOf<String>()
        runCatching {
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            resolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media.DISPLAY_NAME),
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("$CONVERTED_RELATIVE_PATH%"),
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (nameCol >= 0) {
                        cursor.getString(nameCol)?.let { existingNames.add(it.lowercase()) }
                    }
                }
            }
        }
        var idx = 0
        while (true) {
            val candidate = buildOutputFileName(baseName, format, idx)
            if (candidate.lowercase() !in existingNames) return candidate
            idx++
        }
    }

    private fun mapExtractorFlagsToCodecFlags(extractorFlags: Int): Int {
        var flags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return flags
    }

    private fun convertBufferToPcm16Bytes(
        buffer: ByteBuffer,
        size: Int,
        pcmEncoding: Int
    ): ByteArray {
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val sampleCount = size / 4
                val out = ByteArray(sampleCount * 2)
                val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
                val inBuf = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
                repeat(sampleCount) {
                    val sample = inBuf.float.coerceIn(-1f, 1f)
                    val s16 = (sample * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    outBuf.putShort(s16.toShort())
                }
                out
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val out = ByteArray(size * 2)
                val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
                repeat(size) {
                    val unsigned = buffer.get().toInt() and 0xFF
                    val s16 = (unsigned - 128) shl 8
                    outBuf.putShort(s16.toShort())
                }
                out
            }
            else -> {
                val bytes = ByteArray(size)
                buffer.get(bytes)
                bytes
            }
        }
    }

    internal fun remapChannelsPcm16(
        input: ByteArray,
        srcChannels: Int,
        dstChannels: Int
    ): ByteArray {
        if (srcChannels == dstChannels || srcChannels <= 0 || dstChannels <= 0) return input
        val frameCount = input.size / (srcChannels * 2)
        if (frameCount <= 0) return ByteArray(0)
        val inBuf = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteArray(frameCount * dstChannels * 2)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frameCount) {
            val base = f * srcChannels
            when {
                srcChannels == 1 && dstChannels == 2 -> {
                    val mono = inBuf.getShort(base * 2)
                    outBuf.putShort(mono)
                    outBuf.putShort(mono)
                }
                srcChannels >= 2 && dstChannels == 1 -> {
                    val l = inBuf.getShort(base * 2).toInt()
                    val r = inBuf.getShort((base + 1) * 2).toInt()
                    outBuf.putShort(((l + r) / 2).toShort())
                }
                else -> {
                    for (c in 0 until dstChannels) {
                        val srcC = c.coerceAtMost(srcChannels - 1)
                        outBuf.putShort(inBuf.getShort((base + srcC) * 2))
                    }
                }
            }
        }
        return out
    }

    internal fun resamplePcm16Linear(
        input: ByteArray,
        channels: Int,
        srcRate: Int,
        dstRate: Int
    ): ByteArray {
        if (srcRate == dstRate || srcRate <= 0 || dstRate <= 0 || channels <= 0) return input
        val inFrames = input.size / (channels * 2)
        if (inFrames <= 1) return input
        val outFrames = ((inFrames.toLong() * dstRate.toLong()) / srcRate.toLong()).toInt().coerceAtLeast(1)
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val inBuf = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteArray(outFrames * channels * 2)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until outFrames) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, inFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, inFrames - 1)
            val frac = (srcPos - idx0).toFloat()
            for (c in 0 until channels) {
                val s0 = inBuf.getShort((idx0 * channels + c) * 2).toFloat()
                val s1 = inBuf.getShort((idx1 * channels + c) * 2).toFloat()
                val sample = (s0 + (s1 - s0) * frac)
                    .roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                outBuf.putShort(sample.toShort())
            }
        }
        return out
    }

    private fun MediaFormat.getIntOrDefault(key: String, default: Int): Int {
        return if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(default) else default
    }

    private fun MediaFormat.getLongOrDefault(key: String, default: Long): Long {
        return if (containsKey(key)) runCatching { getLong(key) }.getOrDefault(default) else default
    }
}
