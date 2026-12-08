package io.github.gmepar.curlyplay

import io.github.gmepar.curlyplay.data.PlaylistRepository
import io.github.gmepar.curlyplay.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    private val repo = PlaylistRepository()

    @Test
    fun parseM3u_extractsExtinfAttributesGeorgianTitleAndCatchup() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="1tv.ge" tvg-logo="https://cdn.example.com/1tv.png" group-title="ქართული" catchup="flussonic" catchup-days="3",პირველი არხი
            https://tv.example.com/1tv/index.m3u8
        """.trimIndent()

        val channels = repo.parseM3u(m3u)
        assertEquals(1, channels.size)
        val ch = channels[0]
        assertEquals("პირველი არხი", ch.name)
        assertEquals("ქართული", ch.category)
        assertEquals("https://tv.example.com/1tv/index.m3u8", ch.url)
        assertEquals("https://cdn.example.com/1tv.png", ch.logo)
        assertEquals("1tv.ge", ch.epgId)
        assertEquals("flussonic", ch.catchupType)
        assertEquals(3, ch.catchupDays)
        assertTrue(ch.hasCatchup())
    }

    @Test
    fun parseM3u_appliesExtvlcoptAndPipeHeadersAndSkipsUnsafeSchemes() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="სპორტი",Setanta Sports 1
            #EXTVLCOPT:http-user-agent=CurlyAgent/4.0
            #EXTVLCOPT:http-referrer=https://ref.example.com/
            https://stream.example.com/sports/live.m3u8
            #EXTINF:-1,Pipe Override Channel
            https://stream.example.com/pipe/live.m3u8|user-agent=PipeUA/1.0&referer=https://pipe.example.com
            #EXTINF:-1,Bad Local File
            file:///etc/passwd
            #EXTINF:-1,Unsupported Scheme
            rtmp://legacy.example.com/live
        """.trimIndent()

        val channels = repo.parseM3u(m3u)
        assertEquals(2, channels.size)

        val first = channels[0]
        assertEquals("Setanta Sports 1", first.name)
        assertEquals("სპორტი", first.category)
        assertEquals("CurlyAgent/4.0", first.userAgent)
        assertEquals("https://ref.example.com/", first.referer)

        val second = channels[1]
        assertEquals("Pipe Override Channel", second.name)
        assertEquals("M3U", second.category)
        assertEquals("https://stream.example.com/pipe/live.m3u8", second.url)
        assertEquals("PipeUA/1.0", second.userAgent)
        assertEquals("https://pipe.example.com", second.referer)
    }

    @Test
    fun parseM3u_handlesMalformedExtinfAndMissingNameGracefully() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo=""
            https://cdn.example.com/fallback/live.m3u8

            not-a-valid-url
            # random comment
        """.trimIndent()

        val channels = repo.parseM3u(m3u)
        assertEquals(1, channels.size)
        assertEquals("https://cdn.example.com/fallback/live.m3u8", channels[0].name)
        assertEquals("M3U", channels[0].category)
        assertNull(channels[0].logo)
    }

    @Test
    fun channel_allStreamUrlsDeduplicatesAndBuildsFlussonicCatchupUrl() {
        val ch = Channel(
            name = "1TV",
            category = "ქართული",
            url = "https://tv.example.com/1tv/index.m3u8",
            backupUrls = listOf(
                "https://tv.example.com/1tv/index.m3u8",
                "  https://backup1.example.com/1tv/index.m3u8  ",
                "",
                "https://backup1.example.com/1tv/index.m3u8",
                "https://backup2.example.com/1tv/index.m3u8"
            ),
            catchupType = "flussonic",
            catchupDays = 2
        )

        assertEquals(
            listOf(
                "https://tv.example.com/1tv/index.m3u8",
                "https://backup1.example.com/1tv/index.m3u8",
                "https://backup2.example.com/1tv/index.m3u8"
            ),
            ch.allStreamUrls()
        )
        assertEquals(
            "https://tv.example.com/1tv/archive-1700000000-3600.m3u8",
            ch.buildCatchupUrl(1_700_000_000_000L, 1_700_003_600_000L)
        )
    }
}
