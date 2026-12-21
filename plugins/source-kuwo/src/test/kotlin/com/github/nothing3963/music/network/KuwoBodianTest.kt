package com.github.nothing3963.music.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KuwoBodianTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun obj(s: String) = json.parseToJsonElement(s) as JsonObject

    @Test fun kuwoBodianSignVector() {
        val client = KuwoClient()
        // musicId=12345, ts=1724306124436 -> sorted alnum of query, MD5(kuwotest+sorted+path)
        assertEquals(
            "http://bd-api.kuwo.cn/api/play/music/v2/audioUrl?&br=320kmp3&musicId=12345&timestamp=1724306124436&sign=caec2a32eee4c3aa5d099ce9d308c84f",
            client.bodianSign("http://bd-api.kuwo.cn/api/play/music/v2/audioUrl?&br=320kmp3&musicId=12345", 1724306124436L)
        )
        assertEquals(
            "http://x/y/a.mp3",
            client.parseBodianAudioUrl("""{"data":{"data":{"audioUrl":"http://x/y/a.mp3"}}}""")
        )
        assertEquals(
            "http://x/z/b.mp3",
            client.parseBodianAudioUrl("""{"data":{"audioUrl":"http://x/z/b.mp3"}}""")
        )
        assertEquals(null, client.parseBodianAudioUrl("""{"code":-1}"""))
    }
}
