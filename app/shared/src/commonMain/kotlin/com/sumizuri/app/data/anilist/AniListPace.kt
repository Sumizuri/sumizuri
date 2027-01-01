package com.sumizuri.app.data.anilist

import com.sumizuri.app.core.log.AppLog
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private const val MinuteMs = 60_000L

// How many requests a minute AniList takes until it says so itself.
private const val MostAtFirst = 30

// How many of each minute are kept free of what the app looks up by itself, for what a person waits for.
private const val KeptForPeople = 10

// The least time between two requests, as AniList also turns away many at once.
private const val ApartMs = 250L

// How often someone who waits looks again.
private const val LookMs = 1_000L

private class Awaited : AbstractCoroutineContextElement(Awaited) {
    companion object Key : CoroutineContext.Key<Awaited>
}

// Runs work a person waits for on the screen. What it asks AniList goes before what the app looks up by itself.
internal suspend fun <T> awaited(work: suspend () -> T): T = withContext(Awaited()) { work() }

// Every request to AniList goes through here, as AniList counts all of them together for one network. Each waits until there is room in the minute, and one that is turned away waits as long as AniList asks and is sent once more.
internal object AniListPace {
    private val start = TimeSource.Monotonic.markNow()
    private val lock = Mutex()
    private val sent = ArrayDeque<Long>()
    private var most = MostAtFirst

    // How many AniList said are left, and when it said so. Other devices on the network count too.
    private var left = Int.MAX_VALUE
    private var leftAt = 0L
    private var closedUntil = 0L

    // How many people wait now, as nothing else goes before them.
    private var people = 0
    private val mutable = MutableStateFlow<Int?>(null)

    // The seconds a person still waits for room, or null while nobody does.
    val waits: StateFlow<Int?> = mutable

    private fun now() = start.elapsedNow().inWholeMilliseconds

    suspend fun send(request: suspend () -> HttpResponse): HttpResponse {
        enter()
        val answer = request()
        heard(answer)
        if (answer.status != HttpStatusCode.TooManyRequests) return answer
        enter()
        return request().also { heard(it) }
    }

    private suspend fun enter() {
        val person = currentCoroutineContext()[Awaited] != null
        var waited = false
        if (person) lock.withLock { people++ }
        try {
            while (true) {
                val wait = lock.withLock {
                    val now = now()
                    val room = roomIn(now, if (person) 0 else KeptForPeople)
                    (if (person || people == 0) room else room.coerceAtLeast(ApartMs)).also {
                        if (it <= 0) sent.addLast(now)
                    }
                }
                if (wait <= 0) return
                if (person && wait > ApartMs) {
                    waited = true
                    mutable.value = ((wait + 999) / 1000).toInt()
                }
                delay(wait.coerceAtMost(LookMs).milliseconds)
            }
        } finally {
            if (person) withContext(NonCancellable) { lock.withLock { people-- } }
            if (waited) mutable.value = null
        }
    }

    // How long until one more may go, with some of the minute kept free.
    private fun roomIn(now: Long, kept: Int): Long {
        while (sent.isNotEmpty() && now - sent.first() >= MinuteMs) sent.removeFirst()
        val mine = (most - kept).coerceAtLeast(1)
        val crowded = if (sent.size >= mine) sent[sent.size - mine] + MinuteMs - now else 0L
        val spent = if (left <= kept) leftAt + MinuteMs - now else 0L
        val apart = sent.lastOrNull()?.let { it + ApartMs - now } ?: 0L
        return maxOf(closedUntil - now, crowded, spent, apart)
    }

    private suspend fun heard(answer: HttpResponse) = lock.withLock {
        answer.headers["X-RateLimit-Limit"]?.toIntOrNull()?.let { if (it > 0) most = it }
        left = answer.headers["X-RateLimit-Remaining"]?.toIntOrNull() ?: Int.MAX_VALUE
        leftAt = now()
        if (answer.status == HttpStatusCode.TooManyRequests) {
            val seconds = answer.headers["Retry-After"]?.toLongOrNull() ?: (MinuteMs / 1000)
            AppLog.info("anilist", "AniList asked to wait $seconds seconds")
            closedUntil = now() + (seconds * 1000).coerceIn(1_000, 2 * MinuteMs)
            left = Int.MAX_VALUE
        }
    }
}
