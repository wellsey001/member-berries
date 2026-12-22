package com.wellsey.memberberries

import android.app.Application
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.atomic.AtomicInteger

sealed interface Stage {
    data object Setup : Stage
    data object Choose : Stage
    data class Working(val text: String, val sub: String = "") : Stage
    data object Results : Stage
}

/** Thumbnails, kept in memory while the app is open. */
object Thumbs {
    private val cache = LruCache<String, ImageBitmap>(400)
    private val bytes = LruCache<String, ByteArray>(120)

    fun cached(id: String): ImageBitmap? = cache.get(id)

    fun raw(immich: Immich, id: String): ByteArray = bytes.get(id) ?: immich.thumbnail(id).also { bytes.put(id, it) }

    suspend fun load(immich: Immich, id: String): ImageBitmap? = cache.get(id) ?: withContext(Dispatchers.IO) {
        runCatching {
            val b = raw(immich, id)
            BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()?.also { cache.put(id, it) }
        }.getOrNull()
    }
}

class Berries(app: Application) : AndroidViewModel(app) {
    var immich by mutableStateOf(Immich.saved(app))
        private set
    var stage by mutableStateOf<Stage>(if (immich == null) Stage.Setup else Stage.Choose)
    var problem by mutableStateOf<String?>(null)

    var scope by mutableStateOf(Scope.MONTH)
    /** The day, month or year being looked at, by any day in it. */
    var anchor by mutableStateOf(LocalDate.now())
    var customFrom by mutableStateOf(LocalDate.now().minusDays(6))
    var customUntil by mutableStateOf(LocalDate.now())
    var length by mutableIntStateOf(30)

    val picks = mutableStateListOf<Pick>()
    val leftOut = mutableStateMapOf<String, Boolean>()
    var total by mutableIntStateOf(0)
    var title by mutableStateOf("")
    private var job: Job? = null

    val range: Pair<LocalDate, LocalDate>
        get() = when (scope) {
            Scope.DAY -> anchor to anchor
            Scope.MONTH -> YearMonth.from(anchor).let { it.atDay(1) to it.atEndOfMonth() }
            Scope.YEAR -> LocalDate.of(anchor.year, 1, 1) to LocalDate.of(anchor.year, 12, 31)
            Scope.DATES -> minOf(customFrom, customUntil) to maxOf(customFrom, customUntil)
        }

    fun step(by: Int) {
        anchor = when (scope) {
            Scope.DAY -> anchor.plusDays(by.toLong())
            Scope.MONTH -> anchor.plusMonths(by.toLong())
            Scope.YEAR -> anchor.plusYears(by.toLong())
            Scope.DATES -> anchor
        }
    }

    fun connect(server: String, key: String) {
        problem = null
        val im = Immich(server, key)
        stage = Stage.Working("Knocking on Immich's door…")
        viewModelScope.launch {
            try {
                val who = withContext(Dispatchers.IO) { im.whoAmI() }
                Immich.save(getApplication(), server, key)
                immich = Immich.saved(getApplication())
                problem = null
                stage = Stage.Choose
                if (who.isNotBlank()) problem = null
            } catch (e: Exception) {
                problem = e.message ?: "Couldn't reach that server. Check the address, and that your phone can reach it."
                if (e !is ImmichException) problem = "Couldn't reach that server. Check the address (with :2283 if you use the port), and that your phone can reach it."
                stage = Stage.Setup
            }
        }
    }

    fun signOut() {
        Immich.forget(getApplication())
        immich = null
        picks.clear()
        stage = Stage.Setup
    }

    fun cancel() {
        job?.cancel()
        stage = if (picks.isNotEmpty()) Stage.Results else Stage.Choose
    }

    fun find() {
        val im = immich ?: return
        val (from, until) = range
        title = Picker.label(scope, from, until)
        problem = null
        stage = Stage.Working("Rummaging through $title…")
        job = viewModelScope.launch {
            try {
                val all = withContext(Dispatchers.IO) {
                    im.assets(from, until) { n -> stage = Stage.Working("Rummaging through $title…", "%,d photos and videos so far".format(n)) }
                }
                total = all.size
                if (all.isEmpty()) {
                    problem = "There's nothing in Immich from $title."
                    stage = Stage.Choose
                    return@launch
                }
                val chosen = Picker.choose(all, scope, length).toMutableList()
                // Swap out the blurry and dark ones, looking at Immich's small previews
                val done = AtomicInteger(0)
                stage = Stage.Working("Picking the good bits…", "Checking for blurry ones")
                val gate = Semaphore(6)
                val checked = withContext(Dispatchers.IO) {
                    chosen.map { p ->
                        async {
                            gate.withPermit {
                                val better = (listOf(p.asset) + p.alternates.take(3)).firstOrNull { a ->
                                    a.video || runCatching { Picker.look(Thumbs.raw(im, a.id))?.let { !Picker.poor(it) } ?: true }.getOrDefault(true)
                                } ?: p.asset
                                stage = Stage.Working("Picking the good bits…", "Checked ${done.incrementAndGet()} of ${chosen.size}")
                                if (better == p.asset) p else Pick(better, listOf(p.asset) + p.alternates.filter { it != better })
                            }
                        }
                    }.awaitAll()
                }
                picks.clear()
                picks.addAll(checked)
                leftOut.clear()
                stage = Stage.Results
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.message ?: "Something went wrong talking to Immich."
                stage = Stage.Choose
            }
        }
    }

    fun toggle(p: Pick) {
        val id = p.asset.id
        if (leftOut[id] == true) leftOut.remove(id) else leftOut[id] = true
    }

    /** Swaps a pick for the next best from the same moment. */
    fun swap(i: Int): Boolean {
        val p = picks.getOrNull(i) ?: return false
        val next = p.alternates.firstOrNull() ?: return false
        leftOut.remove(p.asset.id)
        picks[i] = Pick(next, p.alternates.drop(1) + p.asset)
        return true
    }

    val kept get() = picks.filter { leftOut[it.asset.id] != true }

    fun send(autoCut: Boolean) {
        val im = immich ?: return
        val list = kept.map { it.asset }
        if (list.isEmpty()) return
        problem = null
        stage = Stage.Working("Picking berries…", "0 of ${list.size}")
        job = viewModelScope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    Handoff.fetch(getApplication(), im, list) { d, t -> stage = Stage.Working("Fetching the originals from Immich…", "$d of $t") }
                }
                stage = Stage.Results
                Handoff.send(getApplication(), files, autoCut, title)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.message ?: "Couldn't fetch the files from Immich."
                stage = Stage.Results
            }
        }
    }
}
