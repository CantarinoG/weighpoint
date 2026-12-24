package com.weighpoint.app.data

import androidx.room.withTransaction
import com.weighpoint.core.History
import com.weighpoint.core.model.Calories
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.WeighIn
import com.weighpoint.core.sync.Changes
import com.weighpoint.core.sync.SyncStore
import com.weighpoint.core.sync.newest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Everything the user has. */
data class Snapshot(val weighIns: List<WeighIn> = emptyList(), val calories: List<Calories> = emptyList(), val profile: Profile = Profile()) {
    fun history(today: LocalDate) = History(weighIns, calories, profile, today.toEpochDay().toInt())
}

/** The phone's own copy of the data. Everything works from here; the server only ever catches up. */
class WeightRepository(
    private val db: AppDatabase,
    private val cursors: Cursors,
    private val now: () -> Long = System::currentTimeMillis,
) : SyncStore {
    interface Cursors {
        suspend fun get(): String?
        suspend fun set(cursor: String?)
    }

    private val dao = db.dao()

    val data: Flow<Snapshot> = combine(dao.weighIns(), dao.calories(), dao.profile()) { w, c, p ->
        Snapshot(w.filter { !it.deleted }.map { it.toModel() }, c.filter { !it.deleted }.map { it.toModel() }, p?.toModel() ?: Profile())
    }.flowOn(Dispatchers.Default)

    val unsynced: Flow<Int> = dao.dirtyCount()

    suspend fun snapshot() = data.first()

    /** Clocks can step backwards, but an edit must always be newer than what it replaces. */
    private fun stamp(previous: Long?) = maxOf(now(), (previous ?: 0) + 1)

    /** Null removes the weigh-in. Returns what was there before. */
    suspend fun setWeight(day: LocalDate, kg: Double?): Double? = db.withTransaction {
        val old = dao.weighIn(day.toString())
        val before = old?.takeIf { !it.deleted }?.kg
        if (kg != before) dao.putWeighIns(listOf(WeighInRow(day.toString(), kg ?: old!!.kg, kg == null, stamp(old?.updatedAt), dirty = true)))
        before
    }

    /** From [today] on. Going back to the amount from before today leaves no trace. */
    suspend fun setCalories(today: LocalDate, kcal: Int) = editCalories(today) { kcal }

    /** [change] gets the current amount. Quick taps each build on the one before. */
    suspend fun editCalories(today: LocalDate, change: (Int?) -> Int) = db.withTransaction {
        val old = dao.caloriesOn(today.toString())
        val before = dao.caloriesBefore(today.toString())?.kcal
        val kcal = change(old?.takeIf { !it.deleted }?.kcal ?: before)
        val same = before == kcal
        if (same && old == null) return@withTransaction
        dao.putCalories(listOf(CaloriesRow(today.toString(), kcal, deleted = same, stamp(old?.updatedAt), dirty = true)))
    }

    suspend fun editProfile(change: (Profile) -> Profile) = db.withTransaction {
        val old = dao.profileNow()?.toModel()
        val new = change(old ?: Profile())
        if (new != old) dao.putProfile(new.copy(updatedAt = stamp(old?.updatedAt)).toRow(dirty = true))
    }

    /** Forgets everything on this phone, for signing out. */
    suspend fun clear() {
        withContext(Dispatchers.IO) { db.clearAllTables() }
        cursors.set(null)
    }

    override suspend fun pending() = Changes(dao.dirtyWeighIns().map { it.toModel() }, dao.dirtyCalories().map { it.toModel() }, dao.dirtyProfile()?.toModel())

    override suspend fun merge(remote: Changes) = db.withTransaction {
        // A row stays dirty only when the local copy won and still has to be uploaded.
        dao.putWeighIns(remote.weighIns.map { r -> newest(dao.weighIn(r.day)?.toModel(), r).let { it.toRow(dirty = it != r) } })
        dao.putCalories(remote.calories.map { r -> newest(dao.caloriesOn(r.day)?.toModel(), r).let { it.toRow(dirty = it != r) } })
        remote.profile?.let { r -> dao.putProfile(newest(dao.profileNow()?.toModel(), r).let { it.toRow(dirty = it != r) }) }
        Unit
    }

    override suspend fun markSent(sent: Changes) = db.withTransaction {
        sent.weighIns.forEach { dao.sentWeighIn(it.day, it.updatedAt) }
        sent.calories.forEach { dao.sentCalories(it.day, it.updatedAt) }
        sent.profile?.let { dao.sentProfile(it.updatedAt) }
        Unit
    }

    override suspend fun cursor() = cursors.get()
    override suspend fun setCursor(cursor: String) = cursors.set(cursor)
}
