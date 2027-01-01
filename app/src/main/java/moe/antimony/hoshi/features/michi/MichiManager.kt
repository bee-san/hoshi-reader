package moe.antimony.hoshi.features.michi

import android.content.Context
import android.os.SystemClock
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.antimony.hoshi.di.ApplicationScope
import moe.antimony.hoshi.epub.BookStatisticsStore

/** What "Test connection" found; [Result.ok] is true when Michi answered. */
internal sealed interface MichiTest {
    data object Asking : MichiTest

    data class Result(val ok: Boolean, val said: String) : MichiTest {
        companion object {
            fun of(answer: MichiAnswer): Result = when (answer) {
                is MichiAnswer.Trouble -> Result(false, answer.why)
                MichiAnswer.There, MichiAnswer.Taken -> Result(true, "")
            }
        }
    }
}

/**
 * Settings › Michi and the sending behind it. The address and the switch live in [MichiSettingsRepository]; this
 * decides when sessions go ([MichiWorker]), sends them with [MichiSync], and says how it went.
 */
@Singleton
internal class MichiManager @Inject constructor(
    private val repository: MichiSettingsRepository,
    private val statisticsStore: BookStatisticsStore,
    private val workManager: Lazy<WorkManager>,
    @param:ApplicationScope private val appScope: CoroutineScope,
) {
    private val client = MichiClient()

    val settings: Flow<MichiSettings> = repository.settings

    /** How many sends are under way, or waiting for one that is. */
    private val _sending = MutableStateFlow(0)
    val sending: StateFlow<Int> = _sending

    private val _tested = MutableStateFlow<MichiTest?>(null)
    val tested: StateFlow<MichiTest?> = _tested

    private val sync by lazy {
        MichiSync(
            memory = repository,
            books = {
                statisticsStore.loadSnapshot().books.map { book ->
                    MichiBookSessions(book.folder, book.metadata.displayTitle, book.sessions)
                }
            },
            send = { link, entry -> client.send(link.address, entry.body) },
            check = { link -> client.check(link.address) },
        )
    }

    /** When reading was last saved, in the clock that runs on in sleep. */
    private val lastAsked = AtomicLong(NEVER)

    /** As the app starts: the work that waits is as the switch has it. */
    suspend fun start() {
        schedule(repository.link().on)
    }

    /**
     * Statistics were saved. Sending is Android's to do ten minutes after the last save, put off again while more
     * come, so it goes once reading has ended. Asked behind every save would be too often, so only every so often.
     */
    fun onReadingSaved() {
        val now = SystemClock.elapsedRealtime()
        val last = lastAsked.get()
        if (last != NEVER && now - last < ASK_MS) return
        lastAsked.set(now)
        appScope.launch {
            val link = repository.link()
            val status = repository.status()
            // A refusal is not to be tried again until the person changes something or presses "Send now".
            if (link.on && link.ready && (status.trouble.isEmpty() || status.again)) enqueueSoon(AFTER_MS)
        }
    }

    /** Sends what is new; [asked] is "Send now". */
    suspend fun send(asked: Boolean): MichiSync.Result {
        _sending.update { it + 1 }
        try {
            return sync.run(asked)
        } finally {
            _sending.update { it - 1 }
        }
    }

    fun sendNow() {
        // What Michi had before this.
        _tested.value = null
        appScope.launch {
            if (send(asked = true) == MichiSync.Result.LATER) enqueueSoon(AFTER_MS)
        }
    }

    fun test() {
        appScope.launch {
            val asked = repository.link()
            if (!asked.ready) return@launch
            _tested.value = MichiTest.Asking
            val answer = withContext(Dispatchers.IO) { client.check(asked.address) }
            // Not what the new address would say.
            if (repository.link() != asked) return@launch
            _tested.value = MichiTest.Result.of(answer)
        }
    }

    /** Keeps another address, as [MichiAddress] wrote it. Everything is new to the Michi there. */
    suspend fun saveAddress(address: String) {
        repository.saveAddress(address)
        _tested.value = null
        if (repository.link().on) enqueueSoon(0)
    }

    suspend fun setOn(on: Boolean) {
        repository.setOn(on)
        val link = repository.link()
        schedule(link.on)
        if (link.on) enqueueSoon(0)
    }

    private fun schedule(on: Boolean) {
        val work = workManager.get()
        if (!on) {
            work.cancelUniqueWork(PERIODIC)
            work.cancelUniqueWork(SOON)
            return
        }
        val request = PeriodicWorkRequestBuilder<MichiWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, AFTER_MS, TimeUnit.MILLISECONDS)
            .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun enqueueSoon(delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<MichiWorker>()
            .setConstraints(constraints())
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, AFTER_MS, TimeUnit.MILLISECONDS)
            .build()
        workManager.get().enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, request)
    }

    private fun constraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    companion object {
        /** From the last save to sending. */
        const val AFTER_MS = 10 * 60_000L

        /** How often reading asks Android: well under [AFTER_MS], so it still goes soon after reading ends. */
        const val ASK_MS = 2 * 60_000L

        private const val PERIODIC = "michi"
        private const val SOON = "michi-soon"
        private const val NEVER = Long.MIN_VALUE / 2
    }
}

/**
 * Sends what is new when Android finds the moment: every twelve hours, and ten minutes after reading ends. With no
 * answer or a fault of Michi's own it tries again after 10 minutes, then 20, 40, up to 5 hours.
 */
@HiltWorker
internal class MichiWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val manager: MichiManager,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val sent = manager.send(asked = false)
        return if (sent == MichiSync.Result.LATER) Result.retry() else Result.success()
    }
}
