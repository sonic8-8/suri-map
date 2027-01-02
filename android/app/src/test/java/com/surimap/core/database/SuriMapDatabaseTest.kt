package com.surimap.core.database

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.surimap.core.sync.DependencyGroup
import com.surimap.testing.AccountSessionHarness
import com.surimap.testing.AccountSessionHarness.Companion.ACCOUNT_A
import com.surimap.testing.SentRecord
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.manifestIdFixture
import com.surimap.testing.policePhoneIdFixture
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SuriMapDatabaseTest {
    private lateinit var database: SuriMapDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            SuriMapDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roomSchemaIncludesS6LocalTables() {
        val tableNames = mutableSetOf<String>()
        val cursor = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table'"
        )

        cursor.use {
            while (it.moveToNext()) {
                tableNames += it.getString(0)
            }
        }

        assertTrue(tableNames.contains("android_outbox_row"))
        assertTrue(tableNames.contains("android_sync_status"))
        assertTrue(tableNames.contains("local_write_draft"))
        assertTrue(tableNames.contains("local_marker"))
        assertTrue(tableNames.contains("search_map_response_cache"))
        assertFalse(tableNames.contains("sync_status"))
    }

    @Test
    fun roomSchemaIncludesOfflineAppRecoveryTables() {
        val tableNames = mutableSetOf<String>()
        val cursor = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table'"
        )

        cursor.use {
            while (it.moveToNext()) {
                tableNames += it.getString(0)
            }
        }

        assertTrue(tableNames.contains("incident_summary"))
        assertTrue(tableNames.contains("search_recording_state"))
    }

    @Test
    fun outboxSchemaMatchesS6LocalContract() {
        val columns = tableColumns("android_outbox_row")

        assertEquals(
            listOf(
                ColumnSpec("outbox_id", nullable = false, primaryKey = true),
                ColumnSpec("client_operation_id", nullable = false),
                ColumnSpec("incident_id", nullable = true),
                ColumnSpec("op_id", nullable = true),
                ColumnSpec("police_phone_id", nullable = false),
                ColumnSpec("dependency_group", nullable = false),
                ColumnSpec("parent_client_operation_id", nullable = true),
                ColumnSpec("sequence", nullable = false),
                ColumnSpec("request_method", nullable = false),
                ColumnSpec("request_path", nullable = false),
                ColumnSpec("payload_json", nullable = false),
                ColumnSpec("request_body_hash", nullable = false),
                ColumnSpec("idempotency_key", nullable = false),
                ColumnSpec("idempotency_status", nullable = false),
                ColumnSpec("local_mirror_status", nullable = false),
                ColumnSpec("attempt_count", nullable = false),
                ColumnSpec("first_attempt_at", nullable = true),
                ColumnSpec("next_attempt_at", nullable = true),
                ColumnSpec("client_requested_at", nullable = false),
                ColumnSpec("server_ack_ts", nullable = true),
                ColumnSpec("incident_closed_at", nullable = true),
                ColumnSpec("last_error", nullable = true),
                ColumnSpec("author_account_id", nullable = true)
            ),
            columns
        )

        assertFalse(columns.any { it.name == "policePhoneId" })
        assertFalse(columns.any { it.name == "operationId" })
        assertFalse(columns.any { it.name == "method" })
        assertFalse(columns.any { it.name == "endpoint" })
        assertFalse(columns.any { it.name == "bodyHash" })
        assertFalse(columns.any { it.name == "status" })
        assertFalse(columns.any { it.name == "harnessStatus" })
    }

    @Test
    fun outboxIndicesMatchS6LocalContract() {
        assertEquals(
            IndexSpec(unique = false, columns = listOf("idempotency_status", "next_attempt_at")),
            indexSpec("idx_android_outbox_status_next_attempt")
        )
        assertEquals(
            IndexSpec(
                unique = false,
                columns = listOf("incident_id", "police_phone_id", "dependency_group", "sequence")
            ),
            indexSpec("idx_android_outbox_replay_order")
        )
        assertEquals(
            IndexSpec(unique = false, columns = listOf("incident_id", "police_phone_id")),
            indexSpec("idx_android_outbox_incident_police_phone")
        )
        assertEquals(
            IndexSpec(unique = true, columns = listOf("idempotency_key")),
            indexSpec("ux_android_outbox_idempotency_key")
        )

        val indexNames = indexNames("android_outbox_row")
        assertFalse(indexNames.contains("index_android_outbox_row_operationId"))
        assertFalse(indexNames.contains("index_android_outbox_row_idempotencyKey"))
        assertFalse(
            indexNames.contains("index_android_outbox_row_incidentId_policePhoneId_status")
        )
        assertFalse(indexNames.contains("index_android_outbox_row_dependencyGroup_sequence"))
    }

    @Test
    fun syncStatusSchemaMatchesS6LocalContract() {
        assertEquals(
            listOf(
                ColumnSpec("police_phone_id", nullable = false, primaryKey = true),
                ColumnSpec("incident_id", nullable = true),
                ColumnSpec("pending_count", nullable = false),
                ColumnSpec("retryable_count", nullable = false),
                ColumnSpec("final_failed_count", nullable = false),
                ColumnSpec("last_successful_sync_at", nullable = true),
                ColumnSpec("offline_since", nullable = true),
                ColumnSpec("warning_codes", nullable = false)
            ),
            tableColumns("android_sync_status")
        )

        assertEquals(
            IndexSpec(unique = false, columns = listOf("incident_id")),
            indexSpec("android_sync_status", "idx_android_sync_status_incident")
        )
    }

    @Test
    fun syncStatusIsKeyedByPolicePhoneAndAllowsSharedIncident() = runBlocking {
        val incidentId = incidentIdFixture("precinct-first-001")
        val phoneId = policePhoneIdFixture("precinct-phone-01")
        val carId = policePhoneIdFixture("precinct-car-01")

        database.syncStatusDao().upsert(
            SyncStatusEntity(
                policePhoneId = phoneId,
                incidentId = incidentId,
                pendingCount = 1,
                retryableCount = 0,
                finalFailedCount = 0,
                warningCodes = "OFFLINE_RECORDING"
            )
        )
        database.syncStatusDao().upsert(
            SyncStatusEntity(
                policePhoneId = carId,
                incidentId = incidentId,
                pendingCount = 2,
                retryableCount = 1,
                finalFailedCount = 0,
                warningCodes = "OUTBOX_BACKLOG"
            )
        )

        val statuses = database.syncStatusDao().findByIncidentId(incidentId)

        assertEquals(2, statuses.size)
        assertEquals(
            setOf(phoneId, carId),
            statuses.map { it.policePhoneId }.toSet()
        )
    }

    @Test
    fun dependencyGroupsUseS6OrderingPolicyNames() {
        val names = DependencyGroup.entries.map { it.name }.toSet()

        assertFalse(names.contains("PACKAGE_INSTALLATION"))
        assertFalse(names.contains("PACKAGE_STATUS"))
    }

    @Test
    fun offlinePackageInstallationSchemaStoresKnownManifestRevisionPerPolicePhone() = runBlocking {
        assertEquals(
            listOf(
                ColumnSpec("incident_id", nullable = false, primaryKey = true),
                ColumnSpec("police_phone_id", nullable = false, primaryKey = true),
                ColumnSpec("manifest_id", nullable = false),
                ColumnSpec("manifest_version", nullable = false),
                ColumnSpec("status", nullable = false),
                ColumnSpec("total_items", nullable = false),
                ColumnSpec("completed_items", nullable = false),
                ColumnSpec("failed_items", nullable = false),
                ColumnSpec("version", nullable = false),
                ColumnSpec("ready_for_offline_use", nullable = false),
                ColumnSpec("updated_at", nullable = false),
                ColumnSpec("ready_manifest_version", nullable = true)
            ),
            tableColumns("offline_package_installation_status")
        )

        database.offlinePackageInstallationDao().upsert(
            OfflinePackageInstallationEntity(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                manifestId = MANIFEST_ID,
                manifestVersion = 18,
                status = "READY",
                totalItems = 7,
                completedItems = 7,
                failedItems = 0,
                version = 3,
                readyForOfflineUse = true,
                updatedAt = 1_000L
            )
        )

        val status = database.offlinePackageInstallationDao().find(
            incidentId = INCIDENT_ID,
            policePhoneId = POLICE_PHONE_ID
        )

        assertEquals(18, status!!.manifestVersion)
        assertTrue(status.readyForOfflineUse)
    }

    @Test
    fun offlinePackageInstallationDaoEmitsReadyStatusForPackageRouteRefresh() = runBlocking {
        val observed = async {
            database.offlinePackageInstallationDao()
                .observe(incidentId = INCIDENT_ID, policePhoneId = POLICE_PHONE_ID)
                .filterNotNull()
                .first { status -> status.status == "READY" && status.readyForOfflineUse }
        }

        database.offlinePackageInstallationDao().upsert(
            OfflinePackageInstallationEntity(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                manifestId = MANIFEST_ID,
                manifestVersion = 18,
                status = "READY",
                totalItems = 7,
                completedItems = 7,
                failedItems = 0,
                version = 4,
                readyForOfflineUse = true,
                updatedAt = 2_000L
            )
        )

        val status = observed.await()

        assertEquals(MANIFEST_ID, status.manifestId)
        assertEquals(18, status.manifestVersion)
        assertEquals(7, status.completedItems)
    }

    @Test
    fun localMarkerSchemaStoresPendingMarkerMirrorForMapRendering() = runBlocking {
        assertEquals(
            listOf(
                ColumnSpec("local_marker_id", nullable = false, primaryKey = true),
                ColumnSpec("outbox_id", nullable = false),
                ColumnSpec("operation_id", nullable = false),
                ColumnSpec("incident_id", nullable = false),
                ColumnSpec("op_id", nullable = false),
                ColumnSpec("police_phone_id", nullable = false),
                ColumnSpec("type", nullable = false),
                ColumnSpec("support_request_type", nullable = true),
                ColumnSpec("memo", nullable = true),
                ColumnSpec("lon", nullable = false),
                ColumnSpec("lat", nullable = false),
                ColumnSpec("sync_status", nullable = false),
                ColumnSpec("created_at_millis", nullable = false),
                ColumnSpec("updated_at_millis", nullable = false)
            ),
            tableColumns("local_marker")
        )

        database.localMarkerDao().upsert(
            LocalMarkerEntity(
                localMarkerId = MARKER_ID,
                outboxId = "outbox-marker-001",
                operationId = "22222222-2222-4222-8222-222222222001",
                incidentId = INCIDENT_ID,
                opId = "88888888-8888-8888-8888-888888880001",
                policePhoneId = POLICE_PHONE_ID,
                type = "CLUE",
                supportRequestType = null,
                memo = "수동 조정 좌표",
                lon = 126.970321,
                lat = 37.580321,
                syncStatus = "PENDING_SEND",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L
            )
        )
        database.outboxDao().upsert(
            markerOutboxEntity(
                outboxId = "outbox-marker-001",
                operationId = "22222222-2222-4222-8222-222222222001",
                idempotencyStatus = "PENDING",
                localMirrorStatus = "PENDING_SEND"
            )
        )

        val pending = database.localMarkerDao().findPendingByIncidentAndPolicePhone(
            INCIDENT_ID,
            POLICE_PHONE_ID,
            accountId = null
        )

        assertEquals(listOf(MARKER_ID), pending.map { it.localMarkerId })
        assertEquals(126.970321, pending.single().lon, 0.0)
        assertEquals(
            IndexSpec(unique = false, columns = listOf("incident_id", "police_phone_id", "sync_status")),
            indexSpec("local_marker", "idx_local_marker_pending")
        )
        assertEquals(
            IndexSpec(unique = true, columns = listOf("operation_id")),
            indexSpec("local_marker", "ux_local_marker_operation")
        )
    }

    @Test
    fun localMarkerDaoExcludesSyncedAndPurgedRowsFromPendingMapSource() = runBlocking {
        database.localMarkerDao().upsert(
            LocalMarkerEntity(
                localMarkerId = MARKER_ID,
                outboxId = "outbox-marker-001",
                operationId = "22222222-2222-4222-8222-222222222001",
                incidentId = INCIDENT_ID,
                opId = "88888888-8888-8888-8888-888888880001",
                policePhoneId = POLICE_PHONE_ID,
                type = "CLUE",
                lon = 126.970321,
                lat = 37.580321,
                syncStatus = "SYNCED",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L
            )
        )
        database.outboxDao().upsert(
            markerOutboxEntity(
                outboxId = "outbox-marker-001",
                operationId = "22222222-2222-4222-8222-222222222001",
                idempotencyStatus = "ACKED",
                localMirrorStatus = "SYNCED"
            )
        )

        val pending = database.localMarkerDao().findPendingByIncidentAndPolicePhone(
            INCIDENT_ID,
            POLICE_PHONE_ID,
            accountId = null
        )

        assertTrue(pending.isEmpty())
    }

    @Test
    fun migration3To4CreatesLocalMarkerMirrorTable() {
        val writableDatabase = database.openHelper.writableDatabase
        writableDatabase.execSQL("DROP TABLE IF EXISTS local_marker")

        SuriMapDatabaseProvider.MIGRATION_3_4.migrate(writableDatabase)

        assertEquals(
            listOf(
                ColumnSpec("local_marker_id", nullable = false, primaryKey = true),
                ColumnSpec("outbox_id", nullable = false),
                ColumnSpec("operation_id", nullable = false),
                ColumnSpec("incident_id", nullable = false),
                ColumnSpec("op_id", nullable = false),
                ColumnSpec("police_phone_id", nullable = false),
                ColumnSpec("type", nullable = false),
                ColumnSpec("support_request_type", nullable = true),
                ColumnSpec("memo", nullable = true),
                ColumnSpec("lon", nullable = false),
                ColumnSpec("lat", nullable = false),
                ColumnSpec("sync_status", nullable = false),
                ColumnSpec("created_at_millis", nullable = false),
                ColumnSpec("updated_at_millis", nullable = false)
            ),
            tableColumns("local_marker")
        )
        assertEquals(
            IndexSpec(unique = false, columns = listOf("incident_id", "police_phone_id", "sync_status")),
            indexSpec("local_marker", "idx_local_marker_pending")
        )
        assertEquals(
            IndexSpec(unique = true, columns = listOf("operation_id")),
            indexSpec("local_marker", "ux_local_marker_operation")
        )
    }

    @Test
    fun offlinePackageItemStatusSchemaStoresPerManifestProgress() = runBlocking {
        assertEquals(
            listOf(
                ColumnSpec("incident_id", nullable = false, primaryKey = true),
                ColumnSpec("police_phone_id", nullable = false, primaryKey = true),
                ColumnSpec("manifest_id", nullable = false, primaryKey = true),
                ColumnSpec("item_key", nullable = false, primaryKey = true),
                ColumnSpec("manifest_version", nullable = false),
                ColumnSpec("item_type", nullable = false),
                ColumnSpec("status", nullable = false),
                ColumnSpec("source_version", nullable = false),
                ColumnSpec("source_hash", nullable = false),
                ColumnSpec("bytes_total", nullable = true),
                ColumnSpec("bytes_downloaded", nullable = true),
                ColumnSpec("updated_at", nullable = false)
            ),
            tableColumns("offline_package_item_status")
        )

        database.offlinePackageItemStatusDao().upsertAll(
            listOf(
                OfflinePackageItemStatusEntity(
                    incidentId = INCIDENT_ID,
                    policePhoneId = POLICE_PHONE_ID,
                    manifestId = MANIFEST_ID,
                    itemKey = "incident-meta",
                    manifestVersion = 18,
                    itemType = "INCIDENT_META",
                    status = "DOWNLOADED",
                    sourceVersion = 7,
                    sourceHash = "sha256:incident",
                    bytesTotal = null,
                    bytesDownloaded = null,
                    updatedAt = 1_000L
                ),
                OfflinePackageItemStatusEntity(
                    incidentId = INCIDENT_ID,
                    policePhoneId = POLICE_PHONE_ID,
                    manifestId = MANIFEST_ID,
                    itemKey = "tile-1",
                    manifestVersion = 18,
                    itemType = "TILE",
                    status = "PENDING",
                    sourceVersion = 18,
                    sourceHash = "sha256:tile",
                    bytesTotal = 100,
                    bytesDownloaded = 40,
                    updatedAt = 1_100L
                ),
                OfflinePackageItemStatusEntity(
                    incidentId = INCIDENT_ID,
                    policePhoneId = POLICE_PHONE_2_ID,
                    manifestId = MANIFEST_ID,
                    itemKey = "tile-1",
                    manifestVersion = 18,
                    itemType = "TILE",
                    status = "DOWNLOADED",
                    sourceVersion = 18,
                    sourceHash = "sha256:tile",
                    bytesTotal = 100,
                    bytesDownloaded = 100,
                    updatedAt = 1_200L
                )
            )
        )

        val items = database.offlinePackageItemStatusDao().findByManifest(
            incidentId = INCIDENT_ID,
            policePhoneId = POLICE_PHONE_ID,
            manifestId = MANIFEST_ID
        )

        assertEquals(listOf("incident-meta", "tile-1"), items.map { it.itemKey })
        assertEquals(40L, items.single { it.itemKey == "tile-1" }.bytesDownloaded)
    }

    @Test
    fun searchMapResponseCacheSchemaStoresRenderedMapSourcesByIncidentContext() = runBlocking {
        assertEquals(
            listOf(
                ColumnSpec("incident_id", nullable = false, primaryKey = true),
                ColumnSpec("op_id", nullable = false, primaryKey = true),
                ColumnSpec("account_id", nullable = false, primaryKey = true),
                ColumnSpec("source", nullable = false, primaryKey = true),
                ColumnSpec("body_hash", nullable = false),
                ColumnSpec("source_revision", nullable = false),
                ColumnSpec("body_json", nullable = false),
                ColumnSpec("updated_at", nullable = false)
            ),
            tableColumns("search_map_response_cache")
        )

        database.searchMapResponseCacheDao().upsert(
            SearchMapResponseCacheEntity(
                incidentId = INCIDENT_ID,
                opId = "88888888-8888-8888-8888-888888880001",
                accountId = ACCOUNT_A,
                source = "live_markers",
                bodyHash = "sha256:markers",
                sourceRevision = "markers-rev-1",
                bodyJson = """{"markers":[]}""",
                updatedAt = 1_000L
            )
        )

        val cached =
            database.searchMapResponseCacheDao().find(
                incidentId = INCIDENT_ID,
                opId = "88888888-8888-8888-8888-888888880001",
                accountId = ACCOUNT_A,
                source = "live_markers"
            )

        assertEquals("""{"markers":[]}""", cached!!.bodyJson)
        assertEquals("markers-rev-1", cached.sourceRevision)
        assertEquals(
            IndexSpec(unique = false, columns = listOf("incident_id", "op_id", "account_id")),
            indexSpec("search_map_response_cache", "idx_search_map_response_cache_context")
        )
    }

    @Test
    fun searchMapPathCacheSchemaStoresOneRowPerPath() {
        assertEquals(
            listOf(
                ColumnSpec("incident_id", nullable = false, primaryKey = true),
                ColumnSpec("op_id", nullable = false, primaryKey = true),
                ColumnSpec("path_id", nullable = false, primaryKey = true),
                ColumnSpec("position", nullable = false),
                ColumnSpec("body_hash", nullable = false),
                ColumnSpec("body_json", nullable = false)
            ),
            tableColumns("search_map_path_cache")
        )
    }

    @Test
    fun migration4To5CreatesSearchMapResponseCacheTable() {
        val writableDatabase = database.openHelper.writableDatabase
        writableDatabase.execSQL("DROP TABLE IF EXISTS search_map_response_cache")

        SuriMapDatabaseProvider.MIGRATION_4_5.migrate(writableDatabase)

        assertEquals(
            listOf(
                ColumnSpec("incident_id", nullable = false, primaryKey = true),
                ColumnSpec("op_id", nullable = false, primaryKey = true),
                ColumnSpec("police_phone_id", nullable = false, primaryKey = true),
                ColumnSpec("source", nullable = false, primaryKey = true),
                ColumnSpec("body_hash", nullable = false),
                ColumnSpec("body_json", nullable = false),
                ColumnSpec("updated_at", nullable = false)
            ),
            tableColumns("search_map_response_cache")
        )
        assertEquals(
            IndexSpec(unique = false, columns = listOf("incident_id", "op_id", "police_phone_id")),
            indexSpec("search_map_response_cache", "idx_search_map_response_cache_context")
        )
    }

    @Test
    fun migration5To6AddsSearchMapSourceRevision() {
        val writableDatabase = database.openHelper.writableDatabase
        writableDatabase.execSQL("DROP TABLE IF EXISTS search_map_response_cache")
        SuriMapDatabaseProvider.MIGRATION_4_5.migrate(writableDatabase)

        SuriMapDatabaseProvider.MIGRATION_5_6.migrate(writableDatabase)

        assertEquals(
            listOf(
                ColumnSpec("incident_id", nullable = false, primaryKey = true),
                ColumnSpec("op_id", nullable = false, primaryKey = true),
                ColumnSpec("police_phone_id", nullable = false, primaryKey = true),
                ColumnSpec("source", nullable = false, primaryKey = true),
                ColumnSpec("body_hash", nullable = false),
                ColumnSpec("body_json", nullable = false),
                ColumnSpec("updated_at", nullable = false),
                ColumnSpec("source_revision", nullable = false)
            ),
            tableColumns("search_map_response_cache")
        )
    }

    @Test
    fun migration6To7PreservesPendingGpsBatchAndDraft() {
        val payload =
            """{"incidentId":"$INCIDENT_ID","pathId":"$SEARCH_PATH_ID","points":[{"lon":127.1,"lat":37.5}]}"""
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
        val version6Database = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        ).allowMainThreadQueries().build()
        val writableDatabase = version6Database.openHelper.writableDatabase
        recreateVersion7OutboxTable(writableDatabase)
        recreateVersion9InstallationTable(writableDatabase)

        val outboxValues = ContentValues().apply {
            put("outbox_id", GPS_OUTBOX_ID)
            put("client_operation_id", GPS_OPERATION_ID)
            put("incident_id", INCIDENT_ID)
            put("op_id", OP_ID)
            put("police_phone_id", POLICE_PHONE_ID)
            put("dependency_group", DependencyGroup.PATH.name)
            put("sequence", GPS_BATCH_SEQUENCE)
            put("request_method", "POST")
            put("request_path", "/api/search-paths/batch")
            put("payload_json", payload)
            put("request_body_hash", GPS_BODY_HASH)
            put("idempotency_key", GPS_IDEMPOTENCY_KEY)
            put("idempotency_status", "PENDING")
            put("local_mirror_status", "PENDING_SEND")
            put("attempt_count", 0)
            put("client_requested_at", 1_000L)
            put("clock_offset_ms", 0L)
            put("clock_synced_at", 1_000L)
        }
        val draftValues = ContentValues().apply {
            put("draftId", GPS_DRAFT_ID)
            put("incidentId", INCIDENT_ID)
            put("operationId", GPS_OPERATION_ID)
            put("entityType", "search_path")
            put("entityId", SEARCH_PATH_ID)
            put("payload", payload)
            put("createdAtMillis", 1_000L)
            put("updatedAtMillis", 1_000L)
        }

        assertTrue(
            writableDatabase.insert(
                "android_outbox_row",
                SQLiteDatabase.CONFLICT_ABORT,
                outboxValues
            ) != -1L
        )
        assertTrue(
            writableDatabase.insert(
                "local_write_draft",
                SQLiteDatabase.CONFLICT_ABORT,
                draftValues
            ) != -1L
        )
        writableDatabase.execSQL("DROP TABLE search_recording_state")
        writableDatabase.execSQL("DROP TABLE incident_summary")
        writableDatabase.execSQL(
            "UPDATE room_master_table SET identity_hash = '$VERSION_6_IDENTITY_HASH' WHERE id = 42"
        )
        writableDatabase.version = 6
        version6Database.close()

        val migratedRoomDatabase = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        )
            .addMigrations(
                SuriMapDatabaseProvider.MIGRATION_6_7,
                SuriMapDatabaseProvider.MIGRATION_7_8,
                SuriMapDatabaseProvider.MIGRATION_8_9,
                SuriMapDatabaseProvider.MIGRATION_9_10,
                SuriMapDatabaseProvider.MIGRATION_10_11,
                SuriMapDatabaseProvider.MIGRATION_11_12,
                SuriMapDatabaseProvider.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()
        val migratedDatabase = migratedRoomDatabase.openHelper.writableDatabase

        migratedDatabase.query(
            """
            SELECT outbox_id, client_operation_id, sequence, payload_json,
                   request_body_hash, idempotency_status, local_mirror_status
            FROM android_outbox_row
            """.trimIndent()
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(GPS_OUTBOX_ID, cursor.getString(0))
            assertEquals(GPS_OPERATION_ID, cursor.getString(1))
            assertEquals(GPS_BATCH_SEQUENCE, cursor.getLong(2))
            assertEquals(payload, cursor.getString(3))
            assertEquals(GPS_BODY_HASH, cursor.getString(4))
            assertEquals("PENDING", cursor.getString(5))
            assertEquals("PENDING_SEND", cursor.getString(6))
        }
        migratedDatabase.query(
            "SELECT draftId, operationId, payload FROM local_write_draft"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(GPS_DRAFT_ID, cursor.getString(0))
            assertEquals(GPS_OPERATION_ID, cursor.getString(1))
            assertEquals(payload, cursor.getString(2))
        }
        migratedRoomDatabase.close()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
    }

    @Test
    fun migration7To8KeepsUnsentRowWithoutAuthorAccountAndSendsItWithLoggedInAccountToken() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
        val version7Database = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        ).allowMainThreadQueries().build()
        val writableDatabase = version7Database.openHelper.writableDatabase
        recreateVersion7OutboxTable(writableDatabase)
        recreateVersion9InstallationTable(writableDatabase)
        val outboxValues = ContentValues().apply {
            put("outbox_id", GPS_OUTBOX_ID)
            put("client_operation_id", GPS_OPERATION_ID)
            put("incident_id", INCIDENT_ID)
            put("op_id", OP_ID)
            put("police_phone_id", POLICE_PHONE_ID)
            put("dependency_group", DependencyGroup.PATH.name)
            put("sequence", GPS_BATCH_SEQUENCE)
            put("request_method", "POST")
            put("request_path", "/api/search-paths/batch")
            put("payload_json", "{}")
            put("request_body_hash", GPS_BODY_HASH)
            put("idempotency_key", GPS_IDEMPOTENCY_KEY)
            put("idempotency_status", "PENDING")
            put("local_mirror_status", "PENDING_SEND")
            put("attempt_count", 0)
            put("client_requested_at", 1_000L)
            put("clock_offset_ms", 0L)
            put("clock_synced_at", 1_000L)
        }
        assertTrue(
            writableDatabase.insert("android_outbox_row", SQLiteDatabase.CONFLICT_ABORT, outboxValues) != -1L
        )
        writableDatabase.execSQL(
            "UPDATE room_master_table SET identity_hash = '$VERSION_7_IDENTITY_HASH' WHERE id = 42"
        )
        writableDatabase.version = 7
        version7Database.close()

        val migratedRoomDatabase = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        )
            .addMigrations(
                SuriMapDatabaseProvider.MIGRATION_7_8,
                SuriMapDatabaseProvider.MIGRATION_8_9,
                SuriMapDatabaseProvider.MIGRATION_9_10,
                SuriMapDatabaseProvider.MIGRATION_10_11,
                SuriMapDatabaseProvider.MIGRATION_11_12,
                SuriMapDatabaseProvider.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        val migratedRow = migratedRoomDatabase.outboxDao().findById(GPS_OUTBOX_ID)
        assertEquals(GPS_OPERATION_ID, migratedRow?.operationId)
        assertEquals("PENDING", migratedRow?.idempotencyStatus)
        assertEquals(null, migratedRow?.authorAccountId)

        val phone = AccountSessionHarness(database = migratedRoomDatabase)
        phone.logIn(ACCOUNT_A)
        phone.flush(incidentId = INCIDENT_ID, policePhoneId = POLICE_PHONE_ID)

        assertEquals(listOf(SentRecord(GPS_IDEMPOTENCY_KEY, ACCOUNT_A)), phone.sent)
        assertEquals("ACKED", migratedRoomDatabase.outboxDao().findById(GPS_OUTBOX_ID)?.idempotencyStatus)
        phone.close()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
    }

    @Test
    fun migration8To9DeletesOversizedCacheRowsAndKeepsOtherTables() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
        val version8Database = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        ).allowMainThreadQueries().build()
        val outbox = markerOutboxEntity("outbox-marker-001", MARKER_ID, "PENDING", "PENDING_SEND")
        val draft =
            LocalWriteDraftEntity(
                draftId = GPS_DRAFT_ID,
                incidentId = INCIDENT_ID,
                operationId = GPS_OPERATION_ID,
                entityType = "search_path",
                entityId = SEARCH_PATH_ID,
                payload = "{}",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L
            )
        val marker =
            LocalMarkerEntity(
                localMarkerId = MARKER_ID,
                outboxId = "outbox-marker-001",
                operationId = MARKER_ID,
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                policePhoneId = POLICE_PHONE_ID,
                type = "CLUE",
                lon = 126.97,
                lat = 37.58,
                syncStatus = "PENDING_SEND",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L
            )
        val installation =
            OfflinePackageInstallationEntity(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                manifestId = MANIFEST_ID,
                manifestVersion = 18,
                status = "READY",
                totalItems = 7,
                completedItems = 7,
                failedItems = 0,
                version = 3,
                readyForOfflineUse = true,
                updatedAt = 1_000L
            )
        val packageItem =
            OfflinePackageItemStatusEntity(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                manifestId = MANIFEST_ID,
                itemKey = "tile-1",
                manifestVersion = 18,
                itemType = "TILE",
                status = "DOWNLOADED",
                sourceVersion = 18,
                sourceHash = "sha256:tile",
                bytesTotal = 100,
                bytesDownloaded = 100,
                updatedAt = 1_000L
            )
        val recordingState =
            SearchRecordingStateEntity(
                accountId = ACCOUNT_A,
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                searchPathId = SEARCH_PATH_ID,
                lifecycleStatus = "ACTIVE",
                activeStartedAt = 1_000L,
                accumulatedElapsed = 0L,
                updatedAt = 1_000L
            )
        version8Database.outboxDao().upsert(outbox)
        version8Database.localWriteDraftDao().upsert(draft)
        version8Database.localMarkerDao().upsert(marker)
        version8Database.offlinePackageInstallationDao().upsert(installation)
        version8Database.offlinePackageItemStatusDao().upsertAll(listOf(packageItem))
        version8Database.searchRecordingStateDao().upsert(recordingState)
        val writableDatabase = version8Database.openHelper.writableDatabase
        recreateVersion9InstallationTable(writableDatabase)
        writableDatabase.execSQL("DROP TABLE search_map_path_cache")
        writableDatabase.execSQL("DROP TABLE search_map_path_cache_revision")
        writableDatabase.execSQL("DROP TABLE search_map_response_cache")
        SuriMapDatabaseProvider.MIGRATION_4_5.migrate(writableDatabase)
        SuriMapDatabaseProvider.MIGRATION_5_6.migrate(writableDatabase)
        val oversizedRow = ContentValues().apply {
            put("incident_id", INCIDENT_ID)
            put("op_id", OP_ID)
            put("police_phone_id", POLICE_PHONE_ID)
            put("source", "search_paths")
            put("body_hash", "sha256:paths")
            put("source_revision", "paths-rev-1")
            put("body_json", "x".repeat(3 * 1024 * 1024))
            put("updated_at", 1_000L)
        }
        assertTrue(
            writableDatabase.insert("search_map_response_cache", SQLiteDatabase.CONFLICT_ABORT, oversizedRow) != -1L
        )
        writableDatabase.execSQL(
            "UPDATE room_master_table SET identity_hash = '$VERSION_8_IDENTITY_HASH' WHERE id = 42"
        )
        writableDatabase.version = 8
        version8Database.close()

        val migratedDatabase = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        )
            .addMigrations(
                SuriMapDatabaseProvider.MIGRATION_8_9,
                SuriMapDatabaseProvider.MIGRATION_9_10,
                SuriMapDatabaseProvider.MIGRATION_10_11,
                SuriMapDatabaseProvider.MIGRATION_11_12,
                SuriMapDatabaseProvider.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        migratedDatabase.openHelper.writableDatabase
            .query("SELECT COUNT(*) FROM search_map_response_cache")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        assertEquals(outbox, migratedDatabase.outboxDao().findById(outbox.outboxId))
        assertEquals(draft, migratedDatabase.localWriteDraftDao().findById(GPS_DRAFT_ID))
        assertEquals(
            listOf(marker),
            migratedDatabase.localMarkerDao().findPendingByIncidentAndPolicePhone(
                INCIDENT_ID,
                POLICE_PHONE_ID,
                accountId = null
            )
        )
        // 버전 10으로 올릴 때 타일을 다 받은 설치 상태에는 다 받아 둔 manifest 버전이 채워진다.
        assertEquals(
            installation.copy(readyManifestVersion = 18),
            migratedDatabase.offlinePackageInstallationDao().find(INCIDENT_ID, POLICE_PHONE_ID)
        )
        assertEquals(
            listOf(packageItem),
            migratedDatabase.offlinePackageItemStatusDao().findByManifest(INCIDENT_ID, POLICE_PHONE_ID, MANIFEST_ID)
        )
        assertEquals(recordingState, migratedDatabase.searchRecordingStateDao().find(ACCOUNT_A, INCIDENT_ID))
        migratedDatabase.close()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
    }

    @Test
    fun migration9To10TreatsOnlyFullyDownloadedPackageAsReady() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
        val version9Database = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        ).allowMainThreadQueries().build()
        val writableDatabase = version9Database.openHelper.writableDatabase
        recreateVersion9InstallationTable(writableDatabase)
        listOf(
            InstallationRow("ready", "READY", completedItems = 1, ready = 1, tileStatus = "DOWNLOADED"),
            InstallationRow("partial", "PARTIAL", completedItems = 0, ready = 0, tileStatus = "FAILED"),
            InstallationRow("skipped-only", "READY", completedItems = 1, ready = 1, tileStatus = "SKIPPED")
        ).forEach { row ->
            writableDatabase.execSQL(
                "INSERT INTO offline_package_installation_status VALUES " +
                    "('${row.incidentId}', '$POLICE_PHONE_ID', '$MANIFEST_ID', 18, '${row.status}', 1, " +
                    "${row.completedItems}, 0, 1, ${row.ready}, 1000)"
            )
            writableDatabase.execSQL(
                "INSERT INTO offline_package_item_status VALUES " +
                    "('${row.incidentId}', '$POLICE_PHONE_ID', '$MANIFEST_ID', 'tile-1', 18, 'TILE', " +
                    "'${row.tileStatus}', 18, 'sha256:tile', NULL, NULL, 1000)"
            )
        }
        writableDatabase.execSQL(
            "UPDATE room_master_table SET identity_hash = '$VERSION_9_IDENTITY_HASH' WHERE id = 42"
        )
        writableDatabase.version = 9
        version9Database.close()

        val migrated = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        )
            .addMigrations(
                SuriMapDatabaseProvider.MIGRATION_9_10,
                SuriMapDatabaseProvider.MIGRATION_10_11,
                SuriMapDatabaseProvider.MIGRATION_11_12,
                SuriMapDatabaseProvider.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()
        val dao = migrated.offlinePackageInstallationDao()

        assertEquals(18, dao.find("ready", POLICE_PHONE_ID)!!.readyManifestVersion)
        assertEquals(null, dao.find("partial", POLICE_PHONE_ID)!!.readyManifestVersion)
        assertEquals(null, dao.find("skipped-only", POLICE_PHONE_ID)!!.readyManifestVersion)
        migrated.close()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
    }

    @Test
    fun migration10To11DeletesOnlyInstallationReportRowsAndTheirDrafts() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
        val version10Database = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        ).allowMainThreadQueries().build()
        val groups = listOf("PACKAGE_INSTALLATION", "PATH", "MARKER", "PHOTO", "HANDOVER_MEMO")
        groups.forEach { group ->
            version10Database.outboxDao().upsert(
                markerOutboxEntity(
                    outboxId = "outbox-$group",
                    operationId = "operation-$group",
                    idempotencyStatus = "PENDING",
                    localMirrorStatus = "PENDING_SEND"
                ).copy(dependencyGroup = group)
            )
            version10Database.localWriteDraftDao().upsert(
                LocalWriteDraftEntity(
                    draftId = "outbox-$group",
                    incidentId = INCIDENT_ID,
                    operationId = "operation-$group",
                    entityType = group.lowercase(),
                    payload = "{}",
                    createdAtMillis = 1_000L,
                    updatedAtMillis = 1_000L
                )
            )
        }
        val installation =
            OfflinePackageInstallationEntity(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                manifestId = MANIFEST_ID,
                manifestVersion = 18,
                status = "READY",
                totalItems = 1,
                completedItems = 1,
                failedItems = 0,
                version = 3,
                readyForOfflineUse = true,
                updatedAt = 1_000L,
                readyManifestVersion = 18
            )
        val packageItem =
            OfflinePackageItemStatusEntity(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                manifestId = MANIFEST_ID,
                itemKey = "tile-1",
                manifestVersion = 18,
                itemType = "TILE",
                status = "DOWNLOADED",
                sourceVersion = 18,
                sourceHash = "sha256:tile",
                bytesTotal = 100,
                bytesDownloaded = 100,
                updatedAt = 1_000L
            )
        version10Database.offlinePackageInstallationDao().upsert(installation)
        version10Database.offlinePackageItemStatusDao().upsertAll(listOf(packageItem))
        version10Database.openHelper.writableDatabase.version = 10
        version10Database.close()

        val migrated = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        )
            .addMigrations(
                SuriMapDatabaseProvider.MIGRATION_10_11,
                SuriMapDatabaseProvider.MIGRATION_11_12,
                SuriMapDatabaseProvider.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        val keptGroups = groups - "PACKAGE_INSTALLATION"
        assertEquals(null, migrated.outboxDao().findById("outbox-PACKAGE_INSTALLATION"))
        assertEquals(null, migrated.localWriteDraftDao().findById("outbox-PACKAGE_INSTALLATION"))
        keptGroups.forEach { group ->
            assertEquals(group, migrated.outboxDao().findById("outbox-$group")?.dependencyGroup)
            assertEquals("operation-$group", migrated.localWriteDraftDao().findById("outbox-$group")?.operationId)
        }
        assertEquals(installation, migrated.offlinePackageInstallationDao().find(INCIDENT_ID, POLICE_PHONE_ID))
        assertEquals(
            listOf(packageItem),
            migrated.offlinePackageItemStatusDao().findByManifest(INCIDENT_ID, POLICE_PHONE_ID, MANIFEST_ID)
        )
        migrated.close()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
    }

    @Test
    fun migration11To12KeepsUnsentRowAndAddsMarkerPhotoUploadTable() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
        val version11Database = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        ).allowMainThreadQueries().build()
        val unsent =
            markerOutboxEntity(
                outboxId = "outbox-unsent",
                operationId = "operation-unsent",
                idempotencyStatus = "PENDING",
                localMirrorStatus = "PENDING_SEND"
            )
        version11Database.outboxDao().upsert(unsent)
        version11Database.openHelper.writableDatabase.execSQL("DROP TABLE marker_photo_upload")
        version11Database.openHelper.writableDatabase.version = 11
        version11Database.close()

        val migrated = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        )
            .addMigrations(SuriMapDatabaseProvider.MIGRATION_11_12, SuriMapDatabaseProvider.MIGRATION_12_13)
            .allowMainThreadQueries()
            .build()
        val upload =
            MarkerPhotoUploadEntity(
                uploadId = "upload-1",
                purpose = "ATTACH",
                markerId = "marker-1",
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                policePhoneId = POLICE_PHONE_ID,
                authorAccountId = ACCOUNT_A,
                filePath = "/data/marker-photo-uploads/upload-1",
                contentType = "image/jpeg",
                sizeBytes = 4L,
                uploadUrlKey = "idem-upload-url-1",
                status = "PENDING",
                createdAtMillis = 1_000L
            )
        migrated.markerPhotoUploadDao().insert(upload)

        assertEquals(unsent, migrated.outboxDao().findById("outbox-unsent"))
        assertEquals(upload, migrated.markerPhotoUploadDao().findById("upload-1"))
        migrated.close()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
    }

    @Test
    fun migration12To13KeepsUnsentRowWithoutClockColumns() = runBlocking<Unit> {
        // given
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
        val version12Database = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        ).allowMainThreadQueries().build()
        val unsent =
            markerOutboxEntity(
                outboxId = "outbox-unsent",
                operationId = "operation-unsent",
                idempotencyStatus = "FAILED_RETRYABLE",
                localMirrorStatus = "FAILED"
            ).copy(
                parentOperationId = "operation-parent",
                attemptCount = 2,
                firstAttemptAt = 2_000L,
                nextAttemptAt = 3_000L,
                serverAckTs = 4_000L,
                incidentClosedAt = 5_000L,
                lastError = "http_503",
                authorAccountId = ACCOUNT_A
            )
        val writableDatabase = version12Database.openHelper.writableDatabase
        recreateVersion7OutboxTable(writableDatabase)
        SuriMapDatabaseProvider.MIGRATION_7_8.migrate(writableDatabase)
        val outboxValues = ContentValues().apply {
            put("outbox_id", unsent.outboxId)
            put("client_operation_id", unsent.operationId)
            put("incident_id", unsent.incidentId)
            put("op_id", unsent.opId)
            put("police_phone_id", unsent.policePhoneId)
            put("dependency_group", unsent.dependencyGroup)
            put("parent_client_operation_id", unsent.parentOperationId)
            put("sequence", unsent.sequence)
            put("request_method", unsent.requestMethod)
            put("request_path", unsent.requestPath)
            put("payload_json", unsent.payloadJson)
            put("request_body_hash", unsent.requestBodyHash)
            put("idempotency_key", unsent.idempotencyKey)
            put("idempotency_status", unsent.idempotencyStatus)
            put("local_mirror_status", unsent.localMirrorStatus)
            put("attempt_count", unsent.attemptCount)
            put("first_attempt_at", unsent.firstAttemptAt)
            put("next_attempt_at", unsent.nextAttemptAt)
            put("client_requested_at", unsent.clientRequestedAt)
            put("clock_offset_ms", 0L)
            put("clock_synced_at", 1_000L)
            put("server_ack_ts", unsent.serverAckTs)
            put("incident_closed_at", unsent.incidentClosedAt)
            put("last_error", unsent.lastError)
            put("author_account_id", unsent.authorAccountId)
        }
        writableDatabase.insert("android_outbox_row", SQLiteDatabase.CONFLICT_ABORT, outboxValues)
        writableDatabase.execSQL(
            "UPDATE room_master_table SET identity_hash = '$VERSION_12_IDENTITY_HASH' WHERE id = 42"
        )
        writableDatabase.version = 12
        version12Database.close()

        // when
        val migrated = Room.databaseBuilder(
            context,
            SuriMapDatabase::class.java,
            MIGRATION_DATABASE_NAME
        )
            .addMigrations(SuriMapDatabaseProvider.MIGRATION_12_13)
            .allowMainThreadQueries()
            .build()

        // then
        assertEquals(unsent, migrated.outboxDao().findById(unsent.outboxId))
        migrated.openHelper.readableDatabase.query("SELECT * FROM android_outbox_row").use { cursor ->
            assertFalse(cursor.columnNames.any { it.startsWith("clock_") })
        }
        migrated.close()
        context.deleteDatabase(MIGRATION_DATABASE_NAME)
    }

    private data class InstallationRow(
        val incidentId: String,
        val status: String,
        val completedItems: Int,
        val ready: Int,
        val tileStatus: String
    )

    private fun tableColumns(tableName: String): List<ColumnSpec> {
        val columns = mutableListOf<ColumnSpec>()
        val cursor = database.openHelper.readableDatabase.query("PRAGMA table_info($tableName)")

        cursor.use {
            while (it.moveToNext()) {
                columns += ColumnSpec(
                    name = it.getString(it.getColumnIndexOrThrow("name")),
                    nullable = it.getInt(it.getColumnIndexOrThrow("notnull")) == 0,
                    primaryKey = it.getInt(it.getColumnIndexOrThrow("pk")) > 0
                )
            }
        }

        return columns
    }

    private fun indexNames(tableName: String): Set<String> {
        val names = mutableSetOf<String>()
        val cursor = database.openHelper.readableDatabase.query("PRAGMA index_list($tableName)")

        cursor.use {
            while (it.moveToNext()) {
                names += it.getString(it.getColumnIndexOrThrow("name"))
            }
        }

        return names
    }

    private fun indexSpec(indexName: String): IndexSpec = indexSpec("android_outbox_row", indexName)

    private fun indexSpec(tableName: String, indexName: String): IndexSpec {
        var unique = false
        val indexListCursor = database.openHelper.readableDatabase.query(
            "PRAGMA index_list($tableName)"
        )

        indexListCursor.use {
            while (it.moveToNext()) {
                if (it.getString(it.getColumnIndexOrThrow("name")) == indexName) {
                    unique = it.getInt(it.getColumnIndexOrThrow("unique")) == 1
                }
            }
        }

        val columns = mutableListOf<String>()
        val indexInfoCursor = database.openHelper.readableDatabase.query(
            "PRAGMA index_info($indexName)"
        )

        indexInfoCursor.use {
            while (it.moveToNext()) {
                columns += it.getString(it.getColumnIndexOrThrow("name"))
            }
        }

        return IndexSpec(unique = unique, columns = columns)
    }

    private data class ColumnSpec(val name: String, val nullable: Boolean, val primaryKey: Boolean = false)

    private data class IndexSpec(val unique: Boolean, val columns: List<String>)

    private fun markerOutboxEntity(
        outboxId: String,
        operationId: String,
        idempotencyStatus: String,
        localMirrorStatus: String
    ): OutboxEntity = OutboxEntity(
        outboxId = outboxId,
        operationId = operationId,
        incidentId = INCIDENT_ID,
        opId = "88888888-8888-8888-8888-888888880001",
        policePhoneId = POLICE_PHONE_ID,
        dependencyGroup = DependencyGroup.MARKER.name,
        sequence = 1L,
        requestMethod = "POST",
        requestPath = "/api/markers",
        payloadJson = "{}",
        requestBodyHash = "sha256:marker",
        idempotencyKey = "idem-$operationId",
        idempotencyStatus = idempotencyStatus,
        localMirrorStatus = localMirrorStatus,
        attemptCount = 0,
        nextAttemptAt = 1_000L,
        clientRequestedAt = 1_000L
    )

    // 현재 스키마로 만든 파일에서 outbox 테이블만 버전 7 모양으로 되돌린다. 버전 7에는 작성 계정 열이 없다.
    private fun recreateVersion7OutboxTable(writableDatabase: androidx.sqlite.db.SupportSQLiteDatabase) {
        writableDatabase.execSQL("DROP TABLE android_outbox_row")
        writableDatabase.execSQL(
            "CREATE TABLE IF NOT EXISTS `android_outbox_row` (" +
                "`outbox_id` TEXT NOT NULL, `client_operation_id` TEXT NOT NULL, " +
                "`incident_id` TEXT, `op_id` TEXT, " +
                "`police_phone_id` TEXT NOT NULL, `dependency_group` TEXT NOT NULL, " +
                "`parent_client_operation_id` TEXT, `sequence` INTEGER NOT NULL, `request_method` TEXT NOT NULL, " +
                "`request_path` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `request_body_hash` TEXT NOT NULL, " +
                "`idempotency_key` TEXT NOT NULL, `idempotency_status` TEXT NOT NULL, " +
                "`local_mirror_status` TEXT NOT NULL, " +
                "`attempt_count` INTEGER NOT NULL, `first_attempt_at` INTEGER, `next_attempt_at` INTEGER, " +
                "`client_requested_at` INTEGER NOT NULL, `clock_offset_ms` INTEGER NOT NULL, " +
                "`clock_synced_at` INTEGER NOT NULL, " +
                "`server_ack_ts` INTEGER, `incident_closed_at` INTEGER, `last_error` TEXT, PRIMARY KEY(`outbox_id`))"
        )
        writableDatabase.execSQL(
            "CREATE INDEX IF NOT EXISTS `idx_android_outbox_status_next_attempt` ON `android_outbox_row` (`idempotency_status`, `next_attempt_at`)"
        )
        writableDatabase.execSQL(
            "CREATE INDEX IF NOT EXISTS `idx_android_outbox_replay_order` ON `android_outbox_row` (`incident_id`, `police_phone_id`, `dependency_group`, `sequence`)"
        )
        writableDatabase.execSQL(
            "CREATE INDEX IF NOT EXISTS `idx_android_outbox_incident_police_phone` ON `android_outbox_row` (`incident_id`, `police_phone_id`)"
        )
        writableDatabase.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `ux_android_outbox_idempotency_key` ON `android_outbox_row` (`idempotency_key`)"
        )
    }

    // 현재 스키마로 만든 파일에서 설치 상태 테이블만 버전 9 모양으로 되돌린다. 버전 9에는 다 받아 둔 manifest 버전 열이 없다.
    // 이미 넣은 행은 새 테이블로 옮긴다.
    private fun recreateVersion9InstallationTable(writableDatabase: androidx.sqlite.db.SupportSQLiteDatabase) {
        val version9Columns =
            "`incident_id`, `police_phone_id`, `manifest_id`, `manifest_version`, `status`, `total_items`, " +
                "`completed_items`, `failed_items`, `version`, `ready_for_offline_use`, `updated_at`"
        writableDatabase.execSQL(
            "ALTER TABLE offline_package_installation_status RENAME TO offline_package_installation_status_current"
        )
        writableDatabase.execSQL(
            "CREATE TABLE `offline_package_installation_status` (`incident_id` TEXT NOT NULL, " +
                "`police_phone_id` TEXT NOT NULL, `manifest_id` TEXT NOT NULL, `manifest_version` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, `total_items` INTEGER NOT NULL, `completed_items` INTEGER NOT NULL, " +
                "`failed_items` INTEGER NOT NULL, `version` INTEGER NOT NULL, " +
                "`ready_for_offline_use` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`incident_id`, `police_phone_id`))"
        )
        writableDatabase.execSQL(
            "INSERT INTO offline_package_installation_status ($version9Columns) " +
                "SELECT $version9Columns FROM offline_package_installation_status_current"
        )
        writableDatabase.execSQL("DROP TABLE offline_package_installation_status_current")
    }

    private companion object {
        const val MIGRATION_DATABASE_NAME = "suri-map-migration-test.db"
        const val VERSION_6_IDENTITY_HASH = "a832a337615d0663d90332e403a441bc"
        const val VERSION_7_IDENTITY_HASH = "86e415134ff39d215eb3edbbd1537b61"
        const val VERSION_8_IDENTITY_HASH = "344b60aa665de74c31b1bde031e71117"
        const val VERSION_9_IDENTITY_HASH = "19f649b8a7387cfa2ed73cba80ec9166"
        const val VERSION_12_IDENTITY_HASH = "854f350ddc306550a3b55d0114e4d8ae"
        const val GPS_OUTBOX_ID = "gps-outbox-001"
        const val GPS_OPERATION_ID = "22222222-2222-4222-8222-222222222010"
        const val GPS_DRAFT_ID = "gps-draft-001"
        const val GPS_IDEMPOTENCY_KEY = "gps-idempotency-001"
        const val GPS_BODY_HASH = "sha256:gps-batch-001"
        const val GPS_BATCH_SEQUENCE = 41L
        const val SEARCH_PATH_ID = "99999999-9999-4999-8999-999999999001"
        const val OP_ID = "88888888-8888-4888-8888-888888888001"
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-001")
        val POLICE_PHONE_2_ID = policePhoneIdFixture("precinct-002")
        val MANIFEST_ID = manifestIdFixture("precinct-first-rev-18")
        val MARKER_ID = "22222222-2222-4222-8222-222222222001"
    }
}
