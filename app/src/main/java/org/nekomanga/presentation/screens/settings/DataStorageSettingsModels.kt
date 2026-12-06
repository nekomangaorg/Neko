package org.nekomanga.presentation.screens.settings

import androidx.compose.runtime.Immutable

@Immutable
data class StorageUsageUiModel(
    val path: String,
    val availableSpaceText: String,
    val totalSpaceText: String,
    val usedRatio: Float,
)

@Immutable
data class CacheData(
    val parentCacheSize: String = "",
    val chapterDiskCacheSize: String = "",
    val coverCacheSize: String = "",
    val customCoverCacheSize: String = "",
    val onlineCoverCacheSize: String = "",
    val imageCacheSize: String = "",
    val networkCacheSize: String = "",
    val tempFileCacheSize: String = "",
)
