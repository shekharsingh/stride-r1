package app.readshelf.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [LibraryItem::class, ReadingSession::class, Tombstone::class, Quote::class], version = 4, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun sessions(): SessionDao
    abstract fun tombstones(): TombstoneDao
    abstract fun quotes(): QuoteDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "readshelf.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build().also { instance = it }
        }
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE items ADD COLUMN viewCount INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE items ADD COLUMN lastViewedAt INTEGER")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        listOf("review TEXT", "tags TEXT", "series TEXT", "seriesNumber REAL", "lentTo TEXT", "lentAt INTEGER", "finishedAt INTEGER")
            .forEach { db.execSQL("ALTER TABLE items ADD COLUMN $it") }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `quotes` (`id` TEXT NOT NULL, `itemId` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                "`page` INTEGER, `type` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`itemId`) REFERENCES `items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotes_itemId` ON `quotes` (`itemId`)")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        listOf("aiSummary TEXT", "aiLearnings TEXT", "aiUpdatedAt INTEGER", "notionPageId TEXT")
            .forEach { db.execSQL("ALTER TABLE items ADD COLUMN $it") }
    }
}
