package com.weighpoint.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.weighpoint.core.sync.Session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.LocalDate

data class AppSettings(
    val remind: Boolean = false,
    /** Minutes after midnight. */
    val remindAt: Int = 7 * 60,
    /** The last day that needs no reminder any more, because it was already given or skipped. */
    val reminded: LocalDate? = null,
    val lastSyncAt: Long? = null,
    /** The user has zoomed the graph before, so it needs no explaining. */
    val knowsZoom: Boolean = false,
    /** The user opened Xiaomi's Autostart list, whose state Android gives no way to check. */
    val sawAutostart: Boolean = false,
)

/** Settings that stay on this phone. The session is encrypted with a key held by the Android Keystore. */
class SettingsRepository(private val store: DataStore<Preferences>, private val cipher: SecretCipher) : WeightRepository.Cursors {
    private val prefs = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    val settings: Flow<AppSettings> = prefs.map { p ->
        AppSettings(p[REMIND] == true, p[REMIND_AT] ?: (7 * 60), p[REMINDED]?.let(LocalDate::parse), p[LAST_SYNC], p[ZOOMED] == true, p[AUTOSTART] == true)
    }

    /** Null when signed out. */
    val session: Flow<Session?> = prefs.map { p ->
        p[SESSION]?.let { runCatching { Json.decodeFromString<Session>(cipher.decrypt(it)) }.getOrNull() }
    }

    suspend fun setSession(session: Session?) = store.edit {
        if (session == null) it.remove(SESSION)
        else it[SESSION] = cipher.encrypt(Json.encodeToString(Session.serializer(), session))
    }

    /** [skip] is the day to stay quiet on, for a time that has already passed today. */
    suspend fun setReminder(on: Boolean, at: Int, skip: LocalDate?) = store.edit {
        it[REMIND] = on
        it[REMIND_AT] = at
        if (skip == null) it.remove(REMINDED) else it[REMINDED] = skip.toString()
    }

    suspend fun setReminded(day: LocalDate) = store.edit { it[REMINDED] = day.toString() }
    suspend fun setLastSync(at: Long?) = store.edit { if (at == null) it.remove(LAST_SYNC) else it[LAST_SYNC] = at }
    suspend fun setKnowsZoom() = store.edit { it[ZOOMED] = true }
    suspend fun setSawAutostart() = store.edit { it[AUTOSTART] = true }

    override suspend fun get(): String? = prefs.first()[CURSOR]
    override suspend fun set(cursor: String?) {
        store.edit { if (cursor == null) it.remove(CURSOR) else it[CURSOR] = cursor }
    }

    private companion object {
        val SESSION = stringPreferencesKey("session_enc")
        val CURSOR = stringPreferencesKey("sync_cursor")
        val LAST_SYNC = longPreferencesKey("last_sync")
        val REMIND = booleanPreferencesKey("remind")
        val REMIND_AT = intPreferencesKey("remind_at")
        val REMINDED = stringPreferencesKey("reminded")
        val ZOOMED = booleanPreferencesKey("knows_zoom")
        val AUTOSTART = booleanPreferencesKey("saw_autostart")
    }
}
