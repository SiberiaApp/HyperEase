package com.melox.player.ui.screen.netease

import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.melox.player.BuildConfig
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.model.MusicTrack
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.library.MusicTrackRow
import com.melox.player.ui.component.overScrollVertical
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.melox.player.ui.viewmodel.MeloxViewModel
import com.melox.player.ui.viewmodel.NetEaseUiState
import com.melox.player.ui.viewmodel.NetEaseViewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun NetEaseFavoritesScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    meloxViewModel: MeloxViewModel,
    netEaseViewModel: NetEaseViewModel,
    title: String,
    useSmallTopAppBar: Boolean = false,
) {
    PlayerPage(
        title = title,
        outerPadding = outerPadding,
        scrollBehavior = MiuixScrollBehavior(),
        useSmallTopAppBar = useSmallTopAppBar,
    ) { padding, scrollBehavior ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical(scrollBehavior = scrollBehavior)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.loggedIn) {
                item { NetEaseLoginPanel(state, netEaseViewModel) }
            } else {
                item {
                    NetEaseHeroCard(
                        title = state.likedPlaylist?.name ?: "我喜欢的音乐",
                        subtitle = "${state.likedSongs.size} 首歌曲 · 网易云同步",
                    )
                }
                item { NetEaseLegacySectionTitle("我喜欢的音乐") }
                item {
                    NetEaseSongCard(
                        songs = state.likedSongs,
                        onPlay = { song -> netEaseViewModel.playSong(song, state.likedSongs, meloxViewModel) },
                        emptyText = "网易云收藏里还没有歌曲",
                    )
                }
            }
            state.error?.let { message ->
                item { NetEaseErrorCard(message, netEaseViewModel::clearError) }
            }
        }
    }
}

@Composable
internal fun NetEaseHeartbeatScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    meloxViewModel: MeloxViewModel,
    netEaseViewModel: NetEaseViewModel,
    title: String,
    useSmallTopAppBar: Boolean = false,
) {
    PlayerPage(
        title = title,
        outerPadding = outerPadding,
        scrollBehavior = MiuixScrollBehavior(),
        useSmallTopAppBar = useSmallTopAppBar,
    ) { padding, scrollBehavior ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical(scrollBehavior = scrollBehavior)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.loggedIn) {
                item { NetEaseLoginPanel(state, netEaseViewModel) }
            } else {
                item {
                    PageCard(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "心动模式",
                                style = MiuixTheme.textStyles.title2,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "以网易云每日推荐为种子，连续生成心动推荐。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Button(
                                onClick = netEaseViewModel::refreshHeartbeat,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !state.loading,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                            ) {
                                Text(if (state.loading) "生成中…" else "刷新心动")
                            }
                        }
                    }
                }
                item { NetEaseLegacySectionTitle("心动歌曲") }
                item {
                    val songs = if (state.heartbeatSongs.isNotEmpty()) state.heartbeatSongs else state.dailySongs
                    NetEaseSongCard(
                        songs = songs,
                        onPlay = { song -> netEaseViewModel.playSong(song, songs, meloxViewModel) },
                        emptyText = "点击刷新心动，生成第一组歌曲",
                    )
                }
            }
            state.error?.let { message ->
                item { NetEaseErrorCard(message, netEaseViewModel::clearError) }
            }
        }
    }
}

@Composable
internal fun NetEaseLoginPanel(
    state: NetEaseUiState,
    netEaseViewModel: NetEaseViewModel,
    showTitle: Boolean = true,
) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showTitle) {
                Text(
                    text = "登录网易云音乐",
                    style = MiuixTheme.textStyles.title2,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            NetEaseWebLoginContent(
                state = state,
                netEaseViewModel = netEaseViewModel,
                modifier = Modifier.fillMaxWidth().height(700.dp),
            )
        }
    }
}

private const val NETEASE_WEB_LOGIN_URL = "https://music.163.com/login"
private const val NETEASE_DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
private val NETEASE_DESKTOP_HEADERS = mapOf(
    "Sec-CH-UA" to "\"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"",
    "Sec-CH-UA-Mobile" to "?0",
    "Sec-CH-UA-Platform" to "\"Windows\"",
)
private val NETEASE_SESSION_COOKIE_KEYS = setOf("MUSIC_U", "__csrf", "MUSIC_A", "NMTID")
private val NETEASE_FORCE_DESKTOP_JS = """
    (function() {
      try {
        var def = function(obj, prop, val) {
          try { Object.defineProperty(obj, prop, { get: function(){ return val; }, configurable: true }); } catch(e) {}
        };
        var ua = '${NETEASE_DESKTOP_USER_AGENT}';
        def(Navigator.prototype, 'userAgent', ua);
        def(Navigator.prototype, 'appVersion', ua.replace('Mozilla/', ''));
        def(Navigator.prototype, 'platform', 'Win32');
        def(Navigator.prototype, 'maxTouchPoints', 0);
        try {
          def(Navigator.prototype, 'userAgentData', {
            brands: [{brand:'Chromium',version:'131'},{brand:'Not_A Brand',version:'24'}],
            mobile: false,
            platform: 'Windows',
            getHighEntropyValues: function(){ return Promise.resolve({platform:'Windows',mobile:false,architecture:'x86',bitness:'64'}); }
          });
        } catch(e) {}
        def(Screen.prototype, 'width', 1920);
        def(Screen.prototype, 'height', 1080);
        def(Screen.prototype, 'availWidth', 1920);
        def(Screen.prototype, 'availHeight', 1040);
        if ('ontouchstart' in window) { try { delete window.ontouchstart; } catch(e) {} }
        var origMM = window.matchMedia;
        if (origMM) {
          window.matchMedia = function(q) {
            if (/pointer\s*:\s*coarse|hover\s*:\s*none/i.test(q)) {
              return { matches: false, media: q, onchange: null, addListener: function(){}, removeListener: function(){}, addEventListener: function(){}, removeEventListener: function(){}, dispatchEvent: function(){ return false; } };
            }
            return origMM.call(window, q);
          };
        }
        if (location.hostname === 'music.163.com') {
          var applyViewport = function() {
            var head = document.head || document.documentElement;
            if (!head) return;
            var vp = document.querySelector('meta[name="viewport"]');
            if (!vp) { vp = document.createElement('meta'); vp.name = 'viewport'; head.appendChild(vp); }
            vp.content = 'width=1280, initial-scale=0.32, minimum-scale=0.2, maximum-scale=3.0, user-scalable=yes';
            if (!document.getElementById('hyperease-force-desktop-style')) {
              var s = document.createElement('style');
              s.id = 'hyperease-force-desktop-style';
              s.textContent = 'html,body{min-width:1280px !important;overflow-x:auto !important;}';
              head.appendChild(s);
            }
          };
          applyViewport();
          document.addEventListener('DOMContentLoaded', applyViewport, { once: true });
        }
      } catch(e) {}
    })();
""".trimIndent()

private val NETEASE_FIX_IFRAME_JS = """
    (function() {
      try {
        var frame = document.getElementById('g_iframe');
        if (!frame || !frame.contentDocument) return;
        var doc = frame.contentDocument;
        var height = Math.max(
          doc.documentElement ? doc.documentElement.scrollHeight : 0,
          doc.body ? doc.body.scrollHeight : 0
        );
        if (height > 0 && frame.getAttribute('data-hyperease-height') !== String(height)) {
          frame.style.height = height + 'px';
          frame.setAttribute('data-hyperease-height', String(height));
        }
      } catch(e) {}
    })();
""".trimIndent()

private fun readNetEaseWebSessionCookie(): String? {
    fun nameOf(part: String): String = part.substringBefore('=', "").trim()
    fun valueOf(part: String): String = part.substringAfter('=', "").trim()
    val raw = CookieManager.getInstance().getCookie("https://music.163.com").orEmpty()
        .split(';')
        .map { it.trim() }
        .filter { part -> nameOf(part) in NETEASE_SESSION_COOKIE_KEYS && valueOf(part).isNotBlank() }
    val hasMusicU = raw.any { part -> nameOf(part) == "MUSIC_U" }
    if (!hasMusicU) return null
    return raw
        .filterNot { part -> nameOf(part) == "MUSIC_A" }
        .joinToString("; ")
}

/**
 * NetEase's official HTTPS page in a desktop Chrome profile. Credentials stay inside the page;
 * no JavaScript bridge is installed. Login state is picked up from the site's own MUSIC_U cookie.
 */
@Composable
internal fun NetEaseWebLoginContent(
    state: NetEaseUiState,
    netEaseViewModel: NetEaseViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var submittedCookie by remember { mutableStateOf<String?>(null) }
    val latestState by rememberUpdatedState(state)
    val webView = remember {
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.userAgentString = NETEASE_DESKTOP_USER_AGENT
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            setInitialScale(0)
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                    val url = request.url
                    if (url.scheme != "https") return true
                    val host = url.host.orEmpty()
                    val path = url.path.orEmpty()
                    if (
                        host == "y.music.163.com" ||
                        (host == "music.163.com" && (path == "/m" || path.startsWith("/m/")))
                    ) {
                        view.loadUrl(NETEASE_WEB_LOGIN_URL, NETEASE_DESKTOP_HEADERS)
                        return true
                    }
                    return host != "music.163.com" && !host.endsWith(".163.com")
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    loading = true
                    failed = false
                    view?.evaluateJavascript(NETEASE_FORCE_DESKTOP_JS, null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    loading = false
                    view?.evaluateJavascript(NETEASE_FORCE_DESKTOP_JS, null)
                    view?.evaluateJavascript(NETEASE_FIX_IFRAME_JS, null)
                }

                override fun onReceivedError(
                    view: WebView,
                    request: android.webkit.WebResourceRequest,
                    error: android.webkit.WebResourceError,
                ) {
                    if (request.isForMainFrame) {
                        failed = true
                        loading = false
                    }
                }
            }
            webChromeClient = WebChromeClient()
            loadUrl(NETEASE_WEB_LOGIN_URL, NETEASE_DESKTOP_HEADERS)
        }
    }
    LaunchedEffect(Unit) {
        netEaseViewModel.clearAuthError()
    }
    LaunchedEffect(lifecycleState) {
        if (lifecycleState != Lifecycle.State.RESUMED) return@LaunchedEffect
        while (true) {
            // The site's login page is hosted in a lazy iframe. Some WebView versions leave its
            // height at zero until an iframe load event; sizing it here keeps the QR page visible.
            webView.evaluateJavascript(NETEASE_FIX_IFRAME_JS, null)
            val current = latestState
            if (!current.loggedIn && !current.authLoading) {
                val cookie = readNetEaseWebSessionCookie()
                if (cookie != null && cookie != submittedCookie) {
                    submittedCookie = cookie
                    netEaseViewModel.loginWithWebSession(cookie)
                }
            }
            delay(1500)
        }
    }
    Column(modifier = modifier) {
        Text(
            text = "使用网易云音乐 App 扫码登录；完成后会自动返回",
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.White),
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize(),
                onRelease = { view ->
                    view.stopLoading()
                    view.removeAllViews()
                    view.destroy()
                },
            )
            if (loading) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.92f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    InfiniteProgressIndicator(color = Color(0xFF444444))
                    Text(
                        text = "正在加载网易云音乐网页…",
                        style = MiuixTheme.textStyles.body2,
                        color = Color(0xFF444444),
                    )
                }
            } else if (failed) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.92f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    Text(
                        text = "登录页加载失败，请检查网络后重试",
                        style = MiuixTheme.textStyles.body1,
                        color = Color(0xFF333333),
                    )
                    WebLoginToolButton(
                        text = "重试",
                        primary = true,
                        modifier = Modifier.padding(horizontal = 32.dp),
                        onClick = {
                            failed = false
                            loading = true
                            webView.reload()
                        },
                    )
                }
            }
        }
        state.authError?.let { message ->
            Text(
                text = message,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WebLoginToolButton(text = "缩小", modifier = Modifier.weight(1f)) { webView.zoomOut() }
            WebLoginToolButton(text = "放大", modifier = Modifier.weight(1f)) { webView.zoomIn() }
            WebLoginToolButton(text = "刷新", modifier = Modifier.weight(1f)) { webView.reload() }
            WebLoginToolButton(
                text = if (state.authLoading) "正在验证账号…" else "我已登录，返回",
                primary = true,
                enabled = !state.authLoading,
                modifier = Modifier.weight(3f),
                onClick = {
                    val cookie = readNetEaseWebSessionCookie()
                    submittedCookie = cookie
                    netEaseViewModel.loginWithWebSession(cookie.orEmpty())
                },
            )
        }
    }
}

@Composable
private fun WebLoginToolButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val background = when {
        !enabled -> MiuixTheme.colorScheme.surfaceContainerHigh
        primary -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.surfaceContainerHigh
    }
    val foreground = when {
        !enabled -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        primary -> MiuixTheme.colorScheme.onPrimary
        else -> MiuixTheme.colorScheme.onSurface
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.button,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NetEaseHeroCard(title: String, subtitle: String) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun NetEaseLegacySectionTitle(title: String) {
    SmallTitle(title)
}

@Composable
private fun NetEaseSongCard(
    songs: List<NetEaseSong>,
    onPlay: (NetEaseSong) -> Unit,
    emptyText: String = "暂无网易云歌曲",
) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            if (songs.isEmpty()) {
                BasicComponent(title = emptyText)
            } else {
                songs.forEachIndexed { index, song ->
                    NetEaseTrackRow(song = song, currentTrackId = null, onPlay = onPlay)
                    if (index != songs.lastIndex) HorizontalDivider()
                }
            }
        }
    }
}

@Composable
internal fun NetEaseTrackRow(
    song: NetEaseSong,
    currentTrackId: Long?,
    onPlay: (NetEaseSong) -> Unit,
    compact: Boolean = false,
    preview: Boolean = false,
) {
    MusicTrackRow(
        track = remember(song) { song.toDisplayTrack() },
        isCurrent = song.id == currentTrackId,
        onClick = { onPlay(song) },
        onMoreClick = null,
        descriptionOverride = if (compact) song.artist else null,
        contentPadding = if (preview) PaddingValues(horizontal = 16.dp, vertical = 7.dp)
            else if (compact) PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            else PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        artworkContent = {
            NetEaseCover(song.coverUrl, Modifier.size(if (preview) 42.dp else 48.dp), RoundedCornerShape(if (preview) 8.dp else 6.dp))
        },
    )
}

internal fun NetEaseSong.toDisplayTrack(): MusicTrack {
    val now = 0L
    return MusicTrack(
        id = id,
        title = name,
        artist = artist,
        album = album,
        durationMs = durationMs,
        dateAddedEpochSeconds = now,
        dateModifiedEpochSeconds = now,
        fileName = "$name.mp3",
        fileSizeBytes = 0L,
        contentUri = "netease://$id",
        titleSectionKey = name.trim().take(1).uppercase().ifBlank { "#" },
        titleSortKey = name.lowercase(),
        mimeType = "audio/mpeg",
    )
}
@Composable
internal fun NetEaseCover(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    fallbackText: String = "♪",
) {
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank() && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = fallbackText,
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
internal fun NetEaseErrorCard(message: String, onDismiss: () -> Unit) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        BasicComponent(
            title = "网易云请求失败",
            summary = message,
            endActions = {
                Text(
                    text = "关闭",
                    style = MiuixTheme.textStyles.button,
                    color = MiuixTheme.colorScheme.primary,
                )
            },
            onClick = onDismiss,
        )
    }
}

