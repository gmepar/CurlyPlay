package io.github.gmepar.curlyplay.model

enum class CategoryType {
    ALL,
    FAVORITES,
    TOP_WATCHED,
    RECENT,
    CONTINUE_WATCHING,
    CATEGORY,
    SEARCH,
    GUIDE,
    ON_NOW,
    REFRESH,
    SETTINGS
}

data class CategoryItem(
    val key: String,
    val title: String,
    val type: CategoryType,
    val count: Int? = null
)
