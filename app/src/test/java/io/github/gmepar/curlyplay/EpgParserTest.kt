package io.github.gmepar.curlyplay

import io.github.gmepar.curlyplay.data.EpgManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPOutputStream

class EpgParserTest {

    private fun utcMillis(year: Int, month1Based: Int, day: Int, hour: Int, min: Int, sec: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US)
        cal.clear()
        cal.set(year, month1Based - 1, day, hour, min, sec)
        return cal.timeInMillis
    }

    @Test
    fun parseXmltvTime_handlesAllStandardOffsetFormats() {
        val expected = utcMillis(2026, 12, 10, 14, 0, 0)

        assertEquals(expected, EpgManager.parseXmltvTime("20261210180000 +0400"))
        assertEquals(expected, EpgManager.parseXmltvTime("20261210180000 +04:00"))
        assertEquals(expected, EpgManager.parseXmltvTime("20261210140000 +0000"))
        assertEquals(expected, EpgManager.parseXmltvTime("20261210140000 Z"))
        assertEquals(expected, EpgManager.parseXmltvTime("20261210140000Z"))
        assertEquals(expected, EpgManager.parseXmltvTime("20261210140000"))
        assertEquals(expected, EpgManager.parseXmltvTime("20261210090000 -0500"))
        assertEquals(expected, EpgManager.parseXmltvTime("202612101800 +0400"))

        assertEquals(0L, EpgManager.parseXmltvTime(null))
        assertEquals(0L, EpgManager.parseXmltvTime(""))
        assertEquals(0L, EpgManager.parseXmltvTime("invalid"))
        assertEquals(0L, EpgManager.parseXmltvTime("20261345000000 +0000"))
    }

    @Test
    fun gzipDetectionAndXmltvParsing_supportsRawAndGzipAndChannelNameFallback() {
        assertTrue(EpgManager.isGzipMagic(0x1F, 0x8B))
        assertFalse(EpgManager.isGzipMagic('<'.code, '?'.code))

        val nowMs = utcMillis(2026, 12, 10, 14, 30, 0)
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv generator-info-name="CurlyPlay-Test">
              <channel id="1TV.ge"><display-name>პირველი არხი</display-name></channel>
              <channel id="SilkUniversal.ge"><display-name>სილქ უნივერსალი</display-name></channel>
              <programme start="20261210180000 +0400" stop="20261210190000 +0400" channel="1TV.ge">
                <title>მოამბე</title>
                <desc>დღის მთავარი საინფორმაციო გამოშვება</desc>
                <category>ახალი ამბები</category>
              </programme>
              <programme start="20261210150000 +0000" stop="20261210160000 +0000" channel="1TV.ge">
                <title>დოკუმენტური ფილმი</title>
              </programme>
              <programme start="20261210140000 Z" stop="20261210153000 Z" channel="SilkUniversal.ge">
                <title>სპორტული მიმოხილვა</title>
                <desc>ევროპის ჩემპიონატის მიმოხილვა</desc>
              </programme>
            </tv>
        """.trimIndent()

        // 1. Plain uncompressed XMLTV
        val plainMgr = EpgManager()
        val plainActive = plainMgr.loadFromStreamForTest(
            inputStream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
            allowedEpgIds = setOf("1TV.ge"),
            channelNames = listOf("სილქ უნივერსალი"),
            nowMs = nowMs
        )
        assertEquals(3, plainActive)
        assertEquals(2, plainMgr.getLoadedChannelCount())

        val (live1tv, next1tv) = plainMgr.getCurrentAndNext("1tv.ge", nowMs)
        assertNotNull(live1tv)
        assertEquals("მოამბე", live1tv?.title)
        assertNotNull(next1tv)
        assertEquals("დოკუმენტური ფილმი", next1tv?.title)

        // Fallback lookup strictly by normalized Georgian channel name when epgId is null
        val (liveSilk, _) = plainMgr.getCurrentAndNext(epgId = null, nowMs = nowMs, channelName = "სილქ უნივერსალი")
        assertNotNull(liveSilk)
        assertEquals("სპორტული მიმოხილვა", liveSilk?.title)

        // 2. GZIP-compressed XMLTV
        val gzOut = ByteArrayOutputStream()
        GZIPOutputStream(gzOut).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
        val gzBytes = gzOut.toByteArray()
        assertTrue(EpgManager.isGzipMagic(gzBytes[0].toInt() and 0xFF, gzBytes[1].toInt() and 0xFF))

        val gzMgr = EpgManager()
        val gzActive = gzMgr.loadFromStreamForTest(
            inputStream = ByteArrayInputStream(gzBytes),
            allowedEpgIds = setOf("1TV.ge", "SilkUniversal.ge"),
            nowMs = nowMs
        )
        assertEquals(3, gzActive)
        assertEquals("სპორტული მიმოხილვა", gzMgr.getCurrentAndNext("SilkUniversal.ge", nowMs).first?.title)
    }

    @Test
    fun doctypeAndEntityDeclarations_areRejectedBeforeParsing() {
        val xxeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE tv [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <tv><programme start="20261210140000 +0000" stop="20261210150000 +0000" channel="1TV.ge"><title>&xxe;</title></programme></tv>
        """.trimIndent()

        var rejected = false
        try {
            EpgManager.inspectAndRejectDoctype(ByteArrayInputStream(xxeXml.toByteArray(Charsets.UTF_8)))
        } catch (_: IOException) {
            rejected = true
        }
        assertTrue("Expected <!DOCTYPE XMLTV payload to throw IOException", rejected)

        var streamRejected = false
        try {
            EpgManager().loadFromStreamForTest(
                inputStream = ByteArrayInputStream(xxeXml.toByteArray(Charsets.UTF_8)),
                allowedEpgIds = setOf("1TV.ge"),
                nowMs = utcMillis(2026, 12, 10, 14, 30, 0)
            )
        } catch (_: IOException) {
            streamRejected = true
        }
        assertTrue("Expected loadFromStreamForTest to reject <!DOCTYPE payload", streamRejected)
    }

    @Test
    fun cacheFreshnessAndMirrors_enforce4HourTtlAndMirrorOrder() {
        val now = 1_800_000_000_000L
        val oneHourAgo = now - (1L * 60L * 60L * 1000L)
        val fiveHoursAgo = now - (5L * 60L * 60L * 1000L)

        assertFalse(EpgManager.isCacheStale(oneHourAgo, activeProgramCount = 40, nowMs = now))
        assertTrue(EpgManager.isCacheStale(fiveHoursAgo, activeProgramCount = 40, nowMs = now))
        assertTrue(EpgManager.isCacheStale(oneHourAgo, activeProgramCount = 0, nowMs = now))
        assertTrue(EpgManager.isCacheStale(0L, activeProgramCount = 40, nowMs = now))
        assertTrue(EpgManager.isCacheStale(now + 60_000L, activeProgramCount = 40, nowMs = now))

        val mirrors = EpgManager.buildMirrorUrlList(listOf("https://custom.example.com/epg.xml.gz"))
        assertEquals("https://custom.example.com/epg.xml.gz", mirrors[0])
        assertTrue(mirrors.contains(EpgManager.PRIMARY_EPG_URL))
        assertTrue(mirrors.contains(EpgManager.MIRROR_JSDELIVR_URL))
        assertTrue(mirrors.contains(EpgManager.MIRROR_PAGES_URL))
        assertEquals(4, mirrors.size)
    }

    @Test
    fun pruneExpiredPrograms_dropsOldEntriesAndRetainsActiveAndFuture() {
        val nowMs = utcMillis(2026, 12, 10, 14, 30, 0)
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <programme start="20261210130000 +0000" stop="20261210140000 +0000" channel="1TV.ge">
                <title>ძველი გადაცემა</title>
              </programme>
              <programme start="20261210140000 +0000" stop="20261210150000 +0000" channel="1TV.ge">
                <title>მიმდინარე გადაცემა</title>
              </programme>
              <programme start="20261210180000 +0000" stop="20261210190000 +0000" channel="1TV.ge">
                <title>მომავალი გადაცემა</title>
              </programme>
            </tv>
        """.trimIndent()

        val mgr = EpgManager()
        mgr.loadFromStreamForTest(
            inputStream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
            allowedEpgIds = setOf("1TV.ge"),
            nowMs = nowMs
        )
        assertEquals(3, mgr.getProgramsForChannel("1TV.ge").size)

        // Advance clock by 3 hours -> programmes ended >2h ago (14:00 and 15:00) are pruned
        val laterMs = utcMillis(2026, 12, 10, 17, 30, 0)
        val removed = mgr.pruneExpiredPrograms(nowMs = laterMs)
        assertEquals(2, removed)
        val remaining = mgr.getProgramsForChannel("1TV.ge")
        assertEquals(1, remaining.size)
        assertEquals("მომავალი გადაცემა", remaining[0].title)
    }
}
