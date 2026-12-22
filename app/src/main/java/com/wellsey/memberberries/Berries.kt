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
    /** Everything usable from the period, for finding replacements. */
    private var pool: List<Asset> = emptyList()
    /** Ones you've swapped away: they don't come back. */
    private val rejected = mutableSetOf<String>()
    /** The last swap, for Undo: where, and what was there. */
    var lastSwap by mutableStateOf<Pair<Int, Pick>?>(null)
    /** "Saved 34 to Pictures/Member Berries/December 2026", after saving. */
    var saved by mutableStateOf<String?>(null)
    val leftOut = mutableStateMapOf<String, Boolean>()
    var total by mutableIntStateOf(0)
    var title by mutableStateOf("")
    private var job: Job? = null

    init {
        // The send runs in a service; this keeps the screen in step with it.
        viewModelScope.launch {
            Transfer.state.collect { t ->
                when (t) {
                    is Transfer.Running -> stage = Stage.Working(
                        if ((stage as? Stage.Working)?.text?.startsWith("Saving") == true) "Saving to your phone…" else "Fetching from Immich…",
                        "${t.done} of ${t.total} · carries on if you leave the app",
                    )
                    is Transfer.Failed -> { problem = t.message; stage = Stage.Results; Transfer.state.value = Transfer.Idle }
                    is Transfer.Ready -> if (Transfer.onScreen) deliver(t)
                    is Transfer.Saved -> {
                        stage = Stage.Results
                        saved = "Saved ${t.count} to ${t.folder}"
                        Transfer.state.value = Transfer.Idle
                    }
                    Transfer.Idle -> {}
                }
            }
        }
    }

    /** Hands finished files to Snippy. Only works with the app on screen, so it's called from there too. */
    fun deliver(ready: Transfer.Ready? = null) {
        val t = ready ?: (Transfer.state.value as? Transfer.Ready) ?: return
        Transfer.state.value = Transfer.Idle
        stage = Stage.Results
        val ctx = getApplication<Application>()
        (ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(SendService.DONE_ID)
        try {
            Handoff.send(ctx, t.files, t.autoCut, t.title)
        } catch (e: Exception) {
            problem = "Couldn't open Snippy: ${e.message}"
        }
    }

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
        if (Transfer.state.value is Transfer.Running) {
            SendService.cancel(getApplication())
            stage = Stage.Results
            return
        }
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
                pool = Picker.usable(all)
                saved = null
                rejected.clear()
                lastSwap = null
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
        lastSwap = null
        val id = p.asset.id
        if (leftOut[id] == true) leftOut.remove(id) else leftOut[id] = true
    }

    /**
     * Replaces a pick: the next best from the same moment, or if that's run out, the closest good one
     * by time that isn't already in. Returns false if there's nothing left to offer.
     */
    fun swap(i: Int): Boolean {
        val p = picks.getOrNull(i) ?: return false
        val inUse = picks.map { it.asset.id }.toSet()
        rejected += p.asset.id
        val fresh = p.alternates.filter { it.id !in inUse && it.id !in rejected }
        val next = fresh.firstOrNull()
            ?: Picker.nearest(p.asset, pool.filter { it.id !in inUse && it.id !in rejected })
            ?: return false.also { rejected -= p.asset.id }
        leftOut.remove(p.asset.id)
        lastSwap = i to p
        picks[i] = Pick(next, fresh.filter { it != next })
        return true
    }

    fun undoSwap() {
        val (i, old) = lastSwap ?: return
        rejected -= old.asset.id
        if (i < picks.size) picks[i] = old
        lastSwap = null
    }

    val kept get() = picks.filter { leftOut[it.asset.id] != true }

    /** Saves the originals of the kept picks into a Member Berries folder on the phone. */
    fun saveToPhone() {
        val list = kept.map { it.asset }
        if (list.isEmpty() || immich == null) return
        problem = null
        saved = null
        stage = Stage.Working("Saving to your phone…", "0 of ${list.size}")
        SendService.start(getApplication(), list, autoCut = false, title = title, save = true)
    }

    fun send(autoCut: Boolean) {
        val im = immich ?: return
        val list = kept.map { it.asset }
        if (list.isEmpty()) return
        if (im.base.isEmpty()) return
        problem = null
        stage = Stage.Working("Fetching from Immich…", "0 of ${list.size}")
        SendService.start(getApplication(), list, autoCut, title)
    }
}
