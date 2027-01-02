package moe.antimony.hoshi.features.michi

import moe.antimony.hoshi.epub.ReadingSession
import moe.antimony.hoshi.features.sync.Timestamped

internal const val MICHI_ADDRESS = "https://michi.example.com"
internal const val MICHI_NOW = 1_797_624_000_000L // 2026-12-18T20:00:00Z

internal fun michiSession(
    startedAt: Long = MICHI_NOW - 3_600_000,
    characters: Int = 1_000,
    seconds: Double = 900.0,
): ReadingSession = ReadingSession(startedAt, startedAt + (seconds * 1000).toLong(), characters, seconds)

internal fun michiStored(session: ReadingSession?, modified: Long = session?.startedAt ?: 0L): Timestamped<ReadingSession?> =
    Timestamped(modified, session)

internal fun michiBook(folder: String, title: String, sessions: Map<String, Timestamped<ReadingSession?>>): MichiBookSessions =
    MichiBookSessions(folder, title, sessions)

/** What a device remembers between sends, kept in memory for tests. */
internal class FakeMichiMemory(
    link: MichiLink = MichiLink(MICHI_ADDRESS, on = true),
    status: MichiStatus = MichiStatus(),
    sentTo: String = "",
    marks: Map<String, String> = emptyMap(),
) : MichiMemory {
    var linkState: MichiLink = link
    var statusState: MichiStatus = status
    var sentToState: String = sentTo
    val markState: MutableMap<String, String> = marks.toMutableMap()

    override suspend fun link(): MichiLink = linkState
    override suspend fun status(): MichiStatus = statusState
    override suspend fun setStatus(status: MichiStatus) { statusState = status }
    override suspend fun sentTo(): String = sentToState
    override suspend fun setSentTo(address: String) { sentToState = address }
    override suspend fun marks(): Map<String, String> = markState.toMap()
    override suspend fun putMark(sourceKey: String, mark: String) { markState[sourceKey] = mark }
    override suspend fun forgetMarks() { markState.clear() }
}
