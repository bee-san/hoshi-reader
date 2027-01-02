package moe.antimony.hoshi.features.michi

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Where to send, and whether to. */
internal data class MichiLink(val address: String = "", val on: Boolean = false) {
    val ready: Boolean get() = address.isNotEmpty()
}

/** How sending went last. */
internal data class MichiStatus(
    /** When Michi last had everything, in milliseconds since 1970; 0 for never. */
    val sentAt: Long = 0,
    /** What went wrong since and what to do; empty for nothing. */
    val trouble: String = "",
    /** Hoshi tries again by itself. If not, it waits for the person. */
    val again: Boolean = false,
)

/** Settings › Michi, as shown. */
internal data class MichiSettings(
    val address: String = "",
    val on: Boolean = false,
    val status: MichiStatus = MichiStatus(),
) {
    val link: MichiLink get() = MichiLink(address, on)
}

/**
 * Settings › Michi: where to send, whether to, and how it went. Kept on the device only: the DataStore file is left
 * out of Android's backups (`backup_rules.xml`, `data_extraction_rules.xml`), so a backup someone else made can never
 * have this device send them what is read on it. Nothing here is ever logged.
 */
internal class MichiSettingsRepository(
    private val dataStore: DataStore<Preferences>,
) : MichiMemory {
    val settings: Flow<MichiSettings> = dataStore.data.map { preferences -> preferences.toMichiSettings() }

    /** Keeps another address, as [MichiAddress] wrote it. Everything is new to the Michi there. */
    suspend fun saveAddress(address: String) {
        dataStore.edit { preferences ->
            preferences[KEY_ADDRESS] = address.trim()
            preferences.remove(KEY_SENT_TO)
            preferences.remove(KEY_MARKS)
            preferences.remove(KEY_SENT_AT)
            preferences.remove(KEY_TROUBLE)
            preferences.remove(KEY_AGAIN)
        }
    }

    /** The switch. Whatever stood in the way may be gone. */
    suspend fun setOn(on: Boolean) {
        dataStore.edit { preferences ->
            val address = preferences[KEY_ADDRESS].orEmpty()
            preferences[KEY_ON] = on && address.isNotEmpty()
            preferences.remove(KEY_TROUBLE)
            preferences.remove(KEY_AGAIN)
        }
    }

    override suspend fun link(): MichiLink = settings.first().link

    override suspend fun status(): MichiStatus = settings.first().status

    override suspend fun setStatus(status: MichiStatus) {
        dataStore.edit { preferences ->
            preferences[KEY_SENT_AT] = status.sentAt
            preferences[KEY_TROUBLE] = status.trouble
            preferences[KEY_AGAIN] = status.again
        }
    }

    override suspend fun sentTo(): String = dataStore.data.map { it[KEY_SENT_TO].orEmpty() }.first()

    override suspend fun setSentTo(address: String) {
        dataStore.edit { it[KEY_SENT_TO] = address }
    }

    override suspend fun marks(): Map<String, String> =
        dataStore.data.map { preferences -> preferences[KEY_MARKS].orEmpty().toMarks() }.first()

    override suspend fun putMark(sourceKey: String, mark: String) {
        dataStore.edit { preferences ->
            val marks = preferences[KEY_MARKS].orEmpty().filterNot { it.startsWith("$sourceKey$MARK_SEPARATOR") }.toSet()
            preferences[KEY_MARKS] = marks + "$sourceKey$MARK_SEPARATOR$mark"
        }
    }

    override suspend fun forgetMarks() {
        dataStore.edit { it.remove(KEY_MARKS) }
    }

    private fun Preferences.toMichiSettings(): MichiSettings = MichiSettings(
        address = this[KEY_ADDRESS].orEmpty(),
        on = this[KEY_ON] ?: false,
        status = MichiStatus(
            sentAt = this[KEY_SENT_AT] ?: 0L,
            trouble = this[KEY_TROUBLE].orEmpty(),
            again = this[KEY_AGAIN] ?: false,
        ),
    )

    private fun Set<String>.toMarks(): Map<String, String> = buildMap {
        for (entry in this@toMarks) {
            val separator = entry.indexOf(MARK_SEPARATOR)
            if (separator <= 0) continue
            put(entry.substring(0, separator), entry.substring(separator + MARK_SEPARATOR.length))
        }
    }

    companion object {
        const val DataStoreName = "michi"

        /** Keeps a source key from its mark, as one string in the set. A key is a UUID and has neither. */
        private const val MARK_SEPARATOR = "|"
        private val KEY_ADDRESS = stringPreferencesKey("address")
        private val KEY_ON = booleanPreferencesKey("on")
        private val KEY_SENT_AT = longPreferencesKey("sentAt")
        private val KEY_TROUBLE = stringPreferencesKey("trouble")
        private val KEY_AGAIN = booleanPreferencesKey("again")
        private val KEY_SENT_TO = stringPreferencesKey("sentTo")
        private val KEY_MARKS = stringSetPreferencesKey("marks")
    }
}

private val Context.michiSettingsDataStore by preferencesDataStore(name = MichiSettingsRepository.DataStoreName)

internal fun Context.michiSettingsRepository(): MichiSettingsRepository =
    MichiSettingsRepository(michiSettingsDataStore)
