package moe.antimony.hoshi.features.michi

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import moe.antimony.hoshi.epub.ReadingSession
import moe.antimony.hoshi.epub.ReadingSessions

/** One book's reading sessions as the statistics keep them. */
internal data class MichiBookSessions(
    /** The book's own folder: the one name a book keeps through archiving and restoring. */
    val folder: String,
    val title: String,
    val sessions: ReadingSessions,
)

/** One reading session, ready to send, and the note that says it went. */
internal data class MichiEntry(
    /** The same for this session every time it is sent, so Michi counts it once. */
    val sourceKey: String,
    /** Changes when the session is edited or grows, so it then goes again. */
    val mark: String,
    val startedAt: Long,
    val json: String,
) {
    val body: ByteArray get() = json.toByteArray(Charsets.UTF_8)
}

/** A reading session as Michi's `POST /api/v1/entries` takes it. */
internal object MichiEntries {
    const val ACTIVITY = "Reading"
    const val MOST_TITLE = 500
    const val MOST_CHARACTERS = 10_000_000
    const val LEAST_MINUTES = 1
    const val MOST_MINUTES = 24 * 60
    private val START_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx", Locale.ROOT)

    /** A UUID that names the same book's session every time, made from what the statistics map keeps. */
    fun sourceKey(folder: String, sessionId: String): String =
        UUID.nameUUIDFromBytes("hoshi:$folder:$sessionId".toByteArray(Charsets.UTF_8)).toString()

    /** Whole minutes, so none is lost to rounding down; as many as Michi takes. */
    fun minutes(readingTime: Double): Int =
        ceil(readingTime / 60.0).toInt().coerceIn(LEAST_MINUTES, MOST_MINUTES)

    /** As many characters as Michi takes, and never below zero. */
    fun characters(charactersRead: Int): Int = charactersRead.coerceIn(0, MOST_CHARACTERS)

    fun title(displayTitle: String, folder: String): String =
        displayTitle.ifBlank { folder }.take(MOST_TITLE)

    /** When the session began, with the device's offset at that time. */
    fun start(startedAt: Long, zone: ZoneId): String =
        OffsetDateTime.ofInstant(Instant.ofEpochMilli(startedAt), zone).format(START_FORMAT)

    fun entry(
        folder: String,
        title: String,
        sessionId: String,
        modified: Long,
        session: ReadingSession,
        zone: ZoneId,
    ): MichiEntry {
        val sourceKey = sourceKey(folder, sessionId)
        val json = buildJsonObject {
            put("activity", ACTIVITY)
            put("title", title)
            put("start", start(session.startedAt, zone))
            put("minutes", minutes(session.readingTime))
            put("characters", characters(session.charactersRead))
            put("source_key", sourceKey)
        }
        return MichiEntry(sourceKey, modified.toString(), session.startedAt, json.toString())
    }

    /**
     * Every session worth sending, oldest first: sessions with something read, that have already begun. Sent ones are
     * left to [MichiSync].
     */
    fun all(books: List<MichiBookSessions>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<MichiEntry> =
        books.flatMap { book ->
            val title = title(book.title, book.folder)
            book.sessions.mapNotNull { (sessionId, change) ->
                val session = change.value ?: return@mapNotNull null
                if (!session.hasActivity || session.startedAt > now) return@mapNotNull null
                entry(book.folder, title, sessionId, change.modified, session, zone)
            }
        }.sortedWith(compareBy<MichiEntry> { it.startedAt }.thenBy { it.sourceKey })
}
