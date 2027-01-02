package dev.sagor.mika.media

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin OGG Vorbis / Opus comment page writer.
 * Rewrites the Vorbis comment header packet (page 2+) while preserving stream framing,
 * page sequence numbers, serial number, audio packets, and valid OGG CRC-32 checksums.
 */
object OggTagWriter {

    private val OGG_CRC_TABLE = IntArray(256).also { table ->
        for (i in 0 until 256) {
            var r = i shl 24
            repeat(8) {
                r = if ((r and Int.MIN_VALUE) != 0) (r shl 1) xor 0x04C11DB7 else (r shl 1)
            }
            table[i] = r
        }
    }

    private data class OggPage(
        val version: Int,
        val headerType: Int,
        val granulePos: ByteArray,
        val serial: ByteArray,
        val sequence: Int,
        val segments: ByteArray,
        val body: ByteArray
    )

    fun writeTags(
        srcFile: File,
        destFile: File,
        request: AudioTagWriter.TagWriteRequest
    ): Boolean {
        if (!srcFile.isFile || srcFile.length() < 32L) return false
        return try {
            FileInputStream(srcFile).use { fis ->
                val page0 = readOggPage(fis) ?: return false
                val isOpus = page0.body.size >= 8 &&
                    String(page0.body, 0, 8, StandardCharsets.US_ASCII) == "OpusHead"
                val isVorbis = page0.body.size >= 7 &&
                    page0.body[0] == 0x01.toByte() &&
                    String(page0.body, 1, 6, StandardCharsets.US_ASCII) == "vorbis"
                if (!isOpus && !isVorbis) return false

                // Collect the comment header packet (may span multiple OGG pages)
                val commentPacketBuf = ByteArrayOutputStream()
                var pagesRead = 1
                var lastHeaderPage: OggPage? = null
                var complete = false
                val maxHeaderPages = 64

                while (!complete && pagesRead < maxHeaderPages) {
                    val p = readOggPage(fis) ?: return false
                    lastHeaderPage = p
                    pagesRead++
                    commentPacketBuf.write(p.body)
                    val lastSeg = p.segments.lastOrNull()?.toInt()?.and(0xFF) ?: 0
                    if (lastSeg < 255) {
                        complete = true
                    }
                }
                if (!complete || lastHeaderPage == null) return false

                val rawCommentPacket = commentPacketBuf.toByteArray()
                val headerPrefix = if (isOpus) {
                    if (rawCommentPacket.size < 8 ||
                        String(rawCommentPacket, 0, 8, StandardCharsets.US_ASCII) != "OpusTags"
                    ) return false
                    "OpusTags".toByteArray(StandardCharsets.US_ASCII)
                } else {
                    if (rawCommentPacket.size < 7 ||
                        rawCommentPacket[0] != 0x03.toByte() ||
                        String(rawCommentPacket, 1, 6, StandardCharsets.US_ASCII) != "vorbis"
                    ) return false
                    byteArrayOf(0x03) + "vorbis".toByteArray(StandardCharsets.US_ASCII)
                }

                // Parse existing vendor + comments
                var pos = headerPrefix.size
                if (pos + 4 > rawCommentPacket.size) return false
                val vendorLen = readLeInt(rawCommentPacket, pos)
                pos += 4
                if (vendorLen < 0 || pos + vendorLen + 4 > rawCommentPacket.size) return false
                val vendorBytes = rawCommentPacket.copyOfRange(pos, pos + vendorLen)
                pos += vendorLen

                val commentCount = readLeInt(rawCommentPacket, pos)
                pos += 4
                if (commentCount < 0 || commentCount > 10_000) return false

                val existingComments = mutableListOf<Pair<String, String>>()
                for (i in 0 until commentCount) {
                    if (pos + 4 > rawCommentPacket.size) break
                    val len = readLeInt(rawCommentPacket, pos)
                    pos += 4
                    if (len < 0 || pos + len > rawCommentPacket.size) break
                    val entry = String(rawCommentPacket, pos, len, StandardCharsets.UTF_8)
                    pos += len
                    val eqIdx = entry.indexOf('=')
                    if (eqIdx > 0) {
                        existingComments += entry.substring(0, eqIdx) to entry.substring(eqIdx + 1)
                    }
                }
                // Preserve any trailing bytes after comment block (e.g. Vorbis framing bit 0x01)
                val trailingBytes = if (pos < rawCommentPacket.size) {
                    rawCommentPacket.copyOfRange(pos, rawCommentPacket.size)
                } else if (isVorbis) {
                    byteArrayOf(0x01)
                } else {
                    ByteArray(0)
                }

                val replaceKeys = mutableSetOf<String>()
                if (request.title != null) replaceKeys += "TITLE"
                if (request.artist != null) replaceKeys += "ARTIST"
                if (request.album != null) replaceKeys += "ALBUM"
                if (request.genre != null) replaceKeys += "GENRE"
                if (request.year != null) { replaceKeys += "DATE"; replaceKeys += "YEAR" }
                if (request.trackNumber != null) replaceKeys += "TRACKNUMBER"
                if (request.albumArtist != null) replaceKeys += "ALBUMARTIST"
                if (request.composer != null) replaceKeys += "COMPOSER"
                if (request.discNumber != null) replaceKeys += "DISCNUMBER"
                if (request.comment != null) { replaceKeys += "COMMENT"; replaceKeys += "DESCRIPTION" }
                if (request.bpm != null) replaceKeys += "BPM"
                if (request.publisher != null) replaceKeys += "PUBLISHER"
                if (request.copyright != null) replaceKeys += "COPYRIGHT"
                if (request.removeArtwork || request.artworkJpegBytes != null) {
                    replaceKeys += "METADATA_BLOCK_PICTURE"
                }

                val finalComments = mutableListOf<String>()
                for ((k, v) in existingComments) {
                    if (k.uppercase() !in replaceKeys) {
                        finalComments += "$k=$v"
                    }
                }

                request.title?.takeIf { it.isNotBlank() }?.let { finalComments += "TITLE=$it" }
                request.artist?.takeIf { it.isNotBlank() }?.let { finalComments += "ARTIST=$it" }
                request.album?.takeIf { it.isNotBlank() }?.let { finalComments += "ALBUM=$it" }
                request.genre?.takeIf { it.isNotBlank() }?.let { finalComments += "GENRE=$it" }
                request.year?.takeIf { it > 0 }?.let { finalComments += "DATE=$it" }
                request.trackNumber?.takeIf { it > 0 }?.let { finalComments += "TRACKNUMBER=$it" }
                request.albumArtist?.takeIf { it.isNotBlank() }?.let { finalComments += "ALBUMARTIST=$it" }
                request.composer?.takeIf { it.isNotBlank() }?.let { finalComments += "COMPOSER=$it" }
                request.discNumber?.takeIf { it > 0 }?.let { finalComments += "DISCNUMBER=$it" }
                request.comment?.takeIf { it.isNotBlank() }?.let { finalComments += "COMMENT=$it" }
                request.bpm?.takeIf { it > 0 }?.let { finalComments += "BPM=$it" }
                request.publisher?.takeIf { it.isNotBlank() }?.let { finalComments += "PUBLISHER=$it" }
                request.copyright?.takeIf { it.isNotBlank() }?.let { finalComments += "COPYRIGHT=$it" }
                request.artworkJpegBytes?.takeIf { it.isNotEmpty() }?.let { jpeg ->
                    val picBlock = buildFlacPictureBlock(jpeg)
                    val b64 = android.util.Base64.encodeToString(picBlock, android.util.Base64.NO_WRAP)
                    finalComments += "METADATA_BLOCK_PICTURE=$b64"
                }

                val newPacketOut = ByteArrayOutputStream(rawCommentPacket.size + 2048)
                newPacketOut.write(headerPrefix)
                writeLeInt(newPacketOut, vendorBytes.size)
                newPacketOut.write(vendorBytes)
                writeLeInt(newPacketOut, finalComments.size)
                for (c in finalComments) {
                    val cb = c.toByteArray(StandardCharsets.UTF_8)
                    writeLeInt(newPacketOut, cb.size)
                    newPacketOut.write(cb)
                }
                if (isVorbis) {
                    newPacketOut.write(byteArrayOf(0x01))
                } else if (trailingBytes.isNotEmpty()) {
                    newPacketOut.write(trailingBytes)
                }
                val newCommentPacket = newPacketOut.toByteArray()

                // Write output file: page0 + new comment pages + re-sequenced remaining pages
                FileOutputStream(destFile).use { out ->
                    writeOggPage(out, page0)
                    var nextSeq = 1
                    var offset = 0
                    var isFirst = true
                    while (offset < newCommentPacket.size || isFirst) {
                        val maxPagePayload = 255 * 255
                        val chunkLen = minOf(maxPagePayload, newCommentPacket.size - offset)
                        val chunk = if (chunkLen > 0) {
                            newCommentPacket.copyOfRange(offset, offset + chunkLen)
                        } else {
                            ByteArray(0)
                        }
                        val hasMore = offset + chunkLen < newCommentPacket.size
                        val segs = buildSegmentTable(chunk.size, terminatesPacket = !hasMore)
                        val hdrType = if (isFirst) 0x00 else 0x01
                        val page = OggPage(
                            version = page0.version,
                            headerType = hdrType,
                            granulePos = ByteArray(8),
                            serial = page0.serial,
                            sequence = nextSeq++,
                            segments = segs,
                            body = chunk
                        )
                        writeOggPage(out, page)
                        offset += chunkLen
                        isFirst = false
                        if (!hasMore) break
                    }

                    // Copy all remaining pages while updating page sequence numbers and CRC
                    while (true) {
                        val p = readOggPage(fis) ?: break
                        writeOggPage(out, p.copy(sequence = nextSeq++))
                    }
                }
            }
            destFile.isFile && destFile.length() > 32L
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildFlacPictureBlock(jpegBytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(64 + jpegBytes.size)
        val mime = "image/jpeg".toByteArray(StandardCharsets.ISO_8859_1)
        writeBeInt(out, 3) // Cover (front)
        writeBeInt(out, mime.size)
        out.write(mime)
        writeBeInt(out, 0) // description length
        writeBeInt(out, 0) // width
        writeBeInt(out, 0) // height
        writeBeInt(out, 24) // color depth
        writeBeInt(out, 0) // indexed colors
        writeBeInt(out, jpegBytes.size)
        out.write(jpegBytes)
        return out.toByteArray()
    }

    private fun buildSegmentTable(bodySize: Int, terminatesPacket: Boolean): ByteArray {
        val segs = ByteArrayOutputStream()
        var rem = bodySize
        while (rem >= 255) {
            segs.write(255)
            rem -= 255
        }
        if (terminatesPacket || rem > 0) {
            segs.write(rem)
        }
        return segs.toByteArray()
    }

    private fun readOggPage(fis: FileInputStream): OggPage? {
        val hdr = ByteArray(27)
        if (!readFully(fis, hdr)) return null
        if (hdr[0] != 'O'.code.toByte() ||
            hdr[1] != 'g'.code.toByte() ||
            hdr[2] != 'g'.code.toByte() ||
            hdr[3] != 'S'.code.toByte()
        ) return null
        val version = hdr[4].toInt() and 0xFF
        val headerType = hdr[5].toInt() and 0xFF
        val granulePos = hdr.copyOfRange(6, 14)
        val serial = hdr.copyOfRange(14, 18)
        val sequence = readLeInt(hdr, 18)
        val segCount = hdr[26].toInt() and 0xFF
        val segs = ByteArray(segCount)
        if (segCount > 0 && !readFully(fis, segs)) return null
        var bodyLen = 0
        for (b in segs) bodyLen += b.toInt() and 0xFF
        val body = ByteArray(bodyLen)
        if (bodyLen > 0 && !readFully(fis, body)) return null
        return OggPage(version, headerType, granulePos, serial, sequence, segs, body)
    }

    private fun writeOggPage(out: FileOutputStream, page: OggPage) {
        val hdr = ByteArray(27 + page.segments.size)
        hdr[0] = 'O'.code.toByte()
        hdr[1] = 'g'.code.toByte()
        hdr[2] = 'g'.code.toByte()
        hdr[3] = 'S'.code.toByte()
        hdr[4] = page.version.toByte()
        hdr[5] = page.headerType.toByte()
        System.arraycopy(page.granulePos, 0, hdr, 6, 8)
        System.arraycopy(page.serial, 0, hdr, 14, 4)
        hdr[18] = (page.sequence and 0xFF).toByte()
        hdr[19] = ((page.sequence ushr 8) and 0xFF).toByte()
        hdr[20] = ((page.sequence ushr 16) and 0xFF).toByte()
        hdr[21] = ((page.sequence ushr 24) and 0xFF).toByte()
        // CRC placeholder [22..25] = 0
        hdr[26] = page.segments.size.toByte()
        System.arraycopy(page.segments, 0, hdr, 27, page.segments.size)

        var crc = 0
        crc = updateOggCrc(crc, hdr)
        crc = updateOggCrc(crc, page.body)
        hdr[22] = (crc and 0xFF).toByte()
        hdr[23] = ((crc ushr 8) and 0xFF).toByte()
        hdr[24] = ((crc ushr 16) and 0xFF).toByte()
        hdr[25] = ((crc ushr 24) and 0xFF).toByte()

        out.write(hdr)
        if (page.body.isNotEmpty()) out.write(page.body)
    }

    private fun updateOggCrc(initial: Int, data: ByteArray): Int {
        var crc = initial
        for (b in data) {
            val idx = ((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF
            crc = (crc shl 8) xor OGG_CRC_TABLE[idx]
        }
        return crc
    }

    private fun readFully(fis: FileInputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val r = fis.read(buf, off, buf.size - off)
            if (r <= 0) return false
            off += r
        }
        return true
    }

    private fun readLeInt(src: ByteArray, off: Int): Int =
        (src[off].toInt() and 0xFF) or
            ((src[off + 1].toInt() and 0xFF) shl 8) or
            ((src[off + 2].toInt() and 0xFF) shl 16) or
            ((src[off + 3].toInt() and 0xFF) shl 24)

    private fun writeLeInt(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun writeBeInt(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }
}
