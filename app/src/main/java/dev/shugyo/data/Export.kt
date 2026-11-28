package dev.shugyo.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dev.shugyo.BuildConfigInfo
import org.json.JSONObject
import java.io.File

/** One file with a whole study set and the scanned text it came from, so it can be checked elsewhere. */
object Export {
    fun file(context: Context, deck: Deck): File {
        val srcFile = File(Store.dir(deck.id), "source.txt")
        val source = if (srcFile.exists()) srcFile.readText() else ""
        val progress = Store.progress(deck.id).let { synchronized(it) { it.toJson() } }
        val json = JSONObject()
            .put("app", "Shugyo")
            .put("version", BuildConfigInfo.version)
            .put("exported", System.currentTimeMillis())
            .put("deck", deck.toJson())
            .put("progress", progress)
            .put("sourceText", source)
            .put("report", dev.shugyo.build.DeepCheck.loadReport(deck.id) ?: JSONObject())
        val dir = File(context.cacheDir, "exports").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val f = File(dir, "Shugyo-" + safeName(deck.title) + ".txt")
        f.writeText(json.toString(1))
        return f
    }

    /** Also keeps a copy in Downloads/Shugyo. Returns false if that didn't work. */
    fun saveToDownloads(context: Context, f: File): Boolean = try {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, f.name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Shugyo")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        if (uri == null) false else {
            context.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
            true
        }
    } catch (e: Exception) {
        false
    }

    fun share(context: Context, f: File, title: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Shugyō study set: $title")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "Send study set").apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun safeName(s: String) = s.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(40).ifBlank { "set" }
}
