package com.mytv.hyundai.model

data class Channel(
    val name: String,
    val category: String,
    val url: String,
    val userAgent: String? = null,
    val referer: String? = null,
    val logo: String? = null,
    val epgId: String? = null,
    val backupUrls: List<String> = emptyList()
) {
    fun allStreamUrls(): List<String> {
        if (backupUrls.isEmpty()) return listOf(url)
        val result = ArrayList<String>(1 + backupUrls.size)
        result.add(url)
        for (backup in backupUrls) {
            val trimmed = backup.trim()
            if (trimmed.isNotEmpty() && !result.contains(trimmed)) {
                result.add(trimmed)
            }
        }
        return result
    }
}
