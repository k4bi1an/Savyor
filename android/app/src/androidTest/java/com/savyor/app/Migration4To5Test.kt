package com.savyor.app

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.savyor.app.data.local.SavyorDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration4To5Test {

    @Test
    fun migrationPreservesExistingReelsSetsDefaultPlatformAndKeepsFts4Working() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "test_migration_4_to_7.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `reels` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `shortcode` TEXT NOT NULL,
                            `original_url` TEXT NOT NULL,
                            `clean_url` TEXT NOT NULL,
                            `creator` TEXT NOT NULL,
                            `source_language` TEXT NOT NULL,
                            `title` TEXT NOT NULL,
                            `summary` TEXT NOT NULL,
                            `category` TEXT NOT NULL,
                            `tags` TEXT NOT NULL,
                            `transcript` TEXT NOT NULL,
                            `original_transcript` TEXT,
                            `key_takeaways` TEXT NOT NULL,
                            `key_moments` TEXT NOT NULL,
                            `structured_content` TEXT NOT NULL,
                            `extracted_resources` TEXT NOT NULL,
                            `caveats` TEXT NOT NULL,
                            `use_when` TEXT NOT NULL,
                            `thumbnail_path` TEXT,
                            `user_note` TEXT NOT NULL,
                            `visual_memory` TEXT NOT NULL,
                            `is_starred` INTEGER NOT NULL,
                            `status` TEXT NOT NULL,
                            `processing_state` TEXT NOT NULL,
                            `error_message` TEXT,
                            `created_at` INTEGER NOT NULL,
                            `updated_at` INTEGER NOT NULL,
                            `yt_dlp_duration_ms` INTEGER DEFAULT NULL,
                            `frame_extract_duration_ms` INTEGER DEFAULT NULL,
                            `ai_analysis_duration_ms` INTEGER DEFAULT NULL,
                            `total_processing_duration_ms` INTEGER DEFAULT NULL,
                            `video_duration_sec` INTEGER DEFAULT NULL,
                            `downloaded_video_bytes` INTEGER DEFAULT NULL,
                            `cover_size_bytes` INTEGER DEFAULT NULL,
                            `frames_extracted_count` INTEGER DEFAULT NULL,
                            `links_extracted_count` INTEGER DEFAULT NULL,
                            `ai_model_used` TEXT DEFAULT NULL,
                            `processing_error` TEXT DEFAULT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE VIRTUAL TABLE IF NOT EXISTS `reels_fts` USING FTS4(`title` TEXT NOT NULL, `summary` TEXT NOT NULL, `transcript` TEXT NOT NULL, `original_transcript` TEXT, `tags` TEXT NOT NULL, `creator` TEXT NOT NULL, `structured_content` TEXT NOT NULL, `user_note` TEXT NOT NULL, `visual_memory` TEXT NOT NULL, content=`reels`)"
                    )
                    db.execSQL(
                        """
                        INSERT INTO `reels` (`shortcode`,`original_url`,`clean_url`,`creator`,`source_language`,`title`,`summary`,`category`,`tags`,`transcript`,`key_takeaways`,`key_moments`,`structured_content`,`extracted_resources`,`caveats`,`use_when`,`user_note`,`visual_memory`,`is_starred`,`status`,`processing_state`,`created_at`,`updated_at`)
                        VALUES ('MIG_REEL_1','https://instagram.com/reel/MIG_REEL_1/','https://www.instagram.com/reel/MIG_REEL_1/','chef_sam','English','Crispy Chili Oil','How to infuse chili oil with garlic.','Recipes & Cooking','["chili"]','[0:00] Heat oil','[]','[]','{}','[]','[]','','Personal spice tweak','Red wok in kitchen',0,'UNREAD','COMPLETED',1000,1000)
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO `reels_fts` (`docid`,`title`,`summary`,`transcript`,`original_transcript`,`tags`,`creator`,`structured_content`,`user_note`,`visual_memory`)
                        SELECT `id`,`title`,`summary`,`transcript`,`original_transcript`,`tags`,`creator`,`structured_content`,`user_note`,`visual_memory` FROM `reels`
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase

        // Migrate cleanly v4 -> v5 -> v6 -> v7 (where source_platform & duration_seconds live in v3.0)
        SavyorDatabase.MIGRATION_4_5.migrate(db)
        SavyorDatabase.MIGRATION_5_6.migrate(db)
        SavyorDatabase.MIGRATION_6_7.migrate(db)

        val cursor = db.query("SELECT shortcode, title, source_platform, duration_seconds FROM reels WHERE shortcode = 'MIG_REEL_1'")
        assertTrue("Existing reel row must survive migration", cursor.moveToFirst())
        assertEquals("MIG_REEL_1", cursor.getString(0))
        assertEquals("Crispy Chili Oil", cursor.getString(1))
        assertEquals("INSTAGRAM", cursor.getString(2))
        assertTrue("duration_seconds must default to NULL", cursor.isNull(3))
        cursor.close()

        // Verify FTS4 index still matches existing rows
        val ftsCursor = db.query(
            """
            SELECT reels.shortcode FROM reels
            JOIN reels_fts ON reels.id = reels_fts.docid
            WHERE reels_fts MATCH 'chili*'
            """.trimIndent()
        )
        assertTrue("FTS4 search must continue working after migration", ftsCursor.moveToFirst())
        assertEquals("MIG_REEL_1", ftsCursor.getString(0))
        ftsCursor.close()

        db.close()
        context.deleteDatabase(dbName)
    }
}
