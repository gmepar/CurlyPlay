package com.mytv.hyundai.model

data class EpgProgram(
    val channelId: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val description: String = "",
    val category: String = ""
)
