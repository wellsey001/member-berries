package com.wellsey.memberberries

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.time.Duration
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Scope(val label: String) { DAY("Day"), MONTH("Month"), YEAR("Year"), DATES("Dates") }

/** One pick in the reel, with the next-best things from the same moment to swap in. */
data class Pick(val asset: Asset, val alternates: List<Asset>)

/**
 * Chooses the good bits, spread across the whole period: some from every month (for a year), every day
 * (for a month) or every outing (for a day), weighted by how much happened. Near-duplicates (bursts,
 * the twelve shots of the same sunset) count once, and blurry or dark ones are swapped out afterwards.
 */
object Picker {
    /** A run of photos and videos with no long gap: an outing, a party, a walk. */
    private class Moment(val bursts: List<List<Asset>>)

    /** What's worth picking at all: no screenshots or tiny clips. */
    fun usable(all: List<Asset>) = all.filterNot(::skip)

    /** Best next to [a] in time, from [pool]: same day first, favourites and people preferred. */
    fun nearest(a: Asset, pool: List<Asset>): Asset? = pool.minByOrNull {
        val hours = kotlin.math.abs(Duration.between(a.time, it.time).toMinutes()) / 60.0
        hours - score(it) * 2 + (if (it.time.toLocalDate() == a.time.toLocalDate()) 0.0 else 24.0) + (if (it.video == a.video) 0.0 else 0.5)
    }

    private fun skip(a: Asset): Boolean {
        val n = a.name.lowercase()
        return n.contains("screenshot") || n.contains("screen_recording") || n.contains("screenrecord") ||
            n.startsWith("scr_") || (a.video && a.duration in 0.01..1.5)
    }

    fun choose(all: List<Asset>, scope: Scope, target: Int): List<Pick> {
        val usable = all.filterNot(::skip).sortedBy { it.time }
        if (usable.isEmpty()) return emptyList()
        // Big outer buckets first, so the reel covers the whole period
        val buckets: List<List<Asset>> = when (scope) {
            Scope.YEAR -> usable.groupBy { it.time.year * 100 + it.time.monthValue }.values.toList()
            Scope.MONTH, Scope.DATES -> usable.groupBy { it.time.toLocalDate() }.values.toList()
            Scope.DAY -> listOf(usable)
        }
        val gap = if (scope == Scope.DAY) Duration.ofMinutes(45) else Duration.ofHours(2)
        val moments = buckets.map { b -> split(b, gap) }
        val weights = moments.map { ms -> sqrt(ms.sumOf { it.bursts.size }.toDouble()) }
        val caps = moments.map { ms -> ms.sumOf { it.bursts.size } }
        val perBucket = allocate(weights, caps, target)
        val picks = mutableListOf<Pick>()
        moments.forEachIndexed { bi, ms ->
            val slots = perBucket[bi]
            if (slots == 0) return@forEachIndexed
            val mSlots = allocate(ms.map { sqrt(it.bursts.size.toDouble()) }, ms.map { it.bursts.size }, slots)
            ms.forEachIndexed { mi, m -> picks += fromMoment(m, mSlots[mi]) }
        }
        return balanceVideos(picks.sortedBy { it.asset.time })
    }

    private fun split(list: List<Asset>, gap: Duration): List<Moment> {
        val out = mutableListOf<Moment>()
        var cur = mutableListOf<Asset>()
        for (a in list) {
            if (cur.isNotEmpty() && Duration.between(cur.last().time, a.time) > gap) { out += Moment(bursts(cur)); cur = mutableListOf() }
            cur += a
        }
        if (cur.isNotEmpty()) out += Moment(bursts(cur))
        return out
    }

    /** Shots seconds apart are the same moment taken again: keep one of them. */
    private fun bursts(list: List<Asset>): List<List<Asset>> {
        val out = mutableListOf<MutableList<Asset>>()
        for (a in list) {
            val last = out.lastOrNull()?.last()
            if (last != null && !a.video && !last.video && Duration.between(last.time, a.time).seconds <= 8) out.last() += a
            else out += mutableListOf(a)
        }
        return out
    }

    private fun score(a: Asset): Double =
        (if (a.favourite) 3.0 else 0.0) + (if (a.people > 0) 1.0 else 0.0) + min(a.people, 4) * 0.15 +
            (if (a.video) 0.6 + min(a.duration, 20.0) / 40.0 else 0.0)

    private fun best(burst: List<Asset>): Asset =
        burst.maxWith(compareBy<Asset>({ score(it) }, { -kotlin.math.abs(burst.indexOf(it) - burst.size / 2) }))

    /** The best [k] bursts of a moment, spread through it rather than all from the start. */
    private fun fromMoment(m: Moment, k: Int): List<Pick> {
        if (k <= 0) return emptyList()
        val reps = m.bursts.map { best(it) }
        // Split the moment into k stretches and take the best of each, so a long day out isn't all lunch
        val n = reps.size
        val picks = mutableListOf<Pick>()
        for (i in 0 until k) {
            val from = (i * n) / k
            val to = max(from + 1, ((i + 1) * n) / k)
            val stretch = reps.subList(from, min(to, n))
            val sorted = stretch.sortedByDescending(::score)
            picks += Pick(sorted.first(), sorted.drop(1) + m.bursts[reps.indexOf(sorted.first())].filter { it != sorted.first() })
        }
        return picks
    }

    /** Shares [total] between buckets by weight, never more than a bucket has. */
    fun allocate(weights: List<Double>, caps: List<Int>, total: Int): List<Int> {
        val out = IntArray(weights.size)
        var left = min(total, caps.sum())
        while (left > 0) {
            val open = weights.indices.filter { out[it] < caps[it] }
            if (open.isEmpty()) break
            val w = open.sumOf { weights[it] }.takeIf { it > 0 } ?: open.size.toDouble()
            // Hand out roughly in proportion, then the remainder by the biggest leftover share
            val share = open.associateWith { left * (weights[it].takeIf { w > 0 } ?: 1.0) / w }
            var given = 0
            for (i in open) {
                val g = min(share[i]!!.toInt(), caps[i] - out[i])
                out[i] += g; given += g
            }
            if (given == 0) {
                val i = open.maxBy { share[it]!! - share[it]!!.toInt() + weights[it] * 1e-6 }
                out[i]++; given = 1
            }
            left -= given
        }
        return out.toList()
    }

    /** Keeps videos to about half the reel, so it doesn't run long or feel like a slideshow. */
    private fun balanceVideos(picks: List<Pick>): List<Pick> {
        val maxVideos = max(2, (picks.size * 0.5).roundToInt())
        var videos = picks.count { it.asset.video }
        if (videos <= maxVideos) return picks
        return picks.map { p ->
            if (videos > maxVideos && p.asset.video && !p.asset.favourite) {
                val photo = p.alternates.firstOrNull { !it.video }
                if (photo != null) { videos--; Pick(photo, listOf(p.asset) + p.alternates.filter { it != photo }) } else p
            } else p
        }
    }

    // ---- Blurry or dark: judged from Immich's small preview

    class Look(val sharp: Double, val bright: Double)

    fun look(bytes: ByteArray): Look? {
        val o = BitmapFactory.Options().apply { inSampleSize = 1 }
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) ?: return null
        val s = Bitmap.createScaledBitmap(b, 96, 96 * b.height / max(1, b.width), true)
        val w = s.width
        val h = s.height
        val px = IntArray(w * h)
        s.getPixels(px, 0, w, 0, 0, w, h)
        val g = DoubleArray(px.size) { i -> val c = px[i]; 0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255) }
        var sum = 0.0
        var sum2 = 0.0
        var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val lap = 4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]
            sum += lap; sum2 += lap * lap; n++
        }
        val mean = sum / max(1, n)
        return Look(sum2 / max(1, n) - mean * mean, g.average())
    }

    fun poor(l: Look) = l.sharp < 45.0 || l.bright < 28.0

    fun label(scope: Scope, from: LocalDate, until: LocalDate): String = when (scope) {
        Scope.DAY -> from.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy"))
        Scope.MONTH -> from.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy"))
        Scope.YEAR -> from.year.toString()
        Scope.DATES -> if (from.year == until.year) "${from.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))} to ${until.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))}"
            else "${from.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))} to ${until.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))}"
    }
}
