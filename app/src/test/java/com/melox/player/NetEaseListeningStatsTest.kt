package com.melox.player

import com.melox.player.data.netease.NetEasePlayRankPeriod
import com.melox.player.data.netease.NetEaseListeningStatsParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetEaseListeningStatsTest {
    @Test fun parsesWeeklyAndAllTimePlayRanking() {
        val response = JSONObject(
            """
            {"weekData":[
              {"song":{"id":101,"name":"静止","ar":[{"id":7,"name":"花儿乐队"}],"al":{"id":9,"name":"花","picUrl":"https://example.test/a.jpg"},"dt":1000},"playCount":5,"score":90},
              {"song":{"id":102,"name":"东海老人","artists":[{"name":"裁缝铺"}],"album":{"name":"东海老人"},"duration":2000},"playCount":3}
            ],"allData":[]}
            """.trimIndent(),
        )
        val week = NetEaseListeningStatsParser.playRanking(response, NetEasePlayRankPeriod.WEEK)
        assertEquals(listOf(101L, 102L), week.map { it.song.id })
        assertEquals(5, week[0].playCount)
        assertEquals("花儿乐队", week[0].song.artist)
        assertEquals("裁缝铺", week[1].song.artist)
        assertTrue(NetEaseListeningStatsParser.playRanking(response, NetEasePlayRankPeriod.ALL_TIME).isEmpty())
    }

    @Test fun parsesAccountListenSongs() {
        assertEquals(
            321L,
            NetEaseListeningStatsParser.accountListeningSummary(JSONObject("""{"listenSongs":321}""")).listenSongs,
        )
    }
}
