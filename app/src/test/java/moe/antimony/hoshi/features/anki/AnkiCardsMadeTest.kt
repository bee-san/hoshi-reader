package moe.antimony.hoshi.features.anki

import android.content.ContextWrapper
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import moe.antimony.hoshi.features.audio.LocalAudioRepository
import moe.antimony.hoshi.features.statistics.CardsMadeRecords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnkiCardsMadeTest {
    @Test
    fun countsACardOnlyAfterAnkiConfirmsTheAdd() = runBlocking {
        val cardsMade = RecordingCardsMadeRecords()
        val backend = Backend()
        val repository = repository(backend, cardsMade)

        assertTrue(repository.mineEntry(payload, AnkiMiningContext(sentence = ""), emptyList(), listOf(NoteType), "one"))
        assertEquals(1, cardsMade.records.size)

        backend.confirmAdds = false
        assertFalse(repository.mineEntry(payload, AnkiMiningContext(sentence = ""), emptyList(), listOf(NoteType), "one"))
        assertEquals(1, cardsMade.records.size)
    }

    private fun repository(backend: Backend, cardsMade: CardsMadeRecords): AnkiRepository {
        val noteType = NoteType
        val settings = Settings(
            AnkiSettings(
                cardFormats = listOf(
                    AnkiCardFormat(
                        "one", "One", selectedDeckId = 7, selectedNoteTypeId = noteType.id,
                        fieldMappings = mapOf("Front" to "{expression}"),
                    ),
                ),
            ),
        )
        return AnkiRepository(
            context = ContextWrapper(null),
            backend = backend,
            settingsRepository = settings,
            localAudioRepository = LocalAudioRepository(Files.createTempDirectory("anki-cards-made").toFile()),
            cardsMade = cardsMade,
        )
    }

    private class RecordingCardsMadeRecords : CardsMadeRecords {
        val records = mutableListOf<Long>()
        override val counts: Flow<Map<java.time.LocalDate, Int>> = flowOf(emptyMap())
        override suspend fun record(timestampMillis: Long) {
            records += timestampMillis
        }
    }

    private class Settings(initial: AnkiSettings) : AnkiSettingsRepository {
        val state = MutableStateFlow(initial)
        override val settings: Flow<AnkiSettings> = state
        override suspend fun update(transform: (AnkiSettings) -> AnkiSettings) {
            state.value = transform(state.value)
        }
    }

    private class Backend(var confirmAdds: Boolean = true) : AnkiBackend {
        override fun isAvailable() = true
        override fun fetchDecks(): List<AnkiDeck> = listOf(AnkiDeck(7, "Mining"))
        override fun fetchNoteTypes(): List<AnkiNoteType> = listOf(NoteType)
        override fun isDuplicate(
            deck: AnkiDeck, noteType: AnkiNoteType, key: String,
            duplicateScope: AnkiDuplicateScope, checkDuplicatesAcrossAllModels: Boolean,
        ) = false
        override fun addNote(
            deck: AnkiDeck, noteType: AnkiNoteType, fieldsByName: Map<String, String>,
            tags: Set<String>, allowDupes: Boolean, duplicateScope: AnkiDuplicateScope,
            checkDuplicatesAcrossAllModels: Boolean,
        ): Boolean = confirmAdds
        override fun addMediaFromUri(uriString: String, preferredName: String, mimeType: String): String? = null
        override fun sync(): Boolean = true
    }

    private companion object {
        val NoteType = AnkiNoteType(8, "Basic", listOf("Front"))
        const val payload = """{"expression":"猫"}"""
    }
}
