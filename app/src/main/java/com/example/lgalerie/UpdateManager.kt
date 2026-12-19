package com.example.lgalerie

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object UpdateManager {
    private const val REPO = "liondobai11-byte/LGalerie"
    private fun getCurrentVersion(activity: Activity): String {
        return try {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "1.0.1"
        } catch (_: Exception) {
            "1.0.1"
        }
    }

    private fun isTrustedGitHubUrl(rawUrl: String): Boolean {
        return try {
            val u = URL(rawUrl)
            val host = u.host.lowercase()
            u.protocol.equals("https", ignoreCase = true) &&
                (host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com"))
        } catch (_: Exception) {
            false
        }
    }

    fun checkForUpdates(activity: Activity, manual: Boolean = true) {
        val currentVersion = getCurrentVersion(activity)
        Thread {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("https://api.github.com/repos/$REPO/releases/latest")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 8000
                    readTimeout = 8000
                }

                if (conn.responseCode != 200) {
                    if (manual) {
                        activity.runOnUiThread {
                            Toast.makeText(activity, "Keine Releases gefunden (${conn.responseCode})", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@Thread
                }

                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name", "").removePrefix("v")
                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null

                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name")
                        val candidate = asset.optString("browser_download_url")
                        if (name.endsWith(".apk") && isTrustedGitHubUrl(candidate)) {
                            apkUrl = candidate
                            break
                        }
                    }
                }

                activity.runOnUiThread {
                    if (tag.isNotBlank() && tag != currentVersion && apkUrl != null) {
                        AlertDialog.Builder(activity)
                            .setTitle("Update verfügbar: v$tag")
                            .setMessage("Du nutzt aktuell v$currentVersion. Möchtest du die neue Version von GitHub herunterladen und installieren?")
                            .setPositiveButton("Aktualisieren") { _, _ ->
                                downloadAndInstall(activity, apkUrl, "LGalerie-$tag.apk")
                            }
                            .setNegativeButton("Später", null)
                            .show()
                    } else if (manual) {
                        Toast.makeText(activity, "LGalerie ist aktuell (v$currentVersion)", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                if (manual) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "Update-Check fehlgeschlagen: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                conn?.disconnect()
            }
        }.start()
    }

    private fun downloadAndInstall(activity: Activity, apkUrl: String, fileName: String) {
        if (!isTrustedGitHubUrl(apkUrl)) {
            Toast.makeText(activity, "Unsichere Update-Quelle blockiert!", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(activity, "Update wird heruntergeladen...", Toast.LENGTH_SHORT).show()
        Thread {
            var conn: HttpURLConnection? = null
            try {
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: activity.cacheDir
                val file = File(dir, safeName)
                conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 20000
                }
                conn.inputStream.use { input ->
                    file.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                activity.runOnUiThread {
                    val uri: Uri = FileProvider.getUriForFile(
                        activity,
                        "${activity.packageName}.fileprovider",
                        file
                    )
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    activity.startActivity(intent)
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "Download-Fehler: ${e.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                conn?.disconnect()
            }
        }.start()
    }
}
