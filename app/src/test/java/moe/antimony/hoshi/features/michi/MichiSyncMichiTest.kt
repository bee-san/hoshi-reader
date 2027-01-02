package moe.antimony.hoshi.features.michi

import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Michi of this machine's own, answering as Michi's API does: 201 for an entry it did not have, 200 for a
 * `source_key` it already has. Nothing here reaches a real Michi.
 */
private class MimicMichi {
    val entries = ConcurrentHashMap<String, String>()
    val sourceKeys = CopyOnWriteArrayList<String>()

    /** The next entry fails once with this status. */
    @Volatile var faultOnce: Int? = null

    /** Every entry is refused with this status. */
    @Volatile var refuseAll: Int? = null

    fun dispatcher(): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            if (path == "/api/v1/ingest/status") {
                return MockResponse().setResponseCode(200).setBody("""{"sources":[]}""")
            }
            if (path != "/api/v1/entries") return MockResponse().setResponseCode(404)
            refuseAll?.let { return MockResponse().setResponseCode(it) }
            faultOnce?.let { code ->
                faultOnce = null
                return MockResponse().setResponseCode(code)
            }
            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val key = body.getValue("source_key").jsonPrimitive.content
            sourceKeys += key
            val isNew = entries.putIfAbsent(key, body.toString()) == null
            return MockResponse().setResponseCode(if (isNew) 201 else 200).setBody("""{"id":"entry-$key"}""")
        }
    }
}

class MichiSyncMichiTest {
    private val utc = ZoneId.of("UTC")

    private fun books() = listOf(
        michiBook(
            "kokoro", "こころ",
            mapOf(
                "s1" to michiStored(michiSession(startedAt = MICHI_NOW - 3_600_000, characters = 4_321, seconds = 1_500.0)),
                "s2" to michiStored(michiSession(startedAt = MICHI_NOW - 600_000, characters = 800, seconds = 600.0)),
            ),
        ),
    )

    private fun withMichi(block: suspend (server: MockWebServer, mimic: MimicMichi) -> Unit) = runBlocking {
        val mimic = MimicMichi()
        MockWebServer().use { server ->
            server.dispatcher = mimic.dispatcher()
            server.start()
            block(server, mimic)
        }
    }

    private fun addressOf(server: MockWebServer) = server.url("/").toString().removeSuffix("/")

    private fun syncTo(
        server: MockWebServer,
        memory: FakeMichiMemory,
        client: MichiClient = MichiClient(),
    ): MichiSync = MichiSync(
        memory = memory,
        books = { books() },
        send = { link, entry -> client.send(link.address, entry.body) },
        check = { link -> client.check(link.address) },
        clock = { MICHI_NOW },
        zone = { utc },
    )

    @Test
    fun readingSessionsReachMichiAsReadingEntries() = withMichi { server, mimic ->
        val memory = FakeMichiMemory(link = MichiLink(addressOf(server), on = true))

        assertEquals(MichiSync.Result.DONE, syncTo(server, memory).run(asked = false))

        assertEquals(2, mimic.entries.size)
        val entry = mimic.entries.values
            .map { Json.parseToJsonElement(it).jsonObject }
            .first { it.getValue("characters").jsonPrimitive.int == 4_321 }
        assertEquals("Reading", entry.getValue("activity").jsonPrimitive.content)
        assertEquals("こころ", entry.getValue("title").jsonPrimitive.content)
        assertEquals(25, entry.getValue("minutes").jsonPrimitive.int)
        assertEquals("2026-12-18T19:00:00+00:00", entry.getValue("start").jsonPrimitive.content)
        assertEquals(setOf("activity", "title", "start", "minutes", "characters", "source_key"), entry.keys)
        assertEquals(3, java.util.UUID.fromString(entry.getValue("source_key").jsonPrimitive.content).version())
        assertEquals(2, memory.markState.size)
        assertEquals(MichiStatus(sentAt = MICHI_NOW), memory.statusState)
    }

    @Test
    fun sendingEverythingAgainAddsNothingOnMichi() = withMichi { server, mimic ->
        val memory = FakeMichiMemory(link = MichiLink(addressOf(server), on = true))
        val sync = syncTo(server, memory)

        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(2, mimic.entries.size)

        // As after a restore or another address: the marks are gone, the sessions go again.
        memory.markState.clear()
        memory.sentToState = ""
        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))

        assertEquals(4, mimic.sourceKeys.size)
        assertEquals(2, mimic.sourceKeys.toSet().size)
        assertEquals(2, mimic.entries.size)
        assertEquals(2, memory.markState.size)
    }

    @Test
    fun aFaultOfMichisOwnIsTriedAgainAndNothingIsLost() = withMichi { server, mimic ->
        val memory = FakeMichiMemory(link = MichiLink(addressOf(server), on = true))
        val sync = syncTo(server, memory)
        mimic.faultOnce = 503

        assertEquals(MichiSync.Result.LATER, sync.run(asked = false))
        assertTrue(memory.markState.isEmpty())
        assertTrue(mimic.entries.isEmpty())
        assertTrue(memory.statusState.again)

        assertEquals(MichiSync.Result.DONE, sync.run(asked = false))
        assertEquals(2, mimic.entries.size)
        assertEquals(2, memory.markState.size)
        assertEquals("", memory.statusState.trouble)
    }

    @Test
    fun aWrongAddressStopsUntilThePersonPressesSendNow() = withMichi { server, mimic ->
        val memory = FakeMichiMemory(link = MichiLink(addressOf(server), on = true))
        val sync = syncTo(server, memory)
        mimic.refuseAll = 404

        assertEquals(MichiSync.Result.STOPPED, sync.run(asked = false))
        assertEquals(
            "Michi isn't at this address, or it needs an update. Check the address.",
            memory.statusState.trouble,
        )
        assertFalse(memory.statusState.again)
        val requests = server.requestCount

        // By itself it does not try again.
        assertEquals(MichiSync.Result.STOPPED, sync.run(asked = false))
        assertEquals(requests, server.requestCount)

        // Pressing "Send now" tries again, and the sessions are still there.
        mimic.refuseAll = null
        assertEquals(MichiSync.Result.DONE, sync.run(asked = true))
        assertEquals(2, mimic.entries.size)
        assertEquals("", memory.statusState.trouble)
    }

    @Test
    fun testingTheConnectionAsksMichiWithoutSendingAnything() = withMichi { server, mimic ->
        val client = MichiClient()

        assertEquals(MichiAnswer.There, client.check(addressOf(server)))
        assertEquals(1, server.requestCount)
        assertTrue(mimic.entries.isEmpty())
    }
}
