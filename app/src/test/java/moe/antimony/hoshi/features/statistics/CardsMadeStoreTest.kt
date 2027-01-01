package moe.antimony.hoshi.features.statistics

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CardsMadeStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class StoreHandle(
        val store: CardsMadeStore,
        val scope: CoroutineScope,
    ) : AutoCloseable {
        override fun close() = scope.cancel()
    }

    private fun store(resetMinutes: suspend () -> Int = { 0 }, zone: ZoneId = ZoneId.of("UTC")): StoreHandle {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tempFolder.newFile("cards-made-${System.nanoTime()}.preferences_pb") },
        )
        return StoreHandle(CardsMadeStore(dataStore, Dispatchers.IO, resetMinutes, zone), scope)
    }

    @Test
    fun recordsCardsOnTheirStatisticsDayAndAccumulates() = runBlocking {
        store().use { handle ->
            handle.store.record(Instant.parse("2026-06-30T10:00:00Z").toEpochMilli())
            handle.store.record(Instant.parse("2026-06-30T23:00:00Z").toEpochMilli())
            handle.store.record(Instant.parse("2026-06-29T08:00:00Z").toEpochMilli())

            assertEquals(
                mapOf(LocalDate.parse("2026-06-30") to 2, LocalDate.parse("2026-06-29") to 1),
                handle.store.counts.first(),
            )
        }
    }

    @Test
    fun resetMinutesMoveACardToTheStatisticsDay() = runBlocking {
        store(resetMinutes = { 240 }).use { handle ->
            handle.store.record(Instant.parse("2026-06-30T02:00:00Z").toEpochMilli())

            assertEquals(mapOf(LocalDate.parse("2026-06-29") to 1), handle.store.counts.first())
        }
    }

    @Test
    fun malformedStoredCountsReadAsNothingYet() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tempFolder.newFile("cards-made-malformed.preferences_pb") },
        )
        dataStore.edit { it[stringPreferencesKey("daily_counts")] = "{ not json" }
        val store = CardsMadeStore(dataStore, Dispatchers.IO)

        assertEquals(emptyMap<LocalDate, Int>(), store.counts.first())
        scope.cancel()
    }
}
