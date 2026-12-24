package com.weighpoint.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.weighpoint.app.account.SyncWorker
import com.weighpoint.app.ui.App
import com.weighpoint.app.ui.MainViewModel
import com.weighpoint.app.ui.Route
import com.weighpoint.app.ui.WeighpointTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) open(intent)
        setContent { WeighpointTheme { App(vm) } }
    }

    override fun onStart() {
        super.onStart()
        // Brings in what changed on other devices.
        SyncWorker.soon(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        // Coming back from the recent apps repeats the old intent.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.getStringExtra(EXTRA_OPEN)) {
            TODAY -> vm.tab(Route.Today)
            TYPE -> vm.typeToday()
            PROGRESS -> vm.tab(Route.Progress)
        }
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val TODAY = "today"
        const val TYPE = "type"
        const val PROGRESS = "progress"
    }
}
