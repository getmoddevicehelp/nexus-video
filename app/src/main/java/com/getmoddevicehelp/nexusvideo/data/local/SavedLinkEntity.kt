package com.getmoddevicehelp.nexusvideo.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_links")
data class SavedLinkEntity(
    @PrimaryKey val id: String,
    val folderId: String,
    val url: String,
    val title: String,
    val formatName: String,
    val savedAt: Long
)
