package moe.antimony.hoshi.features.statistics

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import moe.antimony.hoshi.di.IoDispatcher
import moe.antimony.hoshi.features.reader.ReaderSettingsRepository

private val Context.cardsMadeDataStore by preferencesDataStore(name = "cards-made")

/**
 * Cards actually added to Anki, counted per statistics day. Queued and failed notes are
 * never recorded, so only confirmed additions count.
 */
internal interface CardsMadeRecords {
    /** Cards added per statistics day. Publishes new counts as cards are added. */
    val counts: Flow<Map<LocalDate, Int>>

    suspend fun record(timestampMillis: Long)
}

/** Tests that do not touch Anki use this instead of a real record. */
internal object NoOpCardsMadeRecords : CardsMadeRecords {
    override val counts: Flow<Map<LocalDate, Int>> = flowOf(emptyMap())
    override suspend fun record(timestampMillis: Long) = Unit
}

@Singleton
internal class CardsMadeStore private constructor(
    private val dataStore: DataStore<Preferences>,
    private val ioDispatcher: CoroutineDispatcher,
    private val resetMinutes: suspend () -> Int,
    private val zone: () -> ZoneId,
) : CardsMadeRecords {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
        settings: ReaderSettingsRepository,
    ) : this(
        dataStore = context.cardsMadeDataStore,
        ioDispatcher = ioDispatcher,
        resetMinutes = { settings.statisticsResetMinutes.first() },
        zone = ZoneId::systemDefault,
    )

    constructor(
        dataStore: DataStore<Preferences>,
        ioDispatcher: CoroutineDispatcher,
        resetMinutes: suspend () -> Int = { 0 },
        zone: ZoneId = ZoneId.systemDefault(),
    ) : this(dataStore, ioDispatcher, resetMinutes, { zone })

    override val counts: Flow<Map<LocalDate, Int>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map(::readCounts)

    override suspend fun record(timestampMillis: Long) {
        withContext(ioDispatcher) {
            val day = statisticsDateAt(Instant.ofEpochMilli(timestampMillis), zone(), resetMinutes())
            dataStore.edit { preferences ->
                val updated = readCounts(preferences)
                    .entries
                    .associate { (date, count) -> date.toString() to count }
                    .toMutableMap()
                updated[day.toString()] = (updated[day.toString()] ?: 0) + 1
                preferences[CountsKey] = json.encodeToString(serializer, updated.toMap())
            }
        }
    }

    private fun readCounts(preferences: Preferences): Map<LocalDate, Int> {
        val stored = preferences[CountsKey] ?: return emptyMap()
        val decoded = runCatching { json.decodeFromString(serializer, stored) }.getOrNull() ?: return emptyMap()
        return decoded.mapNotNull { (day, count) ->
            val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return@mapNotNull null
            if (count > 0) date to count else null
        }.toMap()
    }

    private companion object {
        val CountsKey = stringPreferencesKey("daily_counts")
        val serializer = MapSerializer(String.serializer(), Int.serializer())
        val json = Json { ignoreUnknownKeys = true }
    }
}
