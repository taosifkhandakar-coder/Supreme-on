package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.OperationReportEntity
import com.example.data.db.OperationReportStatuses
import com.example.data.db.OperationReportTypes
import com.example.data.db.SupremeOnDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseMigration6To7Test {

    @After
    fun tearDown() {
        SupremeOnDatabase.closeAndReset()
    }

    @Test
    fun databaseV7_estimationAndReportTablesWork_andPruneTo50() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(ctx, SupremeOnDatabase::class.java)
            .addMigrations(SupremeOnDatabase.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()
        try {
            val estDao = db.estimationDao()
            for (i in 1..55) {
                estDao.saveOperationReportAndPrune(
                    OperationReportEntity(
                        type = OperationReportTypes.ESTIMATION,
                        createdAtMs = 1_700_000_000_000L + i * 1000L,
                        status = OperationReportStatuses.SUCCESS,
                        durationMs = 120L,
                        title = "Run #$i",
                        summaryJson = "{}"
                    ),
                    keep = 50
                )
            }
            assertEquals(50, estDao.countOperationReports())
            val latest = estDao.getLatestReportByTypeSync(OperationReportTypes.ESTIMATION)
            assertNotNull(latest)
            assertEquals("Run #55", latest?.title)
        } finally {
            db.close()
        }
    }
}
