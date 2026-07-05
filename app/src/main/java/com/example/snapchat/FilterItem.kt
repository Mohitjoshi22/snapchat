package com.example.snapchat

data class FilterItem(
    val filterType: FilterType,
    val name: String,
    var isSelected: Boolean = false
)