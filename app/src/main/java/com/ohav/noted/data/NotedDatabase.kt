package com.ohav.noted.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [NoteEntity::class, CategoryEntity::class, ReminderEntity::class, PlaceEntity::class, PlaceReminderEntity::class, ShadowEntity::class, MediaSyncEntity::class, TemplateEntity::class, NoteVersionEntity::class, OcrEntity::class], version = 15, exportSchema = false)
abstract class NotedDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun reminders(): ReminderDao
    abstract fun places(): PlaceDao
    abstract fun sync(): SyncDao
    abstract fun templates(): TemplateDao
    abstract fun versions(): VersionDao
    abstract fun ocr(): OcrDao

    companion object {
        /** v2: categories get an icon; the seeded ones keep the icons they always showed. */
        private val M1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN icon TEXT NOT NULL DEFAULT 'folder'")
                db.execSQL("UPDATE categories SET icon = id WHERE id IN ('home', 'work', 'ideas')")
            }
        }

        /** v3: time reminders (stage 6). */
        private val M2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reminders` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, `blockId` TEXT NOT NULL, " +
                        "`anchor` TEXT NOT NULL, `occ` TEXT NOT NULL, `zone` TEXT NOT NULL, `rule` TEXT NOT NULL, `until` TEXT, " +
                        "`fired` INTEGER NOT NULL, `snoozeAt` INTEGER, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_noteId` ON `reminders` (`noteId`)")
                db.execSQL("UPDATE notes SET reminderAt = NULL")
            }
        }

        /** v4: places and place reminders (stage 7). */
        private val M3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `places` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`lat` REAL NOT NULL, `lng` REAL NOT NULL, `radius` INTEGER NOT NULL, `address` TEXT NOT NULL, " +
                        "`position` REAL NOT NULL, `createdAt` INTEGER NOT NULL, `armIn` INTEGER NOT NULL, `armOut` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `place_reminders` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, `blockId` TEXT NOT NULL, " +
                        "`placeId` TEXT NOT NULL, `leave` INTEGER NOT NULL, `always` INTEGER NOT NULL, `days` TEXT NOT NULL, " +
                        "`fromMin` INTEGER, `toMin` INTEGER, `fired` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_place_reminders_noteId` ON `place_reminders` (`noteId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_place_reminders_placeId` ON `place_reminders` (`placeId`)")
            }
        }

        /** v5: cloud sync bookkeeping (stage 8). */
        private val M4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_shadows` (`id` TEXT NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `media_sync` (`name` TEXT NOT NULL, `owner` TEXT NOT NULL, `uploaded` INTEGER NOT NULL, PRIMARY KEY(`name`))")
            }
        }

        /** v6: subcategories. */
        private val M5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `categories` ADD COLUMN `parent` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v7: sharing (members, roles, who changed each line). */
        private val M6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `share` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v8: shared folders (a category's members, as [Share] JSON). */
        private val M7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `categories` ADD COLUMN `share` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v9: templates of my own (stage 10). */
        private val M8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `templates` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`blocks` TEXT NOT NULL, `color` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `position` REAL NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        /** v15: the text read out of pictures and PDFs. */
        private val M14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ocr` (`name` TEXT NOT NULL, `text` TEXT NOT NULL, `done` INTEGER NOT NULL, " +
                        "`tries` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`name`))"
                )
            }
        }

        /** v14: a pin that holds in one category only. */
        private val M13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `pinCat` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v13: earlier versions of notes. */
        private val M12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `versions` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, `at` INTEGER NOT NULL, " +
                        "`title` TEXT NOT NULL, `blocks` TEXT NOT NULL, `why` TEXT NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
            }
        }

        /** v10: reminders that stay in the shade (`sticky`), and a change stamp for syncing time reminders. */
        private val M11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `reminders` ADD COLUMN `ringOn` TEXT NOT NULL DEFAULT ''")
            }
        }
        private val M10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `reminders` ADD COLUMN `dropAfter` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `place_reminders` ADD COLUMN `dropAfter` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `places` ADD COLUMN `device` TEXT NOT NULL DEFAULT ''")
            }
        }

        private val M9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `reminders` ADD COLUMN `sticky` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `reminders` ADD COLUMN `at` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `place_reminders` ADD COLUMN `sticky` INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun create(context: Context): NotedDatabase =
            Room.databaseBuilder(context, NotedDatabase::class.java, "noted.db").addMigrations(M1_2, M2_3, M3_4, M4_5, M5_6, M6_7, M7_8, M8_9, M9_10, M10_11, M11_12, M12_13, M13_14, M14_15).build()
    }
}
