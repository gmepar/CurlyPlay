package io.github.gmepar.curlyplay

import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.ChannelNumbering
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChannelNumberingTest {

    private fun sampleChannels(): List<Channel> = listOf(
        Channel(name = "პირველი არხი", category = "ქართული", url = "https://example.com/ch1.m3u8"),
        Channel(name = "იმედი", category = "ქართული", url = "https://example.com/ch2.m3u8"),
        Channel(name = "Setanta 1", category = "სპორტი", url = "https://example.com/ch3.m3u8"),
        Channel(name = "Eurosport 1", category = "სპორტი", url = "https://example.com/ch4.m3u8"),
        Channel(name = "BBC News", category = "ახალი ამბები", url = "https://example.com/ch5.m3u8")
    )

    @Test
    fun assignGlobalNumbers_producesStrictlyUniqueSequentialOneToN() {
        val numbered = ChannelNumbering.assignGlobalNumbers(sampleChannels())

        assertEquals(5, numbered.size)
        val numbers = numbered.map { it.number }
        assertEquals(listOf(1, 2, 3, 4, 5), numbers)
        assertEquals(numbers.size, numbers.toSet().size)
    }

    @Test
    fun categoryAndHiddenFilters_preservePermanentGlobalNumbers() {
        val numbered = ChannelNumbering.assignGlobalNumbers(sampleChannels())

        val sports = ChannelNumbering.filterCategoryPreservingNumbers(numbered, "სპორტი")
        assertEquals(2, sports.size)
        assertEquals(3, sports[0].number)
        assertEquals(4, sports[1].number)

        val visible = ChannelNumbering.filterVisiblePreservingNumbers(
            numberedMaster = numbered,
            hiddenUrls = setOf("https://example.com/ch2.m3u8"),
            hiddenCategories = setOf("სპორტი")
        )
        assertEquals(2, visible.size)
        assertEquals(1, visible[0].number)
        assertEquals(5, visible[1].number)
    }

    @Test
    fun findByGlobalNumberAndResolveNumberedChannel_workAcrossLookupBoundaries() {
        val numbered = ChannelNumbering.assignGlobalNumbers(sampleChannels())

        assertNull(ChannelNumbering.findByGlobalNumber(numbered, 0))
        assertNull(ChannelNumbering.findByGlobalNumber(numbered, -3))
        assertNull(ChannelNumbering.findByGlobalNumber(numbered, 99))

        val found = ChannelNumbering.findByGlobalNumber(numbered, 4)
        assertNotNull(found)
        assertEquals("Eurosport 1", found?.name)

        val unnumberedCopy = Channel(
            name = "BBC News",
            category = "ახალი ამბები",
            url = "https://example.com/ch5.m3u8",
            number = 0
        )
        val resolved = ChannelNumbering.resolveNumberedChannel(numbered, unnumberedCopy)
        assertEquals(5, resolved.number)
    }

    @Test
    fun catalogChannelsJson_enforcesStrictGeorgianFirstContiguousNumberingIncludingSetanta() {
        val candidates = listOf(File("channels.json"), File("../channels.json"), File("../../channels.json"))
        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("Expected channels.json in repository root", file)

        val root = JSONObject(file!!.readText(Charsets.UTF_8))
        val arr = root.getJSONArray("channels")
        val parsed = ArrayList<Channel>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            parsed.add(
                Channel(
                    name = obj.getString("name"),
                    category = obj.getString("category"),
                    url = obj.getString("url")
                )
            )
        }
        val numbered = ChannelNumbering.assignGlobalNumbers(parsed)
        val georgian = numbered.filter { it.category == "ქართული" }
        val foreignTv = numbered.filter { it.category != "ქართული" && it.category != "რადიო" }

        assertTrue("Expected Georgian channels in catalog", georgian.isNotEmpty())
        assertTrue("Expected foreign TV channels in catalog", foreignTv.isNotEmpty())

        // Every Setanta channel MUST reside in "ქართული"
        val setantaChannels = numbered.filter {
            it.name.contains("setanta", ignoreCase = true) || it.name.contains("სეტანტა", ignoreCase = true)
        }
        assertTrue("Expected Setanta channels in catalog", setantaChannels.isNotEmpty())
        for (s in setantaChannels) {
            assertEquals("Setanta channel ${s.name} must be in ქართული", "ქართული", s.category)
        }

        // All Georgian channels MUST occupy #1 .. #K contiguously, strictly before every foreign TV channel
        val expectedContiguous = (1..georgian.size).toList()
        assertEquals(expectedContiguous, georgian.map { it.number })
        val maxGeorgianNum = georgian.maxOf { it.number }
        val minForeignNum = foreignTv.minOf { it.number }
        assertTrue(
            "Expected all Georgian channels (#1..#$maxGeorgianNum) strictly before foreign TV (#$minForeignNum+)",
            maxGeorgianNum < minForeignNum
        )
    }
}
