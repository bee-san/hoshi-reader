package moe.antimony.hoshi.features.michi

import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What is remembered between sends. */
internal interface MichiMemory {
    suspend fun link(): MichiLink
    suspend fun status(): MichiStatus
    suspend fun setStatus(status: MichiStatus)

    /** The address the sent marks belong to; empty when they are to be sent again. */
    suspend fun sentTo(): String
    suspend fun setSentTo(address: String)

    /** What went, by source key: the session's modified time when it was last sent. */
    suspend fun marks(): Map<String, String>
    suspend fun putMark(sourceKey: String, mark: String)
    suspend fun forgetMarks()
}

/**
 * Sends Michi (a study tracker the person hosts) the reading sessions in the statistics, one entry each, as Reading
 * with the book's title, when it began, how many minutes and characters were read. The same session has the same
 * source key every time, so Michi counts it once; a session edited or still growing goes again under that key.
 *
 * Nothing is dropped on the way: a session is marked sent only once Michi has taken it, so one that fails stays
 * unsent and goes with the next try. A fault of Michi's own (5xx) or no answer at all is tried again later; any other
 * refusal stops sending until the person changes something or presses "Send now". A redirect is never followed.
 */
internal class MichiSync(
    private val memory: MichiMemory,
    private val books: suspend () -> List<MichiBookSessions>,
    private val send: suspend (MichiLink, MichiEntry) -> MichiAnswer,
    private val check: suspend (MichiLink) -> MichiAnswer,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    enum class Result {
        /** Michi has everything. */
        DONE,

        /** Not all went; the rest is worth another try later. */
        LATER,

        /** Nothing more goes until the person has done something, or it is switched off. */
        STOPPED,
    }

    private val lock = Mutex()

    /** Sends what Michi does not have. [asked] is the person's own press: it goes ahead after a refusal too. */
    suspend fun run(asked: Boolean): Result = withContext(Dispatchers.IO) {
        lock.withLock {
            val link = memory.link()
            val before = memory.status()
            when {
                !link.on || !link.ready -> Result.STOPPED
                !asked && before.trouble.isNotEmpty() && !before.again -> Result.STOPPED
                else -> Sending(link, asked).all()
            }
        }
    }

    private inner class Sending(private val link: MichiLink, private val asked: Boolean) {
        private var calls = 0

        suspend fun all(): Result {
            if (memory.sentTo() != link.address) {
                // Another Michi: it knows none of these sessions, though sending them again is harmless.
                memory.forgetMarks()
                memory.setSentTo(link.address)
            }
            val now = clock()
            val marks = memory.marks()
            for (entry in MichiEntries.all(books(), now, zone())) {
                if (marks[entry.sourceKey] == entry.mark) continue
                // Switched off, or given another address, since it began.
                if (changed()) return Result.STOPPED
                calls++
                when (val answer = send(link, entry)) {
                    MichiAnswer.Taken -> {
                        // Another address was given meanwhile: this went to the Michi before.
                        if (changed()) return Result.STOPPED
                        memory.putMark(entry.sourceKey, entry.mark)
                    }
                    is MichiAnswer.Trouble -> return trouble(answer)
                    MichiAnswer.There -> return trouble(MichiClient.NOT_MICHI)
                }
            }
            if (calls == 0) {
                // Nothing was new. Asked by hand, it is still worth knowing whether Michi is there.
                if (!asked) return Result.DONE
                (check(link) as? MichiAnswer.Trouble)?.let { return trouble(it) }
            }
            if (changed()) return Result.STOPPED
            memory.setStatus(MichiStatus(sentAt = now))
            return Result.DONE
        }

        private suspend fun changed(): Boolean = memory.link() != link

        private suspend fun trouble(said: MichiAnswer.Trouble): Result {
            if (changed()) return Result.STOPPED
            memory.setStatus(memory.status().copy(trouble = said.why, again = said.again))
            return if (said.again) Result.LATER else Result.STOPPED
        }
    }
}
