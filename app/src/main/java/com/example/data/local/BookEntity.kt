package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String = "",
    val localFilePath: String = "",
    val coverThumbnailPath: String = "",
    val totalPages: Int = 1,
    val currentPage: Int = 0,
    val bookmarkedPagesCsv: String = "",
    val lastOpenedAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val pendingSync: Boolean = true,
    val shelfName: String = "",
    val isFavorite: Boolean = false
) {
    fun bookmarkedPageList(): List<Int> =
        bookmarkedPagesCsv
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .distinct()
            .sorted()

    val progressFraction: Float
        get() = if (totalPages <= 1) 1f else ((currentPage + 1).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)

    val isCompleted: Boolean
        get() = totalPages > 0 && (currentPage + 1) >= totalPages

    val isEpub: Boolean
        get() = localFilePath.endsWith(".epub", ignoreCase = true)

    val hasLocalPdf: Boolean
        get() = localFilePath.isNotBlank() && !isEpub

    val hasLocalBookFile: Boolean
        get() = localFilePath.isNotBlank()

    val hasCoverThumbnail: Boolean
        get() = coverThumbnailPath.isNotBlank()
}
