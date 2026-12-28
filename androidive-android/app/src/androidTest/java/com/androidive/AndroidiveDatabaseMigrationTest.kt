package com.androidive

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidive.core.database.AndroidiveDatabase
import com.androidive.core.database.AndroidiveDatabaseMigrations
import com.androidive.core.database.AuditEventEntity
import com.androidive.core.database.TaskRecordEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Room database integrity and migration tests.
 *
 * Requires an Android device/emulator and the KSP-generated schema JSON in
 * `app/schemas/com.androidive.core.database.AndroidiveDatabase/1.json`
 * (produced on the first `./gradlew :app:compileDebugKotlin` run).
 */
@RunWith(AndroidJUnit4::class)
class AndroidiveDatabaseMigrationTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AndroidiveDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun freshDatabaseCreatesTablesAndPreservesRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AndroidiveDatabase::class.java).build()
        try {
            val task = TaskRecordEntity(
                id = "task_p3b_1",
                title = "Inspect settings screen",
                providerId = "gemini-live",
                modelId = "gemini-2.0-flash-exp",
                finalState = "DISCONNECTED",
                createdAtMs = 1_700_000_000_000L,
                durationMs = 4_200L
            )
            val event = AuditEventEntity(
                sessionId = "task_p3b_1",
                stage = "OBSERVE",
                actionType = "HighlightElement",
                outcome = "ALLOWED",
                detail = "Highlighted Wi-Fi row in Guide mode",
                timestampMs = 1_700_000_001_000L
            )

            db.taskRecordDao().upsert(task)
            db.auditEventDao().insert(event)

            val savedTasks = db.taskRecordDao().observeRecent().first()
            val savedEvents = db.auditEventDao().observeRecent().first()

            assertEquals(1, savedTasks.size)
            assertEquals("task_p3b_1", savedTasks.first().id)
            assertEquals("Inspect settings screen", savedTasks.first().title)

            assertEquals(1, savedEvents.size)
            assertEquals("OBSERVE", savedEvents.first().stage)
            assertEquals("ALLOWED", savedEvents.first().outcome)
        } finally {
            db.close()
        }
    }

    @Test
    fun schemaExportedVersionMatchesCurrentAndValidatesRegisteredMigrations() {
        val dbName = "androidive_migration_test.db"
        migrationHelper.createDatabase(dbName, 1).use { sqliteDb ->
            sqliteDb.execSQL(
                """
                INSERT INTO task_records (id, title, providerId, modelId, finalState, createdAtMs, durationMs)
                VALUES ('mig_1', 'Pre-upgrade task', 'gemini-live', 'gemini-2.0-flash-exp', 'COMPLETED', 1700000000000, 1000)
                """.trimIndent()
            )
        }

        // Validates schema integrity and executes all registered non-destructive migrations.
        migrationHelper.runMigrationsAndValidate(
            dbName,
            AndroidiveDatabase.CURRENT_VERSION,
            true,
            *AndroidiveDatabaseMigrations.ALL
        ).use { validated ->
            validated.query("SELECT id, title FROM task_records WHERE id = 'mig_1'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("mig_1", cursor.getString(0))
                assertEquals("Pre-upgrade task", cursor.getString(1))
            }
        }
    }
}
