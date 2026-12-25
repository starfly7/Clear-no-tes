package io.github.starfly7.clearnotes.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * User-initiated update check and download.
 *
 * The network is touched in exactly two places: when the user taps
 * "Check for updates" in Settings, and once per cold launch, when
 * the app runs one silent check (see ClearNotesApp) that only
 * speaks up if a newer version exists. There is no background
 * polling. A download starts only after the user taps "Install" on
 * the update alert. Installing is handed to Android's own package
 * installer, which shows its normal prompt — this app never
 * installs anything by itself.
 *
 * All of the network and file work here is blocking; call it from a
 * background dispatcher. Every failure is thrown to the caller,
 * which turns it into one friendly message.
 */
object UpdateChecker {

    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/starfly7/Clear-no-tes/releases/latest"

    /** One published GitHub release that carries an APK asset. */
    data class ReleaseInfo(
        /** Version text from the release tag, without a leading "v". */
        val version: String,
        val apkName: String,
        val apkUrl: String,
        /**
         * The release notes (the release's "body" on GitHub), from
         * the same API response as the tag and assets — no second
         * fetch. Empty when the release has no notes.
         */
        val notes: String
    )

    /** The versionName Android reports for the installed copy. */
    fun installedVersion(context: Context): String {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    /** True when [candidate] is a strictly newer version than [installed]. */
    fun isNewer(candidate: String, installed: String): Boolean =
        compareVersions(candidate, installed) > 0

    /**
     * Numeric, component-by-component comparison: a leading "v" is
     * stripped and each dot-separated part is compared by its
     * leading number, with missing parts counting as 0. A suffix
     * after the number is ignored, so the published tag
     * "v1.0.0-stable" parses as 1.0.0 and compares correctly
     * against plain versionNames like "1.0.1".
     */
    fun compareVersions(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return if (x < y) -1 else 1
        }
        return 0
    }

    private fun parse(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split(".")
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /**
     * Ask GitHub for the latest published release of Clear Notes
     * and pick out its APK asset. Throws on any failure: no network,
     * a non-success answer, a release with no tag, or a release with
     * no .apk asset.
     */
    fun fetchLatestRelease(): ReleaseInfo {
        val connection = openConnection(URL(LATEST_RELEASE_URL))
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub answered $code")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) throw IllegalStateException("Release has no tag")
            // The "What's new" text for the update alert's Details
            // step, carried from this same response.
            val notes = json.optString("body").trim()
            val assets = json.optJSONArray("assets")
                ?: throw IllegalStateException("Release has no assets")
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    val url = asset.optString("browser_download_url")
                    if (url.isNotEmpty()) {
                        return ReleaseInfo(
                            version = tag.removePrefix("v").removePrefix("V"),
                            apkName = name,
                            apkUrl = url,
                            notes = notes
                        )
                    }
                }
            }
            throw IllegalStateException("Release has no APK asset")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Download the release APK into the app's external Downloads
     * folder, reporting progress as a percentage (the final call is
     * always 100). Throws on failure; a partial file is removed.
     */
    fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit
    ): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "Downloads").apply { mkdirs() }
        val target = File(dir, release.apkName)
        val connection = openConnection(URL(release.apkUrl))
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Download answered $code")
            }
            val total = connection.contentLengthLong
            var copied = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0) {
                            val percent = ((copied * 100) / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (total > 0 && copied != total) {
                throw IllegalStateException("Download incomplete: $copied of $total bytes")
            }
            onProgress(100)
            return target
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    /** True when Android will let this app hand an APK to the installer. */
    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /**
     * Hand a downloaded APK to Android's own package installer. The
     * system shows its normal install prompt and the user confirms
     * (or cancels) there.
     */
    fun openInstaller(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context, context.packageName + ".fileprovider", apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Open the system page where the user can allow installs from this app. */
    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:" + context.packageName)
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
    }

    private fun openConnection(url: URL): HttpURLConnection {
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "ClearNotes")
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        return connection
    }
}
