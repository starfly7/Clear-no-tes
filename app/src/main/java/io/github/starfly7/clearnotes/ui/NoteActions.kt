package io.github.starfly7.clearnotes.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.data.Note
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A cloud storage app that gets its own button instead of crowding the Android Sharesheet. */
data class CloudApp(val label: String, val packageName: String)

private val KNOWN_CLOUD_APPS = listOf(
    CloudApp("Google Drive", "com.google.android.apps.docs"),
    CloudApp("Dropbox", "com.dropbox.android"),
    CloudApp("OneDrive", "com.microsoft.skydrive"),
    CloudApp("Box", "com.box.android")
)

/** The known cloud storage apps that are installed on this phone. */
fun installedCloudApps(context: Context): List<CloudApp> =
    KNOWN_CLOUD_APPS.filter { app ->
        runCatching { context.packageManager.getPackageInfo(app.packageName, 0) }.isSuccess
    }

/**
 * Opens the Android Sharesheet with the note as plain text.
 * Cloud storage apps are hidden from it because they have their own button.
 */
@Suppress("DEPRECATION")
fun shareNote(context: Context, note: Note) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_SUBJECT,
            note.title.ifBlank { context.getString(R.string.share_default_subject) }
        )
        putExtra(Intent.EXTRA_TEXT, note.toPlainText())
    }
    val chooser = Intent.createChooser(intent, context.getString(R.string.share_chooser_title))

    val cloudPackages = KNOWN_CLOUD_APPS.map { it.packageName }.toSet()
    val excluded = context.packageManager
        .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo }
        .filter { it.packageName in cloudPackages }
        .map { ComponentName(it.packageName, it.name) }
    if (excluded.isNotEmpty()) {
        chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, excluded.toTypedArray())
    }
    context.startActivity(chooser)
}

/**
 * Sends the note as a .txt file straight to one cloud app.
 * Returns false if the app couldn't be opened.
 */
fun sendToCloudApp(context: Context, note: Note, app: CloudApp): Boolean = runCatching {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, suggestedExportFileName(context, note))
    file.writeText(note.toPlainText(), Charsets.UTF_8)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        setPackage(app.packageName)
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(
            Intent.EXTRA_SUBJECT,
            note.title.ifBlank { context.getString(R.string.share_default_subject) }
        )
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}.isSuccess

/** Builds a file-system-safe suggested name such as `Shopping_list_20260115_0930.txt`. */
fun suggestedExportFileName(context: Context, note: Note): String {
    val safeTitle = note.title
        .ifBlank { context.getString(R.string.default_export_name) }
        .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
        .take(40)
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    return "${safeTitle}_$timestamp.txt"
}
