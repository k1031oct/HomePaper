package app.homepaper.prototype.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DocumentEntity::class,
        FactEntity::class,
        ContactEntity::class,
        ScheduleRuleEntity::class,
        ScheduleExceptionEntity::class,
        FeedbackMemoEntity::class,
        MunicipalityCatalogEntity::class,
        MunicipalityPackCacheEntity::class,
        MunicipalitySubscriptionEntity::class,
        SourceCatalogShardCacheEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class HomePaperDatabase : RoomDatabase() {
    abstract fun dao(): HomePaperDao

    companion object {
        @Volatile
        private var instance: HomePaperDatabase? = null

        /**
         * Non-destructive migration from v2 -> v3.
         * Preserves all existing OCR documents, facts, contacts, schedule rules, exceptions, and memos.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Add provenance columns to schedule_rules with safe defaults
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN sourceType TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN municipalityId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN areaId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN municipalityRuleKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN packVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN isUserModified INTEGER NOT NULL DEFAULT 0")

                // Backfill provenance for existing v2 rows so OCR and dummy rules are accurately classified
                db.execSQL("UPDATE schedule_rules SET sourceType = 'DUMMY' WHERE isDummy = 1")
                db.execSQL("UPDATE schedule_rules SET sourceType = 'OCR' WHERE isDummy = 0 AND documentId IS NOT NULL")

                // 2. Create municipality catalog cache table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `municipality_catalog_cache` (
                        `municipalityId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `prefecture` TEXT NOT NULL,
                        `isFictional` INTEGER NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `licenseName` TEXT NOT NULL,
                        `licenseUrl` TEXT NOT NULL,
                        `validFrom` TEXT NOT NULL,
                        `validTo` TEXT NOT NULL,
                        `lastVerifiedAt` TEXT NOT NULL,
                        `packVersion` INTEGER NOT NULL,
                        `packHash` TEXT NOT NULL,
                        `exceptionsIncluded` INTEGER NOT NULL,
                        `updateStatus` TEXT NOT NULL,
                        `areaCount` INTEGER NOT NULL,
                        `fetchedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`municipalityId`)
                    )
                    """.trimIndent()
                )

                // 3. Create municipality packs cache table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `municipality_packs_cache` (
                        `municipalityId` TEXT NOT NULL,
                        `packVersion` INTEGER NOT NULL,
                        `packHash` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `updatedAt` TEXT NOT NULL,
                        `fetchedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`municipalityId`)
                    )
                    """.trimIndent()
                )

                // 4. Create municipality subscriptions table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `municipality_subscriptions` (
                        `municipalityId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `isFictional` INTEGER NOT NULL,
                        `areaId` TEXT NOT NULL,
                        `areaName` TEXT NOT NULL,
                        `installedPackVersion` INTEGER NOT NULL,
                        `installedPackHash` TEXT NOT NULL,
                        `lastCheckedEpochMillis` INTEGER NOT NULL,
                        `installedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`municipalityId`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Non-destructive migration from v3 -> v4.
         * Preserves all existing OCR/manual/municipality data while adding monthParity support
         * and Room caching for the national official source catalog (manifest + 47 shards).
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN monthParity TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_catalog_shards_cache` (
                        `docId` TEXT NOT NULL,
                        `prefectureCode` TEXT NOT NULL,
                        `prefecture` TEXT NOT NULL,
                        `municipalityCount` INTEGER NOT NULL,
                        `schemaVersion` INTEGER NOT NULL,
                        `generatedAt` TEXT NOT NULL,
                        `sha256` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `fetchedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`docId`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Non-destructive migration from v4 -> v5.
         * Adds specificMonthsCsv & monthNthOverridesCsv for extended schemaVersion 2 rules,
         * and municipalityCode on municipality_catalog_cache for generalized 6-digit matching.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN specificMonthsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE schedule_rules ADD COLUMN monthNthOverridesCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE municipality_catalog_cache ADD COLUMN municipalityCode TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): HomePaperDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HomePaperDatabase::class.java,
                    "homepaper_local.db",
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
