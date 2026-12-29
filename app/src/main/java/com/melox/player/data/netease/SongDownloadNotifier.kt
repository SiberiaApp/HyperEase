package com.melox.player.data.netease

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.melox.player.MainActivity
import com.melox.player.R
import java.util.Locale

internal class SongDownloadNotifier(context: Context) {
    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "音乐下载",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "显示歌曲下载进度"
                setSound(null, null)
                enableVibration(false)
            }
            appContext.getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(channel)
        }
    }

    fun start(songId: Long, title: String) {
        notify(songId, title) { builder ->
            builder
                .setContentTitle("正在下载：$title")
                .setContentText("准备下载…")
                .setProgress(0, 0, true)
                .setOngoing(true)
        }
    }

    fun progress(songId: Long, title: String, downloaded: Long, total: Long?) {
        val knownTotal = total?.takeIf { it > 0L }
        notify(songId, title) { builder ->
            builder
                .setContentTitle("正在下载：$title")
                .setContentText(
                    if (knownTotal != null) {
                        "${formatMb(downloaded)} / ${formatMb(knownTotal)}" +
                            " · ${(downloaded * 100L / knownTotal).coerceIn(0L, 100L)}%"
                    } else {
                        "已下载 ${formatMb(downloaded)}"
                    },
                )
                .setProgress(
                    100,
                    if (knownTotal != null) {
                        (downloaded * 100L / knownTotal).coerceIn(0L, 100L).toInt()
                    } else {
                        0
                    },
                    knownTotal == null,
                )
                .setOngoing(true)
        }
    }

    fun complete(songId: Long, title: String, fileName: String) {
        notify(songId, title) { builder ->
            builder
                .setContentTitle("下载完成：$title")
                .setContentText("已保存到 Download/HyperEase/$fileName")
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setAutoCancel(true)
        }
    }

    fun fail(songId: Long, title: String, message: String?) {
        notify(songId, title) { builder ->
            builder
                .setContentTitle("下载失败：$title")
                .setContentText(message?.takeIf { it.isNotBlank() } ?: "请稍后重试")
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setAutoCancel(true)
        }
    }

    fun startBatch(batchKey: Long, title: String, total: Int) {
        notifyId(batchNotificationId(batchKey)) { builder ->
            builder
                .setContentTitle(title)
                .setContentText("准备下载 $total 首歌曲…")
                .setProgress(total.coerceAtLeast(1), 0, false)
                .setOngoing(true)
        }
    }

    fun batchProgress(
        batchKey: Long,
        title: String,
        currentIndex: Int,
        total: Int,
        currentSong: String,
        downloaded: Long,
        totalBytes: Long?,
    ) {
        val fraction = totalBytes?.takeIf { it > 0L }
            ?.let { (downloaded.toDouble() / it).coerceIn(0.0, 1.0) }
            ?: 0.0
        val overall = ((currentIndex + fraction) / total.coerceAtLeast(1) * 100.0)
            .coerceIn(0.0, 100.0).toInt()
        notifyId(batchNotificationId(batchKey)) { builder ->
            builder
                .setContentTitle(title)
                .setContentText("正在下载 ${currentIndex + 1}/$total：$currentSong")
                .setProgress(100, overall, false)
                .setOngoing(true)
        }
    }

    fun completeBatch(batchKey: Long, title: String, success: Int, failed: Int) {
        notifyId(batchNotificationId(batchKey)) { builder ->
            builder
                .setContentTitle(title)
                .setContentText(
                    if (failed > 0) "完成：成功 $success 首，失败 $failed 首"
                    else "已保存 $success 首到 Download/HyperEase",
                )
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setAutoCancel(true)
        }
    }

    fun failBatch(batchKey: Long, title: String, message: String?) {
        notifyId(batchNotificationId(batchKey)) { builder ->
            builder
                .setContentTitle(title)
                .setContentText(message?.takeIf { it.isNotBlank() } ?: "下载失败")
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setAutoCancel(true)
        }
    }

    fun cancel(songId: Long) {
        manager.cancel(notificationId(songId))
    }

    private fun notify(songId: Long, title: String, configure: (NotificationCompat.Builder) -> Unit) =
        notifyId(notificationId(songId), configure)

    private fun notifyId(notificationId: Int, configure: (NotificationCompat.Builder) -> Unit) {
        if (!hasPermission()) return
        val openApp = PendingIntent.getActivity(
            appContext,
            0,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_hyperease)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        configure(builder)
        runCatching { manager.notify(notificationId, builder.build()) }
    }

    private fun hasPermission(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun notificationId(songId: Long): Int =
        (0x4D00_0000 + (songId % 0x0F_FFFFL)).toInt()

    private fun batchNotificationId(batchKey: Long): Int =
        (0x4E00_0000 + (batchKey and 0x0F_FFFFL)).toInt()

    private fun formatMb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / 1048576.0)

    private companion object {
        const val CHANNEL_ID = "song_downloads"
    }
}
