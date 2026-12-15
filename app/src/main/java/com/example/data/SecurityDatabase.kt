package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "scan_history")
data class ScanHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long,
    val securityScore: Int,
    val filesScanned: Int,
    val appsScanned: Int,
    val threatsDetected: Int,
    val junkCleanedBytes: Long,
    val verdictTitle: String
)

@Entity(tableName = "quarantine_items")
data class QuarantineItemEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val originalPath: String,
    val quarantinePath: String,
    val sha256: String,
    val sizeBytes: Long,
    val categoryName: String,
    val severityName: String,
    val description: String,
    val quarantinedAt: Long
)

@Dao
interface ScanHistoryDao {
    @Query("SELECT * FROM scan_history ORDER BY timestamp DESC LIMIT 25")
    fun observeHistory(): Flow<List<ScanHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(item: ScanHistoryEntity)

    @Query("DELETE FROM scan_history")
    suspend fun clearHistory()
}

@Dao
interface QuarantineDao {
    @Query("SELECT * FROM quarantine_items ORDER BY quarantinedAt DESC")
    fun observeQuarantined(): Flow<List<QuarantineItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: QuarantineItemEntity)

    @Query("DELETE FROM quarantine_items WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [ScanHistoryEntity::class, QuarantineItemEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SecurityDatabase : RoomDatabase() {
    abstract fun scanHistoryDao(): ScanHistoryDao
    abstract fun quarantineDao(): QuarantineDao

    companion object {
        @Volatile
        private var INSTANCE: SecurityDatabase? = null

        fun getInstance(context: Context): SecurityDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SecurityDatabase::class.java,
                    "shield_guard_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
