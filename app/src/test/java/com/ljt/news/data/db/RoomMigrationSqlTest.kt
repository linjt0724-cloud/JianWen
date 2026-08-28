package com.ljt.news.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DEF-104: Room 2->3 migration contract test (JVM, runnable).
 *
 * Verifies the exact, non-destructive SQL that [AppDatabase.MIGRATION_2_3] executes.
 * This guards the migration code path directly: it must add exactly the two new columns
 * (openedAt / keyPoints) and must never DROP / DELETE / rebuild the table (which would lose data).
 *
 * NOTE: Full runtime data-preservation (inserting rows at v2, migrating, asserting they survive)
 * requires an Android device / emulator and is verified under device acceptance — see HANDOFF.
 * This test covers the migration *operations*, which is the part most likely to regress.
 */
class RoomMigrationSqlTest {

    @Test
    fun `migration 2 to 3 adds exactly openedAt and keyPoints`() {
        val sql = AppDatabase.MIGRATION_2_3_SQL
        assertEquals(2, sql.size)
        assertTrue(sql.any { it.matches(Regex("ALTER\\s+TABLE\\s+articles\\s+ADD\\s+COLUMN\\s+openedAt\\s+INTEGER", RegexOption.IGNORE_CASE)) })
        assertTrue(sql.any { it.matches(Regex("ALTER\\s+TABLE\\s+articles\\s+ADD\\s+COLUMN\\s+keyPoints\\s+TEXT", RegexOption.IGNORE_CASE)) })
    }

    @Test
    fun `migration 2 to 3 is non-destructive`() {
        AppDatabase.MIGRATION_2_3_SQL.forEach { stmt ->
            assertFalse("migration must not drop data: $stmt", stmt.contains("DROP", ignoreCase = true))
            assertFalse("migration must not delete data: $stmt", stmt.contains("DELETE", ignoreCase = true))
            assertFalse("migration must not rebuild table: $stmt", stmt.contains("RENAME", ignoreCase = true))
            assertTrue("migration must be an ADD COLUMN: $stmt", stmt.startsWith("ALTER TABLE", ignoreCase = true))
        }
    }

    @Test
    fun `migration targets the articles table only`() {
        AppDatabase.MIGRATION_2_3_SQL.forEach { stmt ->
            assertTrue(stmt.contains("articles", ignoreCase = true))
        }
    }

    // ---------- V0.3.2: v9->v10 (topics.excludeKeywords) and v10->v11 (brief_history) ----------

    @Test
    fun `migration 9 to 10 adds exactly topics excludeKeywords`() {
        val sql = AppDatabase.MIGRATION_9_10_SQL
        assertEquals(1, sql.size)
        assertTrue(
            sql.single().matches(
                Regex("ALTER\\s+TABLE\\s+topics\\s+ADD\\s+COLUMN\\s+excludeKeywords\\s+TEXT\\s+NOT\\s+NULL\\s+DEFAULT\\s+''", RegexOption.IGNORE_CASE),
            ),
        )
    }

    @Test
    fun `migration 9 to 10 is non-destructive`() {
        AppDatabase.MIGRATION_9_10_SQL.forEach { stmt ->
            assertFalse("must not drop data: $stmt", stmt.contains("DROP", ignoreCase = true))
            assertFalse("must not delete data: $stmt", stmt.contains("DELETE", ignoreCase = true))
            assertFalse("must not rebuild: $stmt", stmt.contains("RENAME", ignoreCase = true))
        }
    }

    @Test
    fun `migration 10 to 11 creates brief history table and index only`() {
        val sql = AppDatabase.MIGRATION_10_11_SQL
        assertEquals(2, sql.size)
        assertTrue(sql.any { Regex("CREATE\\s+TABLE\\s+IF\\s+NOT\\s+EXISTS\\s+brief_history", RegexOption.IGNORE_CASE).containsMatchIn(it) })
        assertTrue(sql.any { Regex("CREATE\\s+INDEX\\s+IF\\s+NOT\\s+EXISTS\\s+index_brief_history_createdAt", RegexOption.IGNORE_CASE).containsMatchIn(it) })
        sql.forEach { stmt ->
            assertFalse("must not drop data: $stmt", stmt.contains("DROP", ignoreCase = true))
            assertFalse("must not delete data: $stmt", stmt.contains("DELETE", ignoreCase = true))
            assertFalse("must not touch existing tables: $stmt", stmt.contains("ALTER TABLE", ignoreCase = true))
        }
    }
}
