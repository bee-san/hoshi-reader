package moe.antimony.hoshi.features.statistics

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import moe.antimony.hoshi.navigation.MainShellLayoutSpec
import moe.antimony.hoshi.ui.theme.HoshiReaderTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rUS-w411dp-h3600dp-xhdpi")
class StatisticsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val scopes = mutableListOf<CoroutineScope>()
    private lateinit var previousLocale: Locale

    @Before
    fun useEnglishFormatting() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restore() {
        Locale.setDefault(previousLocale)
        scopes.forEach { it.cancel() }
    }

    @Test
    fun statisticsScreenShowsBestPaceFinishedBooksLookupsAndCardsMade() {
        showStatistics(demoViewModel())
        compose.waitForIdle()

        compose.onNodeWithText("Best Speed").assertIsDisplayed()
        compose.onNodeWithText("72,000/h").assertIsDisplayed()
        compose.onNodeWithText("Books Finished").assertIsDisplayed()
        compose.onNodeWithText("Finished Jun 29, 2026").assertIsDisplayed()
        compose.onNodeWithText("Finished May 5, 2026").assertIsDisplayed()
        compose.onNodeWithText("Date unknown").assertIsDisplayed()
        compose.onNodeWithText("Words Looked Up").assertIsDisplayed()
        compose.onNodeWithText("Different words").assertIsDisplayed()
        compose.onNodeWithText("Cards Made").assertIsDisplayed()
        compose.onNodeWithText("Cards added to Anki").assertIsDisplayed()
        captureIfRequested("statistics-after.png")
    }

    @Test
    fun emptyNewSectionsSayThereIsNothingYetInsteadOfZero() {
        showStatistics(emptyViewModel())
        compose.waitForIdle()

        compose.onNodeWithText("No books finished yet.").assertIsDisplayed()
        compose.onNodeWithText("No words looked up yet.").assertIsDisplayed()
        compose.onNodeWithText("No cards made yet.").assertIsDisplayed()
        compose.onAllNodesWithText("0 books").assertCountEquals(0)
        captureIfRequested("statistics-empty.png")
    }

    @Test
    fun allTimeSwitchKeepsWorkingWithBestPace() {
        val viewModel = demoViewModel()
        showStatistics(viewModel)
        compose.waitForIdle()

        compose.onNodeWithText("All").performClick()
        compose.waitForIdle()

        assertEquals(StatisticsRangeMode.All, viewModel.uiState.value.currentRange.mode)
        compose.onNodeWithText("Best Speed").assertIsDisplayed()
        compose.onNodeWithText("Reading Speed").assertIsDisplayed()
        compose.onNodeWithText("Total Time").assertIsDisplayed()
    }

    private fun showStatistics(viewModel: StatisticsViewModel) {
        compose.setContent {
            HoshiReaderTheme(darkTheme = false, dynamicColor = false) {
                StatisticsView(
                    layoutSpec = MainShellLayoutSpec.forWidthDp(411, 3600),
                    onOpenBook = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    private fun demoViewModel(): StatisticsViewModel = viewModel(
        snapshot = StatisticsSnapshot(
            days = listOf(
                day("2026-06-28", 1_000, 300.0),
                day("2026-06-29", 2_000, 100.0),
                day("2026-06-30", 1_500, 600.0),
                day("2026-06-23", 900, 400.0),
                day("2026-05-05", 700, 500.0),
            ),
            availableYears = listOf(2026),
            finishedBooks = listOf(
                StatisticsFinishedBook("alpha", "Alpha", null, completedAtMillis = millis("2026-06-29T12:00:00Z")),
                StatisticsFinishedBook("beta", "Beta", null, completedAtMillis = millis("2026-05-05T12:00:00Z")),
                StatisticsFinishedBook("gamma", "Gamma", null, completedAtMillis = millis("2025-12-31T12:30:00Z")),
                StatisticsFinishedBook("delta", "Delta", null, completedAtMillis = null),
            ),
        ),
        lookupWords = listOf(
            StatisticsLookupWord("猫", millis("2026-06-30T09:00:00Z")),
            StatisticsLookupWord("犬", millis("2026-06-30T10:00:00Z")),
            StatisticsLookupWord("鳥", millis("2026-06-29T10:00:00Z")),
            StatisticsLookupWord("魚", millis("2026-05-05T10:00:00Z")),
            StatisticsLookupWord("空", null),
        ),
        cardsMade = mapOf(
            LocalDate.parse("2026-06-30") to 3,
            LocalDate.parse("2026-06-29") to 2,
            LocalDate.parse("2026-05-05") to 5,
        ),
    )

    private fun emptyViewModel(): StatisticsViewModel = viewModel(
        snapshot = StatisticsSnapshot(days = emptyList(), availableYears = emptyList()),
        lookupWords = emptyList(),
        cardsMade = emptyMap(),
    )

    private fun viewModel(
        snapshot: StatisticsSnapshot,
        lookupWords: List<StatisticsLookupWord>,
        cardsMade: Map<LocalDate, Int>,
    ): StatisticsViewModel {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        scopes += scope
        val viewModel = StatisticsViewModel(
            repository = object : StatisticsRepositoryFake() {
                override suspend fun loadSnapshot(): StatisticsSnapshot = snapshot
            },
            settings = MutableStateFlow(StatisticsTargetSettings()),
            updateSettings = {},
            resetMinutes = MutableStateFlow(0),
            dateProvider = object : StatisticsDateProvider {
                override val zoneId: ZoneId = ZoneId.of("UTC")
                override fun currentDate(resetMinutes: Int): LocalDate = LocalDate.parse("2026-06-30")
            },
            calculationDispatcher = Dispatchers.Unconfined,
            coroutineScope = scope,
            lookupWords = MutableStateFlow(lookupWords),
            cardsMade = MutableStateFlow(cardsMade),
        )
        viewModel.reload()
        return viewModel
    }

    private fun day(date: String, characters: Int, seconds: Double): StatisticsDayAggregate {
        val day = LocalDate.parse(date)
        return StatisticsDayAggregate(
            date = day,
            totalCharacters = characters,
            readingSeconds = seconds,
            activeBookCount = 1,
            bookContributions = listOf(
                StatisticsBookContribution(
                    bookId = "book-$date",
                    title = "Book $date",
                    coverPath = null,
                    characters = characters,
                    readingSeconds = seconds,
                ),
            ),
        )
    }

    private fun millis(instant: String): Long = Instant.parse(instant).toEpochMilli()

    /** Writes a PNG only when a screenshot directory is requested, so CI stays read-only. */
    private fun captureIfRequested(name: String) {
        val dir = System.getenv("STATISTICS_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() } ?: return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(dir).apply { mkdirs() }.resolve(name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
