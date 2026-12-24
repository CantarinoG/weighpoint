package com.weighpoint.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.weighpoint.app.account.Account
import com.weighpoint.app.container
import com.weighpoint.app.data.AppSettings
import com.weighpoint.core.History
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.Unit
import com.weighpoint.core.sync.SupabaseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

sealed interface Route {
    data object Today : Route
    data object Progress : Route
    data object Plan : Route
    data object Settings : Route
    data object Entries : Route

    /** Adds or changes the weight of [day]. With [type], the keyboard is already open. */
    data class Log(val day: Int, val type: Boolean = false) : Route

    /** Shown over the app when the session ended but the data is still here. */
    data object SignIn : Route
}

data class Toast(val text: String, val undo: (suspend () -> kotlin.Unit)? = null, val id: Long = System.nanoTime())

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.container
    private val weights = container.weights
    private val settingsRepo = container.settings

    val account = container.account.state.stateIn(viewModelScope, SharingStarted.Eagerly, Account.State.Loading)
    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val unsynced = weights.unsynced.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val syncProblem = container.account.problem

    // Delays stand still while the phone sleeps, so a long one would leave yesterday on screen.
    private val date = flow { while (true) { emit(LocalDate.now()); delay(1_000) } }.distinctUntilChanged()
    val history = combine(weights.data, date) { data, today -> data.history(today) }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null as History?)

    var stack by mutableStateOf<List<Route>>(listOf(Route.Today))
        private set
    var toast by mutableStateOf<Toast?>(null)
        private set

    fun tab(route: Route) { stack = if (route == Route.Today) listOf(route) else listOf(Route.Today, route) }
    fun push(route: Route) { stack = stack + route }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun log(day: Int, type: Boolean = false) { stack = stack.filterNot { it is Route.Log } + Route.Log(day, type) }
    fun typeToday() { stack = listOf(Route.Today); log(LocalDate.now().toEpochDay().toInt(), type = true) }

    fun say(text: String, undo: (suspend () -> kotlin.Unit)? = null) {
        val shown = Toast(text, undo).also { toast = it }
        viewModelScope.launch { delay(4500); if (toast?.id == shown.id) toast = null }
    }

    fun undo() {
        val action = toast?.undo ?: return
        toast = null
        viewModelScope.launch { action() }
    }

    fun save(day: Int, tenths: Int, unit: Unit) = viewModelScope.launch {
        val before = weights.setWeight(dateOf(day), unit.kg(tenths))
        if (stack.last() is Route.Log) back()
        say("${unit.show(unit.kg(tenths))} ${unit.label} saved") { weights.setWeight(dateOf(day), before) }
    }

    fun delete(day: Int) = viewModelScope.launch {
        val before = weights.setWeight(dateOf(day), null)
        if (stack.last() is Route.Log) back()
        say("Weigh-in deleted") { weights.setWeight(dateOf(day), before) }
    }

    private fun edit(change: (Profile) -> Profile) = viewModelScope.launch { weights.editProfile(change) }
    fun setUnit(unit: Unit) = edit { it.copy(unit = unit) }
    fun setHeight(cm: Int?) = edit { it.copy(heightCm = cm) }
    fun setGoal(tenths: Int) = edit { it.copy(goalKg = it.unit.kg(tenths)) }

    /** The first step starts from a round number near the current weight. */
    fun stepGoal(by: Int) {
        val now = history.value?.let { h -> h.last?.let(h::trend) } ?: 70.0
        edit { p ->
            val tenths = p.goalKg?.let { p.unit.tenths(it) + by } ?: (p.unit.tenths(now) / 10 * 10)
            p.copy(goalKg = p.unit.kg(tenths).coerceIn(30.0, 250.0))
        }
    }

    fun setKcal(kcal: Int) = viewModelScope.launch { weights.setCalories(LocalDate.now(), kcal) }

    fun stepKcal(by: Int) = viewModelScope.launch {
        weights.editCalories(LocalDate.now()) { now -> if (now == null) 2000 else (now + by).coerceIn(KCAL) }
    }

    fun setReminder(on: Boolean, at: Int) = viewModelScope.launch {
        // Switching it on in the evening should not remind about the morning right away.
        val passed = LocalTime.now().let { it.hour * 60 + it.minute } >= at
        settingsRepo.setReminder(on, at, LocalDate.now().takeIf { passed })
        container.reminders.refresh()
    }

    fun knowsZoom() { if (!settings.value.knowsZoom) viewModelScope.launch { settingsRepo.setKnowsZoom() } }
    fun sawAutostart() = viewModelScope.launch { settingsRepo.setSawAutostart() }

    /** Returns what went wrong, in words, or null. Survives leaving the screen half way. */
    suspend fun authenticate(create: Boolean, email: String, password: String): String? =
        viewModelScope.async { signIn(create, email, password) }.await()

    private suspend fun signIn(create: Boolean, email: String, password: String): String? = try {
        if (create) container.account.signUp(email, password) else container.account.signIn(email, password)
        stack = listOf(Route.Today)
        if (!create) container.account.sync()
        null
    } catch (e: SupabaseException) {
        when (e.kind) {
            SupabaseException.Kind.Network -> "No connection. Signing in needs one."
            SupabaseException.Kind.WrongCredentials -> "That email and password do not match."
            SupabaseException.Kind.EmailTaken -> "That email already has an account. Sign in instead, with the password you use in Habitlock or braindump."
            SupabaseException.Kind.WeakPassword -> "Pick a stronger password."
            SupabaseException.Kind.InvalidEmail -> "That does not look like an email address."
            SupabaseException.Kind.ConfirmationRequired -> "Open the link in the email we sent you, then sign in."
            SupabaseException.Kind.RateLimited -> "Too many tries. Wait a minute."
            else -> "The server refused: ${e.message}"
        }
    }

    fun syncNow() = viewModelScope.launch { say(syncMessage(container.account.sync())) }
    suspend fun trySync() = container.account.sync()

    /** Read from the phone, because [unsynced] can lag a moment behind. */
    suspend fun hasUnsynced() = weights.unsynced.first() > 0
    fun signOut() = viewModelScope.launch { container.account.signOut(); stack = listOf(Route.Today) }

    companion object {
        val KCAL = 500..8000
    }
}

fun syncMessage(problem: SupabaseException.Kind?): String = when (problem) {
    null -> "Everything is synced"
    SupabaseException.Kind.Network -> "No connection. Changes are safe here and sync later."
    SupabaseException.Kind.SignedOut -> "Sign in again to keep syncing"
    SupabaseException.Kind.RateLimited -> "The server is busy. Trying again later."
    else -> "The server refused the sync"
}
