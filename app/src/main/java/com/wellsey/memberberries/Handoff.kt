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
            val ext = a.name.substringAfterLast('.', if (a.video) "mp4" else "jpg").lowercase().take(5)
            // Numbered so they arrive in Snippy in date order
            val f = File(dir, "%03d-%s.%s".format(i + 1, a.id.take(8), ext))
            immich.download(a.id, f)
            out += f
        }
        progress(picks.size, picks.size)
        return out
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
