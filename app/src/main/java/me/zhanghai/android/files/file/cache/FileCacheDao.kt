/*
 * Copyright (c) 2026 eetufin92 <eetufin92@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.file.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface FileCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<FileCacheEntity>)

    @Query("DELETE FROM file_cache WHERE parent_path = :parentPath")
    suspend fun deleteByParentPath(parentPath: String)

    @Transaction
    suspend fun replaceDirectory(parentPath: String, entities: List<FileCacheEntity>) {
        deleteByParentPath(parentPath)
        insertAll(entities)
    }

    @Query("SELECT COUNT(*) FROM file_cache")
    suspend fun getCount(): Int

    @Query("SELECT * FROM file_cache WHERE path = :path")
    suspend fun getByPath(path: String): FileCacheEntity?

    // deleteByServerId removed since we drop the database file directly.

    @Query("DELETE FROM file_cache WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("""
        SELECT fc.* FROM file_cache AS fc
        JOIN file_search AS fs ON fc.id = fs.rowid
        WHERE fs.name MATCH :query
        AND (fc.path = :pathPrefix OR fc.path LIKE :pathPrefix || '/%')
    """)
    suspend fun searchByName(query: String, pathPrefix: String): List<FileCacheEntity>
    
    // clear removed since we drop the database file directly.
}
