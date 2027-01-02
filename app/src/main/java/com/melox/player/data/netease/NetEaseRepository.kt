package com.melox.player.data.netease

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import android.graphics.Color
import android.util.Base64
import android.webkit.CookieManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.melox.player.data.lyrics.LyricsParser
import com.melox.player.model.LyricLine
import com.melox.player.model.LyricsDocument
import com.melox.player.model.LyricsFormat
import com.melox.player.model.LyricsSource
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class NetEaseLyricsResult(
    val candidates: List<NetEaseLyricCandidate>,
    val defaultCandidateId: String?,
)

data class NetEaseSong(
    val id: Long,
    val name: String,
    val artist: String,
    val album: String,
    val coverUrl: String?,
    val durationMs: Long,
    val albumId: Long = 0L,
    val artistId: Long = 0L,
    val artists: List<NetEaseArtistRef> = emptyList(),
)

enum class NetEaseEntityKind { PLAYLIST, ALBUM, ARTIST }

data class NetEaseEntityRef(val kind: NetEaseEntityKind, val id: Long)

data class NetEaseArtistRef(
    val id: Long,
    val name: String,
    val coverUrl: String? = null,
    val aliases: List<String> = emptyList(),
)

data class NetEaseEntityDetail(
    val kind: NetEaseEntityKind,
    val id: Long,
    val title: String,
    val subtitle: String,
    val coverUrl: String?,
    val description: String? = null,
    val songs: List<NetEaseSong> = emptyList(),
    val allSongs: List<NetEaseSong> = emptyList(),
    val allSongsLoaded: Boolean = false,
    val allSongsLoading: Boolean = false,
    val relatedAlbums: List<NetEasePlaylist> = emptyList(),
    val nextOffset: Int? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val loadingMore: Boolean = false,
    val moreFailed: Boolean = false,
    val albumsLoadingMore: Boolean = false,
    val albumsMoreFailed: Boolean = false,
    val artists: List<NetEaseArtistRef> = emptyList(),
    val metadata: Map<String, String> = emptyMap(),
    val publishTime: Long? = null,
    val createTime: Long? = null,
    val updateTime: Long? = null,
    val trackCount: Int? = null,
    val albumCount: Int? = null,
    val mvCount: Int? = null,
    val playCount: Long? = null,
    val subscribedCount: Long? = null,
    val subscribed: Boolean? = null,
    val subscribing: Boolean = false,
    val relatedAlbumsNextOffset: Int? = null,
)

data class NetEasePlaylist(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val trackCount: Int,
    val specialType: Int = 0,
    val ownerId: Long = 0L,
    val publishTime: Long? = null,
    val artistName: String? = null,
    val creatorName: String? = null,
)

data class NetEaseProfile(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String?,
)

data class NetEaseQrCode(
    val key: String,
    val qrUrl: String,
    val qrImage: String?,
)

data class NetEaseQrStatus(
    val code: Int,
    val message: String,
    val cookie: String? = null,
)

internal data class NetEaseDownloadQuality(
    val quality: NetEaseQuality,
    val sizeBytes: Long?,
    val bitrate: Int?,
)

internal data class NetEaseDownloadLyrics(
    val lrc: String?,
    val yrc: String?,
    val translation: String?,
    val romanization: String?,
    val amllTtml: String? = null,
    val wordTimedLrc: String? = null,
)

internal data class NetEaseDownloadOutcome(
    val fileUri: Uri,
    val displayName: String,
)

class NetEaseRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("melox_netease", Context.MODE_PRIVATE)
    private val searchHistoryPrefs = context.getSharedPreferences(
        "melox_netease_search_history",
        Context.MODE_PRIVATE,
    )
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()
    private val amllHttp = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.SECONDS)
        .build()
    private val api = OfficialNeteaseClient(
        cookie = { prefs.getString("cookie", "").orEmpty() },
        client = http,
    )
    private val artistDetailCache = java.util.concurrent.ConcurrentHashMap<Long, NetEaseArtistRef>()

    private data class CachedHomeBlocks(val page: DiscoveryPage, val expiresAt: Long)
    private val homeBlocksCache = ConcurrentHashMap<String, CachedHomeBlocks>()
    private val homeBlocksInFlight = ConcurrentHashMap<String, Deferred<DiscoveryPage>>()
    private val homeBlocksMutex = Mutex()
    private val discoveryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val hasSession: Boolean get() = !prefs.getString("cookie", "").isNullOrBlank()

    internal fun sessionEpoch(): Long = sessionVersion

    fun login(phone: String, password: String): JSONObject {
        val result = api.request(
            "login/cellphone",
            mapOf("phone" to phone, "password" to password),
            authenticated = false,
        )
        result.optString("cookie").takeIf { it.isNotBlank() }?.let { cookie ->
            sessionVersion++
            prefs.edit().putString("cookie", cookie).apply()
            clearDiscoveryCache()
        }
        return result
    }

    fun sendCaptcha(phone: String, countryCode: String = "86") {
        api.request(
            "captcha/sent",
            mapOf("phone" to phone, "ctcode" to countryCode),
            authenticated = false,
        )
    }

    fun loginWithCaptcha(phone: String, captcha: String, countryCode: String = "86"): JSONObject {
        val result = api.request(
            "login/cellphone",
            mapOf(
                "phone" to phone,
                "countrycode" to countryCode,
                "captcha" to captcha,
            ),
            authenticated = false,
        )
        result.optString("cookie").takeIf { it.isNotBlank() }?.let { cookie ->
            sessionVersion++
            prefs.edit().putString("cookie", cookie).apply()
            clearDiscoveryCache()
        }
        return result
    }

    fun createQrCode(): NetEaseQrCode {
        val keyResult = api.request("login/qr/key", emptyMap(), authenticated = false)
        val key = keyResult.optJSONObject("data")?.optString("unikey")?.takeIf { it.isNotBlank() }
            ?: keyResult.optString("unikey").takeIf { it.isNotBlank() }
            ?: error("网易云没有返回二维码 key")
        val qrUrl = "https://music.163.com/login?codekey=$key"
        return NetEaseQrCode(key = key, qrUrl = qrUrl, qrImage = renderQrCode(qrUrl))
    }

    private fun renderQrCode(content: String): String? = runCatching {
        val size = 640
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val row = y * size
            for (x in 0 until size) {
                pixels[row + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
        val encoded = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        "data:image/png;base64,$encoded"
    }.getOrNull()

    fun checkQrCode(key: String): NetEaseQrStatus {
        val result = api.request(
            "login/qr/check",
            mapOf("key" to key, "t" to System.currentTimeMillis().toString()),
            authenticated = false,
        )
        val code = result.optInt("code")
        val message = result.optString("message").ifBlank {
            when (code) {
                800 -> "二维码已过期"
                801 -> "等待扫码"
                802 -> "已扫码，请在手机上确认"
                803 -> "登录成功"
                else -> "网易云登录状态 $code"
            }
        }
        val cookie = result.optString("cookie").takeIf { it.isNotBlank() }
        return NetEaseQrStatus(code = code, message = message, cookie = cookie)
    }

    /** Commit a confirmed QR session only after the caller has verified it still owns the active attempt. */
    @Synchronized fun acceptQrSession(cookie: String) {
        if (cookie.isBlank()) return
        sessionVersion++
        prefs.edit().putString("cookie", cookie).apply()
        clearDiscoveryCache()
    }

    /**
     * Commit cookies collected from the in-app desktop web login. The site sets MUSIC_U only after
     * a real login; anonymous cookies alone are rejected. The caller still verifies the session.
     */
    @Synchronized fun acceptWebSession(cookieHeader: String): Boolean {
        val pairs = cookieHeader.split(';')
            .mapNotNull { part ->
                val trimmed = part.trim()
                val separator = trimmed.indexOf('=')
                if (separator <= 0) null
                else trimmed.substring(0, separator).trim() to trimmed.substring(separator + 1).trim()
            }
            .filter { (_, value) -> value.isNotBlank() }
        if (pairs.none { (name, _) -> name == "MUSIC_U" }) return false
        val normalized = pairs.joinToString("; ") { (name, value) -> "$name=$value" }
        sessionVersion++
        prefs.edit().putString("cookie", normalized).apply()
        clearDiscoveryCache()
        return true
    }

    @Synchronized fun logout() {
        sessionVersion++
        urlCache.evictAll()
        _streams.value = emptyMap()
        clearDiscoveryCache()
        prefs.edit().remove("cookie").apply()
        runCatching {
            val cookies = CookieManager.getInstance()
            cookies.removeAllCookies(null)
            cookies.flush()
        }
    }

    private fun clearDiscoveryCache() {
        homeBlocksCache.clear()
        homeBlocksInFlight.clear()
    }

    fun status(): NetEaseProfile? {
        val result = api.request("login/status", emptyMap(), authenticated = true)
        val profile = result.optJSONObject("profile") ?: return null
        return NetEaseProfile(
            userId = profile.optLong("userId"),
            nickname = profile.optString("nickname").ifBlank { "网易云用户" },
            avatarUrl = profile.optString("avatarUrl").takeIf { it.isNotBlank() },
        )
    }

    fun dailySongs(): List<NetEaseSong> {
        val result = api.request("recommend/songs", emptyMap(), authenticated = true)
        val data = result.optJSONObject("data")
        return parseSongs(data?.optJSONArray("dailySongs") ?: result.optJSONArray("recommend"))
    }

    fun recommendPlaylists(): List<NetEasePlaylist> {
        val result = api.request(
            "recommend/resource",
            mapOf("limit" to "12", "offset" to "0"),
            authenticated = true,
        )
        return parsePlaylists(result.optJSONArray("recommend"))
    }

    fun userPlaylists(userId: Long): List<NetEasePlaylist> {
        val result = api.request(
            "user/playlist",
            mapOf("uid" to userId.toString(), "limit" to "50", "offset" to "0"),
            authenticated = true,
        )
        return parsePlaylists(result.optJSONArray("playlist"))
    }

    fun userAlbums(): List<NetEasePlaylist> {
        val result = api.request(
            "album/sublist",
            mapOf("limit" to "50", "offset" to "0"),
            authenticated = true,
        )
        val rows = result.optJSONArray("data")
            ?: result.optJSONArray("albums")
            ?: result.optJSONArray("hotAlbums")
        return parsePlaylists(rows)
    }

    fun search(
        query: String,
        type: NetEaseSearchType,
        offset: Int = 0,
        limit: Int = 30,
    ): NetEaseSearchPage {
        val keywords = query.trim()
        if (keywords.isEmpty()) return NetEaseSearchPage(nextOffset = null)
        val response = api.request(
            "cloudsearch",
            mapOf(
                "keywords" to keywords,
                "type" to type.apiValue.toString(),
                "limit" to limit.toString(),
                "offset" to offset.toString(),
                "total" to "true",
            ),
            authenticated = true,
        )
        return parseNetEaseSearchPage(type, response, offset, limit)
    }

    fun searchHistory(): List<String> {
        val raw = searchHistoryPrefs.getString("history", null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                array.optString(index).trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
        }.distinct().take(20)
    }

    fun addSearchHistory(query: String): List<String> {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return searchHistory()
        val updated = (listOf(cleaned) + searchHistory().filterNot { it == cleaned }).take(20)
        saveSearchHistory(updated)
        return updated
    }

    fun removeSearchHistory(query: String): List<String> {
        val updated = searchHistory().filterNot { it == query.trim() }
        saveSearchHistory(updated)
        return updated
    }

    fun clearSearchHistory(): List<String> {
        saveSearchHistory(emptyList())
        return emptyList()
    }

    private fun saveSearchHistory(history: List<String>) {
        val array = JSONArray()
        history.forEach(array::put)
        searchHistoryPrefs.edit().putString("history", array.toString()).apply()
    }

    fun likedPlaylist(playlists: List<NetEasePlaylist>, userId: Long? = null): NetEasePlaylist? {
        val knownUserId = userId?.takeIf { it > 0L }
        fun isNotAnotherAccount(playlist: NetEasePlaylist): Boolean =
            knownUserId == null || playlist.ownerId <= 0L || playlist.ownerId == knownUserId
        fun isConfirmedCurrentAccount(playlist: NetEasePlaylist): Boolean =
            knownUserId != null && playlist.ownerId == knownUserId
        return playlists.firstOrNull { it.specialType == 5 && isNotAnotherAccount(it) }
            // A same-name ordinary playlist only counts as the liked playlist when ownership is confirmed.
            ?: playlists.firstOrNull { it.name == "我喜欢的音乐" && isConfirmedCurrentAccount(it) }
    }

    fun playlistSongs(playlistId: Long, limit: Int = 100): List<NetEaseSong> =
        playlistPage(playlistId, 0, limit).songs

    data class PlaylistPage(val songs: List<NetEaseSong>, val nextOffset: Int?)

    data class AlbumPage(val albums: List<NetEasePlaylist>, val nextOffset: Int?)

    fun entityDetail(kind: NetEaseEntityKind, id: Long): NetEaseEntityDetail {
        val path = when (kind) {
            NetEaseEntityKind.PLAYLIST -> "playlist/detail"
            NetEaseEntityKind.ALBUM -> "album"
            NetEaseEntityKind.ARTIST -> "artist/detail"
        }
        val response = api.request(path, mapOf("id" to id.toString()), true)
        var detail = parseEntityDetail(kind, id, response)
        if (kind == NetEaseEntityKind.ARTIST) {
            // Head info does not reliably carry the account's follow state; dynamic does.
            val dynamic = runCatching {
                api.request("artist/detail/dynamic", mapOf("id" to id.toString()), true)
            }.getOrNull()
            dynamic?.let(::artistFollowedFromResponse)?.let { followed ->
                detail = detail.copy(subscribed = followed)
            }
        }
        if (kind == NetEaseEntityKind.ALBUM) {
            val dynamic = runCatching {
                api.request("album/detail/dynamic", mapOf("id" to id.toString()), true)
            }.getOrNull()
            dynamic?.let(::albumSubscribedFromResponse)?.let { subscribed ->
                detail = detail.copy(subscribed = subscribed)
            }
            return detail.copy(
                artists = detail.artists.map { artist ->
                    val fetched = runCatching { artistDetailRef(artist.id) }.getOrNull()
                    artist.copy(
                        name = artist.name.ifBlank { fetched?.name.orEmpty() },
                        coverUrl = fetched?.coverUrl ?: artist.coverUrl,
                        aliases = fetched?.aliases?.takeIf { it.isNotEmpty() } ?: artist.aliases,
                    )
                },
            )
        }
        val page = entitySongsPage(kind, id, 0)
        val albums = if (kind == NetEaseEntityKind.ARTIST) {
            try {
                artistAlbumsPage(id, 0)
            } catch (_: IOException) {
                // The discography is optional; allow retry from its first page.
                AlbumPage(emptyList(), 0)
            }
        } else null
        return detail.copy(
            songs = page.songs, nextOffset = page.nextOffset,
            relatedAlbums = albums?.albums.orEmpty(), relatedAlbumsNextOffset = albums?.nextOffset,
        )
    }

    private fun albumSubscribedFromResponse(response: JSONObject): Boolean? {
        fun readBool(obj: JSONObject?, key: String): Boolean? {
            if (obj == null || !obj.has(key) || obj.isNull(key)) return null
            return when (val raw = obj.opt(key)) {
                is Boolean -> raw
                is Number -> raw.toInt() != 0
                is String -> raw.equals("true", ignoreCase = true) || raw == "1"
                else -> null
            }
        }
        fun value(obj: JSONObject?): Boolean? =
            readBool(obj, "isSub") ?: readBool(obj, "subscribed")
        val data = response.optJSONObject("data")
        return value(response)
            ?: value(data)
            ?: value(data?.optJSONObject("album"))
    }

    private fun artistFollowedFromResponse(response: JSONObject): Boolean? {
        fun value(obj: JSONObject?): Boolean? {
            if (obj == null || !obj.has("followed") || obj.isNull("followed")) return null
            return when (val raw = obj.opt("followed")) {
                is Boolean -> raw
                is Number -> raw.toInt() != 0
                is String -> raw.equals("true", ignoreCase = true) || raw == "1"
                else -> null
            }
        }
        val data = response.optJSONObject("data")
        return value(data)
            ?: value(data?.optJSONObject("artist"))
            ?: value(response)
    }

    private fun artistDetailRef(id: Long): NetEaseArtistRef? {
        artistDetailCache[id]?.let { return it }
        val response = api.request("artist/detail", mapOf("id" to id.toString()), true)
        return parseArtistDetailRef(id, response)?.also { artistDetailCache[id] = it }
    }

    fun entitySongs(kind: NetEaseEntityKind, id: Long, offset: Int = 0): List<NetEaseSong> =
        entitySongsPage(kind, id, offset).songs

    internal fun allEntitySongs(kind: NetEaseEntityKind, id: Long): List<NetEaseSong> = when (kind) {
        NetEaseEntityKind.PLAYLIST -> buildList {
            var offset = 0
            var guard = 0
            while (guard++ < 100) {
                val page = playlistPage(id, offset, 100)
                addAll(page.songs)
                val next = page.nextOffset ?: break
                if (next <= offset) break
                offset = next
            }
        }.distinctBy { it.id }
        NetEaseEntityKind.ALBUM -> entityDetail(NetEaseEntityKind.ALBUM, id).songs.distinctBy { it.id }
        NetEaseEntityKind.ARTIST -> emptyList()
    }

    fun entitySongsPage(kind: NetEaseEntityKind, id: Long, offset: Int = 0): PlaylistPage = when (kind) {
        NetEaseEntityKind.PLAYLIST -> playlistPage(id, offset)
        NetEaseEntityKind.ALBUM -> PlaylistPage(if (offset == 0) entityDetail(kind, id).songs else emptyList(), null)
        NetEaseEntityKind.ARTIST -> {
            val result = api.request(
                "artist/songs",
                mapOf("id" to id.toString(), "limit" to "10", "offset" to offset.toString(), "order" to "hot"), true,
            )
            parseArtistSongsPage(result, offset)
        }
    }

    fun setSubscribed(kind: NetEaseEntityKind, id: Long, subscribed: Boolean) {
        val t = if (subscribed) "1" else "2"
        when (kind) {
            NetEaseEntityKind.PLAYLIST, NetEaseEntityKind.ALBUM -> api.request(
                if (kind == NetEaseEntityKind.PLAYLIST) "playlist/subscribe" else "album/sub",
                mapOf("id" to id.toString(), "t" to t),
                authenticated = true,
            )
            NetEaseEntityKind.ARTIST -> api.request(
                "artist/sub",
                mapOf("id" to id.toString(), "t" to t),
                authenticated = true,
            )
        }
    }

    fun artistAlbumsPage(id: Long, offset: Int = 0, limit: Int = 12): AlbumPage {
        require(offset >= 0 && limit > 0)
        val result = api.request(
            "artist/album",
            mapOf("id" to id.toString(), "limit" to limit.toString(), "offset" to offset.toString()), true,
        )
        return parseArtistAlbumsPage(result, offset, limit)
    }

    fun playlistPage(playlistId: Long, offset: Int, limit: Int = 100): PlaylistPage {
        require(offset >= 0 && limit in 1..100)
        val result = api.request(
            "playlist/track/all",
            mapOf(
                "id" to playlistId.toString(),
                "limit" to limit.toString(),
                "offset" to offset.toString(),
            ),
            authenticated = true,
        )
        return PlaylistPage(
            songs = parseSongs(result.optJSONArray("songs")),
            nextOffset = result.optInt("nextOffset").takeIf { result.optBoolean("more") && it > offset },
        )
    }

    fun heartbeat(songId: Long, playlistId: Long): List<NetEaseSong> {
        require(songId > 0L && playlistId > 0L)
        val result = api.request(
            "playmode/intelligence/list",
            mapOf(
                "id" to songId.toString(),
                "pid" to playlistId.toString(),
                "count" to "10",
                "sid" to songId.toString(),
            ),
            authenticated = true,
        )
        val data = result.optJSONArray("data") ?: return emptyList()
        val songs = mutableListOf<NetEaseSong>()
        for (i in 0 until data.length()) {
            val info = data.optJSONObject(i)?.optJSONObject("songInfo") ?: continue
            parseSong(info)?.let(songs::add)
        }
        return songs
    }

    internal suspend fun loadHomeBlocks(ownerKey: String, refresh: Boolean = false): DiscoveryPage {
        val version = sessionVersion
        val cacheKey = "$version:$ownerKey"
        val now = SystemClock.elapsedRealtime()
        if (!refresh) {
            homeBlocksCache[cacheKey]?.takeIf { it.expiresAt > now }?.let { return it.page }
        }
        val deferred = homeBlocksMutex.withLock {
            val checkedAt = SystemClock.elapsedRealtime()
            if (!refresh) {
                homeBlocksCache[cacheKey]?.takeIf { it.expiresAt > checkedAt }?.let { return@withLock null }
            }
            homeBlocksInFlight[cacheKey] ?: discoveryScope.async {
                try {
                    val response = api.request(
                        "homepage/block/page",
                        mapOf("cursor" to "-1", "refresh" to "false", "refreshType" to "1"),
                        authenticated = hasSession,
                    )
                    if (sessionVersion != version) throw CancellationException("Account changed")
                    val page = parseHomepageBlocks(response)
                    if (sessionVersion != version) throw CancellationException("Account changed")
                    homeBlocksCache[cacheKey] = CachedHomeBlocks(
                        page,
                        SystemClock.elapsedRealtime() + HOME_BLOCKS_TTL_MS,
                    )
                    page
                } finally {
                    homeBlocksInFlight.remove(cacheKey)
                }
            }.also { homeBlocksInFlight[cacheKey] = it }
        }
        return deferred?.await() ?: homeBlocksCache[cacheKey]?.page ?: DiscoveryPage()
    }

    internal fun recentAlbumTiles(limit: Int = 10): List<ExploreTile> {
        if (limit <= 0) return emptyList()
        val response = api.request(
            "record/recent/album",
            mapOf("limit" to "50"),
            authenticated = true,
        )
        return parseRecentAlbumTiles(response, limit)
    }

    internal fun discoveryBanners(limit: Int = 7): List<ExploreTile> {
        if (limit <= 0) return emptyList()
        val response = api.request("link/page/discovery/resource/show", emptyMap(), authenticated = hasSession)
        return parseDiscoveryBanners(response, limit)
    }

    internal fun discoveryNewSongs(limit: Int = 12): List<NetEaseSong> {
        if (limit <= 0) return emptyList()
        val response = api.request(
            "personalized/newsong",
            mapOf("limit" to limit.toString()),
            authenticated = false,
        )
        return parseDiscoveryNewSongs(response, limit)
    }

    internal fun discoveryPlaylists(limit: Int = 12): List<ExploreTile> {
        if (limit <= 0) return emptyList()
        val response = api.request(
            "personalized/playlist",
            mapOf("limit" to limit.toString(), "offset" to "0"),
            authenticated = false,
        )
        return parseDiscoveryPlaylists(response, limit)
    }

    internal fun discoveryNewAlbums(limit: Int = 12): List<ExploreTile> {
        if (limit <= 0) return emptyList()
        val newest = runCatching {
            parseDiscoveryNewAlbums(
                api.request("album/newest", emptyMap(), authenticated = false),
                limit,
            )
        }.getOrNull().orEmpty()
        if (newest.isNotEmpty()) return newest
        val response = api.request(
            "album/new",
            mapOf("area" to "ALL", "limit" to limit.toString(), "offset" to "0"),
            authenticated = false,
        )
        return parseDiscoveryNewAlbums(response, limit)
    }

    internal fun songDetails(ids: List<Long>): List<NetEaseSong> {
        val unique = ids.filter { it > 0L }.distinct().take(100)
        if (unique.isEmpty()) return emptyList()
        val response = api.request(
            "song/detail",
            mapOf("ids" to unique.joinToString(",")),
            authenticated = hasSession,
        )
        val byId = parseSongs(response.optJSONArray("songs")).associateBy { it.id }
        return unique.mapNotNull { byId[it] }
    }

    internal fun discoveryCharts(limit: Int = 8): List<ExploreTile> {
        if (limit <= 0) return emptyList()
        val v2 = runCatching {
            parseDiscoveryCharts(
                api.request("toplist/detail/v2", emptyMap(), authenticated = false),
                limit,
            )
        }.getOrNull().orEmpty()
        if (v2.isNotEmpty()) return v2
        return parseDiscoveryCharts(
            api.request("toplist/detail", emptyMap(), authenticated = false),
            limit,
        )
    }

    fun loadLyrics(
        songId: Long,
        title: String,
        artist: String,
        album: String,
        durationMs: Long = 0L,
    ): NetEaseLyricsResult? {
        val result = api.request(
            "lyric/new",
            mapOf("id" to songId.toString()),
            authenticated = true,
        )
        val lrc = result.optJSONObject("lrc")?.optString("lyric").orEmpty()
        val yrc = result.optJSONObject("yrc")?.optString("lyric")
            ?: result.optJSONObject("klyric")?.optString("lyric")
        val translation = result.optJSONObject("tlyric")?.optString("lyric")
            ?: result.optJSONObject("ytlrc")?.optString("lyric")
        val romanization = result.optJSONObject("romalrc")?.optString("lyric")
            ?: result.optJSONObject("yromalrc")?.optString("lyric")
        val pureMusic = result.optBoolean("pureMusic", false)

        if (pureMusic) {
            val pureDocument = LyricsDocument(
                lines = listOf(
                    LyricLine(
                        agent = "main",
                        startTimeMs = 0L,
                        endTimeMs = durationMs.coerceAtLeast(1_000L),
                        text = "纯音乐，请欣赏",
                        words = emptyList(),
                        translation = null,
                    ),
                ),
                format = LyricsFormat.LRC,
                source = LyricsSource.SIDECAR,
            )
            val candidate = NetEaseLyricCandidate(
                id = "netease_pure",
                label = "网易云音乐",
                sourceName = "网易云音乐",
                wordTimed = false,
                preview = "纯音乐，请欣赏",
                document = pureDocument,
            )
            return NetEaseLyricsResult(listOf(candidate), "netease_pure")
        }

        val usableLrc = lrc.takeUnless(::isPlaceholderLyric)
        val usableYrc = yrc?.takeUnless(::isPlaceholderLyric)
        val amll = fetchAmllTtml(songId)?.let {
            LyricsParser.parse(
                raw = it,
                source = LyricsSource.SIDECAR,
                preferredFormat = LyricsFormat.TTML,
                durationMs = durationMs,
            )
        }
        val yrcDocument = usableYrc?.let { parseNetEaseYrcAsDocument(it, durationMs) }
            ?.let { attachNetEaseLyricsAuxiliary(it, translation, romanization, durationMs) }
        val lrcDocument = usableLrc?.let { parseNetEaseLrcAsDocument(it, durationMs) }
            ?.let { attachNetEaseLyricsAuxiliary(it, translation, romanization, durationMs) }

        val candidates = mutableListOf<NetEaseLyricCandidate>()
        fun addCandidate(id: String, label: String, source: String, document: LyricsDocument?) {
            if (document == null) return
            val preview = document.lines.firstOrNull { it.displayText.isNotBlank() }?.displayText.orEmpty()
            if (preview.isBlank()) return
            if (candidates.any { it.id == id }) return
            candidates.add(
                NetEaseLyricCandidate(
                    id = id,
                    label = label,
                    sourceName = source,
                    wordTimed = document.lines.any { it.hasWordTiming },
                    preview = preview,
                    document = document,
                ),
            )
        }
        fun finish(defaultId: String): NetEaseLyricsResult? =
            if (candidates.isEmpty()) null else NetEaseLyricsResult(candidates.toList(), defaultId)

        // 1. AMLL, 2. NetEase YRC. Both are word-timed and exact enough to stop here.
        addCandidate("amll", "AMLL TTML", "AMLL", amll)
        addCandidate("netease_yrc", "网易云音乐 · 逐字", "网易云音乐", yrcDocument)
        addCandidate("netease_lrc", "网易云音乐", "网易云音乐", lrcDocument)
        if (amll != null) return finish("amll")
        if (yrcDocument != null) return finish("netease_yrc")

        // 3. QQ QRC; when only LRC is available keep it for the line-timed fallback below.
        var qqLrcDocument: LyricsDocument? = null
        var qqLrcId: String? = null
        if (title.isNotBlank() && artist.isNotBlank()) {
            val qq = runCatching {
                QQMusicLyricsClient.fetchBestLyrics(title, artist, album, durationMs)
            }.getOrNull()
            val qqQrc = qq?.first?.takeIf { document -> document.lines.any { it.hasWordTiming } }
            qqLrcDocument = qq?.first?.takeIf { document -> document.lines.none { it.hasWordTiming } }
                ?: qq?.second
            if (qqQrc != null) {
                addCandidate("qq_qrc", "QQ音乐 · 逐字", "QQ音乐", qqQrc)
                return finish("qq_qrc")
            }
            if (qqLrcDocument != null) {
                addCandidate("qq_lrc", "QQ音乐", "QQ音乐", qqLrcDocument)
                qqLrcId = "qq_lrc"
            }
        }

        // 4. Kuwo LRCX (word-timed when available).
        var kuwoLrcId: String? = null
        if (title.isNotBlank() && artist.isNotBlank()) {
            val kuwo = runCatching {
                KuwoLyricsClient.fetchBestLyrics(title, artist, album, durationMs)
            }.getOrNull()
            if (kuwo != null) {
                val wordTimed = kuwo.lines.any { it.hasWordTiming }
                val id = if (wordTimed) "kuwo_word" else "kuwo_lrc"
                addCandidate(
                    id,
                    if (wordTimed) "酷我音乐 · 逐字" else "酷我音乐",
                    "酷我音乐",
                    kuwo,
                )
                if (wordTimed) return finish(id)
                kuwoLrcId = id
            }
        }

        // 5. Kugou KRC (word-timed when available).
        var kugouLrcId: String? = null
        if (title.isNotBlank() && artist.isNotBlank()) {
            val kugou = runCatching {
                KugouLyricsClient.fetchBestLyrics(title, artist, album, durationMs)
            }.getOrNull()
            if (kugou != null) {
                val wordTimed = kugou.lines.any { it.hasWordTiming }
                val id = if (wordTimed) "kugou_word" else "kugou_lrc"
                addCandidate(
                    id,
                    if (wordTimed) "酷狗音乐 · 逐字" else "酷狗音乐",
                    "酷狗音乐",
                    kugou,
                )
                if (wordTimed) return finish(id)
                kugouLrcId = id
            }
        }

        // 6. NetEase LRC is exact and beats every search-matched line-timed source.
        if (lrcDocument != null) return finish("netease_lrc")

        // 7. LRCLIB synced lyrics.
        if (title.isNotBlank() && artist.isNotBlank()) {
            val lrcLib = runCatching {
                LrcLibLyricsClient.fetchBestLyrics(title, artist, album, durationMs)
            }.getOrNull()
            if (lrcLib != null) {
                addCandidate("lrclib", "LRCLIB", "LRCLIB", lrcLib)
                return finish("lrclib")
            }
        }

        // 8. Embedded URL metadata: usually a line-timed LRC. Keep a plain-text tag for the very end.
        val embedded = runCatching {
            EmbeddedLyricsClient.load(playbackUrl(songId), durationMs)
        }.getOrNull()
        if (embedded?.synced != null) {
            addCandidate("embedded_lrc", "歌曲内嵌歌词", "歌曲链接", embedded.synced)
            return finish("embedded_lrc")
        }

        // 9. QQ LRC, then the other search-matched line-timed fallbacks.
        if (qqLrcDocument != null && qqLrcId != null) return finish(qqLrcId)
        if (kuwoLrcId != null) return finish(kuwoLrcId)
        if (kugouLrcId != null) return finish(kugouLrcId)

        // 10. Embedded plain text, the last resort.
        if (embedded?.plain != null) {
            addCandidate("embedded_text", "歌曲内嵌歌词（无时间轴）", "歌曲链接", embedded.plain)
            return finish("embedded_text")
        }
        return null
    }
    private fun fetchAmllTtml(songId: Long): String? {
        val urls = listOf(
            "https://amlldb.bikonoo.com/ncm-lyrics/$songId.ttml",
            "https://raw.githubusercontent.com/amll-dev/amll-ttml-db/main/ncm-lyrics/$songId.ttml",
        )
        for (url in urls) {
            val text = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                amllHttp.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.body?.bytes() ?: return@use null
                    if (bytes.size > 1_048_576) null else bytes.toString(Charsets.UTF_8)
                }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                val valid = runCatching {
                    val parsed = LyricsParser.parse(
                        raw = text,
                        source = LyricsSource.SIDECAR,
                        preferredFormat = LyricsFormat.TTML,
                        durationMs = 0L,
                    )
                    parsed != null && parsed.lines.any { it.endTimeMs > it.startTimeMs }
                }.getOrDefault(false)
                if (valid) return text
            }
        }
        return null
    }

    companion object {
        private const val HOME_BLOCKS_TTL_MS = 10 * 60 * 1000L
    }

    private fun isPlaceholderLyric(text: String): Boolean {
        val contentLines = text.lineSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("{") }
            .map { line -> line.replace(Regex("""^(\[[^\]]*])+"""), "").trim() }
            .filter(String::isNotEmpty)
            .toList()
        return contentLines.isEmpty() ||
            (contentLines.size == 1 && contentLines.single().contains("暂无歌词"))
    }

    internal val preferredQuality: NetEaseQuality
        get() = NetEaseQuality.from(prefs.getString("playback_level", null)) ?: NetEaseQuality.EXHIGH

    private val urlCache = android.util.LruCache<Pair<Long, NetEaseQuality>, CloudStream>(64)
    private val _streams = MutableStateFlow<Map<Long, NetEaseQuality?>>(emptyMap())
    internal val streams = _streams.asStateFlow()
    @Volatile private var sessionVersion = 0L

    internal fun chooseQuality(quality: NetEaseQuality) {
        prefs.edit().putString("playback_level", quality.level).apply()
    }

    // Only invoked on a Media3 loader or Dispatchers.IO. Do not publish preflight results.
    internal fun resolveStream(songId: Long, quality: NetEaseQuality): CloudStream {
        val version = sessionVersion
        val key = songId to quality
        val now = SystemClock.elapsedRealtime()
        urlCache.get(key)?.takeIf { it.expiresAt > now }?.let { return it }
        val data = api.request("song/url/v1", mapOf("id" to songId.toString(), "level" to quality.level), true)
            .optJSONArray("data")?.optJSONObject(0) ?: throw TrackUnavailable()
        val url = data.optString("url").replaceFirst("http://", "https://")
        if (!url.startsWith("https://") || data.optLong("id", songId) != songId) throw TrackUnavailable()
        val br = data.optInt("br")
        val stream = CloudStream(
            url, reportedQuality(data.optString("level"), br, data.optString("type")), br,
            now + (data.optLong("expi", 480L) - 30L).coerceIn(0L, 480L) * 1000L,
            !data.isNull("freeTrialInfo"),
        )
        synchronized(this) {
            if (sessionVersion != version) throw IOException("Account changed")
            urlCache.put(key, stream)
        }
        return stream
    }

    internal fun playbackUrl(id: Long): String {
        val requested = preferredQuality
        val stream = try {
            resolveStream(id, requested)
        } catch (unavailable: TrackUnavailable) {
            if (requested == NetEaseQuality.STANDARD) throw unavailable
            resolveStream(id, NetEaseQuality.STANDARD)
        }
        if (requested == preferredQuality) {
            _streams.update { values -> (values - id).entries.toList().takeLast(63).associate { it.toPair() } + (id to stream.quality) }
        }
        return stream.url
    }

    /** Pre-resolve a stream URL into the same cache used by [playbackUrl]. */
    internal fun prefetchStream(id: Long) {
        if (id <= 0L) return
        val requested = preferredQuality
        try {
            resolveStream(id, requested)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (requested != NetEaseQuality.STANDARD) {
                try {
                    resolveStream(id, NetEaseQuality.STANDARD)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        }
    }

    internal fun scrobbleStats(songId: Long): Pair<Int, String> {
        val chosen = streams.value[songId] ?: preferredQuality
        val cached = urlCache.get(songId to chosen)
            ?: urlCache.get(songId to preferredQuality)
            ?: urlCache.get(songId to NetEaseQuality.STANDARD)
        val bitrate = ((cached?.bitrate ?: 320_000).coerceAtLeast(128_000) / 1000)
        return bitrate to (cached?.quality ?: chosen).level
    }

    internal fun scrobbleStart(
        songId: Long,
        totalSec: Int,
        bitrateKbps: Int,
        level: String,
        atMs: Long,
        expectedEpoch: Long,
    ): Boolean {
        if (songId <= 0L || !hasSession || sessionVersion != expectedEpoch) return false
        return runCatching {
            api.request(
                "scrobble/v1/start",
                mapOf(
                    "id" to songId.toString(),
                    "total" to totalSec.coerceAtLeast(0).toString(),
                    "sourceid" to songId.toString(),
                    "source" to "track",
                    "bitrate" to bitrateKbps.coerceAtLeast(128).toString(),
                    "level" to level.ifBlank { "exhigh" },
                    "at" to atMs.toString(),
                ),
                true,
            )
            true
        }.getOrDefault(false)
    }

    internal fun scrobbleEnd(
        songId: Long,
        playedSec: Int,
        totalSec: Int,
        bitrateKbps: Int,
        level: String,
        endReason: String,
        atMs: Long,
        expectedEpoch: Long,
    ): Boolean {
        if (songId <= 0L || !hasSession || sessionVersion != expectedEpoch) return false
        return runCatching {
            api.request(
                "scrobble/v1/end",
                mapOf(
                    "id" to songId.toString(),
                    "time" to playedSec.coerceAtLeast(0).toString(),
                    "total" to totalSec.coerceAtLeast(0).toString(),
                    "sourceid" to songId.toString(),
                    "source" to "track",
                    "bitrate" to bitrateKbps.coerceAtLeast(128).toString(),
                    "level" to level.ifBlank { "exhigh" },
                    "end" to endReason.ifBlank { "interrupt" },
                    "at" to atMs.toString(),
                ),
                true,
            )
            true
        }.getOrDefault(false)
    }

    internal fun playRanking(
        userId: Long,
        period: NetEasePlayRankPeriod,
    ): List<NetEasePlayRankEntry> {
        val response = api.request(
            "user/record",
            mapOf(
                "uid" to userId.toString(),
                "type" to period.wireType.toString(),
            ),
            true,
        )
        return NetEaseListeningStatsParser.playRanking(response, period)
    }

    internal fun listeningAccountSummary(userId: Long): NetEaseAccountListeningSummary =
        NetEaseListeningStatsParser.accountListeningSummary(
            api.request("account/detail", mapOf("uid" to userId.toString()), true),
        )

    internal fun qualities(id: Long): List<NetEaseQuality> {
        val response = api.request("song/music/detail", mapOf("id" to id.toString()), true)
        val data = response.optJSONObject("data") ?: response.optJSONArray("data")?.optJSONObject(0) ?: response
        val keys = mapOf("standard" to "l", "higher" to "m", "exhigh" to "h", "lossless" to "sq",
            "hires" to "hr", "jyeffect" to "je", "sky" to "sk", "dolby" to "db", "jymaster" to "jm")
        val rows = data.optJSONArray("qualities") ?: response.optJSONArray("qualities")
        val levels = (0 until (rows?.length() ?: 0)).mapNotNull { index ->
            rows?.optJSONObject(index)?.let { it.optString("level", it.optString("quality")) }
        }
        return NetEaseQuality.entries.filter { quality ->
            data.optJSONObject(keys.getValue(quality.level)) != null || data.optJSONObject(quality.level) != null || quality.level in levels
        }
    }

    internal fun downloadQualities(id: Long): List<NetEaseDownloadQuality> {
        val response = api.request("song/music/detail", mapOf("id" to id.toString()), true)
        val data = response.optJSONObject("data") ?: response.optJSONArray("data")?.optJSONObject(0) ?: response
        val keys = mapOf(
            "standard" to "l", "higher" to "m", "exhigh" to "h", "lossless" to "sq",
            "hires" to "hr", "jyeffect" to "je", "sky" to "sk", "dolby" to "db", "jymaster" to "jm",
        )
        val rows = data.optJSONArray("qualities") ?: response.optJSONArray("qualities")
        val rowByLevel = buildMap {
            for (index in 0 until (rows?.length() ?: 0)) {
                rows?.optJSONObject(index)?.let { row ->
                    val level = row.optString("level", row.optString("quality"))
                    if (level.isNotBlank()) put(level, row)
                }
            }
        }
        val available = NetEaseQuality.entries.filter { quality ->
            data.optJSONObject(keys.getValue(quality.level)) != null ||
                data.optJSONObject(quality.level) != null ||
                rowByLevel[quality.level] != null ||
                quality.level in rowByLevel.keys
        }
        return available.map { quality ->
            val row = data.optJSONObject(keys.getValue(quality.level))
                ?: data.optJSONObject(quality.level)
                ?: rowByLevel[quality.level]
            var size = row?.longValue("size") ?: row?.longValue("filesize")
            var bitrate = row?.intValue("br") ?: row?.intValue("bitrate")
            if (size == null || size <= 0L) {
                val resolved = runCatching {
                    downloadEndpointData(id, quality.level)
                }.getOrNull()
                size = resolved?.longValue("size") ?: resolved?.longValue("filesize")
                bitrate = bitrate ?: resolved?.intValue("br") ?: resolved?.intValue("bitrate")
            }
            NetEaseDownloadQuality(
                quality = quality,
                sizeBytes = size?.takeIf { it > 0L },
                bitrate = bitrate?.takeIf { it > 0 },
            )
        }
    }

    internal fun resolveDownloadStream(songId: Long, quality: NetEaseQuality): CloudStream {
        val stream = runCatching {
            val data = downloadEndpointData(songId, quality.level)
            val url = data.optString("url").replaceFirst("http://", "https://")
            if (!url.startsWith("https://") || data.optLong("id", songId) != songId) {
                throw TrackUnavailable()
            }
            val bitrate = data.optInt("br")
            CloudStream(
                url = url,
                quality = reportedQuality(data.optString("level"), bitrate, data.optString("type"))
                    ?: quality,
                bitrate = bitrate,
                expiresAt = SystemClock.elapsedRealtime() +
                    (data.optLong("expi", 480L) - 30L).coerceIn(0L, 480L) * 1000L,
                trial = !data.isNull("freeTrialInfo"),
                type = data.optString("type").takeIf { it.isNotBlank() },
                sizeBytes = data.longValue("size"),
            )
        }.getOrElse { failure ->
            if (failure is TrackUnavailable) resolveStream(songId, quality) else throw failure
        }
        return stream
    }

    internal fun downloadLyrics(
        songId: Long,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): NetEaseDownloadLyrics {
        val result = api.request("lyric/new", mapOf("id" to songId.toString()), true)
        val lrc = result.optJSONObject("lrc")?.optString("lyric")?.takeIf(String::isNotBlank)
        val yrc = result.optJSONObject("yrc")?.optString("lyric")?.takeIf(String::isNotBlank)
        val amllTtml = runCatching { fetchAmllTtml(songId) }.getOrNull()
            ?.takeIf(String::isNotBlank)
        val wordTimed = buildBestWordTimedLyrics(
            songId = songId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            yrc = yrc,
            amllTtml = amllTtml,
            translation = result.optJSONObject("tlyric")?.optString("lyric")
                ?.takeIf(String::isNotBlank),
            romanization = result.optJSONObject("romalrc")?.optString("lyric")
                ?.takeIf(String::isNotBlank),
        )
        return NetEaseDownloadLyrics(
            lrc = lrc,
            yrc = yrc,
            translation = result.optJSONObject("tlyric")?.optString("lyric")?.takeIf(String::isNotBlank),
            romanization = result.optJSONObject("romalrc")?.optString("lyric")?.takeIf(String::isNotBlank),
            amllTtml = amllTtml,
            wordTimedLrc = wordTimed,
        )
    }

    private fun buildBestWordTimedLyrics(
        songId: Long,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        yrc: String?,
        amllTtml: String?,
        translation: String?,
        romanization: String?,
    ): String? {
        // Word-level sources always win over a plain line-timed LRC.
        val amllDocument = amllTtml?.let {
            runCatching {
                LyricsParser.parse(
                    raw = it,
                    source = LyricsSource.SIDECAR,
                    preferredFormat = LyricsFormat.TTML,
                    durationMs = durationMs,
                )
            }.getOrNull()
        }
        if (amllDocument?.lines?.any { it.hasWordTiming } == true) {
            serializeEnhancedLrc(amllDocument)?.let { return it }
        }
        val yrcDocument = yrc?.let { runCatching { parseNetEaseYrcAsDocument(it, durationMs) }.getOrNull() }
            ?.let { attachNetEaseLyricsAuxiliary(it, translation, romanization, durationMs) }
        if (yrcDocument?.lines?.any { it.hasWordTiming } == true) {
            serializeEnhancedLrc(yrcDocument)?.let { return it }
        }
        val result = runCatching {
            loadLyrics(songId, title, artist, album, durationMs)
        }.getOrNull() ?: return null
        val candidate = result.candidates.firstOrNull { it.wordTimed }
            ?: result.candidates.firstOrNull { it.id == result.defaultCandidateId }
            ?: return null
        return serializeEnhancedLrc(candidate.document)
    }

    private fun buildWordTimedLyrics(
        lyrics: NetEaseDownloadLyrics?,
        durationMs: Long,
    ): String? {
        lyrics?.wordTimedLrc?.takeIf(String::isNotBlank)?.let { return it }
        lyrics?.amllTtml?.takeIf(String::isNotBlank)?.let { ttml ->
            val document = runCatching {
                LyricsParser.parse(
                    raw = ttml,
                    source = LyricsSource.SIDECAR,
                    preferredFormat = LyricsFormat.TTML,
                    durationMs = durationMs,
                )
            }.getOrNull()
            serializeEnhancedLrc(document)?.let { return it }
        }
        lyrics?.yrc?.takeIf(String::isNotBlank)?.let { yrc ->
            val document = runCatching {
                parseNetEaseYrcAsDocument(yrc, durationMs)
            }.getOrNull()
            serializeEnhancedLrc(document)?.let { return it }
        }
        return null
    }

    private fun serializeEnhancedLrc(document: LyricsDocument?): String? {
        val lines = document?.lines.orEmpty()
        val output = StringBuilder()
        for (line in lines.sortedBy { it.startTimeMs }) {
            if (line.words.isEmpty()) continue
            output.append('[').append(lrcTimestamp(line.startTimeMs)).append(']')
            for (word in line.words) {
                output.append('<').append(lrcTimestamp(word.startTimeMs)).append('>')
                output.append(word.text.replace('\n', ' '))
                if (word.hasTrailingSpace) output.append(' ')
            }
            output.append('\n')
        }
        return output.toString().takeIf(String::isNotBlank)
    }

    private fun lrcTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
    }

    internal fun downloadSongToLocal(
        song: NetEaseSong,
        quality: NetEaseQuality,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ): NetEaseDownloadOutcome {
        val stream = resolveDownloadStream(song.id, quality)
        if (stream.trial) throw IOException("下载接口只返回试听片段")
        if (stream.quality != quality) throw IOException("该歌曲没有所选音质")
        val album = song.albumId.takeIf { it > 0L }?.let { albumId ->
            runCatching { albumMetadata(albumId) }.getOrNull()
        }
        val lyrics = runCatching {
            downloadLyrics(
                songId = song.id,
                title = song.name,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs,
            )
        }.getOrNull()
        val cover = runCatching { loadCover(song.coverUrl ?: album?.coverUrl) }.getOrNull()
        val extension = extensionFor(stream.type, stream.url)
        val temporary = File(
            appContext.cacheDir,
            "netease_download_${song.id}_${System.nanoTime()}.part",
        )
        try {
            downloadToFile(stream.url, temporary, stream.sizeBytes, onProgress)
            writeDownloadMetadata(
                file = temporary,
                song = song,
                album = album,
                lyrics = lyrics,
                cover = cover,
                quality = quality,
            )
            val displayName = uniqueDisplayName(song, extension)
            return publishDownload(temporary, displayName, mimeTypeFor(extension))
        } finally {
            runCatching { if (temporary.exists()) temporary.delete() }
        }
    }

    private fun downloadEndpointData(songId: Long, level: String): JSONObject {
        val response = api.request(
            "song/download/url/v1",
            mapOf("id" to songId.toString(), "level" to level),
            true,
        )
        return response.optJSONArray("data")?.optJSONObject(0)
            ?: response.optJSONObject("data")
            ?: throw TrackUnavailable()
    }

    private fun albumMetadata(albumId: Long): NetEaseEntityDetail? =
        parseEntityDetail(
            NetEaseEntityKind.ALBUM,
            albumId,
            api.request("album", mapOf("id" to albumId.toString()), true),
        )

    private fun downloadToFile(
        url: String,
        target: File,
        expectedSize: Long?,
        onProgress: (Long, Long?) -> Unit,
    ) {
        val response = http.newCall(Request.Builder().url(url).build()).execute()
        response.use {
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty download response")
            val total = expectedSize?.takeIf { it > 0L } ?: body.contentLength().takeIf { it > 0L }
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(downloaded, total)
                    }
                }
            }
            if (target.length() <= 0L) throw IOException("Empty audio file")
        }
    }

    private fun loadCover(url: String?): DownloadCover? {
        if (url.isNullOrBlank()) return null
        val response = http.newCall(Request.Builder().url(url).build()).execute()
        response.use {
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes()?.takeIf { it.isNotEmpty() } ?: return null
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val scale = minOf(1f, 800f / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
            } else bitmap
            return try {
                ByteArrayOutputStream().use { output ->
                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, 92, output)) return null
                    DownloadCover(output.toByteArray(), "image/jpeg")
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
            }
        }
    }

    private fun writeDownloadMetadata(
        file: File,
        song: NetEaseSong,
        album: NetEaseEntityDetail?,
        lyrics: NetEaseDownloadLyrics?,
        cover: DownloadCover?,
        quality: NetEaseQuality,
    ) {
        val albumArtist = album?.artists.orEmpty()
            .map { it.name }
            .filter { it.isNotBlank() }
            .joinToString(" / ")
            .ifBlank { song.artist }
        val year = album?.publishTime?.takeIf { it > 0L }?.let {
            SimpleDateFormat("yyyy", Locale.getDefault()).format(Date(it))
        }
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE).use { descriptor ->
            val existing = TagLib.getMetadata(descriptor.dup().detachFd(), true)
            val properties = HashMap(existing?.propertyMap ?: emptyMap())
            properties["TITLE"] = arrayOf(song.name)
            if (song.artist.isNotBlank()) properties["ARTIST"] = arrayOf(song.artist)
            if (song.album.isNotBlank()) properties["ALBUM"] = arrayOf(song.album)
            if (albumArtist.isNotBlank()) properties["ALBUMARTIST"] = arrayOf(albumArtist)
            year?.takeIf { it.isNotBlank() }?.let { properties["DATE"] = arrayOf(it) }
            val wordTimedLyrics = buildWordTimedLyrics(lyrics, song.durationMs)
            val standardLyrics = wordTimedLyrics ?: lyrics?.lrc ?: lyrics?.yrc
            standardLyrics?.let { properties["LYRICS"] = arrayOf(it) }
            wordTimedLyrics?.let { properties["NETEASE_WORD_LRC"] = arrayOf(it) }
            lyrics?.yrc?.let { properties["NETEASE_YRC"] = arrayOf(it) }
            lyrics?.amllTtml?.let { properties["AMLL_TTML"] = arrayOf(it) }
            lyrics?.translation?.let { properties["NETEASE_TLYRIC"] = arrayOf(it) }
            lyrics?.romanization?.let { properties["NETEASE_ROMALRC"] = arrayOf(it) }
            properties["NETEASE_SONGID"] = arrayOf(song.id.toString())
            properties["NETEASE_QUALITY"] = arrayOf(quality.level)
            if (!TagLib.savePropertyMap(descriptor.dup().detachFd(), properties)) {
                throw IOException("Unable to save audio metadata")
            }
            if (cover != null) {
                val pictures = (existing?.pictures ?: emptyArray()).toMutableList()
                pictures.removeAll {
                    it.pictureType.equals("Front Cover", ignoreCase = true) ||
                        it.description.equals("Front Cover", ignoreCase = true)
                }
                pictures.add(
                    0,
                    Picture(
                        data = cover.bytes,
                        description = "Front Cover",
                        pictureType = "Front Cover",
                        mimeType = cover.mimeType,
                    ),
                )
                if (!TagLib.savePictures(descriptor.dup().detachFd(), pictures.toTypedArray())) {
                    throw IOException("Unable to save cover metadata")
                }
            }
            val verified = TagLib.getMetadata(descriptor.dup().detachFd(), false)
                ?.propertyMap?.get("TITLE")?.firstOrNull()
            if (verified != song.name) throw IOException("Audio metadata verification failed")
        }
    }

    private fun publishDownload(source: File, displayName: String, mimeType: String): NetEaseDownloadOutcome {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/HyperEase/"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: throw IOException("Unable to create download")
            try {
                resolver.openOutputStream(uri, "w")?.use { output ->
                    source.inputStream().use { it.copyTo(output) }
                } ?: throw IOException("Unable to write download")
                val published = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                if (resolver.update(uri, published, null, null) != 1) {
                    throw IOException("Unable to publish download")
                }
            } catch (failure: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw failure
            }
            val path = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "HyperEase/$displayName",
            ).absolutePath
            runCatching {
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(path),
                    arrayOf(mimeType),
                    null,
                )
            }
            return NetEaseDownloadOutcome(uri, displayName)
        }
        val folder = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "HyperEase",
        )
        if (!folder.exists() && !folder.mkdirs()) throw IOException("Unable to create download folder")
        val target = File(folder, displayName)
        source.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(
            appContext,
            arrayOf(target.absolutePath),
            arrayOf(mimeType),
            null,
        )
        return NetEaseDownloadOutcome(Uri.fromFile(target), displayName)
    }

    private fun uniqueDisplayName(song: NetEaseSong, extension: String): String {
        val base = safeFileName(
            listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" - "),
        ).ifBlank { "song_${song.id}" }
        fun exists(name: String): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = appContext.contentResolver
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val selection = "${MediaStore.Downloads.RELATIVE_PATH}=? AND ${MediaStore.Downloads.DISPLAY_NAME}=?"
                val args = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/HyperEase/", name)
                return runCatching {
                    resolver.query(
                        collection,
                        arrayOf(MediaStore.Downloads._ID),
                        selection,
                        args,
                        null,
                    )?.use { it.moveToFirst() } == true
                }.getOrDefault(false)
            }
            return File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "HyperEase/$name",
            ).exists()
        }
        var candidate = "$base.$extension"
        var suffix = 2
        while (exists(candidate)) {
            candidate = "$base ($suffix).$extension"
            suffix++
        }
        return candidate
    }

    private fun safeFileName(value: String): String =
        value.replace(Regex("""[\\/:*?"<>|]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
            .take(100)

    private fun extensionFor(type: String?, url: String): String {
        val known = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "ape")
        val fromType = type?.lowercase(Locale.US)?.let { raw ->
            if (raw == "mp4" || raw == "m4a") "m4a" else raw
        }
        if (!fromType.isNullOrBlank() && fromType in known) return fromType
        val fromUrl = Uri.parse(url).path.orEmpty()
            .substringAfterLast('.', "")
            .lowercase(Locale.US)
        return fromUrl.takeIf { it in known } ?: "mp3"
    }

    private fun mimeTypeFor(extension: String): String = when (extension.lowercase(Locale.US)) {
        "flac" -> "audio/flac"
        "m4a", "mp4" -> "audio/mp4"
        "aac" -> "audio/aac"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "ape" -> "audio/ape"
        else -> "audio/mpeg"
    }

    private fun JSONObject.longValue(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key).takeIf { it > 0L } else null

    private fun JSONObject.intValue(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key).takeIf { it > 0 } else null

    private data class DownloadCover(val bytes: ByteArray, val mimeType: String)

    internal fun likedIds(userId: Long): Set<Long> {
        val ids = api.request("likelist", mapOf("uid" to userId.toString()), true).optJSONArray("ids")
            ?: throw IOException("Missing liked songs")
        return buildSet { for (i in 0 until ids.length()) add(ids.getLong(i)) }
    }

    internal fun setLiked(id: Long, liked: Boolean) {
        api.request("like", mapOf("id" to id.toString(), "like" to liked.toString()), true)
    }

    internal fun addSong(id: Long, playlistId: Long) {
        val result = api.request("playlist/tracks", mapOf("pid" to playlistId.toString(), "op" to "add", "tracks" to id.toString()), true)
        if ((result.optJSONObject("body")?.optInt("code", 200) ?: 200) != 200) throw IOException("Playlist write failed")
    }
}
