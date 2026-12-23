package com.skedgo.tripkit.data.database

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseMigratorTest {

    @Test
    fun addsServiceTextColorToExistingServices() {
        val database = SQLiteDatabase.create(null)
        database.execSQL("CREATE TABLE services (_id INTEGER PRIMARY KEY, color_red TEXT)")

        DatabaseMigrator(null).onUpgrade(database, 4, 5)

        assertThat(columns(database, "services")).contains(DbFields.SERVICE_TEXT_COLOR.name)
    }

    @Test
    fun newServicesHaveServiceTextColor() {
        val database = SQLiteDatabase.create(null)

        DbTables.SCHEDULED_SERVICES.create(database)

        assertThat(columns(database, "services")).contains(DbFields.SERVICE_TEXT_COLOR.name)
    }

    private fun columns(database: SQLiteDatabase, table: String): List<String> =
        database.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val name = cursor.getColumnIndexOrThrow("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }.toList()
        }
}
