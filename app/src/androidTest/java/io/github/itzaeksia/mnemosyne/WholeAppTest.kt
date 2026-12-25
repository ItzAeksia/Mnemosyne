package io.github.itzaeksia.mnemosyne

import android.app.job.JobScheduler
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The app from its first launch to finding a picture, as a person would use it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class WholeAppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext.applicationContext as MnemosyneApp
    private val made = MadeUp(app)

    @After
    fun tidyUp() = made.clear()

    private fun photograph(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        compose.waitForIdle()
        Thread.sleep(900)
        val shot = tools.uiAutomation.takeScreenshot() ?: return
        File(folder, "phone-$name-${android.os.Build.VERSION.SDK_INT}.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun fromTheFirstLaunchToFindingAPicture() {
        app.settings.change { it.copy(welcomed = false, paused = false, hideRecents = false, lock = false, photos = true, hiddenAlbums = emptySet(), model = null, searching = null, noModel = false) }
        made.screenshot("Screenshot_20270114_120000_Chrome.png", listOf("Your parcel arrives Thursday", "Tracking code 482913"))
        made.screenshot("Screenshot_20270114_120100_Maps.png", listOf("Boarding gate closes 14:30", "Window seat 22A"))
        made.screenshot("Screenshot_20270114_120200_WhatsApp.png", List(105) { "Message number ${2000 + it}" }, height = 9000)

        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use {
            compose.waitUntilAtLeastOneExists(hasText("Next"), 20_000)
            photograph("1-welcome")
            compose.onNodeWithText("Next").performClick()
            compose.onNodeWithText("Photos too").assertIsDisplayed()
            compose.onNodeWithText("Next").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Not now"), 5_000)
            photograph("1b-models")
            compose.onNodeWithText("Not now").performClick()
            compose.onNodeWithText("Start").performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Search your pictures"), 20_000)
            compose.waitUntil("everything read", 180_000) { app.scanner.state.value.let { !it.running && it.count.left == 0 && it.count.read >= 3 } }
            photograph("2-home")

            compose.onNodeWithContentDescription("Search your pictures").performTextInput("trakcing")
            compose.waitUntilAtLeastOneExists(hasText("Found 1"), 10_000)
            photograph("3-search")
            compose.onAllNodesWithContentDescription("Screenshot of Chrome", substring = true).onFirst().performClick()
            compose.waitUntilAtLeastOneExists(hasText("1 of 1"), 10_000)
            compose.waitUntilAtLeastOneExists(hasTestTag("picture"), 15_000)
            photograph("4-picture")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Found 1"), 10_000)
            compose.onNodeWithContentDescription("Clear").performClick()

            compose.waitUntilAtLeastOneExists(hasContentDescription("Screenshot of WhatsApp", substring = true), 10_000)
            compose.onAllNodesWithContentDescription("Screenshot of WhatsApp", substring = true).onFirst().performClick()
            compose.waitUntilAtLeastOneExists(hasTestTag("picture"), 15_000)
            photograph("5-long")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Settings"), 10_000)
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Wait for the charger"), 10_000)
            photograph("6-settings")
        }
        val jobs = app.getSystemService(JobScheduler::class.java)
        assertTrue("Watching for new pictures", jobs.getPendingJob(2) != null)
        assertTrue("A daily check", jobs.getPendingJob(3) != null)
    }

    /** More than a handful, so it runs with its notification, as a real first scan does. */
    @Test
    fun aLongerScanRunsInTheBackground() {
        app.settings.change { it.copy(welcomed = true, paused = false, hideRecents = false, lock = false, chargingOnly = false, photos = true, hiddenAlbums = emptySet(), model = null, searching = null, noModel = false) }
        app.holder.open()!!.startAgain()
        repeat(34) { made.screenshot("Screenshot_20270115_1200${10 + it}_Chrome.png", listOf("Ticket ${7000 + it}"), height = 1200) }
        val open = ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java))
        compose.waitUntil("it to start", 60_000) { app.scanner.state.value.let { it.running && it.count.read > 0 } }
        photograph("7-reading")
        open.close()
        val end = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < end && app.scanner.state.value.count.left > 0) Thread.sleep(500)
        assertEquals("Finished with the app closed", 0, app.scanner.state.value.count.left)
        val index = app.holder.open()!!
        assertEquals(1, app.finder.find("7033", app.settings.settings.value, index.pics(app.settings.settings.value)).size)
    }
}
