package com.surimap.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object SuriMapDatabaseProvider {
    @Volatile
    private var instance: SuriMapDatabase? = null

    fun database(context: Context): SuriMapDatabase = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
            context.applicationContext,
            SuriMapDatabase::class.java,
            DATABASE_NAME
        )
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
                MIGRATION_11_12,
                MIGRATION_12_13
            )
            .build().also { database ->
                instance = database
            }
    }

    private val MIGRATION_1_2 =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_package_installation_status` (
                        `incident_id` TEXT NOT NULL,
                        `police_phone_id` TEXT NOT NULL,
                        `manifest_id` TEXT NOT NULL,
                        `manifest_version` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `total_items` INTEGER NOT NULL,
                        `completed_items` INTEGER NOT NULL,
                        `failed_items` INTEGER NOT NULL,
                        `version` INTEGER NOT NULL,
                        `ready_for_offline_use` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`incident_id`, `police_phone_id`)
                    )
                    """.trimIndent()
                )
            }
        }

    private val MIGRATION_2_3 =
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_package_item_status` (
                        `incident_id` TEXT NOT NULL,
                        `police_phone_id` TEXT NOT NULL,
                        `manifest_id` TEXT NOT NULL,
                        `item_key` TEXT NOT NULL,
                        `manifest_version` INTEGER NOT NULL,
                        `item_type` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `source_version` INTEGER NOT NULL,
                        `source_hash` TEXT NOT NULL,
                        `bytes_total` INTEGER,
                        `bytes_downloaded` INTEGER,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`incident_id`, `police_phone_id`, `manifest_id`, `item_key`)
                    )
                    """.trimIndent()
                )
            }
        }

    internal val MIGRATION_3_4 =
        object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_marker` (
                        `local_marker_id` TEXT NOT NULL,
                        `outbox_id` TEXT NOT NULL,
                        `operation_id` TEXT NOT NULL,
                        `incident_id` TEXT NOT NULL,
                        `op_id` TEXT NOT NULL,
                        `police_phone_id` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `support_request_type` TEXT,
                        `memo` TEXT,
                        `lon` REAL NOT NULL,
                        `lat` REAL NOT NULL,
                        `sync_status` TEXT NOT NULL,
                        `created_at_millis` INTEGER NOT NULL,
                        `updated_at_millis` INTEGER NOT NULL,
                        PRIMARY KEY(`local_marker_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_local_marker_pending`
                    ON `local_marker` (`incident_id`, `police_phone_id`, `sync_status`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `ux_local_marker_operation`
                    ON `local_marker` (`operation_id`)
                    """.trimIndent()
                )
            }
        }

    internal val MIGRATION_4_5 =
        object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_map_response_cache` (
                        `incident_id` TEXT NOT NULL,
                        `op_id` TEXT NOT NULL,
                        `police_phone_id` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `body_hash` TEXT NOT NULL,
                        `body_json` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`incident_id`, `op_id`, `police_phone_id`, `source`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_search_map_response_cache_context`
                    ON `search_map_response_cache` (`incident_id`, `op_id`, `police_phone_id`)
                    """.trimIndent()
                )
            }
        }

    internal val MIGRATION_5_6 =
        object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE `search_map_response_cache`
                    ADD COLUMN `source_revision` TEXT NOT NULL DEFAULT ''
                    """.trimIndent()
                )
            }
        }

    internal val MIGRATION_6_7 =
        object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `incident_summary` (
                        `account_id` TEXT NOT NULL,
                        `incident_id` TEXT NOT NULL,
                        `current_op_id` TEXT,
                        `current_op_label` TEXT,
                        `current_duty_shift_id` TEXT,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `package_status` TEXT NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`account_id`, `incident_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_incident_summary_account_order`
                    ON `incident_summary` (`account_id`, `display_order`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_recording_state` (
                        `account_id` TEXT NOT NULL,
                        `incident_id` TEXT NOT NULL,
                        `op_id` TEXT NOT NULL,
                        `search_path_id` TEXT NOT NULL,
                        `lifecycle_status` TEXT NOT NULL,
                        `active_started_at` INTEGER,
                        `accumulated_elapsed` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`account_id`, `incident_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_search_recording_state_recovery`
                    ON `search_recording_state` (`account_id`, `lifecycle_status`, `updated_at`)
                    """.trimIndent()
                )
            }
        }

    // 이전 기록은 작성 계정이 빈 채로 남는다. 이 기록은 전송하는 시점에 로그인해 있는 계정의 토큰으로 전송된다.
    internal val MIGRATION_7_8 =
        object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `android_outbox_row` ADD COLUMN `author_account_id` TEXT")
            }
        }

    // 이전 캐시에는 CursorWindow보다 큰 행이 있을 수 있다. 그래서 행을 읽어 옮기지 않고 테이블을 지운 뒤 다시 만들게 했다.
    internal val MIGRATION_8_9 =
        object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `search_map_response_cache`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_map_response_cache` (
                        `incident_id` TEXT NOT NULL,
                        `op_id` TEXT NOT NULL,
                        `account_id` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `body_hash` TEXT NOT NULL,
                        `source_revision` TEXT NOT NULL,
                        `body_json` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`incident_id`, `op_id`, `account_id`, `source`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_search_map_response_cache_context`
                    ON `search_map_response_cache` (`incident_id`, `op_id`, `account_id`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_map_path_cache` (
                        `incident_id` TEXT NOT NULL,
                        `op_id` TEXT NOT NULL,
                        `path_id` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `body_hash` TEXT NOT NULL,
                        `body_json` TEXT NOT NULL,
                        PRIMARY KEY(`incident_id`, `op_id`, `path_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_map_path_cache_revision` (
                        `incident_id` TEXT NOT NULL,
                        `op_id` TEXT NOT NULL,
                        `source_revision` TEXT NOT NULL,
                        PRIMARY KEY(`incident_id`, `op_id`)
                    )
                    """.trimIndent()
                )
            }
        }

    internal val MIGRATION_9_10 =
        object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `offline_package_installation_status` ADD COLUMN `ready_manifest_version` INTEGER"
                )
                // 앱을 업데이트하기 전에 타일을 다 받은 사람은 다시 받지 않고 들어간다.
                db.execSQL(
                    """
                    UPDATE `offline_package_installation_status`
                    SET `ready_manifest_version` = `manifest_version`
                    WHERE `status` = 'READY'
                      AND `ready_for_offline_use` = 1
                      AND `total_items` > 0
                      AND `completed_items` = `total_items`
                      AND EXISTS (
                          SELECT 1
                          FROM `offline_package_item_status` AS item
                          WHERE item.`incident_id` = `offline_package_installation_status`.`incident_id`
                            AND item.`police_phone_id` = `offline_package_installation_status`.`police_phone_id`
                            AND item.`manifest_id` = `offline_package_installation_status`.`manifest_id`
                            AND item.`item_type` = 'TILE'
                            AND item.`status` = 'DOWNLOADED'
                      )
                    """.trimIndent()
                )
            }
        }

    // 설치 상태 보고를 없앴으므로 아직 보내지 않은 보고 행과 그 초안을 지운다(#82).
    // 다른 기록의 행과 초안, 로컬 설치 상태와 항목 상태는 남긴다.
    internal val MIGRATION_10_11 =
        object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    DELETE FROM `local_write_draft`
                    WHERE `draftId` IN (
                        SELECT `outbox_id` FROM `android_outbox_row`
                        WHERE `dependency_group` = 'PACKAGE_INSTALLATION'
                    )
                    """.trimIndent()
                )
                db.execSQL("DELETE FROM `android_outbox_row` WHERE `dependency_group` = 'PACKAGE_INSTALLATION'")
            }
        }

    internal val MIGRATION_11_12 =
        object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `marker_photo_upload` (
                        `upload_id` TEXT NOT NULL,
                        `purpose` TEXT NOT NULL,
                        `marker_id` TEXT NOT NULL,
                        `incident_id` TEXT NOT NULL,
                        `op_id` TEXT NOT NULL,
                        `police_phone_id` TEXT NOT NULL,
                        `author_account_id` TEXT NOT NULL,
                        `file_path` TEXT NOT NULL,
                        `content_type` TEXT NOT NULL,
                        `size_bytes` INTEGER NOT NULL,
                        `width` INTEGER,
                        `height` INTEGER,
                        `upload_url_key` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `photo_id` TEXT,
                        `outbox_id` TEXT,
                        `created_at_millis` INTEGER NOT NULL,
                        PRIMARY KEY(`upload_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_marker_photo_upload_marker`
                    ON `marker_photo_upload` (`marker_id`)
                    """.trimIndent()
                )
            }
        }

    internal val MIGRATION_12_13 =
        object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `android_outbox_row` RENAME TO `android_outbox_row_old`")
                db.execSQL(
                    """
                    CREATE TABLE `android_outbox_row` (
                        `outbox_id` TEXT NOT NULL,
                        `client_operation_id` TEXT NOT NULL,
                        `incident_id` TEXT,
                        `op_id` TEXT,
                        `police_phone_id` TEXT NOT NULL,
                        `dependency_group` TEXT NOT NULL,
                        `parent_client_operation_id` TEXT,
                        `sequence` INTEGER NOT NULL,
                        `request_method` TEXT NOT NULL,
                        `request_path` TEXT NOT NULL,
                        `payload_json` TEXT NOT NULL,
                        `request_body_hash` TEXT NOT NULL,
                        `idempotency_key` TEXT NOT NULL,
                        `idempotency_status` TEXT NOT NULL,
                        `local_mirror_status` TEXT NOT NULL,
                        `attempt_count` INTEGER NOT NULL,
                        `first_attempt_at` INTEGER,
                        `next_attempt_at` INTEGER,
                        `client_requested_at` INTEGER NOT NULL,
                        `server_ack_ts` INTEGER,
                        `incident_closed_at` INTEGER,
                        `last_error` TEXT,
                        `author_account_id` TEXT,
                        PRIMARY KEY(`outbox_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `android_outbox_row`
                    SELECT
                        `outbox_id`, `client_operation_id`, `incident_id`, `op_id`,
                        `police_phone_id`, `dependency_group`, `parent_client_operation_id`, `sequence`,
                        `request_method`, `request_path`, `payload_json`, `request_body_hash`,
                        `idempotency_key`, `idempotency_status`, `local_mirror_status`, `attempt_count`,
                        `first_attempt_at`, `next_attempt_at`, `client_requested_at`, `server_ack_ts`,
                        `incident_closed_at`, `last_error`, `author_account_id`
                    FROM `android_outbox_row_old`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `android_outbox_row_old`")
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_android_outbox_status_next_attempt`
                    ON `android_outbox_row` (`idempotency_status`, `next_attempt_at`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_android_outbox_replay_order`
                    ON `android_outbox_row` (`incident_id`, `police_phone_id`, `dependency_group`, `sequence`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_android_outbox_incident_police_phone`
                    ON `android_outbox_row` (`incident_id`, `police_phone_id`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `ux_android_outbox_idempotency_key`
                    ON `android_outbox_row` (`idempotency_key`)
                    """.trimIndent()
                )
            }
        }

    private const val DATABASE_NAME = "suri-map.db"
}
