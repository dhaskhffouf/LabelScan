package com.shan.labelscan

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Đăng nhập tài khoản Microsoft (cá nhân hoặc cơ quan) bằng "device code" và
 * tải file lên OneDrive qua Microsoft Graph. Không cần thư viện ngoài.
 */
object OneDrive {
    private const val AUTH = "https://login.microsoftonline.com/common/oauth2/v2.0"
    private const val SCOPE = "Files.ReadWrite offline_access"
    private const val FOLDER = "LabelScan"

    class AuthException(msg: String) : Exception(msg)

    data class DeviceCode(
        val userCode: String,
        val verificationUri: String,
        val deviceCode: String,
        val interval: Int,
        val expiresIn: Int
    )

    // ---------- lưu trữ ----------
    private fun sp(c: Context) = c.getSharedPreferences("onedrive", Context.MODE_PRIVATE)

    fun clientId(c: Context): String =
        sp(c).getString("client_id", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.MS_CLIENT_ID

    fun setClientId(c: Context, id: String) = sp(c).edit().putString("client_id", id).apply()

    fun isSignedIn(c: Context) = sp(c).getString("refresh", null) != null

    fun signOut(c: Context) = sp(c).edit().remove("refresh").remove("access").remove("exp").apply()

    private fun saveTokens(c: Context, j: JSONObject) {
        val e = sp(c).edit()
        j.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { e.putString("refresh", it) }
        e.putString("access", j.getString("access_token"))
        e.putLong("exp", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000)
        e.apply()
    }

    // ---------- HTTP ----------
    private fun form(m: Map<String, String>) =
        m.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }

    private fun readBody(conn: HttpURLConnection): String {
        val s = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        return s?.bufferedReader()?.use { it.readText() } ?: ""
    }

    private fun postForm(url: String, params: Map<String, String>): Pair<Int, JSONObject> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.outputStream.use { it.write(form(params).toByteArray()) }
        val body = readBody(conn)
        return conn.responseCode to (runCatching { JSONObject(body) }.getOrDefault(JSONObject()))
    }

    // ---------- đăng nhập ----------
    suspend fun startDeviceFlow(c: Context): DeviceCode = withContext(Dispatchers.IO) {
        val (code, j) = postForm(
            "$AUTH/devicecode",
            mapOf("client_id" to clientId(c), "scope" to SCOPE)
        )
        if (code != 200) {
            throw Exception(j.optString("error_description").ifBlank { "Không bắt đầu được đăng nhập (mã $code)" }.lineSequence().first())
        }
        DeviceCode(
            j.getString("user_code"), j.getString("verification_uri"), j.getString("device_code"),
            j.optInt("interval", 5), j.optInt("expires_in", 900)
        )
    }

    /** Chờ người dùng nhập mã xong. Ném lỗi nếu hết hạn hoặc bị từ chối. */
    suspend fun waitForLogin(c: Context, dc: DeviceCode) {
        var interval = dc.interval
        val deadline = System.currentTimeMillis() + dc.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val (code, j) = withContext(Dispatchers.IO) {
                postForm(
                    "$AUTH/token",
                    mapOf(
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                        "client_id" to clientId(c),
                        "device_code" to dc.deviceCode
                    )
                )
            }
            if (code == 200) { saveTokens(c, j); return }
            when (j.optString("error")) {
                "authorization_pending" -> {}
                "slow_down" -> interval += 5
                "authorization_declined" -> throw Exception("Bạn đã từ chối đăng nhập")
                "expired_token" -> throw Exception("Mã đã hết hạn, hãy thử lại")
                else -> throw Exception(j.optString("error_description").ifBlank { "Lỗi đăng nhập (mã $code)" }.lineSequence().first())
            }
        }
        throw Exception("Mã đã hết hạn, hãy thử lại")
    }

    // ---------- token ----------
    private suspend fun accessToken(c: Context): String = withContext(Dispatchers.IO) {
        val p = sp(c)
        val cur = p.getString("access", null)
        if (cur != null && p.getLong("exp", 0) - 60_000 > System.currentTimeMillis()) return@withContext cur

        val refresh = p.getString("refresh", null) ?: throw AuthException("Chưa đăng nhập OneDrive")
        val (code, j) = postForm(
            "$AUTH/token",
            mapOf(
                "grant_type" to "refresh_token",
                "client_id" to clientId(c),
                "refresh_token" to refresh,
                "scope" to SCOPE
            )
        )
        if (code == 200) {
            saveTokens(c, j)
            return@withContext j.getString("access_token")
        }
        // Token bị thu hồi / hết hạn hẳn -> phải đăng nhập lại. Lỗi khác (mạng, 5xx) -> thử lại sau.
        if (j.optString("error") == "invalid_grant") {
            signOut(c)
            throw AuthException("Phiên đăng nhập OneDrive đã hết hạn, hãy đăng nhập lại")
        }
        throw Exception("Không làm mới được token (mã $code)")
    }

    // ---------- tải lên ----------
    /** Ghi (đè) file vào OneDrive/LabelScan/<name>. Tự tạo thư mục nếu chưa có. */
    suspend fun upload(c: Context, name: String, bytes: ByteArray) {
        val token = accessToken(c)
        withContext(Dispatchers.IO) {
            val url = "https://graph.microsoft.com/v1.0/me/drive/root:/$FOLDER/$name:/content"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty(
                "Content-Type",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            )
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val body = readBody(conn)
            when (code) {
                200, 201 -> {}
                401 -> {
                    // Token cũ bị từ chối: xoá access để lần sau làm mới
                    sp(c).edit().remove("access").apply()
                    throw Exception("OneDrive từ chối token (401), sẽ thử lại")
                }
                else -> throw Exception(
                    runCatching { JSONObject(body).getJSONObject("error").getString("message") }
                        .getOrDefault("OneDrive lỗi mã $code")
                )
            }
        }
    }
}
