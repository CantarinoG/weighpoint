package com.weighpoint.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.weighpoint.app.data.toRow
import com.weighpoint.app.ui.*
import com.weighpoint.core.History
import com.weighpoint.core.model.*
import com.weighpoint.core.model.Unit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Tests do not get the background worker for free, as phones do. */
class TestApp : WeighpointApp() {
    override fun onCreate() {
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(this, androidx.work.Configuration.Builder().build())
        super.onCreate()
    }
}

/** Draws the screens and uses them like a person would. The pictures end up in app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [35], qualifiers = "w392dp-h850dp-440dpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val vm by lazy { MainViewModel(rule.activity.application) }
    private val sample = Sample().history

    private fun show(content: @Composable () -> kotlin.Unit) = rule.setContent { WeighpointTheme { Box(Modifier.fillMaxSize().background(Colors.Black)) { content() } } }

    private fun shot(name: String) {
        rule.waitForIdle()
        File("build/screens").mkdirs()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }
            File("build/screens/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    /** Lets the app work while waiting. */
    private fun until(done: () -> Boolean) = rule.waitUntil(5000) { rule.waitForIdle(); done() }
    private fun has(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun scrollTo(text: String) = rule.onNodeWithText(text).performScrollTo()

    @Test fun `today before and after weighing`() {
        var h by mutableStateOf(sample)
        show { TodayScreen(vm, h, signInNeeded = false) }
        shot("today"); assertTrue(has("Save today") && has("3.4 kg to go") && has("Yesterday"))
        h = Sample(weighed = 81.0).history
        shot("today-done"); assertTrue(has("0.3 kg less than yesterday") && has("7-day average") && has("Change"))
    }

    @Test fun `an empty app explains itself everywhere`() {
        val empty = History(emptyList(), emptyList(), Profile(), sample.today)
        var screen by mutableStateOf(0)
        show { when (screen) { 0 -> TodayScreen(vm, empty, true); 1 -> ProgressScreen(vm, empty); 2 -> PlanScreen(vm, empty); 3 -> EntriesScreen(vm, empty); else -> LogScreen(vm, empty, empty.today, false) } }
        shot("empty-today"); assertTrue(has("start with your first weigh-in") && has("Your session ended"))
        for (i in 1..4) { screen = i; shot("empty-$i") }
    }

    @Test fun `one to twenty weigh-ins draw without trouble`() {
        var h by mutableStateOf(sample); var plan by mutableStateOf(false)
        show { if (plan) PlanScreen(vm, h) else ProgressScreen(vm, h) }
        for (count in listOf(1, 2, 8, 20)) {
            h = History((0 until count).map { WeighIn(dateOf(sample.today - it).toString(), 80 + it * .1, updatedAt = 1) }, if (count > 2) listOf(Calories(dateOf(sample.today).toString(), 2000, updatedAt = 1)) else emptyList(), Profile(if (count > 1) 75.0 else null), sample.today)
            plan = false; shot("few-$count"); plan = true; shot("few-$count-plan")
        }
    }

    @Test fun `the graph zooms, moves and reads a day`() {
        show { ProgressScreen(vm, sample) }
        shot("progress")
        val graph = rule.onNodeWithContentDescription("Graph of your weight", substring = true)
        fun range() = rule.onAllNodes(hasText(" to ", substring = true)).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.Text][0].text }.first { Regex("^[A-Z][a-z]{2} \\d+ to ").containsMatchIn(it) }
        assertEquals("Nov 8 to Dec 23", range()); assertTrue(has("change every week"))

        graph.performTouchInput { click(Offset(width * .4f, height * .4f)) }
        shot("progress-day"); assertTrue(has("that week"))

        graph.performTouchInput { pinch(Offset(width * .4f, 300f), Offset(width * .1f, 300f), Offset(width * .6f, 300f), Offset(width * .9f, 300f)) }
        val near = range(); shot("progress-near"); assertNotEquals("Nov 8 to Dec 23", near); assertFalse("reading a day ends", has("that week") && has("Nov 27"))
        graph.performTouchInput { swipe(Offset(width * .3f, 300f), Offset(width * .8f, 310f), 200) }
        val back = range(); assertNotEquals(near, back)
        repeat(3) { graph.performTouchInput { pinch(Offset(width * .1f, 300f), Offset(width * .4f, 300f), Offset(width * .9f, 300f), Offset(width * .6f, 300f)) } }
        shot("progress-all"); assertEquals("Aug 3 to Dec 23", range()); assertTrue(has("change every 4 weeks"))
        rule.onNodeWithContentDescription("Zoom out").assertIsNotEnabled()
        repeat(6) { rule.onNodeWithContentDescription("Zoom in").performClick(); rule.waitForIdle() }
        shot("progress-close"); assertEquals("Dec 9 to Dec 23", range())
        // Up and down belongs to the page.
        graph.performTouchInput { swipeUp() }
        rule.waitForIdle(); assertEquals("Dec 9 to Dec 23", range()); shot("progress-scrolled")
        scrollTo("Highest"); shot("progress-stats"); scrollTo("All weigh-ins"); shot("progress-weeks")
        rule.onNodeWithContentDescription("Week of Nov 9", substring = true).performClick(); shot("progress-week")
        assertTrue(has("Nov 9 to Nov 15"))
    }

    @Test fun `plan sentences and warnings`() {
        fun plan(kcal: Int? = null, goal: Double = 78.0) = Sample().data.let { d ->
            d.copy(calories = d.calories + listOfNotNull(kcal?.let { Calories("2026-12-24", it, updatedAt = 1) }), profile = Profile(goal, 178)).history(LocalDate.parse("2026-12-24"))
        }
        var h by mutableStateOf(plan())
        show { PlanScreen(vm, h) }
        shot("plan"); assertTrue(has("You would reach 78.0 kg around")); assertEquals(emptyList<String>(), warnings(h))
        scrollTo("Calories over time"); shot("plan-more")
        h = plan(1300); assertTrue(warnings(h).single().startsWith("That is very little food")); h = plan(3000); shot("plan-gain"); assertTrue(outlook(h).contains("gain weight and not reach"))
        h = plan(goal = 55.0); assertTrue(warnings(h).any { "healthy range" in it })
    }

    @Test fun `settings, all weigh-ins, another day, sign-in and pounds`() {
        var screen by mutableStateOf(0)
        val pounds = Sample(unit = Unit.Lb).history
        show { when (screen) { 0 -> SettingsScreen(vm, sample); 1 -> EntriesScreen(vm, sample); 2 -> LogScreen(vm, sample, sample.today - 1, false); 3 -> SignInScreen(vm); 4 -> ProgressScreen(vm, pounds); else -> TodayScreen(vm, pounds, false) } }
        shot("settings")
        for (i in 1..5) { screen = i; shot(listOf("", "entries", "log", "signin", "pounds", "pounds-today")[i]) }
        assertTrue(has("lb to go"))
    }

    @Test fun `slides, types, steps, saves and undoes`() {
        val today = LocalDate.now()
        val app = rule.activity.application as WeighpointApp
        runBlocking { for (i in 1..20) app.container.weights.setWeight(today.minusDays(i.toLong()), 80.0) }
        show { val h by vm.history.collectAsState(); h?.takeIf { !it.isEmpty }?.let { TodayScreen(vm, it, false) } }
        val number = hasSetTextAction()
        until { rule.onAllNodes(number).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(number).assertTextEquals("80.0")
        rule.onNodeWithContentDescription("0.1 more").performClick(); rule.onNode(number).assertTextEquals("80.1")
        val gap = rule.density.density * 11
        rule.onNodeWithContentDescription("Weight ruler").performTouchInput { down(center); moveBy(Offset(-viewConfiguration.touchSlop, 0f)); repeat(5) { moveBy(Offset(-gap, 0f), 100) }; advanceEventTime(300); up() }
        rule.onNode(number).assertTextEquals("80.6")
        rule.onNode(number).performClick(); rule.onNode(number).performTextReplacement("79,4"); rule.onNodeWithText("Save today").performClick()
        until { has("0.6 kg less than yesterday") }
        assertEquals(79.4, runBlocking { app.container.weights.snapshot().weighIns.first { it.day == today.toString() }.kg }, 0.0)
        assertEquals("79.4 kg saved", vm.toast!!.text)
        vm.undo(); until { has("Save today") }
        vm.stepGoal(5); until { vm.history.value?.profile?.goalKg == 80.0 }
        vm.stepGoal(-5); until { vm.history.value?.profile?.goalKg == 79.5 }
        vm.stepKcal(50); until { vm.history.value?.kcal == 2000 }
        repeat(3) { vm.stepKcal(50) }; until { vm.history.value?.kcal == 2150 }
    }

    @Test fun `the app opens at sign-in`() {
        rule.setContent { WeighpointTheme { App(vm) } }
        until { has("Create an account") }
    }

    @Test fun `the tabs, the middle button and going back`() {
        show { SignedIn(vm, sample) }
        shot("app-today")
        rule.onNode(hasText("Progress") and isSelectable()).performClick(); shot("app-progress"); assertTrue(has("7-day average"))
        repeat(4) { rule.onRoot().performTouchInput { swipeUp(startY = height * .7f, endY = height * .1f) }; rule.waitForIdle() }
        rule.onNodeWithText("All weigh-ins").performClick(); shot("app-entries"); assertEquals(Route.Entries, vm.stack.last())
        rule.onNodeWithContentDescription("Add a weight").performClick(); rule.waitForIdle()
        assertEquals(Route.Log(sample.today), vm.stack.last())
        rule.onNodeWithContentDescription("Day before").performClick(); rule.waitForIdle(); assertEquals(Route.Log(sample.today - 1), vm.stack.last()); assertTrue(has("Delete this weigh-in"))
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); assertEquals("one step back leaves the day", Route.Entries, vm.stack.last())
        rule.onNode(hasText("Plan") and isSelectable()).performClick(); rule.waitForIdle(); assertTrue(has("Goal weight"))
        rule.onNode(hasText("Settings") and isSelectable()).performClick(); shot("app-settings"); assertTrue(has("Remind me to weigh"))
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); assertEquals(listOf<Route>(Route.Today), vm.stack)
    }
}
