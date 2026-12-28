package com.androidive.core.database

import androidx.room.migration.Migration

/**
 * Explicit, data-preserving Room migrations for [AndroidiveDatabase].
 *
 * Current schema history:
 * - Version 1: Initial release schema (`task_records`, `audit_events`).
 *
 * Policy:
 * - Never enable `fallbackToDestructiveMigration()`.
 * - Every future schema bump MUST add a concrete `Migration(n, n + 1)` object here,
 *   export the new JSON schema via KSP into `app/schemas/`, and verify data preservation
 *   in `AndroidiveDatabaseMigrationTest`.
 */
object AndroidiveDatabaseMigrations {
    val ALL: Array<Migration> = emptyArray()

    /**
     * Validates that registered migrations are strictly forward-only, unique, and contiguous
     * up to [targetVersion]. Callable from pure JVM unit tests.
     */
    fun validateChain(
        migrations: Array<Migration> = ALL,
        targetVersion: Int = AndroidiveDatabase.CURRENT_VERSION
    ): Boolean {
        if (targetVersion < 1) return false
        if (migrations.isEmpty()) return targetVersion == 1
        val sorted = migrations.sortedBy { it.startVersion }
        if (sorted.any { it.endVersion <= it.startVersion }) return false
        for (i in 0 until sorted.size - 1) {
            if (sorted[i].endVersion != sorted[i + 1].startVersion) return false
        }
        return sorted.last().endVersion == targetVersion
    }
}
