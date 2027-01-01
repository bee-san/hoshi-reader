package moe.antimony.hoshi.features.michi

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MichiSettingsRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class RepositoryHandle(
        val repository: MichiSettingsRepository,
        private val scope: CoroutineScope,
    ) : AutoCloseable {
        override fun close() {
            scope.cancel()
        }
    }

    private fun repository(): RepositoryHandle {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tempFolder.newFile("michi.preferences_pb") },
        )
        return RepositoryHandle(MichiSettingsRepository(dataStore), scope)
    }

    @Test
    fun nothingIsOnBeforeThePersonSetsIt() = runBlocking {
        repository().use { handle ->
            val settings = handle.repository.settings.first()

            assertEquals("", settings.address)
            assertFalse(settings.on)
            assertEquals(MichiStatus(), settings.status)
        }
    }

    @Test
    fun theAddressAndSwitchAreKept() = runBlocking {
        repository().use { handle ->
            handle.repository.saveAddress(MICHI_ADDRESS)
            handle.repository.setOn(true)

            val settings = handle.repository.settings.first()

            assertEquals(MICHI_ADDRESS, settings.address)
            assertTrue(settings.on)
            assertEquals(MichiLink(MICHI_ADDRESS, on = true), settings.link)
        }
    }

    @Test
    fun theSwitchStaysOffWithoutAnAddress() = runBlocking {
        repository().use { handle ->
            handle.repository.setOn(true)

            assertFalse(handle.repository.link().on)
        }
    }

    @Test
    fun marksRememberTheLastSendOfEachSession() = runBlocking {
        repository().use { handle ->
            handle.repository.putMark("key-1", "100")
            handle.repository.putMark("key-2", "200")
            handle.repository.putMark("key-1", "150")

            assertEquals(mapOf("key-1" to "150", "key-2" to "200"), handle.repository.marks())

            handle.repository.forgetMarks()
            assertEquals(emptyMap<String, String>(), handle.repository.marks())
        }
    }

    @Test
    fun anotherAddressStartsClean() = runBlocking {
        repository().use { handle ->
            handle.repository.saveAddress(MICHI_ADDRESS)
            handle.repository.setOn(true)
            handle.repository.putMark("key-1", "100")
            handle.repository.setSentTo(MICHI_ADDRESS)
            handle.repository.setStatus(MichiStatus(sentAt = MICHI_NOW, trouble = "Michi refused this: bad"))

            handle.repository.saveAddress("https://michi.example.org")

            val settings = handle.repository.settings.first()
            assertEquals("https://michi.example.org", settings.address)
            assertTrue(settings.on)
            assertEquals(MichiStatus(), settings.status)
            assertEquals(emptyMap<String, String>(), handle.repository.marks())
            assertEquals("", handle.repository.sentTo())
        }
    }

    @Test
    fun switchingItOnAgainClearsARefusal() = runBlocking {
        repository().use { handle ->
            handle.repository.saveAddress(MICHI_ADDRESS)
            handle.repository.setStatus(MichiStatus(trouble = "Michi refused this: bad"))

            handle.repository.setOn(true)

            val status = handle.repository.settings.first().status
            assertEquals("", status.trouble)
            assertFalse(status.again)
        }
    }

    @Test
    fun howTheLastSendWentIsKept() = runBlocking {
        repository().use { handle ->
            handle.repository.setStatus(MichiStatus(sentAt = MICHI_NOW, trouble = "Michi didn't answer.", again = true))

            val status = handle.repository.status()

            assertEquals(MICHI_NOW, status.sentAt)
            assertEquals("Michi didn't answer.", status.trouble)
            assertTrue(status.again)
        }
    }
}
