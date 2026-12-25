package io.github.itzaeksia.mnemosyne.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.itzaeksia.mnemosyne.core.ModelKind
import io.github.itzaeksia.mnemosyne.core.Models
import io.github.itzaeksia.mnemosyne.data.Album
import io.github.itzaeksia.mnemosyne.data.Count
import io.github.itzaeksia.mnemosyne.data.Filter
import io.github.itzaeksia.mnemosyne.data.Pic
import io.github.itzaeksia.mnemosyne.data.ReadingFont
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.scan.ScanState
import io.github.itzaeksia.mnemosyne.theme.LocalShades
import io.github.itzaeksia.mnemosyne.theme.MnemosyneTheme
import io.github.itzaeksia.mnemosyne.theme.Palette
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals

/** Uses the real screens with made-up pictures, and saves an image of each to build/screens. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.parse("2027-01-14")
    private fun at(day: Long) = today.minusDays(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val pics = List(40) { i -> Pic(i + 1L, at(if (i < 4) 0 else if (i < 7) 1 else i.toLong() * 2), i % 3 != 1, if (i % 3 != 1) "1" else "2", if (i % 3 != 1) "Screenshots" else "Camera", if (i % 3 != 1) listOf("Chrome", "WhatsApp", "Maps")[i % 3] else null, 1440, 3120) }

    private object Drawn : Pictures {
        private val made = HashMap<Long, Bitmap>()
        override fun ready(id: Long, screenshot: Boolean): Bitmap = made.getOrPut(id) {
            Bitmap.createBitmap(300, 480, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = Canvas(bitmap)
                val hue = (id * 47 % 360).toFloat()
                if (id % 3 == 2L) {
                    canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 480f, Color.HSVToColor(floatArrayOf(hue, 0.4f, 0.95f)), Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.7f, 0.5f)), Shader.TileMode.CLAMP) })
                    canvas.drawCircle(210f, 130f, 34f, Paint().apply { color = Color.WHITE; alpha = 210; isAntiAlias = true })
                } else {
                    canvas.drawColor(if (id % 2 == 0L) Color.WHITE else Color.rgb(24, 24, 32))
                    canvas.drawRect(0f, 0f, 300f, 60f, Paint().apply { color = Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.85f)) })
                    for (line in 0 until 11) canvas.drawRoundRect(24f, 90f + line * 34, 24f + 110 + (id * 31 + line * 53) % 140, 104f + line * 34, 6f, 6f, Paint().apply { color = Color.GRAY; alpha = 150 })
                }
            }
        }
        override suspend fun small(id: Long, screenshot: Boolean) = ready(id, screenshot)
        override suspend fun whole(id: Long): Bitmap? = if (id == 99L) null else ready(id, false)
        override suspend fun pieces(id: Long, width: Int) = if (id == 50L) Pieces(6, { 0.625f }) { ready(it + 60L, true) } else null
    }

    private fun show(settings: Settings = Settings(followPhone = false), content: @Composable () -> Unit) {
        compose.setContent {
            MnemosyneTheme(settings, settings.palette(true)) {
                CompositionLocalProvider(LocalPictures provides Drawn) { Box(Modifier.fillMaxSize().background(LocalShades.current.bg)) { content() } }
            }
        }
        compose.waitForIdle()
    }

    private fun save(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Home(
        settings: Settings = Settings(followPhone = false), access: Access = Access.ALL, pics: List<Pic> = this.pics, typed: String = "", found: List<Pic>? = null,
        scan: ScanState = ScanState(count = Count(40)), charging: Boolean = false, filter: Filter = Filter(), hasModel: Boolean = true, onFilter: (Filter) -> Unit = {}, onModel: () -> Unit = {}, onType: (String) -> Unit = {}, onOpen: (List<Pic>, Int) -> Unit = { _, _ -> }, onScan: () -> Unit = {}, onPause: () -> Unit = {},
    ) = HomeScreen(settings, access, pics, filter, Choices(Filter.dates(this.pics, today), albums, Filter.apps(this.pics)), hasModel, typed, found, scan, charging, today, onType, onFilter, onModel, {}, onOpen, {}, {}, onScan, onPause)

    @Test
    fun homeShowsTheNewestPicturesByDay() {
        var opened = -1
        show { Home(onOpen = { _, at -> opened = at }) }
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNodeWithContentDescription("Photo, 14 January 2027").performClick()
        assertEquals(1, opened)
        save("home")
    }

    @Test
    fun theScanSaysWhatItsWaitingFor() {
        var scan by mutableStateOf(ScanState(count = Count(1204, 18796)))
        var settings by mutableStateOf(Settings(followPhone = false))
        var charging by mutableStateOf(false)
        val pressed = mutableListOf<String>()
        show { Home(settings, scan = scan, charging = charging, onScan = { pressed += "scan" }, onPause = { pressed += "pause" }) }
        compose.onNodeWithText("Waiting for your charger").assertIsDisplayed()
        compose.onNodeWithText("1,204 of 20,000").assertIsDisplayed()
        compose.onNodeWithText("Scan now").performClick()
        save("home-waiting")
        scan = scan.copy(running = true); charging = true
        compose.onNodeWithText("Reading your pictures").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause").performClick()
        save("home-reading")
        scan = scan.copy(running = false); settings = settings.copy(paused = true)
        compose.onNodeWithText("Paused").assertIsDisplayed()
        compose.onNodeWithText("Carry on").assertIsDisplayed()
        assertEquals(listOf("scan", "pause"), pressed)
        scan = ScanState(count = Count(20_000))
        compose.onNodeWithText("Paused").assertDoesNotExist()
    }

    @Test
    fun searching() {
        var typed by mutableStateOf("")
        show { Home(typed = typed, found = if (typed.isEmpty()) null else if (typed == "zzz") emptyList() else pics.take(8), onType = { typed = it }) }
        compose.onNodeWithContentDescription("Search your pictures").performTextInput("boarding pass")
        compose.onNodeWithText("Found 8").assertIsDisplayed()
        save("search")
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("Today").assertIsDisplayed()
        typed = "zzz"
        compose.onNodeWithText("Nothing found for \"zzz\"").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1500)
        save("search-nothing")
    }

    @Test
    fun filters() {
        var filter by mutableStateOf(Filter())
        show { Home(pics = filter.keep(pics), filter = filter, onFilter = { filter = it }) }
        compose.onNodeWithText("Photos").performClick()
        assertEquals(false, filter.screenshots)
        compose.onNodeWithText("Screenshots").performClick()
        compose.onNodeWithText("Date").performScrollTo().performClick()
        compose.onNodeWithText("Last 7 days").performClick()
        assertEquals("Last 7 days", filter.dates?.label)
        compose.onNodeWithText("App").performScrollTo().performClick()
        compose.onNodeWithText("Any app").assertIsDisplayed()
        compose.onNodeWithText("Chrome").performClick()
        assertEquals("Chrome", filter.app)
        compose.onNodeWithText("Clear").performScrollTo()
        save("filters")
        filter = Filter(dates = Filter.dates(pics, today)[0], app = "Nothing")
        compose.onNodeWithText("Clear the filters").performClick()
        assertEquals(Filter(), filter)
    }

    @Test
    fun withoutAModel() {
        var opened = 0
        var typed by mutableStateOf("")
        show { Home(typed = typed, found = if (typed.isEmpty()) null else emptyList(), hasModel = false, onModel = { opened++ }) }
        compose.onNodeWithText("Find pictures by what they show").performClick()
        save("home-no-model")
        typed = "dog"
        compose.onNodeWithText("Choose a model").performClick()
        assertEquals(2, opened)
    }

    private val missing = Models.all.map { ModelView(it, ModelState.MISSING) }

    @Composable
    private fun Chooser(models: List<ModelView>, adding: Float? = null, said: String? = null, onDownload: (ModelKind) -> Unit = {}) = ModelChooser(models, adding, said, Count(9000, 11_000), onDownload, {})

    @Test
    fun choosingAModel() {
        var models by mutableStateOf(missing)
        var adding by mutableStateOf<Float?>(null)
        var said by mutableStateOf<String?>(null)
        var wanted = ""
        show { ModelScreen({ Chooser(models, adding, said) { wanted = it.id } }, models.any { it.state == ModelState.IN_USE }, {}, {}) }
        save("model")
        compose.onAllNodesWithText("Download")[1].performClick()
        assertEquals("standard", wanted)
        adding = 0.6f
        compose.onNodeWithText("Checking the file").performScrollTo().assertIsDisplayed()
        save("model-adding")
        adding = null; said = "That file is damaged, or the download didn't finish. Download it again."
        compose.onNodeWithText(said!!).assertExists()
        said = null
        models = listOf(ModelView(Models.small, ModelState.GETTING_READY), ModelView(Models.standard, ModelState.STILL_SEARCHING))
        compose.onNodeWithText("Getting ready. 11,000 pictures left to look at.").assertExists()
        save("model-switching")
        models = listOf(ModelView(Models.small, ModelState.WRONG_PHONE), ModelView(Models.standard, ModelState.IN_USE))
        compose.onNodeWithText("This one can't run on your phone's processor.").assertExists()
        compose.onNodeWithText("Stop using a model").performScrollTo().performClick()
        compose.onNodeWithText("Stop using a model?").assertIsDisplayed()
    }

    @Test
    fun withNoPicturesOrPermission() {
        var access by mutableStateOf(Access.NONE)
        show { Home(access = access, pics = emptyList(), scan = ScanState()) }
        compose.onNodeWithText("Allow").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1500)
        save("home-not-allowed")
        access = Access.SOME
        compose.onNodeWithText("Choose pictures").assertIsDisplayed()
        access = Access.ALL
        compose.onNodeWithText("No pictures yet").assertIsDisplayed()
        save("home-empty")
    }

    @Test
    fun lookingAtAPicture() {
        show { ViewerScreen(pics, 1, {}, {}, {}) }
        compose.onNodeWithText("2 of 40").assertIsDisplayed()
        compose.onNodeWithText("Thursday 14 January 2027").assertIsDisplayed()
        compose.onNodeWithContentDescription("Share").assertIsDisplayed()
        save("picture")
    }

    @Test
    fun aLongScreenshotAndOneThatsGone() {
        var id by mutableStateOf(50L)
        show { androidx.compose.runtime.key(id) { ViewerScreen(listOf(pics[0].copy(id = id)), 0, {}, {}, {}) } }
        save("picture-long")
        id = 99
        compose.onNodeWithText("This picture can't be opened. It may have been moved or deleted.").assertIsDisplayed()
    }

    @Composable
    private fun SettingsPage(settings: Settings, access: Access = Access.ALL, count: Count = Count(1204, 18_793, 3), onChange: ((Settings) -> Settings) -> Unit = {}, onReadAgain: () -> Unit = {}) =
        SettingsScreen(settings, count, access, true, onChange, {}, {}, {}, {}, "Small, in use", {}, {}, onReadAgain, {}, {})

    @Test
    fun settingsPage() {
        var settings by mutableStateOf(Settings(followPhone = false))
        show { SettingsPage(settings, onChange = { settings = it(settings) }) }
        compose.onNodeWithText("Photos too").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Screenshots only").performClick()
        compose.onNodeWithText("Photos too").assertIsNotSelected()
        compose.onNodeWithText("1,204 done, 18,793 waiting, 3 couldn't be read").performScrollTo().assertIsDisplayed()
        save("settings")
        compose.onNodeWithText("Source code").performScrollTo()
        save("settings-end")
    }

    @Test
    fun readingEverythingAgainAsksFirst() {
        var again = 0
        show { SettingsPage(Settings(followPhone = false), onReadAgain = { again++ }) }
        compose.onNodeWithText("Read everything again").performScrollTo().performClick()
        assertEquals(0, again)
        compose.onNodeWithText("Read again").performClick()
        assertEquals(1, again)
    }

    private val albums = listOf(Album("1", "Screenshots", 1204, 1), Album("2", "Camera", 18_000, 2), Album("3", "WhatsApp Images", 795, 5), Album("4", "Bank", 1, 6))

    @Test
    fun albumsCanBeLeftOut() {
        var hidden by mutableStateOf(setOf("4"))
        show { AlbumsScreen(albums, hidden, { hidden = it }, {}) }
        compose.onNodeWithText("1 picture").assertIsDisplayed()
        compose.onNodeWithText("Camera").performClick()
        assertEquals(setOf("4", "2"), hidden)
        save("albums")
    }

    @Test
    fun theFirstLaunch() {
        var step by mutableStateOf(0)
        var access by mutableStateOf(Access.NONE)
        var settings by mutableStateOf(Settings(followPhone = false))
        var done = false
        show { WelcomeScreen(step, settings, access, false, true, { step = it }, { settings = it(settings) }, { access = Access.ALL; step = 2 }, { Chooser(missing) }, false, {}, { done = true }) }
        compose.mainClock.advanceTimeBy(1500)
        save("welcome-1")
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Screenshots only").performClick()
        assertEquals(false, settings.photos)
        save("welcome-2")
        compose.onNodeWithText("Allow").performClick()
        compose.onNodeWithText("Find by what it shows").assertIsDisplayed()
        compose.onNodeWithText("Recommended").assertExists()
        save("welcome-3")
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Keep it private").assertIsDisplayed()
        save("welcome-4")
        compose.onNodeWithText("Start").performClick()
        assertEquals(true, done)
    }

    @Test
    fun lookPage() {
        var settings by mutableStateOf(Settings())
        show { LookScreen(settings, { settings = it(settings) }, {}) }
        save("look")
        compose.onNodeWithText("Atkinson Hyperlegible").performScrollTo().performClick()
        assertEquals(ReadingFont.ATKINSON, settings.font)
    }

    @Test
    fun lockedAndUnreadable() {
        var unreadable by mutableStateOf(false)
        show { if (unreadable) UnreadableScreen({}, {}) else LockedScreen {} }
        compose.onNodeWithText("Unlock").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1500)
        save("locked")
        unreadable = true
        compose.onNodeWithText("Try again").assertIsDisplayed()
        save("unreadable")
    }

    /** Every page at the biggest text size, on a narrow phone. The main button on each must still be reachable. */
    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun theLargestText() {
        val big = Settings(followPhone = false, textScale = 1.6f)
        var page by mutableStateOf(0)
        show(big) {
            when (page) {
                0 -> Home(big, scan = ScanState(count = Count(1204, 18796)))
                1 -> SettingsPage(big)
                2 -> WelcomeScreen(0, big, Access.NONE, false, true, {}, {}, {}, { Chooser(missing) }, false, {}, {})
                3 -> WelcomeScreen(1, big, Access.NONE, true, true, {}, {}, {}, { Chooser(missing) }, false, {}, {})
                4 -> WelcomeScreen(3, big, Access.ALL, false, true, {}, {}, {}, { Chooser(missing) }, false, {}, {})
                5 -> AlbumsScreen(albums, setOf("4"), {}, {})
                6 -> LookScreen(big, {}, {})
                7 -> ViewerScreen(pics, 0, {}, {}, {})
                8 -> LockedScreen {}
                9 -> UnreadableScreen({}, {})
                10 -> Home(big, typed = "boarding", found = emptyList())
                11 -> ModelScreen({ Chooser(missing) }, true, {}, {})
                12 -> WelcomeScreen(2, big, Access.ALL, false, true, {}, {}, {}, { Chooser(missing) }, false, {}, {})
            }
        }
        val reach = listOf("Scan now", "Look", "Next", "Allow", "Start", "Albums", "Look", "1 of 40", "Unlock", "Try again", "Nothing found for \"boarding\"", "Stop using a model", "Not now")
        for ((i, words) in reach.withIndex()) {
            page = i
            compose.mainClock.advanceTimeBy(1500)
            compose.waitForIdle()
            compose.onNodeWithText(words).assertExists()
            save("large-$i")
        }
    }

    @Test
    fun everyTheme() {
        var palette by mutableStateOf(Palette.NIGHT)
        compose.setContent {
            val settings = Settings(followPhone = false, single = palette)
            MnemosyneTheme(settings, palette) {
                CompositionLocalProvider(LocalPictures provides Drawn) { Box(Modifier.fillMaxSize().background(LocalShades.current.bg)) { Home(settings, scan = ScanState(running = true, count = Count(9000, 11_000))) } }
            }
        }
        for (each in Palette.entries) {
            palette = each
            compose.mainClock.advanceTimeBy(1000)
            save("theme-${each.name.lowercase()}")
        }
    }
}
