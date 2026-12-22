package com.wellsey.memberberries

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A photo or video on the Immich server. [time] is when it was taken, in the local time of the place. */
data class Asset(
    val id: String,
    val video: Boolean,
    val time: LocalDateTime,
    val favourite: Boolean,
    val name: String,
    /** Seconds, for videos. */
    val duration: Double,
    val people: Int,
)

class ImmichException(message: String) : IOException(message)

/** Talks to your Immich server with an API key. Blocking: call it off the main thread. */
class Immich(server: String, private val key: String) {
    val base = server.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }.removeSuffix("/api")

    private fun open(path: String, method: String = "GET"): HttpURLConnection {
        val c = URL("$base/api$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.setRequestProperty("x-api-key", key)
        c.setRequestProperty("Accept", "application/json")
        return c
    }

    private fun check(c: HttpURLConnection) {
        val code = c.responseCode
        if (code in 200..299) return
        val why = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull()
            ?.let { runCatching { JSONObject(it).optString("message") }.getOrNull() }.orEmpty()
        throw ImmichException(
            when (code) {
                401 -> "Immich didn't accept the API key."
                403 -> "The API key isn't allowed to do that. Give it access to view and download assets."
                404 -> "That doesn't look like an Immich server."
                else -> "Immich said no ($code)${if (why.isNotBlank()) ": $why" else ""}"
            }
        )
    }

    private fun get(path: String): String {
        val c = open(path)
        try {
            check(c)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun post(path: String, body: JSONObject): String {
        val c = open(path, "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        try {
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            check(c)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Your name, if the server and key work. */
    fun whoAmI(): String {
        val o = JSONObject(get("/users/me"))
        return o.optString("name").ifBlank { o.optString("email") }
    }

    /**
     * Everything taken between [from] and [until] (inclusive), oldest first. Immich searches in UTC, so the
     * search runs a day wider each side and the photos' own local times decide what's in.
     */
    fun assets(from: LocalDate, until: LocalDate, progress: (Int) -> Unit): List<Asset> {
        val out = mutableListOf<Asset>()
        var page: String? = "1"
        val iso = DateTimeFormatter.ISO_INSTANT
        while (page != null) {
            val body = JSONObject()
                .put("takenAfter", iso.format(from.minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)))
                .put("takenBefore", iso.format(until.plusDays(2).atStartOfDay().toInstant(ZoneOffset.UTC)))
                .put("size", 1000)
                .put("page", page.toIntOrNull() ?: 1)
                .put("withPeople", true)
                .put("order", "asc")
            val o = JSONObject(post("/search/metadata", body)).getJSONObject("assets")
            val items = o.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val a = items.getJSONObject(i)
                val asset = parse(a) ?: continue
                val d = asset.time.toLocalDate()
                if (!d.isBefore(from) && !d.isAfter(until)) out += asset
            }
            progress(out.size)
            page = if (o.isNull("nextPage")) null else o.optString("nextPage").ifBlank { null }
        }
        return out.sortedBy { it.time }
    }

    private fun parse(a: JSONObject): Asset? {
        if (a.optBoolean("isTrashed") || a.optBoolean("isArchived")) return null
        val vis = a.optString("visibility")
        if (vis.isNotEmpty() && vis != "timeline") return null
        val type = a.optString("type")
        if (type != "IMAGE" && type != "VIDEO") return null
        // localDateTime is the wall-clock time where it was taken, written as if it were UTC.
        val local = a.optString("localDateTime").ifBlank { a.optString("fileCreatedAt") }
        val time = runCatching { LocalDateTime.ofInstant(java.time.Instant.parse(local), ZoneOffset.UTC) }.getOrNull() ?: return null
        return Asset(
            id = a.getString("id"),
            video = type == "VIDEO",
            time = time,
            favourite = a.optBoolean("isFavorite"),
            name = a.optString("originalFileName"),
            duration = seconds(a.optString("duration")),
            people = a.optJSONArray("people")?.length() ?: 0,
        )
    }

    private fun seconds(d: String): Double {
        // "0:00:12.345000"
        val p = d.split(':')
        if (p.size != 3) return 0.0
        return (p[0].toDoubleOrNull() ?: 0.0) * 3600 + (p[1].toDoubleOrNull() ?: 0.0) * 60 + (p[2].toDoubleOrNull() ?: 0.0)
    }

    /** The small square-ish preview Immich makes for every photo and video. */
    fun thumbnail(id: String): ByteArray {
        val c = open("/assets/$id/thumbnail?size=thumbnail")
        c.setRequestProperty("Accept", "image/*")
        try {
            check(c)
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * Downloads a file Snippy can open: the original when it's already a JPEG, PNG or MP4, otherwise
     * Immich's own converted copy (a full-size JPEG for HEIC and RAW photos, an MP4 for MOV and other videos).
     * Returns the file's extension.
     */
    fun downloadForSnippy(a: Asset, to: File): String {
        val ext = a.name.substringAfterLast('.', "").lowercase()
        if (a.video) {
            // Immich's playback copy is an MP4 the phone can play, often smaller than the original
            if (runCatching { download("/assets/${a.id}/video/playback", to) }.isSuccess && to.length() > 0) return "mp4"
            download("/assets/${a.id}/original", to)
            return ext.ifEmpty { "mp4" }
        }
        if (ext in setOf("jpg", "jpeg", "png", "webp", "gif")) { download("/assets/${a.id}/original", to); return ext }
        for (size in listOf("fullsize", "preview")) {
            if (runCatching { download("/assets/${a.id}/thumbnail?size=$size", to) }.isSuccess && to.length() > 0) return "jpg"
        }
        download("/assets/${a.id}/original", to)
        return ext.ifEmpty { "jpg" }
    }

    /** Downloads [path] into [to], reporting bytes so far. */
    fun download(path: String, to: File, progress: (Long) -> Unit = {}) {
        val c = open(path)
        c.setRequestProperty("Accept", "*/*")
        c.readTimeout = 120_000
        try {
            check(c)
            c.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        progress(total)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        fun saved(ctx: Context): Immich? {
            val p = ctx.getSharedPreferences("immich", Context.MODE_PRIVATE)
            val s = p.getString("server", null) ?: return null
            val k = p.getString("key", null) ?: return null
            return Immich(s, k)
        }

        fun save(ctx: Context, server: String, key: String) {
            ctx.getSharedPreferences("immich", Context.MODE_PRIVATE).edit().putString("server", server.trim()).putString("key", key.trim()).apply()
        }

        fun forget(ctx: Context) {
            ctx.getSharedPreferences("immich", Context.MODE_PRIVATE).edit().clear().apply()
        }
    }
}
