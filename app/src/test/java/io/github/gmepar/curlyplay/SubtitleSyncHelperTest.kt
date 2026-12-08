package io.github.gmepar.curlyplay

import io.github.gmepar.curlyplay.player.SubtitleSyncHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSyncHelperTest {

    @Test
    fun clampOffsetMs_andFormatOffsetSeconds_respectBoundsAndGeorgianFormatting() {
        assertEquals(SubtitleSyncHelper.MIN_OFFSET_MS, SubtitleSyncHelper.clampOffsetMs(-25_000))
        assertEquals(SubtitleSyncHelper.MAX_OFFSET_MS, SubtitleSyncHelper.clampOffsetMs(25_000))
        assertEquals(1_500, SubtitleSyncHelper.clampOffsetMs(1_500))

        assertEquals("+1.5 წმ", SubtitleSyncHelper.formatOffsetSeconds(1_500))
        assertEquals("-0.5 წმ", SubtitleSyncHelper.formatOffsetSeconds(-500))
        assertEquals("0.0 წმ", SubtitleSyncHelper.formatOffsetSeconds(0))
    }

    @Test
    fun shiftSrtContent_shiftsPositiveAndNegativeAndHandlesHourRollover() {
        val raw = """
            1
            00:00:01,500 --> 00:00:04,250
            გამარჯობა საქართველო

            2
            00:59:59.500 --> 01:00:01.000 X1:40
            მეორე სტრიქონი
        """.trimIndent()

        val shiftedForward = SubtitleSyncHelper.shiftSrtContent(raw, 1_000L)
        assertTrue(shiftedForward.contains("00:00:02,500 --> 00:00:05,250"))
        assertTrue(shiftedForward.contains("გამარჯობა საქართველო"))
        assertTrue(shiftedForward.contains("01:00:00,500 --> 01:00:02,000 X1:40"))
        assertTrue(shiftedForward.contains("მეორე სტრიქონი"))

        val shiftedBackward = SubtitleSyncHelper.shiftSrtContent(raw, -500L)
        assertTrue(shiftedBackward.contains("00:00:01,000 --> 00:00:03,750"))
        assertTrue(shiftedBackward.contains("00:59:59,000 --> 01:00:00,500 X1:40"))
    }

    @Test
    fun shiftSrtContent_clampsUnderflowToZeroWithMinimumEndDuration() {
        val raw = """
            1
            00:00:00,400 --> 00:00:00,800
            დასაწყისი
        """.trimIndent()

        val shifted = SubtitleSyncHelper.shiftSrtContent(raw, -2_000L)
        assertTrue(shifted.contains("00:00:00,000 --> 00:00:00,100"))
        assertTrue(shifted.contains("დასაწყისი"))
    }
}
