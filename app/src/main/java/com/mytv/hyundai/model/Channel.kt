package com.mytv.hyundai.model

data class Channel(
    val name: String,
    val category: String,
    val url: String,
    val userAgent: String? = null,
    val referer: String? = null
)
