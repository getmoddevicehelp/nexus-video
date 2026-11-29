package com.getmoddevicehelp.nexusvideo.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query("SELECT * FROM saved_folders ORDER BY createdAt ASC")
    fun observeFolders(): Flow<List<SavedFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: SavedFolderEntity)

    @Query("DELETE FROM saved_folders WHERE id = :folderId OR parentFolderId = :folderId")
    suspend fun deleteFolderAndChildren(folderId: String)

    @Query("SELECT * FROM saved_links ORDER BY savedAt DESC")
    fun observeSavedLinks(): Flow<List<SavedLinkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedLink(link: SavedLinkEntity)

    @Query("DELETE FROM saved_links WHERE id = :linkId")
    suspend fun deleteSavedLink(linkId: String)

    @Query("DELETE FROM saved_links WHERE folderId = :folderId")
    suspend fun deleteLinksInFolder(folderId: String)
}
