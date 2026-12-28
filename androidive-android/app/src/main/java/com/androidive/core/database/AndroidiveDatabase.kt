package com.androidive.core.database

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "task_records")
data class TaskRecordEntity(
    @PrimaryKey val id: String,
    val title: String,
    val providerId: String,
    val modelId: String,
    val finalState: String,
    val createdAtMs: Long,
    val durationMs: Long
)

@Entity(tableName = "audit_events")
data class AuditEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val stage: String,
    val actionType: String,
    val outcome: String,
    val detail: String,
    val timestampMs: Long
)

@Dao
interface TaskRecordDao {
    @Query("SELECT * FROM task_records ORDER BY createdAtMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<TaskRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: TaskRecordEntity)

    @Query("DELETE FROM task_records")
    suspend fun clearAll()
}

@Dao
interface AuditEventDao {
    @Query("SELECT * FROM audit_events ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<AuditEventEntity>>

    @Insert
    suspend fun insert(event: AuditEventEntity)

    @Query("DELETE FROM audit_events")
    suspend fun clearAll()
}

@Database(
    entities = [TaskRecordEntity::class, AuditEventEntity::class],
    version = AndroidiveDatabase.CURRENT_VERSION,
    exportSchema = true
)
abstract class AndroidiveDatabase : RoomDatabase() {
    abstract fun taskRecordDao(): TaskRecordDao
    abstract fun auditEventDao(): AuditEventDao

    companion object {
        const val DB_NAME = "androidive.db"
        const val CURRENT_VERSION = 1
    }
}
