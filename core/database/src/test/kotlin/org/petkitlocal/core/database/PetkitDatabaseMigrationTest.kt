package org.petkitlocal.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The migrations, against the schemas exported to core/database/schemas (read here as test
 * assets): every supported version must open, migrated, as the current one, with its data. A
 * schema change that forgets its migration, or its export, fails here. The oldest supported version
 * is the first released one (PetkitDatabase).
 */
@RunWith(RobolectricTestRunner::class)
class PetkitDatabaseMigrationTest {
    private val file: File = ApplicationProvider.getApplicationContext<Context>()
        .getDatabasePath("migration-test.db")

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        file = file,
        driver = AndroidSQLiteDriver(),
        databaseClass = PetkitDatabase::class,
    )

    @Test
    fun `the exported schemas are every supported version up to the current one`() {
        val exported = InstrumentationRegistry.getInstrumentation().context.assets
            .list(PetkitDatabase::class.java.name)
            .orEmpty()
            .map { it.removeSuffix(".json").toInt() }
            .sorted()

        assertEquals((PetkitDatabase.OLDEST_SUPPORTED_VERSION..PetkitDatabase.VERSION).toList(), exported)
    }

    @Test
    fun `every exported version migrates to the current schema`() {
        for (version in PetkitDatabase.OLDEST_SUPPORTED_VERSION..PetkitDatabase.VERSION) {
            file.delete()
            helper.createDatabase(version).close()
            helper.runMigrationsAndValidate(PetkitDatabase.VERSION, PetkitDatabase.MIGRATIONS.toList()).close()
        }
    }

    @Test
    fun `10 to 11 adds whether a device recognises pets and a pet's face photos, with defaults`() {
        helper.createDatabase(10).apply {
            execSQL(
                "INSERT INTO pets (id, position, name, device_ids_json, entered_weight_g, weight_g, weight_learned, " +
                    "photo) VALUES (2, 0, 'Tigrou', '[]', NULL, NULL, 0, NULL)",
            )
            close()
        }
        helper.runMigrationsAndValidate(11, listOf(PetkitDatabase.MIGRATION_10_11)).apply {
            prepare("SELECT name, faces_json FROM pets").use { statement ->
                statement.step()
                assertEquals(listOf("Tigrou", "[]"), listOf(statement.getText(0), statement.getText(1)))
            }
            close()
        }
    }

    @Test
    fun `11 to 12 keeps a device's actions, without a description`() {
        helper.createDatabase(11).apply {
            execSQL(
                "INSERT INTO devices (id, position, type, model, model_name, generation, kind, online, " +
                    "transport, last_seen, firmware, is_camera, serial, connection, parent_id, accessories_json, " +
                    "talk, supports_ai) VALUES (3, 0, 'd4sh', 'YumShare Dual-Hopper', 'YumShare Dual-Hopper', " +
                    "NULL, 'feeder', 1, 'mqtt', NULL, NULL, 1, NULL, 'wifi', NULL, '[]', 'unsupported', 0)",
            )
            execSQL(
                "INSERT INTO device_actions (device_id, key, position, name, destructive) " +
                    "VALUES (3, 'food_replenished', 0, 'Food Replenished', 0)",
            )
            close()
        }
        helper.runMigrationsAndValidate(12, listOf(PetkitDatabase.MIGRATION_11_12)).apply {
            prepare("SELECT key, description IS NULL FROM device_actions").use { statement ->
                statement.step()
                assertEquals(listOf("food_replenished", 1L), listOf(statement.getText(0), statement.getLong(1)))
            }
            close()
        }
    }

    @Test
    fun `12 to 13 keeps a litter box, with no cycle known`() {
        helper.createDatabase(12).apply {
            execSQL(
                "INSERT INTO devices (id, position, type, model, model_name, generation, kind, online, " +
                    "transport, last_seen, firmware, is_camera, serial, connection, parent_id, accessories_json, " +
                    "talk, supports_ai) VALUES (1002, 0, 't4', 'Pura Max', 'Pura Max 2', 2, 'litter_box', 1, " +
                    "'http', NULL, NULL, 0, NULL, 'wifi', NULL, '[]', 'unsupported', 0)",
            )
            close()
        }
        helper.runMigrationsAndValidate(13, listOf(PetkitDatabase.MIGRATION_12_13)).apply {
            prepare("SELECT model_name, cycle_json IS NULL, last_cycle_json IS NULL FROM devices").use { statement ->
                statement.step()
                assertEquals(
                    listOf("Pura Max 2", 1L, 1L),
                    listOf(statement.getText(0), statement.getLong(1), statement.getLong(2)),
                )
            }
            close()
        }
    }

    @Test
    fun `the oldest supported database keeps its data when the app opens it`() = runTest {
        helper.createDatabase(PetkitDatabase.OLDEST_SUPPORTED_VERSION).apply {
            execSQL(
                "INSERT INTO devices (id, position, type, model, model_name, generation, kind, online, " +
                    "transport, last_seen, firmware, is_camera, serial, connection, parent_id, accessories_json, " +
                    "talk) VALUES (1002, 0, 't4', 'Pura Max', 'Pura Max 2', 2, 'litter_box', 1, 'http', NULL, NULL, " +
                    "0, NULL, 'wifi', NULL, '[]', 'unsupported')",
            )
            execSQL(
                "INSERT INTO pets (id, position, name, device_ids_json, entered_weight_g, weight_g, weight_learned, " +
                    "photo) VALUES (1, 0, 'Mochi', '[1002]', 4200.0, 4333.0, 1, NULL)",
            )
            close()
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.databaseBuilder(context, PetkitDatabase::class.java, file.path)
            .addMigrations(*PetkitDatabase.MIGRATIONS)
            .build()
        try {
            val device = db.deviceDao().observeDevices().first().single().device
            assertEquals(
                listOf("Pura Max", "Pura Max 2", 2, "unsupported"),
                listOf(device.model, device.modelName, device.generation, device.talk),
            )
            // Columns added since: their defaults, until the server says more.
            assertEquals(false, device.supportsAi)
            assertEquals(listOf(null, null), listOf(device.cycleJson, device.lastCycleJson))
            val pet = db.petDao().observePets().first().single()
            assertEquals(listOf("Mochi", "[]"), listOf(pet.name, pet.facesJson))
        } finally {
            db.close()
        }
    }
}
