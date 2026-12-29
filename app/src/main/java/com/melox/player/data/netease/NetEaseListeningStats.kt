package com.melox.player.data.netease

import org.json.JSONObject

internal enum class NetEasePlayRankPeriod(val wireType: Int) {
    WEEK(1),
    ALL_TIME(0),
}

internal data class NetEasePlayRankEntry(
    val song: NetEaseSong,
    val playCount: Int?,
    val score: Int?,
)

internal data class NetEaseAccountListeningSummary(val listenSongs: Long?)

internal object NetEaseListeningStatsParser {
    fun playRanking(
        response: JSONObject,
        period: NetEasePlayRankPeriod,
    ): List<NetEasePlayRankEntry> {
        val rows = response.optJSONArray(if (period == NetEasePlayRankPeriod.WEEK) "weekData" else "allData")
            ?: return emptyList()
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val song = parseSong(row.optJSONObject("song")) ?: continue
                val playCount = row.optInt("playCount", -1).takeIf { it >= 0 }
                val score = row.optInt("score", -1).takeIf { it >= 0 }
                add(NetEasePlayRankEntry(song, playCount, score))
            }
        }
    }

    fun accountListeningSummary(response: JSONObject): NetEaseAccountListeningSummary {
        val data = response.optJSONObject("data") ?: response
        val listenSongs = if (data.has("listenSongs")) {
            data.optLong("listenSongs", 0L).coerceAtLeast(0L)
        } else {
            null
        }
        return NetEaseAccountListeningSummary(listenSongs)
    }
}
