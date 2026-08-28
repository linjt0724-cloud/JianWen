package com.ljt.news.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        FeedEntity::class, ArticleEntity::class, DailyBriefEntity::class,
        KeywordEntity::class, HotItemEntity::class, CatalogMetaEntity::class,
        ArticleFtsEntity::class, TopicEntity::class, EventClusterEntity::class,
        BlockedKeywordEntity::class, BriefHistoryEntity::class,
    ],
    version = 12,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    abstract fun briefDao(): BriefDao
    abstract fun keywordDao(): KeywordDao
    abstract fun hotDao(): HotDao
    abstract fun catalogMetaDao(): CatalogMetaDao
    abstract fun topicDao(): TopicDao
    abstract fun eventClusterDao(): EventClusterDao
    abstract fun blockedDao(): BlockedKeywordDao
    abstract fun briefHistoryDao(): BriefHistoryDao

    companion object {
        /** V0.1.0 -> V0.2.0: images + translation columns, briefs typed, hot list table. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN imageUrl TEXT")
                db.execSQL("ALTER TABLE articles ADD COLUMN titleZh TEXT")
                db.execSQL("ALTER TABLE articles ADD COLUMN translationJson TEXT")
                db.execSQL("ALTER TABLE articles ADD COLUMN translatedAt INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_articles_category ON articles(category)")
                db.execSQL("ALTER TABLE daily_briefs ADD COLUMN briefType TEXT NOT NULL DEFAULT 'daily'")
                // unique(date) -> unique(date,briefType): rebuild table
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS daily_briefs_v2 (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "date TEXT NOT NULL, content TEXT NOT NULL, createdAt INTEGER NOT NULL, " +
                        "briefType TEXT NOT NULL DEFAULT 'daily')",
                )
                db.execSQL(
                    "INSERT INTO daily_briefs_v2 (id, date, content, createdAt, briefType) " +
                        "SELECT id, date, content, createdAt, 'daily' FROM daily_briefs",
                )
                db.execSQL("DROP TABLE daily_briefs")
                db.execSQL("ALTER TABLE daily_briefs_v2 RENAME TO daily_briefs")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_daily_briefs_date_briefType ON daily_briefs(date, briefType)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS hot_items (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "source TEXT NOT NULL, rank INTEGER NOT NULL, title TEXT NOT NULL, " +
                        "heat INTEGER, url TEXT NOT NULL, fetchedAt INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hot_items_source_rank ON hot_items(source, rank)")
            }
        }

        /** V0.2.2 -> V0.2.3: reading history + AI key points columns. */
        internal val MIGRATION_2_3_SQL = listOf(
            "ALTER TABLE articles ADD COLUMN openedAt INTEGER",
            "ALTER TABLE articles ADD COLUMN keyPoints TEXT",
        )

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_2_3_SQL.forEach { db.execSQL(it) }
            }
        }

        /**
         * V0.3.0 (Room v3 -> v4): source catalog architecture.
         * - feeds: user-override flags + soft-deprecation flag (all non-destructive defaults)
         * - new catalog_meta table for catalog bookkeeping.
         */
        internal val MIGRATION_3_4_SQL = listOf(
            "ALTER TABLE feeds ADD COLUMN nameCustom INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE feeds ADD COLUMN categoryCustom INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE feeds ADD COLUMN deprecated INTEGER NOT NULL DEFAULT 0",
            "CREATE TABLE IF NOT EXISTS catalog_meta (`key` TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(`key`))",
        )

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_3_4_SQL.forEach { db.execSQL(it) }
            }
        }

        /** V0.3.0 P3 (Room v4 -> v5): unified source type column. */
        internal val MIGRATION_4_5_SQL = listOf(
            "ALTER TABLE feeds ADD COLUMN sourceType TEXT NOT NULL DEFAULT 'RSS_ATOM'",
        )

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5_SQL.forEach { db.execSQL(it) }
            }
        }

        /**
         * V0.3.0 P4 (Room v5 -> v6): personal info layer.
         * - articles: readLater / note / highlightsJson (non-destructive)
         * - FTS4 virtual table over searchable article text (tokenize unicode61).
         */
        internal val MIGRATION_5_6_SQL = listOf(
            "ALTER TABLE articles ADD COLUMN readLater INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE articles ADD COLUMN note TEXT",
            "ALTER TABLE articles ADD COLUMN highlightsJson TEXT",
            // DDL mirrors Room's generated FTS4 table exactly (incl. backticks & tokenizer)
            "CREATE VIRTUAL TABLE IF NOT EXISTS `articles_fts` USING fts4(" +
                "`title`, `titleZh`, `feedName`, `summaryText`, `contentHtml`, tokenize=unicode61)",
        )

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_5_6_SQL.forEach { db.execSQL(it) }
            }
        }

        /** V0.3.0 P5 (Room v6 -> v7): topics table. */
        internal val MIGRATION_6_7_SQL = listOf(
            "CREATE TABLE IF NOT EXISTS topics (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "name TEXT NOT NULL, keywords TEXT NOT NULL, " +
                "enabled INTEGER NOT NULL DEFAULT 1, createdAt INTEGER NOT NULL)",
            "CREATE UNIQUE INDEX IF NOT EXISTS index_topics_name ON topics(name)",
        )

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_6_7_SQL.forEach { db.execSQL(it) }
            }
        }

        /** V0.3.0 P6 (Room v7 -> v8): event clusters table. */
        internal val MIGRATION_7_8_SQL = listOf(
            "CREATE TABLE IF NOT EXISTS event_clusters (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "title TEXT NOT NULL, articleIdsJson TEXT NOT NULL, sourcesJson TEXT NOT NULL, " +
                "firstAt INTEGER NOT NULL, lastAt INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS index_event_clusters_lastAt ON event_clusters(lastAt)",
        )

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_7_8_SQL.forEach { db.execSQL(it) }
            }
        }

        /** V0.3.0 P7 (Room v8 -> v9): feed hide flag + blocked keywords. */
        internal val MIGRATION_8_9_SQL = listOf(
            "ALTER TABLE feeds ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0",
            "CREATE TABLE IF NOT EXISTS blocked_keywords (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "keyword TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1)",
            "CREATE UNIQUE INDEX IF NOT EXISTS index_blocked_keywords_keyword ON blocked_keywords(keyword)",
        )

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_8_9_SQL.forEach { db.execSQL(it) }
            }
        }

        /** V0.3.2 P5 (Room v9 -> v10): topic exclude words (non-destructive ADD COLUMN). */
        internal val MIGRATION_9_10_SQL = listOf(
            "ALTER TABLE topics ADD COLUMN excludeKeywords TEXT NOT NULL DEFAULT ''",
        )

        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_9_10_SQL.forEach { db.execSQL(it) }
            }
        }

        /** V0.3.2 P6 (Room v10 -> v11): append-only brief history table. */
        internal val MIGRATION_10_11_SQL = listOf(
            "CREATE TABLE IF NOT EXISTS brief_history (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "briefType TEXT NOT NULL, content TEXT NOT NULL, " +
                "createdAt INTEGER NOT NULL, articleIdsJson TEXT NOT NULL)",
            "CREATE INDEX IF NOT EXISTS index_brief_history_createdAt ON brief_history(createdAt)",
        )

        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_10_11_SQL.forEach { db.execSQL(it) }
            }
        }

        /** V0.3.4: topic followed sources (non-destructive ADD COLUMN). */
        internal val MIGRATION_11_12_SQL = listOf(
            "ALTER TABLE topics ADD COLUMN sourceIds TEXT NOT NULL DEFAULT ''",
        )

        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_11_12_SQL.forEach { db.execSQL(it) }
            }
        }

        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "news.db",
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                        MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                        MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
                        MIGRATION_10_11, MIGRATION_11_12,
                    )
                    .build()
                    .also { instance = it }
            }
    }
}
