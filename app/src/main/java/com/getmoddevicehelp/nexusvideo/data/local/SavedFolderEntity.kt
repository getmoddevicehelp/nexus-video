package com.getmoddevicehelp.nexusvideo.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_folders")
data class SavedFolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentFolderId: String? = null,
    val treeUri: String = "",
    val createdAt: Long
)
