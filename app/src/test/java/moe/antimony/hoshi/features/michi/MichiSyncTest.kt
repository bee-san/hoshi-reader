package moe.antimony.hoshi.features.michi

import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MichiSyncTest {
    private val utc = ZoneId.of("UTC")

    private fun sync(
        memory: FakeMichiMemory,
        books: () -> List<MichiBookSessions>,
        send: suspend (MichiLink, MichiEntry) -> MichiAnswer = { _, _ -> MichiAnswer.Taken },
        check: suspend (MichiLink) -> MichiAnswer = { MichiAnswer.There },
        clock: () -> Long = { MICHI_NOW },
    ): MichiSync = MichiSync(memory, { books() }, send, check, clock, { utc })

    private fun threeSessions(): List<MichiBookSessions> = listOf(
        michiBook(
            "kokoro", "こころ",
            mapOf(
                "s1" to michiStored(michiSession(startedAt = MICHI_NOW - 3_600_000)),
                "s2" to michiStored(michiSession(startedAt = MICHI_NOW - 1_800_000)),
                "s3" to michiStored(michiSession(startedAt = MICHI_NOW - 600_000)),
            ),
        ),
    )

    @Test
    fun sendsEachSessionOnceAndRemembersIt() = runBlocking {
        val memory = FakeMichiMemory()
        val sent = mutableListOf<MichiEntry>()
        val sync = sync(memory, { threeSessions() }, send = { _, entry -> sent += entry; MichiAnswer.Taken })

        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))

        assertEquals(3, sent.size)
        assertEquals(3, memory.markState.size)
        assertEquals(MICHI_ADDRESS, memory.sentToState)
        assertEquals(MichiStatus(sentAt = MICHI_NOW), memory.statusState)

        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(3, sent.size)
    }

    @Test
    fun aFaultOfMichisOwnLeavesEverySessionForTheNextTry() = runBlocking {
        val memory = FakeMichiMemory()
        val sent = mutableListOf<MichiEntry>()
        var fault = true
        val sync = sync(
            memory, { threeSessions() },
            send = { _, entry ->
                if (fault) MichiAnswer.Trouble("Michi has a problem of its own (503). Its log says more.", again = true)
                else { sent += entry; MichiAnswer.Taken }
            },
        )

        assertEquals(MichiSync.Result.LATER, sync.run(asked = false))
        assertEquals(0, sent.size)
        assertTrue(memory.markState.isEmpty())
        assertEquals("Michi has a problem of its own (503). Its log says more.", memory.statusState.trouble)
        assertTrue(memory.statusState.again)
        assertEquals(0L, memory.statusState.sentAt)

        fault = false
        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(3, sent.size)
        assertEquals(3, memory.markState.size)
        assertEquals("", memory.statusState.trouble)
        assertEquals(MICHI_NOW, memory.statusState.sentAt)
    }

    @Test
    fun aRefusalStopsSendingUntilThePersonAsksAgain() = runBlocking {
        val memory = FakeMichiMemory()
        val sent = mutableListOf<MichiEntry>()
        var refuse = true
        var sends = 0
        val sync = sync(
            memory, { threeSessions() },
            send = { _, entry ->
                sends++
                if (refuse) MichiAnswer.Trouble("Michi refused this: bad", again = false)
                else { sent += entry; MichiAnswer.Taken }
            },
        )

        assertEquals(MichiSync.Result.STOPPED, sync.run(asked = false))
        assertEquals(1, sends)
        assertEquals("Michi refused this: bad", memory.statusState.trouble)
        assertFalse(memory.statusState.again)
        assertTrue(memory.markState.isEmpty())

        // Nothing more goes by itself.
        assertEquals(MichiSync.Result.STOPPED, sync.run(asked = false))
        assertEquals(1, sends)

        // "Send now" goes ahead after a refusal.
        refuse = false
        assertEquals(MichiSync.Result.DONE, sync.run(asked = true))
        assertEquals(3, sent.size)
        assertEquals("", memory.statusState.trouble)
        assertEquals(MICHI_NOW, memory.statusState.sentAt)
    }

    @Test
    fun nothingNewAskedChecksWhetherMichiIsThere() = runBlocking {
        val memory = FakeMichiMemory()
        var checks = 0
        var answer: MichiAnswer = MichiAnswer.There
        val sync = sync(
            memory, { threeSessions() },
            check = { checks++; answer },
        )

        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(0, checks)

        // Asked by hand with nothing new: Michi is asked whether it is there.
        assertEquals(MichiSync.Result.DONE, sync.run(asked = true))
        assertEquals(1, checks)
        assertEquals(MichiStatus(sentAt = MICHI_NOW), memory.statusState)

        // Not asked by hand, with nothing new: Michi is not bothered.
        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(1, checks)

        answer = MichiClient.NOT_MICHI
        assertEquals(MichiSync.Result.STOPPED, sync.run(asked = true))
        assertEquals(2, checks)
        assertEquals(MichiClient.NOT_MICHI.why, memory.statusState.trouble)
        assertFalse(memory.statusState.again)
    }

    @Test
    fun switchingOffDuringASendStopsItAndKeepsTheRest() = runBlocking {
        val memory = FakeMichiMemory()
        val sent = mutableListOf<MichiEntry>()
        val sync = sync(
            memory, { threeSessions() },
            send = { _, entry ->
                sent += entry
                memory.linkState = memory.linkState.copy(on = false)
                MichiAnswer.Taken
            },
        )

        assertEquals(MichiSync.Result.STOPPED, sync.run(asked = false))

        assertEquals(1, sent.size)
        assertTrue(memory.markState.isEmpty())
    }

    @Test
    fun anotherAddressForgetsTheMarksAndSendsEverythingAgain() = runBlocking {
        val memory = FakeMichiMemory()
        val sent = mutableListOf<String>()
        val sync = sync(memory, { threeSessions() }, send = { _, entry -> sent += entry.sourceKey; MichiAnswer.Taken })

        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(3, sent.size)

        memory.linkState = memory.linkState.copy(address = "https://michi.example.org")
        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))

        // The same source keys go again, so the new Michi counts each session once.
        assertEquals(6, sent.size)
        assertEquals(sent.take(3), sent.drop(3))
        assertEquals("https://michi.example.org", memory.sentToState)
        assertEquals(3, memory.markState.size)
    }

    @Test
    fun anEditedSessionGoesAgainUnderTheSameSourceKey() = runBlocking {
        val memory = FakeMichiMemory()
        val sent = mutableListOf<MichiEntry>()
        var books = threeSessions()
        val sync = sync(memory, { books }, send = { _, entry -> sent += entry; MichiAnswer.Taken })

        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(3, sent.size)

        // The last session grew by another five minutes.
        books = listOf(
            michiBook(
                "kokoro", "こころ",
                mapOf(
                    "s1" to michiStored(michiSession(startedAt = MICHI_NOW - 3_600_000)),
                    "s2" to michiStored(michiSession(startedAt = MICHI_NOW - 1_800_000)),
                    "s3" to michiStored(
                        michiSession(startedAt = MICHI_NOW - 600_000, seconds = 1_200.0),
                        modified = MICHI_NOW - 60_000,
                    ),
                ),
            ),
        )
        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))

        assertEquals(4, sent.size)
        assertEquals(sent[2].sourceKey, sent[3].sourceKey)
        assertTrue(sent[3].mark != sent[2].mark)
    }

    @Test
    fun nothingIsLostWhenARefusalComesBetweenTwoSessions() = runBlocking {
        val memory = FakeMichiMemory()
        val sent = mutableListOf<String>()
        var refuseSecond = true
        val sync = sync(
            memory, { threeSessions() },
            send = { _, entry ->
                if (refuseSecond && sent.size == 1) {
                    MichiAnswer.Trouble("Michi refused this: no", again = false)
                } else {
                    sent += entry.sourceKey
                    MichiAnswer.Taken
                }
            },
        )

        assertEquals(MichiSync.Result.STOPPED, sync.run(asked = false))
        assertEquals(1, sent.size)
        assertEquals(1, memory.markState.size)

        refuseSecond = false
        assertEquals(MichiSync.Result.DONE, sync.run(asked = true))

        // The first is not sent again; the two that were left go.
        assertEquals(3, sent.size)
        assertEquals(3, memory.markState.size)
    }

    @Test
    fun aSwitchedOffOrUnaddressedLinkSendsNothing() = runBlocking {
        listOf(
            MichiLink(address = MICHI_ADDRESS, on = false),
            MichiLink(address = "", on = true),
        ).forEach { link ->
            val memory = FakeMichiMemory(link = link)
            var sends = 0
            val sync = sync(memory, { threeSessions() }, send = { _, _ -> sends++; MichiAnswer.Taken })

            assertEquals(MichiSync.Result.STOPPED, sync.run(asked = true))
            assertEquals(0, sends)
        }
    }
}
