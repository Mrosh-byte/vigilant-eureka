package com.inboxsort.sms.data

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Handles private SMS backup & restore using Google Drive REST v3 `appDataFolder`.
 * Zero heavy Drive SDK dependencies — uses HttpURLConnection + org.json + Play Services Auth.
 */
class GoogleDriveBackupManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("inboxsort_backup", Context.MODE_PRIVATE)

    companion object {
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        private const val OAUTH_SCOPE = "oauth2:$DRIVE_APPDATA_SCOPE"
        private const val BACKUP_FILE_NAME = "inboxsort_backup.json"
        private const val BOUNDARY = "===InboxSortBackupBoundary==="
    }

    fun getSignInClient(): GoogleSignInClient {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DRIVE_APPDATA_SCOPE))
            .build()
        return GoogleSignIn.getClient(context, gso)
    }

    fun getSignInIntent(): Intent = getSignInClient().signInIntent

    fun getLastSignedInAccount(): GoogleSignInAccount? {
        return GoogleSignIn.getLastSignedInAccount(context)
    }

    fun getLastBackupTime(): Long = prefs.getLong("last_backup_time", 0L)
    fun getLastBackupCount(): Int = prefs.getInt("last_backup_count", 0)

    private fun saveBackupMeta(timestamp: Long, count: Int) {
        prefs.edit()
            .putLong("last_backup_time", timestamp)
            .putInt("last_backup_count", count)
            .apply()
    }

    fun disconnect(onDone: () -> Unit) {
        getSignInClient().signOut().addOnCompleteListener { onDone() }
    }

    private fun fetchAccessToken(account: GoogleSignInAccount): String {
        val email = account.email ?: throw IllegalStateException("Google account email unavailable")
        val androidAccount = Account(email, "com.google")
        return GoogleAuthUtil.getToken(context, androidAccount, OAUTH_SCOPE)
    }

    private fun findExistingBackupFileId(accessToken: String): String? {
        val q = URLEncoder.encode("name='$BACKUP_FILE_NAME' and trashed=false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&fields=files(id,name,modifiedTime)")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
        conn.disconnect()
        if (code !in 200..299) {
            throw IllegalStateException("Drive list failed ($code): $body")
        }
        val files = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    fun backupToDrive(
        account: GoogleSignInAccount,
        messages: List<SmsMessage>,
        otpRetentionHours: Int,
        themeConfig: ThemeConfig
    ): Result<Int> {
        return runCatching {
            val token = fetchAccessToken(account)
            val now = System.currentTimeMillis()

            val msgArray = JSONArray()
            for (m in messages) {
                msgArray.put(
                    JSONObject().apply {
                        put("address", m.address)
                        put("body", m.body)
                        put("timestamp", m.timestamp)
                        put("isSentByMe", m.isSentByMe)
                        put("isRead", m.isRead)
                        put("subscriptionId", m.subscriptionId)
                        put("isStarred", m.isStarred)
                    }
                )
            }

            val root = JSONObject().apply {
                put("version", 1)
                put("exportedAt", now)
                put("otpRetentionHours", otpRetentionHours)
                put("themeMode", themeConfig.mode.name)
                put("themePreset", themeConfig.preset.name)
                put("themeCustomAccent", themeConfig.customAccentArgb)
                put("messages", msgArray)
            }
            val jsonBytes = root.toString()

            val existingId = findExistingBackupFileId(token)
            val uploadUrl = if (existingId != null) {
                URL("https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=multipart")
            } else {
                URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            }

            val metadata = JSONObject().apply {
                put("name", BACKUP_FILE_NAME)
                if (existingId == null) {
                    put("parents", JSONArray().put("appDataFolder"))
                }
            }.toString()

            val conn = (uploadUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = if (existingId != null) "PATCH" else "POST"
                doOutput = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "multipart/related; boundary=$BOUNDARY")
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write("--$BOUNDARY
")
                writer.write("Content-Type: application/json; charset=UTF-8

")
                writer.write(metadata)
                writer.write("
--$BOUNDARY
")
                writer.write("Content-Type: application/json; charset=UTF-8

")
                writer.write(jsonBytes)
                writer.write("
--$BOUNDARY--
")
                writer.flush()
            }

            val code = conn.responseCode
            val resp = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            conn.disconnect()
            if (code !in 200..299) {
                throw IllegalStateException("Drive upload failed ($code): $resp")
            }

            saveBackupMeta(now, messages.size)
            messages.size
        }
    }

    fun downloadBackupFromDrive(account: GoogleSignInAccount): Result<JSONObject> {
        return runCatching {
            val token = fetchAccessToken(account)
            val fileId = findExistingBackupFileId(token)
                ?: throw IllegalStateException("No InboxSort backup found in your Google Drive")

            val url = URL("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
            }
            val code = conn.responseCode
            val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            conn.disconnect()
            if (code !in 200..299) {
                throw IllegalStateException("Drive download failed ($code): $body")
            }
            JSONObject(body)
        }
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }
}
