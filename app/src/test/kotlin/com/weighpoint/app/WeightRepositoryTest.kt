package com.weighpoint.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.weighpoint.app.data.AppDatabase
import com.weighpoint.app.data.AppSettings
import com.weighpoint.app.data.WeightRepository
import com.weighpoint.app.reminders.ReminderStep
import com.weighpoint.app.reminders.reminderStep
import com.weighpoint.core.model.*
import com.weighpoint.core.sync.Changes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class WeightRepositoryTest {
    private var clock = 1000L
    private var cursor: String? = null
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    private val repo = WeightRepository(db, object : WeightRepository.Cursors {
        override suspend fun get() = cursor
        override suspend fun set(cursor: String?) { this@WeightRepositoryTest.cursor = cursor }
    }) { clock }
    private val day = LocalDate.parse("2026-12-24")

    @After fun close() = db.close()

    @Test fun `saves, deletes and brings back a weight`() = runBlocking {
        assertNull(repo.setWeight(day, 82.1)); assertEquals(82.1, repo.setWeight(day, null)!!, 0.0)
        assertTrue(repo.snapshot().weighIns.isEmpty()); assertTrue("the deletion is uploaded", repo.pending().weighIns.single().deleted)
        assertNull(repo.setWeight(day, 82.1)); assertEquals(82.1, repo.snapshot().weighIns.single().kg, 0.0)
        assertNull("deleting nothing is fine", repo.setWeight(day.minusDays(1), null))
    }

    @Test fun `edits stay newer even when the clock goes back`() = runBlocking {
        repo.setWeight(day, 82.0); clock = 10; repo.setWeight(day, 81.0)
        assertEquals(1001L, repo.snapshot().weighIns.single().updatedAt)
    }

    @Test fun `trying out calories leaves one change, or none`() = runBlocking {
        repo.setCalories(day.minusDays(30), 2000)
        for (kcal in listOf(2050, 2100, 2150)) repo.setCalories(day, kcal)
        assertEquals(listOf(2000, 2150), repo.snapshot().calories.map { it.kcal })
        repo.setCalories(day, 2000)
        assertEquals(listOf(2000), repo.snapshot().calories.map { it.kcal })
        repo.setCalories(day, 1900)
        assertEquals(listOf(2000, 1900), repo.snapshot().calories.map { it.kcal })
    }

    @Test fun `merging keeps the newest and clears what was sent`() = runBlocking {
        repo.setWeight(day, 82.0); repo.editProfile { it.copy(goalKg = 78.0) }
        repo.merge(Changes(listOf(WeighIn(day.toString(), 90.0, updatedAt = 5), WeighIn("2026-12-01", 83.0, updatedAt = 5)), profile = Profile(70.0, updatedAt = 9999)))
        val s = repo.snapshot()
        assertEquals(setOf(82.0, 83.0), s.weighIns.map { it.kg }.toSet()); assertEquals(70.0, s.profile.goalKg!!, 0.0)
        val pending = repo.pending()
        assertEquals(1, pending.weighIns.size); assertNull(pending.profile)
        repo.setWeight(day, 81.0); repo.markSent(pending)
        assertEquals("an edit made meanwhile still has to go", 1, repo.unsynced.first())
        repo.markSent(repo.pending()); assertEquals(0, repo.unsynced.first())
        cursor = "x"; repo.clear(); assertTrue(repo.snapshot().weighIns.isEmpty()); assertNull(cursor)
    }

    @Test fun `reminds once, and only without a weigh-in`() {
        val on = AppSettings(remind = true, remindAt = 7 * 60)
        fun at(hour: Int, d: LocalDate = day) = LocalDateTime.of(d, java.time.LocalTime.of(hour, 0))
        val tomorrow = at(7, day.plusDays(1))
        assertEquals(ReminderStep(false, null), reminderStep(on.copy(remind = false), false, at(8)))
        assertEquals(ReminderStep(false, at(7)), reminderStep(on, false, at(6)))
        assertEquals(ReminderStep(true, tomorrow), reminderStep(on, false, at(7)))
        assertEquals(ReminderStep(false, tomorrow), reminderStep(on.copy(reminded = day), false, at(9)))
        assertEquals("weighed before the time", ReminderStep(false, tomorrow), reminderStep(on, true, at(6)))
        assertEquals("a new day", ReminderStep(false, tomorrow), reminderStep(on.copy(reminded = day), false, at(0, day.plusDays(1))))
    }
}
