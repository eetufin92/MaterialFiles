/*
 * Copyright (c) 2026 eetufin92 <eetufin92@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.app

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import me.zhanghai.android.files.file.cache.FileCacheDao
import me.zhanghai.android.files.file.cache.FileCacheEntity
import me.zhanghai.android.files.file.cache.FileSearchEntity

@Database(
    entities = [FileCacheEntity::class, FileSearchEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun fileCacheDao(): FileCacheDao

    companion object {
        private val instances = java.util.concurrent.ConcurrentHashMap<Long, AppDatabase>()

        fun getInstance(serverId: Long): AppDatabase =
            instances.getOrPut(serverId) {
                Room.databaseBuilder(application, AppDatabase::class.java, "materialfiles_cache_$serverId.db")
                    .fallbackToDestructiveMigration(true)
                    .build()
            }

        fun deleteDatabase(serverId: Long) {
            instances.remove(serverId)?.close()
            application.deleteDatabase("materialfiles_cache_$serverId.db")
        }

        fun clearAllDatabases() {
            instances.values.forEach { it.close() }
            instances.clear()
            val dbDir = application.getDatabasePath("dummy").parentFile
            if (dbDir != null && dbDir.exists()) {
                dbDir.listFiles { file ->
                    file.name.startsWith("materialfiles_cache_")
                }?.forEach { it.delete() }
            }
        }
    }
}
