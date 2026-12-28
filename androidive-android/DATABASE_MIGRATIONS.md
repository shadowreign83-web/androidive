# Androidive — Room Database Migration Strategy

## Current Schema History
- **Version 1 (Initial Release)**: Created `task_records` and `audit_events` tables.
- No earlier versions (`< 1`) exist in project history. No historical schemas were invented.

## Integrity Rules Enforced (Phase 3B)
1. `exportSchema = true` is enabled on `AndroidiveDatabase`.
2. KSP exports compiled JSON schemas to `app/schemas/` (`room.schemaLocation`, `room.incremental = true`, `room.generateKotlin = true`).
3. `app/schemas/` is wired into `androidTest` assets so `MigrationTestHelper` can load real compiler-generated schemas.
4. `.fallbackToDestructiveMigration()` has been **removed** from `DatabaseModule.provideDatabase(...)`.
5. All future schema changes MUST register explicit `Migration(from, to)` instances in `AndroidiveDatabaseMigrations.ALL`.
6. `AndroidiveDatabaseMigrations.validateChain(...)` verifies strictly forward-only, contiguous migrations.

## Adding a Future Migration (Example: v1 → v2)
1. Increment `AndroidiveDatabase.CURRENT_VERSION` from `1` to `2`.
2. Add `val MIGRATION_1_2 = object : Migration(1, 2) { ... }` to `AndroidiveDatabaseMigrations.ALL`.
3. Run `./gradlew :app:compileDebugKotlin` and commit the generated `app/schemas/.../2.json`.
4. Add a `MigrationTestHelper` test in `AndroidiveDatabaseMigrationTest` inserting v1 rows, running `MIGRATION_1_2`, and asserting all existing rows and new defaults remain intact.

## Current Blocker
Because JDK/Gradle/KSP are absent in the web sandbox, the compiler-computed `identityHash` for `1.json` has NOT been generated yet. Run `./gradlew :app:compileDebugKotlin` locally once and commit `app/schemas/com.androidive.core.database.AndroidiveDatabase/1.json`.
