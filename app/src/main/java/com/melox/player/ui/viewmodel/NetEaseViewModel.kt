package com.melox.player.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.melox.player.data.netease.CloudApiException
import com.melox.player.data.netease.NetEaseArtworkRegistry
import com.melox.player.data.netease.asTrack
import com.melox.player.data.netease.cloudQueue
import com.melox.player.MeloxApplication
import com.melox.player.R
import com.melox.player.ui.component.showToast
import android.widget.Toast
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseEntityKind
import com.melox.player.data.netease.NetEaseEntityDetail
import com.melox.player.data.netease.NetEaseEntityRef
import com.melox.player.data.netease.NetEaseDownloadQuality
import com.melox.player.data.netease.NetEaseProfile
import com.melox.player.data.netease.NetEaseQuality
import com.melox.player.data.netease.SongDownloadNotifier
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.DiscoveryBlock
import com.melox.player.data.netease.ExploreBody
import com.melox.player.data.netease.ExploreTarget
import com.melox.player.data.netease.ExploreTile
import com.melox.player.data.netease.asHomePlaylist
import com.melox.player.data.netease.covers
import com.melox.player.data.netease.targetKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val NetEaseEntityRef.routeKey: String get() = "${kind.name}:$id"

internal fun parseNetEaseEntityKey(key: String?): NetEaseEntityRef? {
    val raw = key?.takeIf(String::isNotBlank) ?: return null
    val separator = raw.indexOf(':')
    if (separator <= 0) return null
    val kind = NetEaseEntityKind.entries.firstOrNull { it.name == raw.substring(0, separator) } ?: return null
    val id = raw.substring(separator + 1).toLongOrNull()?.takeIf { it > 0L } ?: return null
    return NetEaseEntityRef(kind, id)
}

data class NetEaseHomeRadar(
    val playlistId: Long,
    val name: String,
    val coverUrl: String?,
    val artists: List<String>,
)

data class GuestHome(
    val loading: Boolean = false,
    val songs: List<NetEaseSong> = emptyList(),
    val playlists: List<NetEasePlaylist> = emptyList(),
    val albums: List<NetEasePlaylist> = emptyList(),
    val playlistsLoaded: Boolean = false,
    val playlistsFailed: Boolean = false,
)

data class NetEaseUiState(
    val guestHome: GuestHome = GuestHome(),
    val loading: Boolean = false,
    val restoring: Boolean = true,
    val restoreFailed: Boolean = false,
    val authLoading: Boolean = false,
    val authError: String? = null,
    val libraryRefreshing: Boolean = false,
    val playlistsLoading: Boolean = false,
    val playlistsFailed: Boolean = false,
    val likedResolved: Boolean = false,
    val likedSongsLoading: Boolean = false,
    val likedSongsLoaded: Boolean = false,
    val likedSongsFailed: Boolean = false,
    val albumsLoading: Boolean = false,
    val albumsFailed: Boolean = false,
    val error: String? = null,
    val profile: NetEaseProfile? = null,
    val dailySongs: List<NetEaseSong> = emptyList(),
    val recommendPlaylists: List<NetEasePlaylist> = emptyList(),
    val userPlaylists: List<NetEasePlaylist> = emptyList(),
    val userAlbums: List<NetEasePlaylist> = emptyList(),
    val likedPlaylist: NetEasePlaylist? = null,
    val likedSongs: List<NetEaseSong> = emptyList(),
    val heartbeatSongs: List<NetEaseSong> = emptyList(),
    val likedIds: Set<Long>? = null,
    val checkingLikes: Boolean = false,
    val writingSong: Boolean = false,
    val entityStates: Map<String, NetEaseEntityDetail> = emptyMap(),
    val captchaSending: Boolean = false,
    val captchaCooldown: Int = 0,
    val captchaSentFor: String? = null,
    val qrKey: String? = null,
    val qrUrl: String? = null,
    val qrImage: String? = null,
    val qrMessage: String? = null,
    val qrChecking: Boolean = false,
    val sessionEpoch: Long = 0L,
    val homeRecentAlbums: List<NetEasePlaylist> = emptyList(),
    val homeRadarPlaylists: List<NetEasePlaylist> = emptyList(),
    val homeStyleColumns: List<List<NetEaseSong>> = emptyList(),
    val homePrivateRadar: NetEaseHomeRadar? = null,
    val homeExtrasLoaded: Boolean = false,
) {
    val loggedIn: Boolean get() = profile != null
}

// Public shelves finish independently. Never publish a late response into a new session.
internal suspend fun loadGuestHome(
    state: MutableStateFlow<NetEaseUiState>,
    songs: () -> List<NetEaseSong>,
    playlists: () -> List<NetEasePlaylist>,
    albums: () -> List<NetEasePlaylist>,
) = coroutineScope {
    val initial = state.value
    if (initial.loggedIn || initial.guestHome.loading) return@coroutineScope
    fun publish(change: GuestHome.() -> GuestHome) {
        state.update { current ->
            if (current.loggedIn || current.sessionEpoch != initial.sessionEpoch) current
            else current.copy(restoring = false, guestHome = current.guestHome.change())
        }
    }
    fun <T> shelf(
        fetch: () -> List<T>,
        apply: GuestHome.(List<T>) -> GuestHome,
        onSettled: GuestHome.(Boolean) -> GuestHome = { this },
    ) = launch {
        val items = try {
            withContext(Dispatchers.IO) { fetch() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep this shelf's previous content on refresh failure.
            publish { onSettled(false) }
            return@launch
        }
        publish { apply(items).onSettled(true) }
    }
    publish { copy(loading = true) }
    try {
        listOf(
            shelf(fetch = songs, apply = { copy(songs = it) }),
            shelf(
                fetch = playlists,
                apply = { copy(playlists = if (it.isNotEmpty()) it else this.playlists) },
                onSettled = { ok -> copy(playlistsLoaded = ok || playlistsLoaded, playlistsFailed = !ok) },
            ),
            shelf(fetch = albums, apply = { copy(albums = it) }),
        ).joinAll()
    } finally {
        publish { copy(loading = false) }
    }
}

private suspend fun <T> runIo(block: suspend () -> T): Result<T> =
    try {
        Result.success(withContext(Dispatchers.IO) { block() })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }

private data class NetEaseContent(
    val profile: NetEaseProfile,
    val dailySongs: List<NetEaseSong>,
    val recommendPlaylists: List<NetEasePlaylist>,
    val userPlaylists: List<NetEasePlaylist>,
    val userAlbums: List<NetEasePlaylist>,
    val likedPlaylist: NetEasePlaylist?,
    val likedSongs: List<NetEaseSong>,
)

class NetEaseViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as MeloxApplication).netEase
    private val _state = MutableStateFlow(NetEaseUiState())
    val state = _state.asStateFlow()
    private var qrJob: Job? = null
    private var cooldownJob: Job? = null
    private var homeExtrasJob: Job? = null
    private var homeJob: Job? = null
    private var libraryJob: Job? = null
    private var restoreJob: Job? = null
    private val entityJobs = mutableMapOf<String, Job>()
    private val downloadJobs = mutableMapOf<Long, Job>()
    private val batchDownloadJobs = mutableMapOf<Long, Job>()
    private val downloadNotifier by lazy { SongDownloadNotifier(getApplication()) }

    init {
        restoreSession()
    }

    fun sendCaptcha(phone: String) {
        val cleaned = phone.trim()
        if (cleaned.isBlank()) {
            _state.update { it.copy(authError = "请先输入手机号") }
            return
        }
        if (_state.value.captchaSending) return
        if (_state.value.captchaCooldown > 0 && _state.value.captchaSentFor == cleaned) return
        viewModelScope.launch {
            _state.update { it.copy(captchaSending = true, authError = null) }
            val result = runCatching { withContext(Dispatchers.IO) { repository.sendCaptcha(cleaned) } }
            result.fold(
                onSuccess = {
                    _state.update {
                        it.copy(
                            captchaSending = false,
                            captchaSentFor = cleaned,
                            captchaCooldown = 60,
                        )
                    }
                    cooldownJob?.cancel()
                    cooldownJob = viewModelScope.launch {
                        for (seconds in 59 downTo 0) {
                            delay(1000)
                            _state.update { it.copy(captchaCooldown = seconds) }
                        }
                    }
                },
                onFailure = { throwable ->
                    _state.update { it.copy(captchaSending = false, authError = throwable.message ?: "验证码发送失败") }
                },
            )
        }
    }

    fun loginWithCaptcha(phone: String, captcha: String) {
        val cleanedPhone = phone.trim()
        val cleanedCaptcha = captcha.trim()
        if (cleanedPhone.isBlank() || cleanedCaptcha.isBlank()) {
            _state.update { it.copy(authError = "请输入手机号和验证码") }
            return
        }
        if (_state.value.authLoading) return
        viewModelScope.launch {
            _state.update { it.copy(authLoading = true, authError = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    repository.loginWithCaptcha(cleanedPhone, cleanedCaptcha)
                    repository.status() ?: error("登录成功但未取得账号信息")
                }
            }
            result.fold(
                onSuccess = { profile ->
                    _state.update { it.copy(captchaCooldown = 0, authLoading = false) }
                    onProfileReady(profile)
                },
                onFailure = { throwable ->
                    _state.update { it.copy(authLoading = false, authError = throwable.message ?: "网易云验证码登录失败") }
                },
            )
        }
    }

    fun startQrLogin() {
        qrJob?.cancel()
        qrJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    qrChecking = true,
                    qrKey = null,
                    qrUrl = null,
                    qrImage = null,
                    qrMessage = "正在生成网易云二维码…",
                    authError = null,
                )
            }
            val qrResult = runCatching { withContext(Dispatchers.IO) { repository.createQrCode() } }
            if (!isActive) return@launch
            val qr = qrResult.getOrElse { throwable ->
                _state.update {
                    it.copy(
                        qrChecking = false,
                        qrMessage = null,
                        authError = throwable.message ?: "网易云二维码生成失败",
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    qrChecking = false,
                    qrKey = qr.key,
                    qrUrl = qr.qrUrl,
                    qrImage = qr.qrImage,
                    qrMessage = "请使用网易云音乐扫码登录",
                )
            }
            while (isActive) {
                delay(2000)
                val status = try {
                    withContext(Dispatchers.IO) { repository.checkQrCode(qr.key) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                } ?: continue
                // A cancelled or replaced code must never update this page or write a session.
                if (!isActive || _state.value.qrKey != qr.key) break
                _state.update { it.copy(qrMessage = status.message) }
                when (status.code) {
                    800 -> {
                        _state.update { it.copy(qrChecking = false, qrImage = null, qrMessage = "二维码已过期，点击刷新") }
                        break
                    }
                    803 -> {
                        val cookie = status.cookie
                        if (cookie.isNullOrBlank()) {
                            _state.update { it.copy(qrChecking = false, authError = "扫码成功但未取得网易云账号信息") }
                            break
                        }
                        val profile = try {
                            withContext(Dispatchers.IO) {
                                repository.acceptQrSession(cookie)
                                repository.status()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        if (!isActive) break
                        if (profile == null) {
                            _state.update { it.copy(qrChecking = false, authError = "扫码成功但未取得网易云账号信息") }
                            break
                        }
                        _state.update {
                            it.copy(
                                qrChecking = false,
                                qrImage = null,
                                qrMessage = "登录成功",
                            )
                        }
                        onProfileReady(profile)
                        break
                    }
                }
            }
        }
    }

    fun cancelQrLogin() {
        qrJob?.cancel()
        qrJob = null
        _state.update {
            it.copy(qrChecking = false, qrKey = null, qrUrl = null, qrImage = null, qrMessage = null)
        }
    }

    private fun restoreSession() {
        restoreJob?.cancel()
        restoreJob = viewModelScope.launch {
            if (!repository.hasSession) {
                _state.update { it.copy(restoring = false, restoreFailed = false) }
                refreshGuestHome()
                return@launch
            }
            try {
                val profile = withContext(Dispatchers.IO) { repository.status() }
                if (profile == null) {
                    // The service answered successfully without a profile: the stored session is no longer usable.
                    repository.logout()
                    _state.update { it.copy(restoring = false, restoreFailed = false) }
                    refreshGuestHome()
                } else {
                    _state.update { it.copy(restoring = false, restoreFailed = false) }
                    onProfileReady(profile)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: CloudApiException) {
                if (error.status in setOf(301, 400, 401)) {
                    repository.logout()
                    _state.update { it.copy(restoring = false, restoreFailed = false) }
                    refreshGuestHome()
                } else {
                    // Timeouts, rate limits and server faults keep the credential so a retry can succeed.
                    _state.update { it.copy(restoring = false, restoreFailed = true) }
                }
            } catch (_: Exception) {
                _state.update { it.copy(restoring = false, restoreFailed = true) }
            }
        }
    }

    /** Retry account confirmation without discarding the stored credential. */
    fun retryRestore() {
        if (_state.value.restoring) return
        _state.update { it.copy(restoring = true, restoreFailed = false) }
        restoreSession()
    }

    fun login(phone: String, password: String) {
        if (phone.isBlank() || password.isBlank()) {
            _state.update { it.copy(authError = "请输入手机号和密码") }
            return
        }
        if (_state.value.authLoading) return
        viewModelScope.launch {
            _state.update { it.copy(authLoading = true, authError = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    repository.login(phone.trim(), password)
                    repository.status() ?: error("登录成功但未取得账号信息")
                }
            }
            result.fold(
                onSuccess = { profile ->
                    _state.update { it.copy(authLoading = false) }
                    onProfileReady(profile)
                },
                onFailure = { throwable ->
                    _state.update { it.copy(authLoading = false, authError = throwable.message ?: "网易云登录失败") }
                },
            )
        }
    }

    /** Finish an in-app desktop web login once its MUSIC_U cookie is available. */
    fun loginWithWebSession(cookieHeader: String) {
        if (_state.value.authLoading) return
        if (!cookieHeader.split(';').any { part -> part.trim().startsWith("MUSIC_U=") }) {
            _state.update { it.copy(authError = "尚未检测到登录状态，请先在网页中完成登录") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(authLoading = true, authError = null) }
            val result = runIo {
                if (!repository.acceptWebSession(cookieHeader)) {
                    error("网页登录未完成，请确认已登录后重试")
                }
                repository.status() ?: error("网页登录成功但未取得账号信息")
            }
            result.fold(
                onSuccess = { profile ->
                    _state.update { it.copy(authLoading = false) }
                    onProfileReady(profile)
                },
                onFailure = { throwable ->
                    _state.update {
                        it.copy(
                            authLoading = false,
                            authError = throwable.message ?: "网页登录未完成，请确认已登录后重试",
                        )
                    }
                },
            )
        }
    }

    private fun refreshGuestHome() {
        if (_state.value.loggedIn || _state.value.guestHome.loading) return
        homeExtrasJob = viewModelScope.launch {
            loadGuestHome(
                state = _state,
                songs = { repository.discoveryNewSongs(18) },
                playlists = { repository.discoveryPlaylists(12).map(ExploreTile::asHomePlaylist) },
                albums = { repository.discoveryNewAlbums(10).map(ExploreTile::asHomePlaylist) },
            )
        }
    }

    fun refresh() {
        if (_state.value.loading || _state.value.restoring) return
        val current = _state.value
        val profile = current.profile
        if (profile == null) {
            refreshGuestHome()
            return
        }
        _state.update {
            it.copy(
                loading = true,
                libraryRefreshing = true,
                error = null,
                playlistsLoading = true,
                likedSongsLoading = it.likedPlaylist != null,
                albumsLoading = true,
            )
        }
        startHomeLoad(profile, current.sessionEpoch)
        startLibraryLoad(profile, current.sessionEpoch)
    }

    /** Refresh only the account's music library; home recommendations and radar stay untouched. */
    fun refreshLibrary() {
        val current = _state.value
        if (current.restoring || current.libraryRefreshing) return
        val profile = current.profile
        if (profile == null) {
            refreshGuestHome()
            return
        }
        _state.update {
            it.copy(
                libraryRefreshing = true,
                playlistsLoading = true,
                likedSongsLoading = it.likedPlaylist != null,
                albumsLoading = true,
            )
        }
        startLibraryLoad(profile, current.sessionEpoch)
    }

    private fun sessionMatches(profile: NetEaseProfile, epoch: Long): Boolean =
        _state.value.sessionEpoch == epoch && _state.value.profile?.userId == profile.userId && !_state.value.restoring

    private fun onProfileReady(profile: NetEaseProfile) {
        homeExtrasJob?.cancel()
        homeJob?.cancel()
        libraryJob?.cancel()
        restoreJob?.cancel()
        cooldownJob?.cancel()
        cooldownJob = null
        cancelEntityRequests()
        qrJob = null
        val epoch = _state.value.sessionEpoch + 1L
        _state.value = NetEaseUiState(
            restoring = false,
            profile = profile,
            loading = true,
            sessionEpoch = epoch,
            playlistsLoading = true,
            albumsLoading = true,
        )
        startHomeLoad(profile, epoch)
        startLibraryLoad(profile, epoch)
    }

    private fun startHomeLoad(profile: NetEaseProfile, epoch: Long) {
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            val dailyResult = runIo { repository.dailySongs() }
            if (!sessionMatches(profile, epoch)) return@launch
            dailyResult.getOrNull()?.let { daily ->
                _state.update { it.copy(dailySongs = daily) }
            }
            val recommendedResult = runIo { repository.recommendPlaylists() }
            if (!sessionMatches(profile, epoch)) return@launch
            recommendedResult.getOrNull()?.let { recommended ->
                _state.update { it.copy(recommendPlaylists = recommended) }
            }
            if (dailyResult.isFailure && recommendedResult.isFailure) {
                _state.update {
                    it.copy(error = recommendedResult.exceptionOrNull()?.message ?: "加载网易云内容失败")
                }
            }
            _state.update { it.copy(loading = false) }
            loadHomeExtras(
                profile,
                epoch,
                recommendedResult.getOrNull() ?: _state.value.recommendPlaylists,
            )
        }
    }

    private fun startLibraryLoad(profile: NetEaseProfile, epoch: Long) {
        libraryJob?.cancel()
        libraryJob = viewModelScope.launch {
            coroutineScope {
                launch { loadPersonalPlaylists(profile, epoch) }
                launch { loadPersonalAlbums(profile, epoch) }
            }
            if (sessionMatches(profile, epoch)) {
                _state.update { it.copy(libraryRefreshing = false) }
            }
        }
    }

    private suspend fun loadPersonalPlaylists(profile: NetEaseProfile, epoch: Long) {
        val result = runIo { repository.userPlaylists(profile.userId) }
        if (!sessionMatches(profile, epoch)) return
        val playlists = result.getOrNull()
        if (playlists == null) {
            _state.update { it.copy(playlistsLoading = false, playlistsFailed = true) }
            return
        }
        val liked = repository.likedPlaylist(playlists, profile.userId)
        _state.update { current ->
            val sameLiked = current.likedPlaylist?.id == liked?.id
            current.copy(
                userPlaylists = playlists,
                playlistsLoading = false,
                playlistsFailed = false,
                likedPlaylist = liked,
                likedResolved = true,
                likedSongs = if (sameLiked) current.likedSongs else emptyList(),
                likedSongsLoaded = if (sameLiked) current.likedSongsLoaded else false,
                likedSongsFailed = false,
                likedSongsLoading = liked != null,
            )
        }
        if (liked == null) {
            _state.update { it.copy(likedSongsLoading = false, likedSongsLoaded = true) }
            return
        }
        val songsResult = runIo { repository.playlistSongs(liked.id) }
        if (!sessionMatches(profile, epoch) || _state.value.likedPlaylist?.id != liked.id) return
        songsResult.fold(
            onSuccess = { songs ->
                _state.update {
                    it.copy(
                        likedSongs = songs.filter { song -> song.id > 0L }.distinctBy { song -> song.id },
                        likedSongsLoading = false,
                        likedSongsLoaded = true,
                        likedSongsFailed = false,
                    )
                }
            },
            onFailure = {
                _state.update {
                    it.copy(
                        likedSongsLoading = false,
                        likedSongsFailed = true,
                    )
                }
            },
        )
    }

    private suspend fun loadPersonalAlbums(profile: NetEaseProfile, epoch: Long) {
        val result = runIo { repository.userAlbums() }
        if (!sessionMatches(profile, epoch)) return
        result.fold(
            onSuccess = { albums ->
                _state.update {
                    it.copy(
                        userAlbums = albums.filter { album -> album.id > 0L }.distinctBy { album -> album.id },
                        albumsLoading = false,
                        albumsFailed = false,
                    )
                }
            },
            onFailure = {
                _state.update { it.copy(albumsLoading = false, albumsFailed = true) }
            },
        )
    }

    private fun loadHomeExtras(
        profile: NetEaseProfile,
        epoch: Long,
        recommended: List<NetEasePlaylist>,
    ) {
        homeExtrasJob?.cancel()
        homeExtrasJob = viewModelScope.launch {
            val recentJob = launch {
                val recent = runCatching {
                    withContext(Dispatchers.IO) { repository.recentAlbumTiles(10) }
                }.getOrNull() ?: return@launch
                if (_state.value.sessionEpoch != epoch || _state.value.profile?.userId != profile.userId) return@launch
                _state.update { it.copy(homeRecentAlbums = recent.map(ExploreTile::asHomePlaylist)) }
            }
            val blocksJob = launch {
                val page = runCatching {
                    withContext(Dispatchers.IO) { repository.loadHomeBlocks("user:${profile.userId}") }
                }.getOrNull() ?: return@launch
                if (_state.value.sessionEpoch != epoch || _state.value.profile?.userId != profile.userId) return@launch
                val playlists = page.blocks.flatMap { block ->
                    if (block.title?.contains("雷达") == true) block.covers() else block.covers().filter { it.title.contains("雷达") }
                }.distinctBy { it.targetKey() }
                val styles = page.blocks.flatMap { block ->
                    (block.body as? ExploreBody.Songs)?.columns?.map { column -> column.songs }.orEmpty()
                }.filter { it.isNotEmpty() }.take(4)
                _state.update {
                    it.copy(
                        homeRadarPlaylists = playlists.map(ExploreTile::asHomePlaylist),
                        homeStyleColumns = styles,
                    )
                }
            }
            val radarJob = launch {
                val radar = recommended.firstOrNull { it.name == "私人雷达" }
                    ?: recommended.firstOrNull { it.name.contains("雷达") }
                    ?: recommended.firstOrNull()
                if (radar == null || radar.id <= 0L) {
                    if (_state.value.sessionEpoch == epoch && _state.value.profile?.userId == profile.userId) {
                        _state.update { it.copy(homePrivateRadar = null) }
                    }
                    return@launch
                }
                val tracks = runCatching {
                    withContext(Dispatchers.IO) { repository.playlistSongs(radar.id, 20) }
                }.getOrDefault(emptyList())
                val artists = tracks.flatMap { song ->
                    song.artist.split(" / ", "、", ",")
                }.map(String::trim).filter(String::isNotEmpty).distinct()
                val cover = tracks.firstNotNullOfOrNull { song -> song.coverUrl?.takeIf(String::isNotBlank) }
                    ?: radar.coverUrl
                if (_state.value.sessionEpoch == epoch && _state.value.profile?.userId == profile.userId) {
                    _state.update {
                        it.copy(
                            homePrivateRadar = NetEaseHomeRadar(
                                playlistId = radar.id,
                                name = radar.name,
                                coverUrl = cover,
                                artists = artists,
                            ),
                        )
                    }
                }
            }
            listOf(recentJob, blocksJob, radarJob).joinAll()
            if (_state.value.sessionEpoch == epoch && _state.value.profile?.userId == profile.userId) {
                _state.update { it.copy(homeExtrasLoaded = true) }
            }
        }
    }

    fun logout() {
        cancelEntityRequests()
        qrJob?.cancel()
        qrJob = null
        cooldownJob?.cancel()
        cooldownJob = null
        homeExtrasJob?.cancel()
        homeJob?.cancel()
        libraryJob?.cancel()
        restoreJob?.cancel()
        repository.logout()
        _state.value = NetEaseUiState(
            restoring = false,
            restoreFailed = false,
            sessionEpoch = _state.value.sessionEpoch + 1L,
        )
        refreshGuestHome()
    }

    fun refreshHeartbeat() {
        val current = _state.value
        val seed = current.likedSongs.firstOrNull()
        val liked = current.likedPlaylist
        if (seed == null || liked == null) {
            _state.update { it.copy(error = "需要先收藏一些歌曲，再生成心动推荐") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val songs = runCatching {
                withContext(Dispatchers.IO) { repository.heartbeat(seed.id, liked.id) }
            }.getOrNull().orEmpty()
            _state.update { it.copy(loading = false, heartbeatSongs = songs) }
        }
    }

    fun playSong(song: NetEaseSong, source: List<NetEaseSong>, meloxViewModel: MeloxViewModel) {
        _state.update { it.copy(error = null) }
        val queue = cloudQueue(source, song)
        val tracks = queue.songs.map { entry ->
            entry.asTrack().also { NetEaseArtworkRegistry.register(it.contentUri, entry.coverUrl) }
        }
        meloxViewModel.playTracks(tracks, queue.index)
    }

    internal val streams get() = repository.streams

    /** Load a detail page once; route back-stack ownership stays in the Compose nav host. */
    internal fun ensureEntity(kind: NetEaseEntityKind, id: Long) {
        if (id <= 0) return
        val key = NetEaseEntityRef(kind, id).routeKey
        val current = state.value.entityStates[key]
        when {
            current == null -> {
                val placeholder = NetEaseEntityDetail(kind, id, "", "", null, loading = true)
                _state.update { it.copy(entityStates = it.entityStates + (key to placeholder)) }
                requestEntity(placeholder)
            }
            current.failed && !current.loading -> requestEntity(current)
        }
    }

    internal fun retryEntity(detail: NetEaseEntityDetail) {
        if (detail.loading) return
        requestEntity(detail)
    }

    private fun requestEntity(detail: NetEaseEntityDetail) {
        val key = NetEaseEntityRef(detail.kind, detail.id).routeKey
        if (entityJobs[key]?.isActive == true) return
        entityJobs["$key:all-songs"]?.cancel()
        val request = detail.copy(
            loading = true,
            failed = false,
            loadingMore = false,
            moreFailed = false,
            albumsLoadingMore = false,
            albumsMoreFailed = false,
            allSongs = emptyList(),
            allSongsLoaded = false,
            allSongsLoading = false,
        )
        _state.update { it.copy(entityStates = it.entityStates + (key to request)) }
        entityJobs[key] = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { repository.entityDetail(detail.kind, detail.id) }
                    .let { loaded ->
                        loaded.copy(
                            loading = false,
                            failed = false,
                            loadingMore = false,
                            moreFailed = false,
                            albumsLoadingMore = false,
                            albumsMoreFailed = false,
                            allSongs = if (loaded.kind == NetEaseEntityKind.PLAYLIST) loaded.songs else emptyList(),
                            allSongsLoaded = loaded.kind != NetEaseEntityKind.PLAYLIST || loaded.nextOffset == null,
                            allSongsLoading = loaded.kind == NetEaseEntityKind.PLAYLIST && loaded.nextOffset != null,
                        )
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                request.copy(loading = false, failed = true)
            }
            _state.update { current ->
                val latest = current.entityStates[key]
                if (latest == null || latest.kind != detail.kind || latest.id != detail.id) current
                else current.copy(entityStates = current.entityStates + (key to result))
            }
            if (result.kind == NetEaseEntityKind.PLAYLIST && !result.allSongsLoaded && !result.failed) {
                warmPlaylist(result)
            }
        }
    }

    /** Fill the complete playlist snapshot used by in-playlist search and queue actions. */
    private fun warmPlaylist(detail: NetEaseEntityDetail) {
        if (detail.kind != NetEaseEntityKind.PLAYLIST) return
        val key = NetEaseEntityRef(detail.kind, detail.id).routeKey
        val jobKey = "$key:all-songs"
        if (entityJobs[jobKey]?.isActive == true) return
        if (detail.allSongsLoaded) return
        val startOffset = detail.nextOffset ?: return
        _state.update { current ->
            val latest = current.entityStates[key]
            if (latest == null || latest.kind != detail.kind || latest.id != detail.id) current
            else current.copy(entityStates = current.entityStates + (key to latest.copy(allSongsLoading = true)))
        }
        entityJobs[jobKey] = viewModelScope.launch {
            var offset = startOffset
            var snapshot = detail.allSongs.ifEmpty { detail.songs }.toMutableList()
            var complete = false
            var failed = false
            var guard = 0
            while (guard++ < 100) {
                val page = try {
                    withContext(Dispatchers.IO) {
                        repository.entitySongsPage(NetEaseEntityKind.PLAYLIST, detail.id, offset)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (page == null) {
                    failed = true
                    break
                }
                val merged = (snapshot + page.songs).distinctBy { it.id }
                val grew = merged.size > snapshot.size
                snapshot = merged.toMutableList()
                val next = page.nextOffset?.takeIf { it > offset }
                complete = next == null
                val published = snapshot.toList()
                _state.update { current ->
                    val latest = current.entityStates[key]
                    if (latest == null || latest.kind != detail.kind || latest.id != detail.id) {
                        current
                    } else {
                        current.copy(
                            entityStates = current.entityStates + (key to latest.copy(
                                allSongs = published,
                                allSongsLoaded = complete,
                                allSongsLoading = !complete && !failed,
                            )),
                        )
                    }
                }
                if (complete) break
                if (!grew || next == null) {
                    failed = true
                    break
                }
                offset = next
            }
            if (!complete) {
                _state.update { current ->
                    val latest = current.entityStates[key]
                    if (latest == null || latest.kind != detail.kind || latest.id != detail.id) {
                        current
                    } else {
                        current.copy(
                            entityStates = current.entityStates + (key to latest.copy(allSongsLoading = false)),
                        )
                    }
                }
            }
        }
    }

    internal fun loadEntityMore(detail: NetEaseEntityDetail) {
        if (detail.loading || detail.loadingMore) return
        val key = NetEaseEntityRef(detail.kind, detail.id).routeKey
        val offset = detail.nextOffset ?: return
        val jobKey = "$key:songs"
        if (entityJobs[jobKey]?.isActive == true) return
        val request = detail.copy(loadingMore = true, moreFailed = false)
        _state.update { current ->
            if (current.entityStates[key] !== detail) current
            else current.copy(entityStates = current.entityStates + (key to request))
        }
        entityJobs[jobKey] = viewModelScope.launch {
            val page = try {
                withContext(Dispatchers.IO) { repository.entitySongsPage(detail.kind, detail.id, offset) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            _state.update { current ->
                val latest = current.entityStates[key]
                if (latest == null || latest.kind != detail.kind || latest.id != detail.id || !latest.loadingMore) {
                    current
                } else if (page == null) {
                    current.copy(entityStates = current.entityStates + (key to latest.copy(loadingMore = false, moreFailed = true)))
                } else {
                    val songs = (latest.songs + page.songs).distinctBy { it.id }
                    val next = page.nextOffset?.takeIf { it > offset && songs.size > latest.songs.size }
                    current.copy(entityStates = current.entityStates + (key to latest.copy(
                        songs = songs,
                        nextOffset = next,
                        loadingMore = false,
                        moreFailed = false,
                    )))
                }
            }
        }
    }

    internal fun loadMoreAlbums(detail: NetEaseEntityDetail) {
        if (detail.kind != NetEaseEntityKind.ARTIST || detail.loading || detail.albumsLoadingMore) return
        val key = NetEaseEntityRef(detail.kind, detail.id).routeKey
        val offset = detail.relatedAlbumsNextOffset ?: return
        val jobKey = "$key:albums"
        if (entityJobs[jobKey]?.isActive == true) return
        val request = detail.copy(albumsLoadingMore = true, albumsMoreFailed = false)
        _state.update { current ->
            if (current.entityStates[key] !== detail) current
            else current.copy(entityStates = current.entityStates + (key to request))
        }
        entityJobs[jobKey] = viewModelScope.launch {
            val page = try {
                withContext(Dispatchers.IO) { repository.artistAlbumsPage(detail.id, offset) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            _state.update { current ->
                val latest = current.entityStates[key]
                if (latest == null || latest.kind != NetEaseEntityKind.ARTIST || latest.id != detail.id || !latest.albumsLoadingMore) {
                    current
                } else if (page == null) {
                    current.copy(entityStates = current.entityStates + (key to latest.copy(
                        albumsLoadingMore = false,
                        albumsMoreFailed = true,
                    )))
                } else {
                    val albums = (latest.relatedAlbums + page.albums).distinctBy { it.id }
                    val next = page.nextOffset?.takeIf { it > offset && albums.size > latest.relatedAlbums.size }
                    current.copy(entityStates = current.entityStates + (key to latest.copy(
                        relatedAlbums = albums,
                        relatedAlbumsNextOffset = next,
                        albumsLoadingMore = false,
                        albumsMoreFailed = false,
                    )))
                }
            }
        }
    }

    internal fun toggleSubscription(detail: NetEaseEntityDetail) {
        if (detail.subscribing) return
        val creatorId = detail.metadata["creatorId"]?.toLongOrNull()
        if (
            detail.kind == NetEaseEntityKind.PLAYLIST &&
            creatorId != null &&
            creatorId == _state.value.profile?.userId
        ) {
            // A user cannot subscribe to their own playlist.
            return
        }
        val key = NetEaseEntityRef(detail.kind, detail.id).routeKey
        val jobKey = "$key:subscribe"
        if (entityJobs[jobKey]?.isActive == true) return
        val target = !(detail.subscribed ?: false)
        val request = detail.copy(subscribing = true)
        _state.update { current ->
            if (current.entityStates[key] == null) current
            else current.copy(entityStates = current.entityStates + (key to request))
        }
        entityJobs[jobKey] = viewModelScope.launch {
            val ok = try {
                withContext(Dispatchers.IO) { repository.setSubscribed(detail.kind, detail.id, target) }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            _state.update { current ->
                val latest = current.entityStates[key]
                if (latest == null || !latest.subscribing) {
                    current
                } else {
                    val before = latest.subscribed
                    val delta = when {
                        target && before == false -> 1L
                        !target && before == true -> -1L
                        else -> 0L
                    }
                    current.copy(entityStates = current.entityStates + (key to latest.copy(
                        subscribing = false,
                        subscribed = if (ok) target else before,
                        subscribedCount = if (ok) latest.subscribedCount?.let { (it + delta).coerceAtLeast(0L) }
                        else latest.subscribedCount,
                    )))
                }
            }
            if (!ok) showToast(getApplication<Application>(), R.string.ncm_failed, Toast.LENGTH_SHORT)
        }
    }

    private fun cancelEntityRequests() {
        entityJobs.values.forEach { it.cancel() }
        entityJobs.clear()
    }

    internal suspend fun availableQualities(id: Long) = withContext(Dispatchers.IO) { repository.qualities(id) }

    internal suspend fun availableDownloadQualities(id: Long): List<NetEaseDownloadQuality> =
        withContext(Dispatchers.IO) { repository.downloadQualities(id) }

    internal fun downloadEntitySongsToLocal(
        kind: NetEaseEntityKind,
        entityId: Long,
        title: String,
        quality: NetEaseQuality,
    ) {
        if (kind == NetEaseEntityKind.ARTIST) return
        val batchKey = (entityId shl 2) or kind.ordinal.toLong()
        if (batchDownloadJobs[batchKey]?.isActive == true) {
            Toast.makeText(getApplication(), "这个${entityKindName(kind)}正在下载中", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(
            getApplication(),
            "开始下载：$title",
            Toast.LENGTH_SHORT,
        ).show()
        val label = "下载${entityKindName(kind)}：$title"
        batchDownloadJobs[batchKey] = viewModelScope.launch {
            try {
                val songs = withContext(Dispatchers.IO) {
                    repository.allEntitySongs(kind, entityId)
                }
                if (songs.isEmpty()) {
                    downloadNotifier.failBatch(batchKey, label, "没有可下载的歌曲")
                    Toast.makeText(getApplication(), "没有可下载的歌曲", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                downloadNotifier.startBatch(batchKey, label, songs.size)
                var success = 0
                var failed = 0
                songs.forEachIndexed { index, song ->
                    try {
                        withContext(Dispatchers.IO) {
                            repository.downloadSongToLocal(song, quality) { downloaded, total ->
                                downloadNotifier.batchProgress(
                                    batchKey,
                                    label,
                                    index,
                                    songs.size,
                                    song.name,
                                    downloaded,
                                    total,
                                )
                            }
                        }
                        success++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        failed++
                        Log.w("HyperEaseDownload", "Batch download failed for ${song.id}", failure)
                    }
                }
                downloadNotifier.completeBatch(batchKey, label, success, failed)
                Toast.makeText(
                    getApplication(),
                    if (failed > 0) "下载完成：成功 $success 首，失败 $failed 首"
                    else "已下载 $success 首歌曲",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (cancelled: CancellationException) {
                downloadNotifier.failBatch(batchKey, label, "下载已取消")
                throw cancelled
            } catch (failure: Exception) {
                Log.w("HyperEaseDownload", "Batch download failed for $entityId", failure)
                downloadNotifier.failBatch(batchKey, label, failure.message)
                Toast.makeText(
                    getApplication(),
                    failure.message?.takeIf { it.isNotBlank() } ?: "下载失败",
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                batchDownloadJobs.remove(batchKey)
            }
        }
    }

    private fun entityKindName(kind: NetEaseEntityKind): String = when (kind) {
        NetEaseEntityKind.PLAYLIST -> "歌单"
        NetEaseEntityKind.ALBUM -> "专辑"
        NetEaseEntityKind.ARTIST -> "艺人"
    }

    internal fun downloadSongToLocal(song: NetEaseSong, quality: NetEaseQuality) {
        if (downloadJobs[song.id]?.isActive == true) {
            Toast.makeText(getApplication(), "这首歌正在下载中", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(
            getApplication(),
            "开始下载：${song.name}",
            Toast.LENGTH_SHORT,
        ).show()
        downloadNotifier.start(song.id, song.name)
        downloadJobs[song.id] = viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    repository.downloadSongToLocal(song, quality) { downloaded, total ->
                        downloadNotifier.progress(song.id, song.name, downloaded, total)
                    }
                }
                downloadNotifier.complete(song.id, song.name, outcome.displayName)
                Toast.makeText(
                    getApplication(),
                    "已保存到 Download/HyperEase/${outcome.displayName}",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (cancelled: CancellationException) {
                downloadNotifier.cancel(song.id)
                throw cancelled
            } catch (failure: Exception) {
                Log.w("HyperEaseDownload", "Download failed for ${song.id}", failure)
                downloadNotifier.fail(song.id, song.name, failure.message)
                Toast.makeText(
                    getApplication(),
                    failure.message?.takeIf { it.isNotBlank() } ?: "下载失败",
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                downloadJobs.remove(song.id)
            }
        }
    }

    internal fun checkLikes() {
        val uid = state.value.profile?.userId ?: return
        if (state.value.checkingLikes || state.value.writingSong) return
        _state.update { it.copy(checkingLikes = true) }
        viewModelScope.launch {
            val ids = try {
                withContext(Dispatchers.IO) { repository.likedIds(uid) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { null }
            _state.update { if (it.profile?.userId != uid) it else it.copy(checkingLikes = false, likedIds = ids ?: it.likedIds) }
        }
    }

    internal fun toggleLiked(song: NetEaseSong) {
        val ids = state.value.likedIds ?: return
        val like = song.id !in ids
        val likedPlaylistId = state.value.likedPlaylist?.id
        writeSong(if (like) R.string.ncm_liked else R.string.ncm_unliked, {
            repository.setLiked(song.id, like)
        }) { current ->
            val rest = current.likedSongs.filterNot { it.id == song.id }
            val delta = if (like) 1 else -1
            current.copy(
                likedIds = if (like) ids + song.id else ids - song.id,
                likedSongs = if (like) listOf(song) + rest else rest,
                likedPlaylist = current.likedPlaylist?.let { it.copy(trackCount = (it.trackCount + delta).coerceAtLeast(0)) },
                userPlaylists = current.userPlaylists.map {
                    if (it.id == likedPlaylistId) it.copy(trackCount = (it.trackCount + delta).coerceAtLeast(0)) else it
                },
            )
        }
    }

    internal fun addToPlaylist(songId: Long, playlist: NetEasePlaylist) {
        if (playlist.ownerId != state.value.profile?.userId || playlist.specialType != 0) return
        writeSong(R.string.ncm_added, { repository.addSong(songId, playlist.id) }) { current ->
            current.copy(userPlaylists = current.userPlaylists.map {
                if (it.id == playlist.id) it.copy(trackCount = it.trackCount + 1) else it
            })
        }
    }

    private fun writeSong(success: Int, request: () -> Unit, apply: (NetEaseUiState) -> NetEaseUiState) {
        val uid = state.value.profile?.userId ?: return
        if (state.value.writingSong || state.value.checkingLikes) return
        _state.update { it.copy(writingSong = true) }
        viewModelScope.launch {
            val ok = try {
                withContext(Dispatchers.IO) { request() }
                true
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { false }
            if (state.value.profile?.userId != uid) return@launch
            _state.update { (if (ok) apply(it) else it).copy(writingSong = false) }
            showToast(getApplication<Application>(), if (ok) success else R.string.ncm_failed, Toast.LENGTH_SHORT)
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun clearAuthError() {
        _state.update { it.copy(authError = null) }
    }
}
