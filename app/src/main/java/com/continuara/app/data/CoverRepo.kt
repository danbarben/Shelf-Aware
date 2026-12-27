package com.continuara.app.data

import com.continuara.app.R
import com.continuara.app.t
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Resuelve portadas serie a serie: con una sola consulta llegan las de hasta 100 números,
 * y el resultado se guarda para no repetirla.
 */
class CoverRepo(
    private val catalog: Catalog,
    private val user: UserStore,
    private val api: ComicVine,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val spacingMs: Long = 1100,
) {
    var problem by mutableStateOf<CvError?>(null)
        private set
    private val queue = Channel<String>(Channel.UNLIMITED)
    private val waiting = ConcurrentHashMap.newKeySet<String>()
    private var pausedUntil = 0L
    private var lastCall = 0L
    private val calls = ArrayDeque<Long>()

    val worker: Job = scope.launch(io) {
        for (seriesId in queue) {
            try { resolve(seriesId) } finally { waiting.remove(seriesId) }
        }
    }

    /** Direcciones posibles de la portada, de la mejor a la de reserva. */
    fun sources(issue: Issue): List<String> = listOfNotNull(issue.usaCover, user.covers[issue.id]?.url, issue.spanishCover)

    fun want(issue: Issue) {
        if (user.apiKey.isEmpty() || user.covers.containsKey(issue.id)) return
        if (System.currentTimeMillis() < pausedUntil) return
        if (waiting.add(issue.seriesId)) queue.trySend(issue.seriesId)
    }

    suspend fun checkKey(key: String): CvError? = withContext(io) {
        try { api.check(key); null } catch (e: CvError) { e }
    }

    fun keyChanged() { pausedUntil = 0; problem = null }

    private fun resolve(seriesId: String) {
        val now = System.currentTimeMillis()
        val known = user.volume(seriesId)
        if (now < pausedUntil || (known != null && now - known.second < RETRY_MS)) return
        val series = catalog.series(seriesId) ?: return
        val key = user.apiKey
        try {
            val volume = known?.first?.takeIf { it > 0 } ?: api.findVolume(key, series.title, series.year, ::throttle)
            if (volume > 0) {
                val byNumber = api.issues(key, volume, ::throttle).filter { it.image.isNotEmpty() }.associateBy { norm(it.number) }
                val mine = catalog.issuesOfSeries(seriesId)
                user.saveCovers(buildMap {
                    for (i in mine) {
                        val hit = byNumber[norm(i.number)] ?: byNumber.values.singleOrNull()?.takeIf { mine.size == 1 && i.number.isEmpty() }
                        if (hit != null) put(i.id, UserStore.CoverRef(hit.image, hit.page))
                    }
                })
            }
            user.saveVolume(seriesId, volume)
            problem = null
        } catch (e: Exception) {
            // Una respuesta con otro formato no debe detener las demás series.
            val e = e as? CvError ?: CvError(CvError.Kind.NETWORK, t(R.string.cv_odd))
            problem = e
            pausedUntil = System.currentTimeMillis() + when (e.kind) {
                CvError.Kind.KEY -> Long.MAX_VALUE / 2
                CvError.Kind.LIMIT -> 15 * 60_000L
                CvError.Kind.NETWORK -> 20_000L
            }
        }
    }

    private fun norm(n: String) = n.trim().uppercase().trimStart('0').ifEmpty { if (n.isBlank()) "" else "0" }

    /** Una petición por segundo y como mucho 180 por hora, por debajo del límite oficial. */
    private fun throttle() {
        val now = System.currentTimeMillis()
        while (calls.isNotEmpty() && now - calls.first() > 3_600_000) calls.removeFirst()
        if (calls.size >= 180) throw CvError(CvError.Kind.LIMIT, t(R.string.cv_hour))
        val wait = lastCall + spacingMs - now
        if (wait > 0) Thread.sleep(wait)
        lastCall = System.currentTimeMillis()
        calls.addLast(lastCall)
    }

    private companion object { const val RETRY_MS = 7 * 24 * 3_600_000L }
}
