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
    private const val CURRENT_VERSION = "1.0.0"

    fun checkForUpdates(activity: Activity, manual: Boolean = true) {
        Thread {
            try {
                val url = URL("https://api.github.com/repos/$REPO/releases/latest")
                val conn = (url.openConnection() as HttpURLConnection).apply {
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

                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val tag = json.optString("tag_name", "").removePrefix("v")
                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null

                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        if (asset.optString("name").endsWith(".apk")) {
                            apkUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                }

                activity.runOnUiThread {
                    if (tag.isNotBlank() && tag != CURRENT_VERSION && apkUrl != null) {
                        AlertDialog.Builder(activity)
                            .setTitle("Update verfügbar: v$tag")
                            .setMessage("Du nutzt aktuell v$CURRENT_VERSION. Möchtest du die neue Version herunterladen und installieren?")
                            .setPositiveButton("Aktualisieren") { _, _ ->
                                downloadAndInstall(activity, apkUrl, "LGalerie-$tag.apk")
                            }
                            .setNegativeButton("Später", null)
                            .show()
                    } else if (manual) {
                        Toast.makeText(activity, "LGalerie ist aktuell (v$CURRENT_VERSION)", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                if (manual) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "Update-Check fehlgeschlagen: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.start()
    }

    private fun downloadAndInstall(activity: Activity, apkUrl: String, fileName: String) {
        Toast.makeText(activity, "Update wird heruntergeladen...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: activity.cacheDir
                val file = File(dir, fileName)
                val conn = URL(apkUrl).openConnection() as HttpURLConnection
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
            }
        }.start()
    }
}
