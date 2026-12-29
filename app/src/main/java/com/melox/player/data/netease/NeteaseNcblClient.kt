package com.melox.player.data.netease

import com.github.luben.zstd.Zstd
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.UUID

/** Uploads NetEase's PC NCBL v3 `_plv` / `_pld` listen telemetry. */
internal object NeteaseNcblClient {
    private const val UPLOAD_PATH = "/api/clientlog/encrypt/upload?multiupload=true"
    private const val PROTOCOL_VERSION = 3
    private const val HEADER_BYTES = 70
    private const val META_TYPE = 0x4343
    private const val MAX_FRAME = 0x8000
    private const val FIELD_DELIMITER = "\u0001"

    private val chachaConstants = intArrayOf(0x61707865, 0x3320646e, 0x79622d32, 0x6b206574)
    private val rsaModulus = BigInteger("fd90bd466ff9bc8a3fec2fbcf263b90d5c564879fa5d7aab89b31c1d5cb4139d", 16)
    private val rsaExponent = BigInteger.valueOf(65537L)
    private val random = SecureRandom()

    private data class UploadContext(
        val meta: String,
        val cookieHeader: String,
        val appVersion: String,
        val versionCode: String,
        val channel: String,
        val vipType: String,
        val sourceId: String,
    )

    fun scrobbleStart(
        client: OkHttpClient,
        rawCookie: String,
        songId: Long,
        totalSec: Int,
        sourceId: String,
        sourceName: String = "track",
        bitrateKbps: Int = 320,
        level: String = "exhigh",
        atMs: Long = System.currentTimeMillis(),
        uploadOrigin: String = "https://clientlog3.music.163.com",
    ): JSONObject {
        val context = prepareContext(rawCookie, songId, sourceId)
        val plv = playbackLifecycleJson(
            songId, context.sourceId, sourceName, totalSec.coerceAtLeast(0), bitrateKbps, level,
            context.appVersion, context.versionCode, context.channel, context.vipType, atMs,
        )
        uploadRecord(client, uploadOrigin, context, atMs, "_plv", plv, "NCBL_PLV_FAILED")
        return JSONObject().put("code", 200).put("data", "ok")
    }

    fun scrobbleEnd(
        client: OkHttpClient,
        rawCookie: String,
        songId: Long,
        playedSec: Int,
        totalSec: Int,
        sourceId: String,
        sourceName: String = "track",
        bitrateKbps: Int = 320,
        level: String = "exhigh",
        endReason: String = "interrupt",
        atMs: Long = System.currentTimeMillis(),
        uploadOrigin: String = "https://clientlog3.music.163.com",
    ): JSONObject {
        val context = prepareContext(rawCookie, songId, sourceId)
        val safeTotal = totalSec.coerceAtLeast(0)
        val played = if (safeTotal > 0) playedSec.coerceAtLeast(0).coerceAtMost(safeTotal) else playedSec.coerceAtLeast(0)
        val resourceTime = if (safeTotal > 0) safeTotal else played
        val pld = playbackDetailJson(
            songId, context.sourceId, sourceName, played, resourceTime, bitrateKbps, level, endReason,
            context.appVersion, context.versionCode, context.channel, context.vipType, atMs,
        )
        uploadRecord(client, uploadOrigin, context, atMs, "_pld", pld, "NCBL_PLD_FAILED")
        return JSONObject().put("code", 200).put("data", "ok")
    }

    private fun prepareContext(rawCookie: String, songId: Long, sourceId: String): UploadContext {
        val cookies = parseCookies(rawCookie)
        val musicU = cookies["MUSIC_U"].orEmpty()
        if (musicU.isBlank()) throw CloudApiException(401, "MISSING_MUSIC_U")
        val appVersion = cookies["appver"].orEmpty().ifBlank { "3.1.35" }
        val versionCode = cookies["versioncode"].orEmpty().ifBlank { "205293" }
        val channel = cookies["channel"].orEmpty().ifBlank { "netease" }
        val cid = cookies["WNMCID"].orEmpty().ifBlank {
            val prefix = ByteArray(3).also(random::nextBytes).joinToString("") { "%02x".format(it) }
            "$prefix.${System.currentTimeMillis()}.01.0"
        }
        val osVersion = cookies["osver"].orEmpty().ifBlank { "Microsoft-Windows-10-Professional-build-19045-64bit" }
        return UploadContext(
            meta = metaJson(cookies, musicU, cid, appVersion, versionCode, channel, osVersion),
            cookieHeader = uploadCookie(cookies, musicU, cid, appVersion, versionCode, channel, osVersion),
            appVersion = appVersion,
            versionCode = versionCode,
            channel = channel,
            vipType = cookies["vipType"].orEmpty(),
            sourceId = sourceId.ifBlank { songId.toString() },
        )
    }

    private fun uploadRecord(
        client: OkHttpClient,
        uploadOrigin: String,
        context: UploadContext,
        atMs: Long,
        action: String,
        payload: String,
        failure: String,
    ) {
        val target = if (uploadOrigin == "https://clientlog3.music.163.com") {
            "https://clientlog3.music.163.com$UPLOAD_PATH"
        } else {
            uploadOrigin.trimEnd('/') + UPLOAD_PATH
        }
        val body = "${atMs / 1000L}${FIELD_DELIMITER}$action${FIELD_DELIMITER}$payload"
        val accepted = upload(client, target, context.meta, body, context.cookieHeader, context.appVersion).first
        if (!accepted) throw CloudApiException(500, failure)
    }

    internal fun encryptPacket(meta: String, body: String): ByteArray {
        val metaPlain = meta.toByteArray(Charsets.UTF_8)
        val bodyPlain = body.toByteArray(Charsets.UTF_8)
        val bodyKey = ByteArray(32).also(random::nextBytes)
        if ((bodyKey[0].toInt() and 0xff) >= 0xa3) bodyKey[0] = 0xa2.toByte()
        val wrappedKey = wrapKey(bodyKey)
        val packetId = ByteArray(16).also(random::nextBytes).apply {
            this[6] = ((this[6].toInt() and 0x0f) or 0x40).toByte()
            this[8] = ((this[8].toInt() and 0x3f) or 0x80).toByte()
        }
        val nonce = packetId.copyOfRange(0, 12)
        val counter = readInt32(packetId, 12) ushr 2
        val firstSeq = random.nextInt(0x10000) and 0xffff

        val metaCipher = chacha20(wrappedKey, counter, nonce, metaPlain)
        val metaBlock = ByteBuffer.allocate(4 + metaCipher.size).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(META_TYPE.toShort())
            .putShort(metaCipher.size.toShort())
            .put(metaCipher)
            .array()
        val headerLen = HEADER_BYTES + metaBlock.size

        val compressed = Zstd.compress(bodyPlain)
        val frames = ByteArrayOutputStream()
        var sequence = firstSeq
        var offset = 0
        while (offset < compressed.size || offset == 0) {
            val end = minOf(offset + MAX_FRAME, compressed.size)
            val encrypted = chacha20(bodyKey, counter, nonce, compressed.copyOfRange(offset, end))
            frames.write(
                ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
                    .putShort(encrypted.size.toShort())
                    .putInt(sequence)
                    .array(),
            )
            frames.write(encrypted)
            sequence++
            if (compressed.isEmpty()) break
            offset += MAX_FRAME
        }
        val trailing = frames.toByteArray()
        val frameCount = sequence - firstSeq
        val header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            .put("NCBL".toByteArray(Charsets.US_ASCII))
            .putInt(PROTOCOL_VERSION)
            .putShort(headerLen.toShort())
            .put(packetId)
            .put(wrappedKey)
            .putInt(firstSeq)
            .putInt(firstSeq + frameCount - 1)
            .putInt(trailing.size)
            .array()
        return header + metaBlock + trailing
    }

    internal fun wrapKey(key: ByteArray): ByteArray {
        val wrapped = BigInteger(1, key).modPow(rsaExponent, rsaModulus).toByteArray()
        val out = ByteArray(32)
        val start = if (wrapped.size > 32) wrapped.size - 32 else 0
        val count = minOf(wrapped.size, 32)
        System.arraycopy(wrapped, start, out, 32 - count, count)
        return out
    }

    internal fun chacha20(key: ByteArray, counter: Int, nonce: ByteArray, input: ByteArray): ByteArray {
        val output = ByteArray(input.size)
        var offset = 0
        while (offset < input.size) {
            val block = chachaBlock(key, counter + (offset ushr 6), nonce)
            val end = minOf(offset + 64, input.size)
            for (i in offset until end) output[i] = (input[i].toInt() xor block[i - offset].toInt()).toByte()
            offset += 64
        }
        return output
    }

    private fun chachaBlock(key: ByteArray, counter: Int, nonce: ByteArray): ByteArray {
        val initial = IntArray(16)
        initial[0] = chachaConstants[0]
        initial[1] = chachaConstants[1]
        initial[2] = chachaConstants[2]
        initial[3] = chachaConstants[3]
        for (i in 0 until 8) initial[4 + i] = readInt32(key, i * 4)
        initial[12] = counter
        initial[13] = readInt32(nonce, 0)
        initial[14] = readInt32(nonce, 4)
        initial[15] = readInt32(nonce, 8)
        val work = initial.copyOf()
        repeat(10) {
            mix(work, 0, 4, 8, 12); mix(work, 1, 5, 9, 13)
            mix(work, 2, 6, 10, 14); mix(work, 3, 7, 11, 15)
            mix(work, 0, 5, 10, 15); mix(work, 1, 6, 11, 12)
            mix(work, 2, 7, 8, 13); mix(work, 3, 4, 9, 14)
        }
        val block = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 16) block.putInt(work[i] + initial[i])
        return block.array()
    }

    private fun mix(state: IntArray, a: Int, b: Int, c: Int, d: Int) {
        state[a] += state[b]; state[d] = Integer.rotateLeft(state[d] xor state[a], 16)
        state[c] += state[d]; state[b] = Integer.rotateLeft(state[b] xor state[c], 12)
        state[a] += state[b]; state[d] = Integer.rotateLeft(state[d] xor state[a], 8)
        state[c] += state[d]; state[b] = Integer.rotateLeft(state[b] xor state[c], 7)
    }

    private fun readInt32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private fun upload(
        client: OkHttpClient,
        url: String,
        meta: String,
        body: String,
        cookie: String,
        appVersion: String,
    ): Pair<Boolean, JSONObject> {
        val payload = encryptPacket(meta, body)
        val fileName = "op_${10000 + random.nextInt(90000)}_0_${(random.nextLong() and 0xffffffffL).coerceAtLeast(1L)}"
        val boundary = UUID.randomUUID().toString().replace("-", "")
        val form = MultipartBody.Builder(boundary)
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, payload.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Referer", "https://music.163.com/di")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/$appVersion",
            )
            .header("Accept-Language", "zh-CN,zh;q=0.8")
            .header("Cookie", cookie)
            .post(form)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val json = runCatching { JSONObject(response.body?.string().orEmpty()) }
                .getOrElse { throw IOException("INVALID_NCBL_RESPONSE") }
            val acceptedFiles = json.optJSONObject("data")?.optJSONArray("successfiles")
            val accepted = json.optInt("code", -1) == 200 && acceptedFiles != null &&
                (0 until acceptedFiles.length()).any { acceptedFiles.optString(it) == fileName }
            return accepted to json
        }
    }

    private fun parseCookies(raw: String): Map<String, String> = raw.split(';')
        .map(String::trim).filter { '=' in it }
        .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

    private fun uploadCookie(
        cookies: Map<String, String>,
        musicU: String,
        cid: String,
        appVersion: String,
        versionCode: String,
        channel: String,
        osVersion: String,
    ): String = listOf(
        "JSESSIONID-WYYY=${cookies["JSESSIONID-WYYY"].orEmpty()}",
        "MUSIC_U=$musicU",
        "NMTID=${cookies["NMTID"].orEmpty()}",
        "WEVNSM=${cookies["WEVNSM"].orEmpty().ifBlank { "1.0.0" }}",
        "WNMCID=$cid",
        "__csrf=${cookies["__csrf"].orEmpty()}",
        "__remember_me=true",
        "_iuqxldmzr_=33",
        "_ntes_nnid=${cookies["_ntes_nnid"].orEmpty().ifBlank { "," }}",
        "_ntes_nuid=${cookies["_ntes_nuid"].orEmpty()}",
        "appver=$appVersion.$versionCode",
        "channel=$channel",
        "clientSign=${cookies["clientSign"].orEmpty()}",
        "deviceId=${cookies["deviceId"] ?: cookies["sDeviceId"].orEmpty()}",
        "mode=${cookies["mode"] ?: cookies["mobilename"].orEmpty()}",
        "ntes_kaola_ad=1",
        "os=pc",
        "osver=$osVersion",
    ).joinToString("; ")

    private fun metaJson(
        cookies: Map<String, String>,
        musicU: String,
        cid: String,
        appVersion: String,
        versionCode: String,
        channel: String,
        osVersion: String,
    ): String = JSONObject()
        .put("JSESSIONID-WYYY", cookies["JSESSIONID-WYYY"].orEmpty())
        .put("MUSIC_U", musicU)
        .put("NMTID", cookies["NMTID"].orEmpty())
        .put("WEVNSM", cookies["WEVNSM"].orEmpty().ifBlank { "1.0.0" })
        .put("WNMCID", cid)
        .put("__csrf", cookies["__csrf"].orEmpty())
        .put("_iuqxldmzr_", "33")
        .put("_ntes_nnid", cookies["_ntes_nnid"].orEmpty().ifBlank { "," })
        .put("_ntes_nuid", cookies["_ntes_nuid"].orEmpty())
        .put("appver", "$appVersion.$versionCode")
        .put("channel", channel)
        .put("clientSign", cookies["clientSign"].orEmpty())
        .put("deviceId", cookies["deviceId"] ?: cookies["sDeviceId"].orEmpty())
        .put("mode", cookies["mode"] ?: cookies["mobilename"].orEmpty())
        .put("ntes_kaola_ad", "1")
        .put("os", "pc")
        .put("osver", osVersion)
        .toString()

    private fun playbackLifecycleJson(
        songId: Long,
        sourceId: String,
        sourceName: String,
        totalSec: Int,
        bitrateKbps: Int,
        level: String,
        appVersion: String,
        versionCode: String,
        channel: String,
        vipType: String,
        now: Long,
    ): String {
        val refer = "[F:63][$now#933#$appVersion#$versionCode#c9156c3][e][2][23]" +
            "[cell_pc_songlist_song:2|page_pc_songlist_songflow|page_mine_like_music]" +
            "[$songId:song:x:x|:::|$sourceId:list::]"
        val multiRefer = JSONArray(
            listOf(
                "[F:26][s][18][_ai]",
                "[F:26][s][12][_ai]",
                "[F:63][$now#933#$appVersion#$versionCode#c9156c3][e][2][8]" +
                    "[cell_pc_main_tab_entrance:6|page_pc_main_tab][我喜欢的音乐:spm::|:::]",
                "[F:26][s][5][_ai]",
                "[F:26][s][0][_ai]",
            ),
        )
        return JSONObject()
            .put("mode", "circulation").put("download", 0).put("alg", "")
            .put("status", "front").put("id", songId.toString())
            .put("bitrate", bitrateKbps).put("type", "song").put("is_listentogether", 0)
            .put("source", sourceName).put("is_heart", 0).put("resource_ratio", "")
            .put("resource_time", totalSec).put("musiceffect_id", "").put("app_mode", 2)
            .put("bitrate_level", level).put("_addrefer", refer).put("_multirefers", multiRefer)
            .put("vipType", vipType).put("fee", 1).put("file", 4).put("rightSource", 0)
            .put("sourceId", sourceId).put("sourcetype", "track").put("libra_abt", "")
            .put("channel", channel).put("curStartChannel", "")
            .toString()
    }

    private fun playbackDetailJson(
        songId: Long,
        sourceId: String,
        sourceName: String,
        playedSec: Int,
        totalSec: Int,
        bitrateKbps: Int,
        level: String,
        endReason: String,
        appVersion: String,
        versionCode: String,
        channel: String,
        vipType: String,
        now: Long,
    ): String {
        val refer = "[F:63][$now#616#$appVersion#$versionCode#c9156c3][e][2][92]" +
            "[btn_pc_cover_play|cell_pc_songlist_song:6|page_pc_songlist_songflow|page_mine_like_music]" +
            "[:::|$songId:song:x:x|:::|$sourceId:list::]"
        val multiRefer = JSONArray(
            listOf(
                "[F:26][s][87][_ai]", "[F:26][s][81][_ai]", "[F:26][s][75][_ai]",
                "[F:26][s][69][_ai]", "[F:26][s][63][_ai]",
            ),
        )
        return JSONObject()
            .put("mode", "circulation").put("download", 0).put("alg", "")
            .put("status", "front").put("id", songId.toString()).put("time", playedSec)
            .put("type", "song").put("is_listentogether", 0).put("source", sourceName)
            .put("is_heart", 0).put("realtime", playedSec).put("resource_ratio", "")
            .put("resource_time", totalSec).put("musiceffect_id", "1001").put("app_mode", 1)
            .put("lyriceffect", "default").put("displayMode", "classic")
            .put("bitrate", bitrateKbps).put("bitrate_level", level)
            .put("_addrefer", refer).put("_multirefers", multiRefer)
            .put("vipType", vipType).put("fee", 8).put("file", 4).put("rightSource", 0)
            .put("sourceId", sourceId).put("sourcetype", "track").put("end", endReason)
            .put("libra_abt", "").put("channel", channel).put("curStartChannel", "")
            .toString()
    }
}
