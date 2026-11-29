package com.getmoddevicehelp.nexusvideo.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "stream_history")
data class StreamHistoryEntity(
    @PrimaryKey val url: String,
    val title: String,
    val formatName: String,
    val lastPlayedAt: Long
)
