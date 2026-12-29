package com.melox.player

import com.melox.player.data.netease.NeteaseNcblClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class NeteaseScrobbleTest {
    @Test fun ncblPacketHasVersionedHeaderAndWrappedKey() {
        val packet = NeteaseNcblClient.encryptPacket("{\"os\":\"pc\"}", "1700000000\u0001_plv\u0001{}")
        val buffer = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(4).also(buffer::get)
        assertEquals("NCBL", String(magic, Charsets.US_ASCII))
        assertEquals(3, buffer.int)
        val headerLength = buffer.short.toInt() and 0xffff
        assertTrue(headerLength >= 70)
        buffer.position(buffer.position() + 16 + 32)
        val firstSequence = buffer.int
        val lastSequence = buffer.int
        val trailingLength = buffer.int
        assertTrue(lastSequence >= firstSequence)
        assertTrue(trailingLength > 0)
        assertEquals(70 + trailingLength + (headerLength - 70), packet.size)
        assertEquals(0x4343, ByteBuffer.wrap(packet, 70, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff)
    }

    @Test fun rsaWrappedKeyIsAlwaysThirtyTwoBytes() {
        assertEquals(32, NeteaseNcblClient.wrapKey(ByteArray(32) { 1 }).size)
        assertEquals(32, NeteaseNcblClient.wrapKey(ByteArray(32) { 0xa2.toByte() }).size)
    }
}
