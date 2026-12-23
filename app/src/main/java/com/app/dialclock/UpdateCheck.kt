package com.app.dialclock

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * UpdateCheck.kt — in-app update check (v3.15, Atmo-style).
 *
 * Queries the GitHub releases API for the clock-widget repo and compares
 * the latest tag with the installed version. Only when a newer release
 * exists does the caller show an "Update available" dialog.
 *
 * Beta mode (beta = true) reads the releases list instead of /latest, so
 * pre-releases are picked up too. Silent when up to date, offline, or on
 * any error — no popup, no crash. Nothing is downloaded or installed
 * without the user tapping Update.
 */
object UpdateCheck {

    private const val LATEST_URL =
        "https://api.github.com/repos/Bhavesh-suthar-1-1-1/clock-widget/releases/latest"
    private const val RELEASES_URL =
        "https://api.github.com/repos/Bhavesh-suthar-1-1-1/clock-widget/releases?per_page=5"
    private const val APK_FILENAME = "dial-update.apk"
    private const val APK_TMP_FILENAME = "dial-update.apk.tmp"

    data class Release(
        val tag: String,         // e.g. "v2.9"
        val version: String,     // e.g. "2.9"
        val notes: List<String>, // changelog bullets from the release body
        val apkUrl: String       // browser_download_url of the .apk asset
    )

    /** Remove any leftover update APK or partial temp file from cacheDir. */
    fun cleanupCache(ctx: Context) {
        try {
            File(ctx.cacheDir, APK_FILENAME).delete()
            File(ctx.cacheDir, APK_TMP_FILENAME).delete()
        } catch (_: Exception) {
        }
    }

    /** The newer release, or null when up to date / offline / any failure. */
    suspend fun check(ctx: Context, beta: Boolean = false): Release? =
        withContext(Dispatchers.IO) {
            val current = installedVersion(ctx)
            if (beta) checkFromList(current) else checkLatest(current)
        }

    private fun checkLatest(current: String): Release? {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Dial-App")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return releaseFromJson(JSONObject(body), current)
        } catch (_: Exception) {
            return null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /** Beta: first entry of the releases list (newest first) with a newer tag. */
    private fun checkFromList(current: String): Release? {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Dial-App")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(body)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optBoolean("draft", false)) continue
                val rel = releaseFromJson(obj, current)
                if (rel != null) return rel
            }
            return null
        } catch (_: Exception) {
            return null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun releaseFromJson(json: JSONObject, current: String): Release? {
        val tag = json.optString("tag_name", "")
        val version = tag.trim().removePrefix("v").removePrefix("V").trim()
        if (version.isEmpty() || compareVersions(version, current) <= 0) return null
        val assets = json.optJSONArray("assets") ?: return null
        var apkUrl: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name", "").endsWith(".apk", ignoreCase = true)) {
                val candidate = a.optString("browser_download_url", "")
                if (isTrustedApkUrl(candidate)) {
                    apkUrl = candidate
                    break
                }
            }
        }
        if (apkUrl.isNullOrEmpty()) return null
        return Release(tag, version, parseNotes(json.optString("body", "")), apkUrl)
    }

    /** Downloads the APK to a temp file and atomically renames on success. Null on failure. */
    suspend fun download(ctx: Context, url: String, onProgress: (Int) -> Unit): File? =
        withContext(Dispatchers.IO) {
            if (!isTrustedApkUrl(url)) return@withContext null
            var conn: HttpURLConnection? = null
            val tmpFile = File(ctx.cacheDir, APK_TMP_FILENAME)
            val outFile = File(ctx.cacheDir, APK_FILENAME)
            try {
                tmpFile.delete()
                conn = openFollowed(URL(url), 5) ?: return@withContext null
                val total = conn.contentLengthLong
                var lastPct = -1
                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { out ->
                        val buf = ByteArray(32 * 1024)
                        var read: Int
                        var done = 0L
                        while (input.read(buf).also { read = it } != -1) {
                            out.write(buf, 0, read)
                            done += read
                            if (total > 0) {
                                val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                if (outFile.exists()) outFile.delete()
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
                if (!signatureMatches(ctx, outFile)) {
                    outFile.delete()
                    return@withContext null
                }
                outFile
            } catch (_: Exception) {
                tmpFile.delete()
                null
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }

    /** Hands the downloaded APK to the system installer (user confirms the install). */
    fun install(ctx: Context, apk: File): Boolean {
        if (!apk.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !ctx.packageManager.canRequestPackageInstalls()
        ) {
            return try {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${ctx.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(permIntent)
                false
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Follows up to [maxRedirects] redirects, each target re-checked against the trusted hosts. */
    private fun openFollowed(start: URL, maxRedirects: Int): HttpURLConnection? {
        var current = start
        var redirects = 0
        while (true) {
            val conn = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", "Dial-App")
                instanceFollowRedirects = false
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                conn.disconnect()
                if (redirects >= maxRedirects || loc.isEmpty()) return null
                val next = try {
                    URL(current, loc)
                } catch (_: Exception) {
                    return null
                }
                if (!isTrustedApkUrl(next.toString())) return null
                current = next
                redirects++
                continue
            }
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                return null
            }
            return conn
        }
    }

    /** True when the APK is signed with the same certificate as this installed app. */
    private fun signatureMatches(ctx: Context, apk: File): Boolean {
        return try {
            val pm = ctx.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val installed = pm.getPackageInfo(ctx.packageName, flags)
            val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
                ?: return false
            val a = certHexes(installed)
            a.isNotEmpty() && a == certHexes(archive)
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun certHexes(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners ?: info.signatures
        } else {
            info.signatures
        }
        return (sigs ?: emptyArray()).map { it.toCharsString() }.toSet()
    }

    private fun isTrustedApkUrl(url: String): Boolean {
        return try {
            val u = URL(url)
            u.protocol.equals("https", ignoreCase = true) &&
                (u.host.equals("github.com", ignoreCase = true) ||
                    u.host.endsWith(".github.com", ignoreCase = true) ||
                    u.host.endsWith(".githubusercontent.com", ignoreCase = true))
        } catch (_: Exception) {
            false
        }
    }

    private fun installedVersion(ctx: Context): String = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    /** "3.14" vs "3.15" etc. — positive when a is newer than b. */
    fun compareVersions(a: String, b: String): Int {
        val cleanA = a.substringBefore("-").substringBefore("+")
        val cleanB = b.substringBefore("-").substringBefore("+")
        val pa = cleanA.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = cleanB.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** Changelog bullets from the release body (up to 6 lines). */
    private fun parseNotes(body: String): List<String> {
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bullets = lines
            .filter { it.startsWith("- ") || it.startsWith("* ") }
            .map { it.drop(2).trim() }
        val picked = if (bullets.isNotEmpty()) bullets else lines
        return picked.take(6)
    }
}
