package com.mytv.hyundai.model

enum class CategoryType {
    ALL,
    FAVORITES,
    RECENT,
    CATEGORY,
    SEARCH,
    GUIDE,
    REFRESH,
    SETTINGS
}

data class CategoryItem(
    val key: String,
    val title: String,
    val type: CategoryType,
    val count: Int? = null
)
