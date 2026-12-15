package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "glossary_entries")
data class GlossaryEntity(
    @PrimaryKey val id: String,
    val documentId: String = "global",
    val sourceTerm: String,
    val targetTerm: String,
    val sourceLanguage: String = "en",
    val targetLanguage: String = "bn",
    val notes: String = "",
    val approved: Boolean = true,
    val locked: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val pendingSync: Boolean = true
)
