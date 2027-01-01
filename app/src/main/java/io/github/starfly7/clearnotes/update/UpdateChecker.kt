package io.github.starfly7.clearnotes.update

import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * User-initiated update check.
 *
 * The network is touched in exactly two places: when the user taps
 * "Check for updates" in Settings, and once per cold launch, when
 * the app runs one silent check (see ClearNotesApp) that only
 * speaks up if a newer version exists. There is no background
 * polling.
 *
 * This is the Play Store build: it only ever checks. Copies from
 * the Play Store are updated by the Play Store itself, so this
 * build never downloads an update package and never tries to
 * install one; the update alert simply points the user to the
 * Play Store.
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
        val notes: String,
        /**
         * The SHA-256 digest (hex) GitHub published for the APK
         * asset, when the API provided one.
         */
        val apkDigest: String?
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
                // Only a plain, safe file name counts: no path
                // separators, no traversal, nothing but a simple
                // ".apk" name.
                val name = safeApkFileName(asset.optString("name")) ?: continue
                val url = asset.optString("browser_download_url")
                if (url.isNotEmpty()) {
                    // GitHub publishes a "sha256:<hex>" digest per
                    // asset; it is carried with the release info.
                    val digest = asset.optString("digest")
                    val apkDigest = if (digest.startsWith("sha256:")) {
                        digest.removePrefix("sha256:")
                    } else {
                        null
                    }
                    return ReleaseInfo(
                        version = tag.removePrefix("v").removePrefix("V"),
                        apkName = name,
                        apkUrl = url,
                        notes = notes,
                        apkDigest = apkDigest
                    )
                }
            }
            throw IllegalStateException("Release has no APK asset")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Reduce a release asset name to a plain file name: only the
     * final path segment, only letters, digits, dots, dashes and
     * underscores, and it must end in ".apk". Anything else is
     * rejected, so only a release that carries a plainly named APK
     * asset counts as an available update.
     */
    private fun safeApkFileName(raw: String): String? {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        return base.takeIf {
            it.length in 1..128 &&
                it.endsWith(".apk", ignoreCase = true) &&
                it.all { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '-' || ch == '_' }
        }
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
