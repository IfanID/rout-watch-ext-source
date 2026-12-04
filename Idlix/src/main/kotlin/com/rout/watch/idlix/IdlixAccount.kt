package com.rout.watch.idlix

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Login akun Idlix lewat API di z3.idlixku.com.
 *
 * Sesi disimpan sebagai access token yang dipakai dua bentuk saat memutar:
 * header "Authorization: Bearer <token>" dan cookie "access_token=<token>".
 * Saat belum masuk, server hanya memberi resolusi 720p; setelah masuk batas
 * kualitas naik (lihat play-info: maxHeight ditentukan oleh viewerTier).
 *
 * Helper ini sengaja memakai HttpURLConnection dan bukan lapisan jaringan
 * Cloudstream, supaya bisa dipanggil langsung dari thread pengaturan tanpa
 * butuh koroutine.
 */
object IdlixAccount {
    const val API_URL = "https://z3.idlixku.com"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** Hasil satu percobaan login. [error] terisi bila gagal. */
    data class LoginResult(val token: String? = null, val username: String? = null, val error: String? = null)

    fun login(identifier: String, password: String): LoginResult {
        if (identifier.isBlank() || password.isBlank()) {
            return LoginResult(error = "Email/username dan kata sandi wajib diisi.")
        }
        val body = JSONObject()
            .put("identifier", identifier)
            .put("password", password)
            .toString()

        val response = runCatching { post("$API_URL/api/auth/login", body) }
            .getOrElse { return LoginResult(error = "Tidak bisa menghubungi server: ${it.message}") }

        val json = runCatching { JSONObject(response.body) }.getOrNull()
            ?: return LoginResult(error = "Jawaban server tidak dikenali.")

        // Token bisa ada di akar jawaban atau di dalam "data".
        val token = json.optString("accessToken").ifBlank { null }
            ?: json.optString("access_token").ifBlank { null }
            ?: json.optString("token").ifBlank { null }
            ?: json.optJSONObject("data")?.optString("accessToken")?.ifBlank { null }

        if (response.code in 200..299 && token != null) {
            val username = json.optJSONObject("user")?.optString("username")?.ifBlank { null }
                ?: json.optString("username").ifBlank { null }
                ?: identifier
            return LoginResult(token = token, username = username)
        }

        val message = json.optString("error").ifBlank { null }
            ?: json.optString("message").ifBlank { null }
            ?: if (response.code == 401) "Email/username atau kata sandi salah." else "Login gagal (HTTP ${response.code})."
        return LoginResult(error = message)
    }

    private data class RawResponse(val code: Int, val body: String)

    private fun post(url: String, body: String): RawResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Origin", API_URL)
            setRequestProperty("Referer", "$API_URL/")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return RawResponse(code, text)
        } finally {
            conn.disconnect()
        }
    }
}
