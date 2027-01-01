package moe.antimony.hoshi.features.michi

import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import moe.antimony.hoshi.epub.ReadingSession
import moe.antimony.hoshi.features.sync.Timestamped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MichiEntriesTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val start = Instant.parse("2026-12-18T10:10:00Z").toEpochMilli()

    private fun session(
        startedAt: Long = start,
        characters: Int = 4_321,
        seconds: Double = 1_500.0,
    ) = ReadingSession(startedAt, startedAt + (seconds * 1000).toLong(), characters, seconds)

    private fun book(folder: String, title: String, vararg sessions: Pair<String, Timestamped<ReadingSession?>>) =
        MichiBookSessions(folder, title, sessions.toMap())

    @Test
    fun anEntryHasExactlyTheFieldsMichiReads() {
        val entry = MichiEntries.entry("kokoro", "こころ", "s1", 1_234L, session(), tokyo)

        val json = Json.parseToJsonElement(entry.json).jsonObject
        assertEquals(setOf("activity", "title", "start", "minutes", "characters", "source_key"), json.keys)
        assertEquals("Reading", json.getValue("activity").jsonPrimitive.content)
        assertEquals("こころ", json.getValue("title").jsonPrimitive.content)
        assertEquals("2026-12-18T19:10:00+09:00", json.getValue("start").jsonPrimitive.content)
        assertEquals(25, json.getValue("minutes").jsonPrimitive.int)
        assertEquals(4_321, json.getValue("characters").jsonPrimitive.int)
        assertEquals(entry.sourceKey, json.getValue("source_key").jsonPrimitive.content)
        assertEquals("1234", entry.mark)
        assertEquals(start, entry.startedAt)
    }

    @Test
    fun theStartCarriesTheOffsetOfTheDeviceInWinter() {
        assertEquals(
            "2026-12-18T10:10:00+00:00",
            MichiEntries.start(start, ZoneId.of("UTC")),
        )
        assertEquals(
            "2026-12-18T10:10:00+00:00",
            MichiEntries.start(start, ZoneId.of("Europe/London")),
        )
        assertEquals(
            "2026-12-18T11:10:00+01:00",
            MichiEntries.start(start, ZoneId.of("Europe/Paris")),
        )
    }

    @Test
    fun theSameBookAndSessionAlwaysGiveTheSameSourceKey() {
        val first = MichiEntries.sourceKey("kokoro", "session-1")
        val again = MichiEntries.sourceKey("kokoro", "session-1")
        val otherSession = MichiEntries.sourceKey("kokoro", "session-2")
        val otherBook = MichiEntries.sourceKey("wagahai", "session-1")

        assertEquals(first, again)
        assertNotEquals(first, otherSession)
        assertNotEquals(first, otherBook)
        assertEquals(first, UUID.fromString(first).toString())
        assertEquals(3, UUID.fromString(first).version())
    }

    @Test
    fun minutesAreWholeMinutesAtLeastOneAndAtMostADay() {
        assertEquals(1, MichiEntries.minutes(0.0))
        assertEquals(1, MichiEntries.minutes(1.0))
        assertEquals(1, MichiEntries.minutes(60.0))
        assertEquals(2, MichiEntries.minutes(60.01))
        assertEquals(25, MichiEntries.minutes(1_500.0))
        assertEquals(1_440, MichiEntries.minutes(86_400.0))
        assertEquals(1_440, MichiEntries.minutes(200_000.0))
    }

    @Test
    fun charactersAreWithinWhatMichiTakes() {
        assertEquals(0, MichiEntries.characters(-5))
        assertEquals(0, MichiEntries.characters(0))
        assertEquals(12_345, MichiEntries.characters(12_345))
        assertEquals(10_000_000, MichiEntries.characters(12_345_678))
    }

    @Test
    fun theTitleIsTheDisplayTitleOrTheFolderAtMostFiveHundredLetters() {
        assertEquals("こころ", MichiEntries.title("こころ", "kokoro"))
        assertEquals("kokoro", MichiEntries.title("   ", "kokoro"))
        assertEquals(500, MichiEntries.title("x".repeat(600), "kokoro").length)
    }

    @Test
    fun onlySessionsWithSomethingReadThatHaveBegunAreSentOldestFirst() {
        val books = listOf(
            book(
                "kokoro", "こころ",
                "empty" to Timestamped(1L, session(characters = 0, seconds = 0.0)),
                "deleted" to Timestamped(2L, null),
                "tomorrow" to Timestamped(3L, session(startedAt = start + 120_000)),
                "evening" to Timestamped(4L, session(startedAt = start + 60_000, characters = 10)),
                "morning" to Timestamped(5L, session(characters = 0, seconds = 30.0)),
            ),
            book("wagahai", "", "s1" to Timestamped(6L, session(startedAt = start - 60_000))),
        )

        val entries = MichiEntries.all(books, now = start + 60_000, zone = tokyo)

        assertEquals(
            listOf(
                MichiEntries.sourceKey("wagahai", "s1"),
                MichiEntries.sourceKey("kokoro", "morning"),
                MichiEntries.sourceKey("kokoro", "evening"),
            ),
            entries.map { it.sourceKey },
        )
        assertEquals(
            listOf("wagahai", "こころ", "こころ"),
            entries.map { Json.parseToJsonElement(it.json).jsonObject.getValue("title").jsonPrimitive.content },
        )
    }

    @Test
    fun anEditedSessionHasANewMarkButTheSameSourceKey() {
        val before = MichiEntries.entry("kokoro", "こころ", "s1", 100L, session(seconds = 600.0), tokyo)
        val after = MichiEntries.entry("kokoro", "こころ", "s1", 200L, session(seconds = 660.0), tokyo)

        assertEquals(before.sourceKey, after.sourceKey)
        assertNotEquals(before.mark, after.mark)
        assertTrue(after.sourceKey.isNotBlank())
    }
}
