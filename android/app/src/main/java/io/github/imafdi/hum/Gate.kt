package io.github.imafdi.hum

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Marks work nobody is waiting for: photos, suggestions, getting songs ready. */
object Optional : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<Optional>
}
suspend fun <T> optionally(work: suspend () -> T): T = withContext(Optional) { work() }

class Limited : IOException("YouTube is limiting requests from this network right now. Try again later.")

/** Every request to YouTube passes here, a few at a time. When YouTube says no, Hum stops asking for a while. */
class Gate(private val store: Store? = null, private val now: () -> Long = System::currentTimeMillis) {
    // Background work gets fewer places, so there's always one for what the listener is waiting for.
    private val places = Semaphore(3)
    private val optionalPlaces = Semaphore(2)
    private var refusals = 0
    private var nextOptional = 0L

    /** Kept between launches: starting the app again must not start the requests again. */
    @Volatile var pausedUntil = store?.getLong("youtubePausedUntil") ?: 0L
        private set(value) { field = value; store?.putLong("youtubePausedUntil", value) }

    val isPaused get() = pausedUntil > now()

    suspend fun <T> run(work: suspend () -> T): T {
        if (currentCoroutineContext()[Optional.Key] == null) return places.withPermit { work() }
        return optionalPlaces.withPermit {
            pace()
            places.withPermit {
                if (isPaused) throw Limited()
                work()
            }
        }
    }

    /** Spreads background work out instead of sending it in one burst. */
    suspend fun pace() {
        if (isPaused) throw Limited()
        val wait = synchronized(this) {
            val start = maxOf(nextOptional, now())
            nextOptional = start + 400
            start - now()
        }
        delay(wait)
    }

    /** 403 and 429 start a pause: 10 minutes, then 20, up to 2 hours. */
    fun check(status: Int, endpoint: String = "") {
        when (status) {
            200 -> { refusals = 0; if (pausedUntil != 0L) pausedUntil = 0 }
            403, 429 -> {
                if (!isPaused) { refusals++; pausedUntil = now() + minOf(7_200_000L, 600_000L shl (refusals - 1)) }
                Diary.note("YouTube refused $endpoint with $status")
                throw Limited()
            }
            else -> throw IOException("YouTube answered with an error ($status).")
        }
    }
}
