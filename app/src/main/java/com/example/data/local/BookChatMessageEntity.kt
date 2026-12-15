package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "book_chat_messages",
    indices = [Index(value = ["bookId", "createdAtMillis"])]
)
data class BookChatMessageEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val isUser: Boolean,
    val text: String,
    val citedPagesCsv: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    fun citedPagesList(): List<Int> =
        citedPagesCsv.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .distinct()
}
