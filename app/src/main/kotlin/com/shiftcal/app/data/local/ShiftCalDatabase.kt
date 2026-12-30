package com.shiftcal.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface ShiftCalDao {
    // Shift Presets (active only for UI, full list for sync)
    @Query("SELECT * FROM shift_presets WHERE deleted = 0 ORDER BY sortOrder ASC, id ASC")
    fun observePresets(): Flow<List<ShiftPresetEntity>>

    @Query("SELECT * FROM shift_presets WHERE deleted = 0 ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllPresets(): List<ShiftPresetEntity>

    @Query("SELECT * FROM shift_presets")
    suspend fun getAllPresetsForSync(): List<ShiftPresetEntity>

    @Query("SELECT * FROM shift_presets WHERE id = :id")
    suspend fun getPresetById(id: Long): ShiftPresetEntity?

    @Query("SELECT * FROM shift_presets WHERE syncId = :syncId LIMIT 1")
    suspend fun getPresetBySyncId(syncId: String): ShiftPresetEntity?

    @Upsert
    suspend fun upsertPreset(preset: ShiftPresetEntity): Long

    @Query("UPDATE shift_presets SET deleted = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun softDeletePreset(id: Long, updatedAt: Long)

    // Shift Assignments
    @Query("SELECT * FROM shift_assignments WHERE deleted = 0 AND dateEpochDay BETWEEN :startEpochDay AND :endEpochDay ORDER BY dateEpochDay ASC")
    fun observeAssignmentsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<ShiftAssignmentEntity>>

    @Query("SELECT * FROM shift_assignments WHERE deleted = 0 AND dateEpochDay BETWEEN :startEpochDay AND :endEpochDay ORDER BY dateEpochDay ASC")
    suspend fun getAssignmentsInRange(startEpochDay: Long, endEpochDay: Long): List<ShiftAssignmentEntity>

    @Query("SELECT * FROM shift_assignments")
    suspend fun getAllAssignmentsForSync(): List<ShiftAssignmentEntity>

    @Query("SELECT * FROM shift_assignments WHERE dateEpochDay = :epochDay")
    suspend fun getAssignmentForDate(epochDay: Long): ShiftAssignmentEntity?

    @Query("SELECT * FROM shift_assignments WHERE dateEpochDay = :epochDay AND deleted = 0")
    suspend fun getActiveAssignmentForDate(epochDay: Long): ShiftAssignmentEntity?

    @Upsert
    suspend fun upsertAssignment(assignment: ShiftAssignmentEntity)

    @Query(
        """
        UPDATE shift_assignments
        SET presetId = NULL, presetSyncId = NULL, customName = NULL, customShortCode = NULL,
            customColorArgb = NULL, customStartMinute = NULL, customEndMinute = NULL,
            customIsAllDay = 0, customIsOvernight = 0, secondaryTagName = NULL,
            secondaryTagCode = NULL, secondaryTagColorArgb = NULL, notes = '',
            deleted = 1, updatedAt = :updatedAt
        WHERE dateEpochDay = :epochDay
        """,
    )
    suspend fun softDeleteAssignmentForDate(epochDay: Long, updatedAt: Long)

    @Query("UPDATE shift_assignments SET presetId = NULL, presetSyncId = NULL, updatedAt = :updatedAt WHERE presetId = :presetId")
    suspend fun detachPresetFromAssignments(presetId: Long, updatedAt: Long)

    // Secondary Tags
    @Query("SELECT * FROM secondary_tags WHERE deleted = 0 ORDER BY id ASC")
    fun observeSecondaryTags(): Flow<List<SecondaryTagEntity>>

    @Query("SELECT * FROM secondary_tags WHERE deleted = 0 ORDER BY id ASC")
    suspend fun getAllSecondaryTags(): List<SecondaryTagEntity>

    @Query("SELECT * FROM secondary_tags")
    suspend fun getAllSecondaryTagsForSync(): List<SecondaryTagEntity>

    @Query("SELECT * FROM secondary_tags WHERE id = :id")
    suspend fun getSecondaryTagById(id: Long): SecondaryTagEntity?

    @Query("SELECT * FROM secondary_tags WHERE syncId = :syncId LIMIT 1")
    suspend fun getSecondaryTagBySyncId(syncId: String): SecondaryTagEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSecondaryTag(tag: SecondaryTagEntity): Long

    @Query("UPDATE secondary_tags SET deleted = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun softDeleteSecondaryTag(id: Long, updatedAt: Long)

    // Local / NAS Events (returns both in-window one-off events and active recurring series)
    @Query(
        """
        SELECT * FROM local_events
        WHERE deleted = 0 AND (
            (recurrenceRule IS NULL AND endMillis >= :startMillis AND startMillis <= :endMillis)
            OR
            (recurrenceRule IS NOT NULL AND startMillis <= :endMillis AND (recurrenceUntilMillis IS NULL OR recurrenceUntilMillis >= :startMillis))
        )
        ORDER BY isAllDay DESC, startMillis ASC
        """,
    )
    fun observeEventsInRange(startMillis: Long, endMillis: Long): Flow<List<LocalEventEntity>>

    @Query(
        """
        SELECT * FROM local_events
        WHERE deleted = 0 AND (
            (recurrenceRule IS NULL AND endMillis >= :startMillis AND startMillis <= :endMillis)
            OR
            (recurrenceRule IS NOT NULL AND startMillis <= :endMillis AND (recurrenceUntilMillis IS NULL OR recurrenceUntilMillis >= :startMillis))
        )
        ORDER BY isAllDay DESC, startMillis ASC
        """,
    )
    suspend fun getEventsInRange(startMillis: Long, endMillis: Long): List<LocalEventEntity>

    @Query("SELECT * FROM local_events WHERE deleted = 0 AND recurrenceRule IS NOT NULL ORDER BY title ASC")
    fun observeRecurringEvents(): Flow<List<LocalEventEntity>>

    @Query("SELECT * FROM local_events")
    suspend fun getAllEventsForSync(): List<LocalEventEntity>

    @Query("SELECT * FROM local_events WHERE id = :id")
    suspend fun getEventById(id: Long): LocalEventEntity?

    @Query("SELECT * FROM local_events WHERE syncId = :syncId LIMIT 1")
    suspend fun getEventBySyncId(syncId: String): LocalEventEntity?

    @Upsert
    suspend fun upsertEvent(event: LocalEventEntity): Long

    @Query("UPDATE local_events SET deleted = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun softDeleteEvent(id: Long, updatedAt: Long)

    // Pending changes count since last NAS sync
    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM shift_presets WHERE updatedAt > :sinceMillis) +
            (SELECT COUNT(*) FROM secondary_tags WHERE updatedAt > :sinceMillis) +
            (SELECT COUNT(*) FROM shift_assignments WHERE updatedAt > :sinceMillis) +
            (SELECT COUNT(*) FROM local_events WHERE updatedAt > :sinceMillis)
        """,
    )
    suspend fun countModifiedSince(sinceMillis: Long): Int
}

@Database(
    entities = [
        ShiftPresetEntity::class,
        ShiftAssignmentEntity::class,
        SecondaryTagEntity::class,
        LocalEventEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class ShiftCalDatabase : RoomDatabase() {
    abstract fun dao(): ShiftCalDao

    companion object {
        @Volatile
        private var INSTANCE: ShiftCalDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_events ADD COLUMN recurrenceRule TEXT")
                db.execSQL("ALTER TABLE local_events ADD COLUMN recurrenceUntilMillis INTEGER")
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                // 1. shift_presets: add syncId, updatedAt, deleted
                db.execSQL("ALTER TABLE shift_presets ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE shift_presets ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT $now")
                db.execSQL("ALTER TABLE shift_presets ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE shift_presets SET syncId = 'legacy-preset-' || id WHERE syncId = ''")

                // 2. shift_assignments: add presetSyncId, updatedAt, deleted
                db.execSQL("ALTER TABLE shift_assignments ADD COLUMN presetSyncId TEXT")
                db.execSQL("ALTER TABLE shift_assignments ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT $now")
                db.execSQL("ALTER TABLE shift_assignments ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE shift_assignments SET presetSyncId = 'legacy-preset-' || presetId WHERE presetId IS NOT NULL",
                )

                // 3. secondary_tags: add syncId, updatedAt, deleted
                db.execSQL("ALTER TABLE secondary_tags ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE secondary_tags ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT $now")
                db.execSQL("ALTER TABLE secondary_tags ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE secondary_tags SET syncId = 'legacy-tag-' || id WHERE syncId = ''")

                // 4. local_events table for 100% private local + NAS events
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        syncId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        location TEXT NOT NULL,
                        startMillis INTEGER NOT NULL,
                        endMillis INTEGER NOT NULL,
                        isAllDay INTEGER NOT NULL,
                        colorArgb INTEGER NOT NULL,
                        reminderMinutes INTEGER,
                        updatedAt INTEGER NOT NULL,
                        deleted INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        fun getInstance(context: Context): ShiftCalDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ShiftCalDatabase::class.java,
                    "shiftcal.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
