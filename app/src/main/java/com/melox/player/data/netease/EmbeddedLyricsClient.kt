package com.melox.player.data.netease

import com.melox.player.model.LyricLine
import com.melox.player.model.LyricsDocument
import com.melox.player.model.LyricsFormat
import com.melox.player.model.LyricsSource
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.min

internal data class EmbeddedLyricsResult(
    val synced: LyricsDocument?,
    val plain: LyricsDocument?,
)

/** Reads only the tag header portions of an audio URL; the audio payload is never downloaded. */
internal object EmbeddedLyricsClient {
    private const val FIRST_CHUNK = 256 * 1024
    private const val MAX_RANGE = 2 * 1024 * 1024
    private const val MAX_MP4_TAIL = 1024 * 1024
    private val TIMESTAMP = Regex("""\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?]""")
    private val HTTP = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun load(url: String, durationMs: Long): EmbeddedLyricsResult? {
        if (url.isBlank()) return null
        val reader = RemoteReader(url)
        val head = reader.read(0L, FIRST_CHUNK - 1L) ?: return null
        val text = when {
            head.startsWithAscii("ID3") -> readId3(reader, head)
            head.startsWithAscii("fLaC") -> readFlac(reader, head)
            isMp4(head) -> readMp4(reader, head)
            head.startsWithAscii("OggS") -> readOggComments(head)
            else -> null
        } ?: return null
        return fromText(text, durationMs)
    }

    private fun fromText(text: String, durationMs: Long): EmbeddedLyricsResult? {
        val cleaned = text.trim().removePrefix("\uFEFF")
        if (cleaned.isBlank()) return null
        if (TIMESTAMP.containsMatchIn(cleaned)) {
            val synced = runCatching { parseNetEaseLrcAsDocument(cleaned, durationMs) }.getOrNull()
            if (synced != null && synced.lines.isNotEmpty()) {
                return EmbeddedLyricsResult(synced, null)
            }
        }
        val lines = cleaned.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isMetadataLine(it) }
            .toList()
        if (lines.isEmpty()) return null
        val end = durationMs.coerceAtLeast(1_000L)
        val document = LyricsDocument(
            lines = lines.map { line ->
                LyricLine(
                    agent = "main",
                    startTimeMs = 0L,
                    endTimeMs = end,
                    text = line,
                    words = emptyList(),
                    translation = null,
                )
            },
            format = LyricsFormat.TTML,
            source = LyricsSource.SIDECAR,
        )
        return EmbeddedLyricsResult(synced = null, plain = document)
    }

    private fun isMetadataLine(line: String): Boolean =
        Regex("""^\[(ti|ar|al|by|offset|re|ve|length|kuwo):.*]$""", RegexOption.IGNORE_CASE).matches(line)

    private fun readId3(reader: RemoteReader, initial: ByteArray): String? {
        if (initial.size < 10) return null
        val version = initial[3].toInt() and 0xff
        val flags = initial[5].toInt() and 0xff
        val tagSize = synchsafe(initial, 6)
        if (tagSize <= 0) return null
        val total = 10 + tagSize
        val bytes = if (total <= initial.size) initial.copyOf(total) else {
            reader.read(0L, total.toLong() - 1L) ?: return null
        }
        if (bytes.size < 10) return null
        var offset = 10
        if (flags and 0x40 != 0) {
            if (bytes.size < offset + 4) return null
            offset += if (version >= 4) {
                synchsafe(bytes, offset) + 4
            } else {
                readInt(bytes, offset) + 4
            }
        }
        while (offset + 10 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.ISO_8859_1)
            if (id.isBlank() || id[0] == '\u0000') break
            val size = if (version >= 4) synchsafe(bytes, offset + 4) else readInt(bytes, offset + 4)
            if (size <= 0 || size > 2 * 1024 * 1024) break
            val payloadStart = offset + 10
            val payloadEnd = payloadStart + size
            if (payloadEnd > bytes.size) break
            if (id == "USLT" || id == "SYLT") {
                decodeId3Text(bytes, payloadStart, size)?.let { return it }
            }
            offset = payloadEnd
        }
        return null
    }

    private fun decodeId3Text(bytes: ByteArray, start: Int, size: Int): String? {
        if (size < 5 || start + size > bytes.size) return null
        val encoding = bytes[start].toInt() and 0xff
        val contentStart = start + 4
        val textStart = when (encoding) {
            1, 2 -> findUtf16Terminator(bytes, contentStart, start + size) + 2
            0, 3 -> (contentStart until start + size).firstOrNull { bytes[it].toInt() == 0 }?.plus(1)
                ?: return null
            else -> contentStart
        }
        if (textStart !in contentStart until start + size) return null
        return decodeId3Bytes(bytes, textStart, start + size, encoding)
    }

    private fun decodeId3Bytes(bytes: ByteArray, start: Int, end: Int, encoding: Int): String? = runCatching {
        val raw = bytes.copyOfRange(start, end)
        val text = when (encoding) {
            0 -> String(raw, Charsets.ISO_8859_1)
            1 -> {
                val charset = if (raw.size >= 2 && raw[0] == 0xFE.toByte() && raw[1] == 0xFF.toByte()) {
                    Charsets.UTF_16BE
                } else {
                    Charsets.UTF_16
                }
                val bodyStart = if (raw.size >= 2 && (raw[0] == 0xFE.toByte() || raw[0] == 0xFF.toByte())) 2 else 0
                val length = raw.size - bodyStart
                if (length <= 0) "" else String(raw, bodyStart, length and 1.inv(), charset)
            }
            2 -> String(raw, Charsets.UTF_16BE)
            3 -> String(raw, Charsets.UTF_8)
            else -> String(raw, Charsets.UTF_8)
        }
        text.trimEnd('\u0000').trim().takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun readFlac(reader: RemoteReader, initial: ByteArray): String? {
        var offset = 4
        val bytes = initial
        while (offset + 4 <= bytes.size) {
            val type = bytes[offset].toInt() and 0x7f
            val last = bytes[offset].toInt() and 0x80 != 0
            val length = ((bytes[offset + 1].toInt() and 0xff) shl 16) or
                ((bytes[offset + 2].toInt() and 0xff) shl 8) or
                (bytes[offset + 3].toInt() and 0xff)
            val blockStart = offset + 4
            if (type == 4) {
                val block = if (blockStart + length <= bytes.size) {
                    bytes.copyOfRange(blockStart, blockStart + length)
                } else {
                    reader.read(blockStart.toLong(), blockStart.toLong() + length - 1L)
                }
                if (block != null) parseVorbisComment(block)?.let { return it }
            }
            if (last) break
            offset = blockStart + length
            if (offset + 4 > bytes.size && !last) {
                // A huge PICTURE block may push VORBIS_COMMENT beyond the initial probe.
                val next = reader.read(offset.toLong(), offset.toLong() + FIRST_CHUNK - 1L) ?: break
                if (next.size < 16) break
                val b0 = next[0].toInt() and 0x7f
                if (b0 == 4) {
                    val nextLen = ((next[1].toInt() and 0xff) shl 16) or
                        ((next[2].toInt() and 0xff) shl 8) or
                        (next[3].toInt() and 0xff)
                    val comment = reader.read(
                        offset.toLong() + 4L,
                        offset.toLong() + 4L + nextLen - 1L,
                    )
                    if (comment != null) parseVorbisComment(comment)?.let { return it }
                }
                break
            }
        }
        return null
    }

    private fun parseVorbisComment(block: ByteArray): String? {
        if (block.size < 8) return null
        var offset = 0
        val vendorLength = readIntLe(block, offset)
        offset += 4
        if (vendorLength < 0 || offset + vendorLength > block.size) return null
        offset += vendorLength
        if (offset + 4 > block.size) return null
        val count = readIntLe(block, offset)
        offset += 4
        for (index in 0 until min(count, 4096)) {
            if (offset + 4 > block.size) break
            val length = readIntLe(block, offset)
            offset += 4
            if (length < 0 || offset + length > block.size) break
            val comment = String(block, offset, length, Charsets.UTF_8)
            offset += length
            val separator = comment.indexOf('=')
            if (separator <= 0) continue
            val key = comment.substring(0, separator).uppercase()
            if (key in setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "LRC")) {
                return comment.substring(separator + 1).takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun readOggComments(bytes: ByteArray): String? {
        val vorbis = byteArrayOf(3, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte())
        val opus = "OpusTags".toByteArray(Charsets.US_ASCII)
        val index = indexOf(bytes, vorbis).takeIf { it >= 0 }?.plus(vorbis.size)
            ?: indexOf(bytes, opus).takeIf { it >= 0 }?.plus(opus.size)
            ?: return null
        return parseVorbisComment(bytes.copyOfRange(index, bytes.size))
    }

    private fun readMp4(reader: RemoteReader, initial: ByteArray): String? {
        var moov: ByteArray? = null
        var offset = 0
        while (offset + 8 <= initial.size) {
            val size = readInt(initial, offset).toLong() and 0xffffffffL
            val type = String(initial, offset + 4, 4, Charsets.ISO_8859_1)
            if (type == "moov") {
                moov = if (size >= 8 && size <= initial.size - offset) {
                    initial.copyOfRange(offset, offset + size.toInt())
                } else {
                    reader.read(offset.toLong(), offset.toLong() + size - 1L)
                }
                break
            }
            if (type == "mdat" || size < 8L) break
            offset += size.toInt()
        }
        if (moov == null) {
            val total = reader.totalLength ?: return null
            val tailStart = (total - MAX_MP4_TAIL).coerceAtLeast(0L)
            val tail = reader.read(tailStart, total - 1L) ?: return null
            val typeIndex = indexOfAscii(tail, "moov")
            if (typeIndex >= 4) {
                val atomStart = typeIndex - 4
                val size = readInt(tail, atomStart).toLong() and 0xffffffffL
                if (size in 8..total) {
                    moov = if (atomStart + size <= tail.size) {
                        tail.copyOfRange(atomStart, atomStart + size.toInt())
                    } else {
                        reader.read(tailStart + atomStart, tailStart + atomStart + size - 1L)
                    }
                }
            }
        }
        val data = moov ?: return null
        val lyricType = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        var cursor = 0
        while (true) {
            val typeIndex = indexOf(data, lyricType, cursor)
            if (typeIndex < 0) break
            val dataIndex = indexOfAscii(data, "data", typeIndex + 4)
            if (dataIndex > typeIndex && dataIndex - typeIndex < 128) {
                val atomStart = dataIndex - 4
                val size = readInt(data, atomStart)
                val textStart = dataIndex + 4 + 8
                val textEnd = atomStart + size
                if (size > 16 && textEnd <= data.size) {
                    val text = String(data, textStart, textEnd - textStart, Charsets.UTF_8).trim()
                    if (text.isNotEmpty()) return text
                }
            }
            cursor = typeIndex + 4
        }
        return null
    }

    private fun isMp4(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val type = String(bytes, 4, 4, Charsets.ISO_8859_1)
        return type in setOf("ftyp", "moov", "free", "mdat", "wide", "skip")
    }

    private fun ByteArray.startsWithAscii(prefix: String): Boolean {
        if (size < prefix.length) return false
        for (index in prefix.indices) if (this[index] != prefix[index].code.toByte()) return false
        return true
    }

    private fun synchsafe(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return 0
        return ((bytes[offset].toInt() and 0x7f) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7f) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7f) shl 7) or
            (bytes[offset + 3].toInt() and 0x7f)
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return 0
        return ((bytes[offset].toInt() and 0xff) shl 24) or
            ((bytes[offset + 1].toInt() and 0xff) shl 16) or
            ((bytes[offset + 2].toInt() and 0xff) shl 8) or
            (bytes[offset + 3].toInt() and 0xff)
    }

    private fun readIntLe(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return -1
        return (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
    }

    private fun findUtf16Terminator(bytes: ByteArray, start: Int, end: Int): Int {
        var index = start
        while (index + 1 < end) {
            if (bytes[index].toInt() == 0 && bytes[index + 1].toInt() == 0) return index
            index += 2
        }
        return end
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, start: Int = 0): Int {
        if (needle.isEmpty()) return start
        outer@ for (index in start..haystack.size - needle.size) {
            for (offset in needle.indices) if (haystack[index + offset] != needle[offset]) continue@outer
            return index
        }
        return -1
    }

    private fun indexOfAscii(haystack: ByteArray, needle: String, start: Int = 0): Int =
        indexOf(haystack, needle.toByteArray(Charsets.ISO_8859_1), start)

    private class RemoteReader(private val url: String) {
        var totalLength: Long? = null

        fun read(start: Long, end: Long): ByteArray? {
            if (start < 0L) return null
            val cappedEnd = if (totalLength != null) {
                minOf(end, (totalLength ?: 0L) - 1L)
            } else {
                end
            }
            if (cappedEnd < start || cappedEnd - start + 1 > MAX_RANGE) return null
            val request = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0")
                .header("Range", "bytes=$start-$cappedEnd")
                .header("Accept-Encoding", "identity")
                .build()
            return runCatching {
                HTTP.newCall(request).execute().use { response ->
                    if (response.code == 206) {
                        response.header("Content-Range")?.let { header ->
                            header.substringAfter('/').toLongOrNull()?.let { totalLength = it }
                        }
                    } else if (response.code == 200 && start == 0L) {
                        response.header("Content-Length")?.toLongOrNull()?.let { totalLength = it }
                    } else {
                        return@use null
                    }
                    val input = response.body?.byteStream() ?: return@use null
                    val wanted = (cappedEnd - start + 1).coerceAtMost(MAX_RANGE.toLong()).toInt()
                    val out = ByteArray(wanted)
                    var read = 0
                    while (read < wanted) {
                        val count = input.read(out, read, wanted - read)
                        if (count < 0) break
                        read += count
                    }
                    if (read == 0) null else out.copyOf(read)
                }
            }.getOrNull()
        }
    }
}
