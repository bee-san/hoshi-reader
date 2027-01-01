package moe.antimony.hoshi.features.michi

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MichiClientTest {
    private fun addressOf(server: MockWebServer): String = server.url("/").toString().removeSuffix("/")

    @Test
    fun checkingConnectionAsksMichiWhetherItIsThere() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"sources":[]}"""))

            val answer = MichiClient().check(addressOf(server))

            assertEquals(MichiAnswer.There, answer)
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/api/v1/ingest/status", request.path)
            assertEquals("application/json", request.getHeader("Accept"))
        }
    }

    @Test
    fun aSendIsAPostOfTheEntryAsItWasMade() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"entry-1"}"""))
            val body = """{"activity":"Reading","title":"こころ","start":"2026-12-18T19:10:00+09:00","minutes":25,"characters":4321,"source_key":"11111111-2222-3333-4444-555555555555"}"""

            val answer = MichiClient().send(addressOf(server), body.toByteArray(Charsets.UTF_8))

            assertEquals(MichiAnswer.Taken, answer)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/entries", request.path)
            assertEquals("application/json", request.getHeader("Content-Type"))
            assertEquals("application/json", request.getHeader("Accept"))
            assertEquals(body, request.body.readUtf8())
        }
    }

    @Test
    fun anEntryMichiHasAlreadyIsTakenToo() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"entry-1","source_key":"11111111-2222-3333-4444-555555555555"}"""))

            val answer = MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray())

            assertEquals(MichiAnswer.Taken, answer)
        }
    }

    @Test
    fun somethingThatAnsweredButIsNotMichiIsNotTaken() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("<html>a page</html>"))
            assertEquals(MichiClient.NOT_MICHI, MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray()))
        }
    }

    @Test
    fun aJsonAnswerWithoutAnEntryIsNotMichiEither() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
            assertEquals(MichiClient.NOT_MICHI, MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray()))
        }
    }

    @Test
    fun aJsonAnswerWithoutSourcesIsNotMichiForTheConnectionCheck() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"not-a-status"}"""))
            assertEquals(MichiClient.NOT_MICHI, MichiClient().check(addressOf(server)))
        }
    }

    @Test
    fun aFaultOfMichisOwnIsTriedAgain() {
        listOf(500, 502, 503).forEach { code ->
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(code))

                val answer = MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray()) as MichiAnswer.Trouble

                assertEquals("Michi has a problem of its own ($code). Its log says more.", answer.why)
                assertTrue(answer.again)
            }
        }
    }

    @Test
    fun noAnswerAtAllIsTriedAgain() {
        val server = MockWebServer()
        server.start()
        val address = addressOf(server)
        server.shutdown()

        val answer = MichiClient(connectMs = 500, readMs = 500).check(address) as MichiAnswer.Trouble

        assertEquals(MichiClient.NO_ANSWER, answer)
        assertTrue(answer.again)
    }

    @Test
    fun aRedirectIsNeverFollowedAndIsSaidPlainly() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://127.0.0.1:1/elsewhere"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"should-never-be-asked"}"""))

            val answer = MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray()) as MichiAnswer.Trouble

            assertEquals("This address leads to another one. Enter the one Michi opens at.", answer.why)
            assertEquals(false, answer.again)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun anOlderMichiAskingForAKeySaysSo() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401))
            val answer = MichiClient().check(addressOf(server)) as MichiAnswer.Trouble
            assertEquals("This Michi is an older one that still asks for a key. Update Michi.", answer.why)
            assertEquals(false, answer.again)
        }
    }

    @Test
    fun anAddressWithoutMichiBehindItSaysSo() {
        listOf(404, 405).forEach { code ->
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(code))
                val answer = MichiClient().check(addressOf(server)) as MichiAnswer.Trouble
                assertEquals("Michi isn't at this address, or it needs an update. Check the address.", answer.why)
                assertEquals(false, answer.again)
            }
        }
    }

    @Test
    fun aMichiThatGoesByAnotherNameSaysSo() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(421))
            val answer = MichiClient().check(addressOf(server)) as MichiAnswer.Trouble
            assertEquals("Michi goes by another name. Enter the address it opens at.", answer.why)
            assertEquals(false, answer.again)
        }
    }

    @Test
    fun aRefusalSaysWhatMichiSaidAndIsNotTriedAgain() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"There is no activity “Reading”."}"""))

            val answer = MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray()) as MichiAnswer.Trouble

            assertEquals("Michi refused this: There is no activity “Reading”.", answer.why)
            assertEquals(false, answer.again)
        }
    }

    @Test
    fun aRefusalWithoutAReasonSaysOnlyItsStatus() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(400).setBody("not json"))

            val answer = MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray()) as MichiAnswer.Trouble

            assertEquals("Michi refused this (400). Update this app and Michi.", answer.why)
            assertEquals(false, answer.again)
        }
    }

    @Test
    fun aRefusalThatSaysALotIsCutShort() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"${"x".repeat(500)}"}"""))

            val answer = MichiClient().send(addressOf(server), """{"activity":"Reading"}""".toByteArray()) as MichiAnswer.Trouble

            assertEquals(200, answer.why.removePrefix("Michi refused this: ").length)
        }
    }

    @Test
    fun theStatusMappingIsTheOneLearnFromGamesUses() {
        assertEquals(MichiAnswer.Trouble("This address leads to another one. Enter the one Michi opens at.", again = false), MichiClient.refusal(301))
        assertEquals("This Michi is an older one that still asks for a key. Update Michi.", MichiClient.refusal(401).why)
        assertEquals("Michi goes by another name. Enter the address it opens at.", MichiClient.refusal(421).why)
        assertEquals("Michi isn't at this address, or it needs an update. Check the address.", MichiClient.refusal(404).why)
        assertTrue(MichiClient.refusal(500).again)
        assertEquals(false, MichiClient.refusal(403).again)
    }
}
