package com.weighpoint.app

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.weighpoint.app.account.Account
import com.weighpoint.app.account.SyncWorker
import com.weighpoint.app.data.AndroidKeystoreCipher
import com.weighpoint.app.data.AppDatabase
import com.weighpoint.app.data.HttpUrlConnectionTransport
import com.weighpoint.app.data.SettingsRepository
import com.weighpoint.app.data.WeightRepository
import com.weighpoint.app.reminders.Reminders
import com.weighpoint.core.sync.SupabaseAuth
import com.weighpoint.core.sync.SupabaseRemote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

private val Context.dataStore by preferencesDataStore("settings")

/** Wires the app together by hand. */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = HttpUrlConnectionTransport()

    val settings = SettingsRepository(context.dataStore, AndroidKeystoreCipher())
    val weights = WeightRepository(Room.databaseBuilder(context, AppDatabase::class.java, "weighpoint.db").build(), settings)
    val account = Account(
        settings, weights,
        SupabaseAuth(http, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY),
        remote = { token -> SupabaseRemote(http, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, token) },
    )
    val reminders = Reminders(context, weights, settings, account)

    fun start() {
        Reminders.createChannel(context)
        // Any change, from the user or another device, can settle the reminder and shows in the widget.
        scope.launch { combine(weights.data, account.state) { data, state -> data to state }.distinctUntilChanged().conflate().collect { reminders.refresh() } }
        SyncWorker.periodically(context)
        scope.launch { weights.unsynced.distinctUntilChanged().filter { it > 0 }.collect { SyncWorker.soon(context) } }
    }
}
