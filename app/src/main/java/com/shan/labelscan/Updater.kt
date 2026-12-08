package com.shan.labelscan

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Cập nhật qua GitHub Releases: so tag mới nhất với versionName, tải file .apk rồi mở trình cài đặt. */
object Updater {
    data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long)

    sealed class CheckResult {
        data class Available(val release: Release) : CheckResult()
        object UpToDate : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    fun currentVersion(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"

    private fun parts(v: String) =
        v.trimStart('v', 'V').split('.', '-').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }

    fun isNewer(remote: String, local: String): Boolean {
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun check(ctx: Context): CheckResult = withContext(Dispatchers.IO) {
        try {
            val conn = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
                .openConnection() as HttpURLConnection
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            when (conn.responseCode) {
                200 -> {}
                404 -> return@withContext CheckResult.Error("Repo chưa có release (hoặc repo private)")
                else -> return@withContext CheckResult.Error("GitHub trả về mã ${conn.responseCode}")
            }
            val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = j.getString("tag_name")
            val assets = j.getJSONArray("assets")
            var url: String? = null
            var size = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk", ignoreCase = true)) {
                    url = a.getString("browser_download_url")
                    size = a.optLong("size")
                    break
                }
            }
            when {
                url == null -> CheckResult.Error("Release $tag không có file .apk")
                !isNewer(tag, currentVersion(ctx)) -> CheckResult.UpToDate
                else -> CheckResult.Available(Release(tag.trimStart('v', 'V'), j.optString("body"), url, size))
            }
        } catch (e: Exception) {
            CheckResult.Error(e.message ?: "Lỗi mạng")
        }
    }

    suspend fun download(ctx: Context, r: Release, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "update.apk")
        val conn = URL(r.apkUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        val total = if (conn.contentLengthLong > 0) conn.contentLengthLong else r.size
        conn.inputStream.use { input ->
            out.outputStream().use { os ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var last = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    os.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val p = (done * 100 / total).toInt()
                        if (p != last) { last = p; onProgress(p) }
                    }
                }
            }
        }
        out
    }

    /** @return false nếu phải cấp quyền "Cài ứng dụng không rõ nguồn" trước. */
    fun install(ctx: Context, apk: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }
}
