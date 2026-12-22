package com.wellsey.memberberries

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Fetches the originals from Immich and hands them to Snippy. */
object Handoff {
    const val SNIPPY = "com.wellsey001.snippy"
    const val SNIPPY_PAGE = "https://github.com/wellsey001/snippy/releases/latest"

    fun snippyInstalled(ctx: Context) = try {
        ctx.packageManager.getPackageInfo(SNIPPY, 0); true
    } catch (e: Exception) {
        false
    }

    private fun folder(ctx: Context) = File(ctx.cacheDir, "send")

    /** Downloads every pick. [progress] gets (files done, total). Returns the files, in order. */
    fun fetch(ctx: Context, immich: Immich, picks: List<Asset>, progress: (Int, Int) -> Unit): List<File> {
        val dir = folder(ctx)
        dir.deleteRecursively()
        dir.mkdirs()
        val out = mutableListOf<File>()
        picks.forEachIndexed { i, a ->
            progress(i, picks.size)
            // Numbered so they arrive in Snippy in date order
            val tmp = File(dir, "%03d-%s.part".format(i + 1, a.id.take(8)))
            // A dropped connection gets a couple more goes before giving up
            var ext = ""
            var tries = 0
            while (true) {
                try { ext = immich.downloadForSnippy(a, tmp); break } catch (e: java.io.IOException) {
                    if (e is ImmichException || ++tries >= 3) throw e
                    Thread.sleep(2000L * tries)
                }
            }
            val f = File(dir, "%03d-%s.%s".format(i + 1, a.id.take(8), ext.take(5)))
            tmp.renameTo(f)
            out += f
        }
        progress(picks.size, picks.size)
        return out
    }

    /** The folder saved copies go in, inside Pictures. */
    fun folderFor(title: String) = "Member Berries/" + title.replace(Regex("[\\\\/:*?\"<>|]"), "-").trim().ifEmpty { "Picks" }

    /**
     * Saves each pick's original into Pictures/Member Berries/<title>, with the date it was taken so it
     * sorts properly in the gallery. Returns how many were saved.
     */
    fun saveToPhone(ctx: Context, immich: Immich, picks: List<Asset>, title: String, progress: (Int, Int) -> Unit): Int {
        val tmpDir = File(ctx.cacheDir, "save").apply { deleteRecursively(); mkdirs() }
        val folder = "${android.os.Environment.DIRECTORY_PICTURES}/${folderFor(title)}/"
        var saved = 0
        picks.forEachIndexed { i, a ->
            progress(i, picks.size)
            val tmp = File(tmpDir, "part")
            var tries = 0
            while (true) {
                try { immich.download("/assets/${a.id}/original", tmp); break } catch (e: java.io.IOException) {
                    if (e is ImmichException || ++tries >= 3) throw e
                    Thread.sleep(2000L * tries)
                }
            }
            val name = a.name.ifBlank { a.id + if (a.video) ".mp4" else ".jpg" }
            val type = mime(File(name))
            val taken = a.time.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, type)
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, folder)
                put(android.provider.MediaStore.MediaColumns.DATE_TAKEN, taken)
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = if (a.video) android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val cr = ctx.contentResolver
            val uri = cr.insert(collection, values) ?: throw java.io.IOException("Couldn't make $name on the phone")
            try {
                cr.openOutputStream(uri)!!.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                cr.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                saved++
            } catch (e: Exception) {
                cr.delete(uri, null, null)
                throw e
            } finally {
                tmp.delete()
            }
        }
        progress(picks.size, picks.size)
        tmpDir.deleteRecursively()
        return saved
    }

    fun mime(f: File): String = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
        ?: if (f.extension.lowercase() in setOf("mp4", "mov", "m4v", "3gp", "webm", "mkv")) "video/mp4" else "image/jpeg"

    /** Opens Snippy with the files. With [autoCut], it goes straight to AutoCut with [title] suggested. */
    fun send(ctx: Context, files: List<File>, autoCut: Boolean, title: String) {
        val uris = ArrayList<Uri>(files.map { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", it) })
        val types = files.map(::mime)
        val type = when {
            types.all { it.startsWith("image/") } -> "image/*"
            types.all { it.startsWith("video/") } -> "video/*"
            else -> "*/*"
        }
        val clip = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        val i = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setPackage(SNIPPY)
            .setType(type)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .putExtra("com.wellsey001.snippy.extra.AUTOCUT", autoCut)
            .putExtra("com.wellsey001.snippy.extra.TITLE", title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        i.clipData = clip
        ctx.startActivity(i)
    }
}
