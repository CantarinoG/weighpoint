package com.weighpoint.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import com.weighpoint.core.model.Calories
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.Unit
import com.weighpoint.core.model.WeighIn
import kotlinx.coroutines.flow.Flow

// Each row carries `dirty`: it has changes the server has not seen yet.

@Entity(tableName = "weigh_ins")
data class WeighInRow(@PrimaryKey val day: String, val kg: Double, val deleted: Boolean, val updatedAt: Long, val dirty: Boolean) {
    fun toModel() = WeighIn(day, kg, deleted, updatedAt)
}

fun WeighIn.toRow(dirty: Boolean) = WeighInRow(day, kg, deleted, updatedAt, dirty)

@Entity(tableName = "calories")
data class CaloriesRow(@PrimaryKey val day: String, val kcal: Int, val deleted: Boolean, val updatedAt: Long, val dirty: Boolean) {
    fun toModel() = Calories(day, kcal, deleted, updatedAt)
}

fun Calories.toRow(dirty: Boolean) = CaloriesRow(day, kcal, deleted, updatedAt, dirty)

/** There is only ever one. */
@Entity(tableName = "profile")
data class ProfileRow(
    @PrimaryKey val id: Int = 0, val goalKg: Double?, val heightCm: Int?, val unit: Unit, val updatedAt: Long, val dirty: Boolean,
) {
    fun toModel() = Profile(goalKg, heightCm, unit, updatedAt)
}

fun Profile.toRow(dirty: Boolean) = ProfileRow(0, goalKg, heightCm, unit, updatedAt, dirty)

@Dao
interface WeightDao {
    @Query("SELECT * FROM weigh_ins") fun weighIns(): Flow<List<WeighInRow>>
    @Query("SELECT * FROM calories") fun calories(): Flow<List<CaloriesRow>>
    @Query("SELECT * FROM profile") fun profile(): Flow<ProfileRow?>

    @Query("SELECT * FROM weigh_ins WHERE day = :day") suspend fun weighIn(day: String): WeighInRow?
    @Query("SELECT * FROM calories WHERE day = :day") suspend fun caloriesOn(day: String): CaloriesRow?
    @Query("SELECT * FROM calories WHERE day < :day AND NOT deleted ORDER BY day DESC LIMIT 1") suspend fun caloriesBefore(day: String): CaloriesRow?
    @Query("SELECT * FROM profile") suspend fun profileNow(): ProfileRow?

    @Query("SELECT * FROM weigh_ins WHERE dirty") suspend fun dirtyWeighIns(): List<WeighInRow>
    @Query("SELECT * FROM calories WHERE dirty") suspend fun dirtyCalories(): List<CaloriesRow>
    @Query("SELECT * FROM profile WHERE dirty") suspend fun dirtyProfile(): ProfileRow?
    @Query(
        "SELECT (SELECT COUNT(*) FROM weigh_ins WHERE dirty) + (SELECT COUNT(*) FROM calories WHERE dirty) + " +
            "(SELECT COUNT(*) FROM profile WHERE dirty)",
    )
    fun dirtyCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWeighIns(rows: List<WeighInRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCalories(rows: List<CaloriesRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putProfile(row: ProfileRow)

    @Query("UPDATE weigh_ins SET dirty = 0 WHERE day = :day AND updatedAt = :at") suspend fun sentWeighIn(day: String, at: Long)
    @Query("UPDATE calories SET dirty = 0 WHERE day = :day AND updatedAt = :at") suspend fun sentCalories(day: String, at: Long)
    @Query("UPDATE profile SET dirty = 0 WHERE updatedAt = :at") suspend fun sentProfile(at: Long)
}

@Database(entities = [WeighInRow::class, CaloriesRow::class, ProfileRow::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): WeightDao
}
