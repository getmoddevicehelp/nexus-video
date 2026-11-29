package com.getmoddevicehelp.nexusvideo.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface StreamHistoryDao {

    @Query("SELECT * FROM stream_history ORDER BY lastPlayedAt DESC")
    fun observeAll(): Flow<List<StreamHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: StreamHistoryEntity)

    @Query("DELETE FROM stream_history WHERE url = :url")
    suspend fun deleteByUrl(url: String)
}
