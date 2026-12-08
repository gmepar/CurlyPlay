package io.github.gmepar.curlyplay.model

/**
 * Pure-Kotlin helper guaranteeing permanent, unique global channel numbers (`1..N`)
 * across all categories, filters, search, EPG, OSD, and numeric keypad tuning.
 */
object ChannelNumbering {

    /**
     * Assigns sequential, unique global channel numbers (`1..orderedMaster.size`)
     * to the ordered master playlist.
     */
    fun assignGlobalNumbers(orderedMaster: List<Channel>): List<Channel> {
        if (orderedMaster.isEmpty()) return emptyList()
        return orderedMaster.mapIndexed { idx, ch ->
            val globalNum = idx + 1
            if (ch.number == globalNum) ch else ch.copy(number = globalNum)
        }
    }

    /**
     * Filters out hidden channels and hidden categories while preserving every
     * remaining channel's permanent global number.
     */
    fun filterVisiblePreservingNumbers(
        numberedMaster: List<Channel>,
        hiddenUrls: Set<String>,
        hiddenCategories: Set<String>
    ): List<Channel> {
        if (numberedMaster.isEmpty()) return emptyList()
        return numberedMaster.filter { ch ->
            !hiddenUrls.contains(ch.url) && !hiddenCategories.contains(ch.category)
        }
    }

    /**
     * Filters channels belonging to [categoryName] while strictly preserving their
     * permanent global numbers (never renumbering to 1..K).
     */
    fun filterCategoryPreservingNumbers(
        visibleChannels: List<Channel>,
        categoryName: String
    ): List<Channel> {
        if (visibleChannels.isEmpty()) return emptyList()
        return visibleChannels.filter { it.category == categoryName }
    }

    /**
     * Looks up a channel by its permanent 1-based global channel number.
     */
    fun findByGlobalNumber(numberedMaster: List<Channel>, channelNumber: Int): Channel? {
        if (channelNumber < 1) return null
        return numberedMaster.firstOrNull { it.number == channelNumber }
    }

    /**
     * Resolves an unnumbered or cached [channel] instance to its numbered master entry by URL.
     */
    fun resolveNumberedChannel(numberedMaster: List<Channel>, channel: Channel): Channel {
        return numberedMaster.firstOrNull { it.url == channel.url } ?: channel
    }
}
