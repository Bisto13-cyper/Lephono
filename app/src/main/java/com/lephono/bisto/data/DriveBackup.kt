package com.lephono.bisto.data

import android.accounts.Account
import android.accounts.AccountManager
import android.accounts.AuthenticatorException
import android.accounts.OperationCanceledException
import android.content.Context
import android.content.Intent
import com.lephono.bisto.core.DriveBackupCore
import com.lephono.bisto.core.Settings
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Batch D item 6: real Google Drive backup/restore.
 *
 * Transport is the Drive REST API v3 over [HttpURLConnection] — no Play
 * services, no Credential Manager / Google Sign-In SDK, no new
 * dependency (the offline build has none of those artifacts, and a
 * heavy auth SDK for one scope is not worth it).
 *
 * Sign-in is the official system flow: the owner picks a Google account
 * in Android's account chooser ([chooseAccountIntent]), then the system
 * authenticator issues an OAuth token for the single `drive.file` scope
 * ([requestToken]). If Google needs consent/confirmation it hands back
 * an intent for the owner to complete ([AuthResult.NeedsUserAction]);
 * cancelling it, or any authenticator/network failure, is reported as
 * such — never retried silently, never faked as success. Tokens are
 * used for the one operation and discarded; none is stored.
 *
 * Honest setup limit: Google only issues Drive tokens to an app that is
 * registered in a Google Cloud project (Drive API enabled, Android
 * OAuth client for this package name + signing-certificate SHA-1, for
 * both the debug and release packages). That registration does not
 * exist yet, so until the owner creates it Google may refuse the token
 * request; the refusal is shown verbatim in the Backup Manager and
 * local file backup keeps working. See README "Google Drive
 * backup".
 *
 * Scope limit, by design: `drive.file` sees only files Lephono itself
 * created. Backups copied into Drive by hand are invisible here;
 * Drive is a signed-in backup destination only, not an import/export
 * route (item 5).
 *
 * All functions block; call from IO. Progress callbacks fire on the
 * calling thread.
 */
object DriveBackup {

    private const val API = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"
    private const val ACCOUNT_TYPE_GOOGLE = "com.google"

    /** One importable backup as listed from Drive (metadata only). */
    data class DriveFile(
        val id: String,
        val name: String,
        val modifiedTime: String,
        val sizeBytes: Long,
        val sha256: String,
        val exportedAt: Long,
        val formatVersion: Int
    )

    sealed class AuthResult {
        data class Token(val value: String, val account: String) : AuthResult()

        /** Google needs the owner: launch [intent], then request again. */
        data class NeedsUserAction(val intent: Intent, val account: String) :
            AuthResult()

        /** Owner cancelled sign-in/consent. Nothing was accessed. */
        object Cancelled : AuthResult()

        data class Failed(val message: String) : AuthResult()
    }

    class DriveException(message: String, val httpCode: Int = -1) :
        Exception(message)

    class CancelledException : Exception("cancelled")

    sealed class UploadResult {
        data class Uploaded(val file: DriveFile) : UploadResult()

        /** Identical bytes already in Drive; nothing was duplicated. */
        data class AlreadyThere(val file: DriveFile) : UploadResult()
    }

    // ---- Sign-in ------------------------------------------------------------

    /**
     * Android's account chooser, Google accounts only. Needs no
     * GET_ACCOUNTS permission: the system UI does the picking and hands
     * back only the chosen account name.
     */
    @Suppress("DEPRECATION")
    fun chooseAccountIntent(): Intent =
        AccountManager.newChooseAccountIntent(
            null, null, arrayOf(ACCOUNT_TYPE_GOOGLE), null, null, null, null
        )

    /**
     * Ask the system authenticator for a Drive token for [accountName].
     * Blocking (the future waits for the authenticator); call from IO.
     */
    fun requestToken(context: Context, accountName: String): AuthResult {
        val account = Account(accountName, ACCOUNT_TYPE_GOOGLE)
        val manager = AccountManager.get(context.applicationContext)
        return try {
            val future = manager.getAuthToken(
                account,
                "oauth2:" + DriveBackupCore.SCOPE,
                null as android.os.Bundle?,
                null as android.app.Activity?,
                null,
                null
            )
            val bundle = future.result
            val token = bundle?.getString(AccountManager.KEY_AUTHTOKEN)
            val intent = bundle?.getParcelable<Intent>(AccountManager.KEY_INTENT)
            when {
                !token.isNullOrBlank() -> AuthResult.Token(token, accountName)
                intent != null -> AuthResult.NeedsUserAction(intent, accountName)
                else -> AuthResult.Failed(
                    "Google returned no token and no sign-in step. " +
                        "The app may not be registered for Drive access yet " +
                        "(see the setup note)."
                )
            }
        } catch (t: OperationCanceledException) {
            AuthResult.Cancelled
        } catch (t: AuthenticatorException) {
            AuthResult.Failed(
                "Google sign-in was refused (${t.message ?: "authenticator error"}). " +
                    "Until Lephono is registered in a Google Cloud project " +
                    "for this package and signing key, Google can refuse " +
                    "Drive access — see the setup note."
            )
        } catch (t: IOException) {
            AuthResult.Failed("Network error during Google sign-in: ${t.message}")
        } catch (t: Throwable) {
            AuthResult.Failed("Google sign-in failed: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    /** Drop a rejected token so the next request mints a fresh one. */
    fun invalidateToken(context: Context, token: String) {
        try {
            AccountManager.get(context.applicationContext)
                .invalidateAuthToken(ACCOUNT_TYPE_GOOGLE, token)
        } catch (t: Throwable) {
        }
    }

    // ---- Drive operations ---------------------------------------------------

    /**
     * Only importable Lephono backups (see [DriveBackupCore.isImportable]),
     * newest first. Everything else in the account is neither listed nor
     * touched.
     */
    fun listBackups(token: String): List<DriveFile> {
        val query = "appProperties has { key='${DriveBackupCore.PROP_MARKER_KEY}' " +
            "and value='${DriveBackupCore.PROP_MARKER_VALUE}' } and trashed=false"
        val out = ArrayList<DriveFile>()
        var pageToken: String? = null
        // Follow nextPageToken: with more than one page of backups the
        // older ones (and the duplicate check) must not silently vanish.
        do {
            val url = "$API/files?q=" + URLEncoder.encode(query, "UTF-8") +
                "&spaces=drive&orderBy=" +
                URLEncoder.encode("modifiedTime desc", "UTF-8") +
                "&pageSize=100&fields=" + URLEncoder.encode(
                    "nextPageToken,files(id,name,mimeType,size,modifiedTime," +
                        "trashed,appProperties)",
                    "UTF-8"
                ) + (pageToken?.let {
                    "&pageToken=" + URLEncoder.encode(it, "UTF-8")
                } ?: "")
            val root = JSONObject(
                request(token, "GET", url, null, null, null, { false })
            )
            pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
            val files = root.optJSONArray("files") ?: break
            for (i in 0 until files.length()) {
                val o = files.optJSONObject(i) ?: continue
                val props = HashMap<String, String>()
                o.optJSONObject("appProperties")?.let { p ->
                    for (k in p.keys()) props[k] = p.optString(k)
                }
                val name = o.optString("name")
                val size = o.optString("size").toLongOrNull() ?: 0L
                if (!DriveBackupCore.isImportable(
                        name = name,
                        mimeType = o.optString("mimeType"),
                        sizeBytes = size,
                        appProperties = props,
                        trashed = o.optBoolean("trashed", false)
                    )
                ) continue
                out.add(
                    DriveFile(
                        id = o.optString("id"),
                        name = name,
                        modifiedTime = o.optString("modifiedTime"),
                        sizeBytes = size,
                        sha256 = props[DriveBackupCore.PROP_SHA256].orEmpty(),
                        exportedAt = props[DriveBackupCore.PROP_EXPORTED_AT]
                            ?.toLongOrNull() ?: 0L,
                        formatVersion = props[DriveBackupCore.PROP_FORMAT_VERSION]
                            ?.toIntOrNull() ?: 0
                    )
                )
            }
        } while (pageToken != null)
        return out
    }

    /**
     * Upload one backup via a resumable-upload session (Drive's
     * multipart upload is capped at 5 MB, and a full backup with
     * messages can pass that): POST metadata to open the session,
     * then PUT the exact bytes to the session URI with progress and
     * cancel. The session URI is used once and discarded; cancelling
     * abandons it (Google expires it), nothing half-uploaded is ever
     * listed as a backup. Identical bytes already present ->
     * [UploadResult.AlreadyThere], no duplicate is created.
     */
    fun upload(
        token: String,
        bytes: ByteArray,
        exportedAt: Long,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): UploadResult {
        val sha = DriveBackupCore.sha256Hex(bytes)
        val existing = listBackups(token)
            .firstOrNull { DriveBackupCore.alreadyUploaded(sha, listOf(it.sha256)) }
        if (existing != null) return UploadResult.AlreadyThere(existing)
        if (isCancelled()) throw CancelledException()

        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
            .format(Date(exportedAt))
        val metadata = JSONObject().apply {
            put("name", DriveBackupCore.fileName(stamp))
            put("mimeType", "application/json")
            put(
                "appProperties", JSONObject().apply {
                    put(DriveBackupCore.PROP_MARKER_KEY, DriveBackupCore.PROP_MARKER_VALUE)
                    put(DriveBackupCore.PROP_SHA256, sha)
                    put(DriveBackupCore.PROP_EXPORTED_AT, exportedAt.toString())
                    put(
                        DriveBackupCore.PROP_FORMAT_VERSION,
                        Backup.FORMAT_VERSION.toString()
                    )
                }
            )
        }
        val metaBytes = metadata.toString().toByteArray(Charsets.UTF_8)
        val sessionUri = initiateResumable(
            token, metaBytes, bytes.size.toLong(), isCancelled
        )
        val total = bytes.size.toLong()
        val body = request(
            token, "PUT", sessionUri,
            contentType = "application/json",
            writeBody = { out ->
                var offset = 0
                while (offset < bytes.size) {
                    if (isCancelled()) throw CancelledException()
                    val chunk = minOf(64 * 1024, bytes.size - offset)
                    out.write(bytes, offset, chunk)
                    offset += chunk
                    onProgress(offset.toLong(), total)
                }
                onProgress(total, total)
            },
            contentLength = total,
            isCancelled = isCancelled
        )
        val o = JSONObject(body)
        return UploadResult.Uploaded(
            DriveFile(
                id = o.optString("id"),
                name = o.optString("name"),
                modifiedTime = o.optString("modifiedTime"),
                sizeBytes = o.optString("size").toLongOrNull() ?: bytes.size.toLong(),
                sha256 = sha,
                exportedAt = exportedAt,
                formatVersion = Backup.FORMAT_VERSION
            )
        )
    }

    /** Open a resumable session; returns its one-shot upload URI. */
    private fun initiateResumable(
        token: String,
        metadata: ByteArray,
        contentLength: Long,
        isCancelled: () -> Boolean
    ): String {
        val url = "$UPLOAD_API/files?uploadType=resumable&fields=" +
            URLEncoder.encode("id,name,size,modifiedTime,appProperties", "UTF-8")
        val conn = open(token, "POST", url)
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("X-Upload-Content-Type", "application/json")
            conn.setRequestProperty(
                "X-Upload-Content-Length", contentLength.toString()
            )
            conn.setFixedLengthStreamingMode(metadata.size)
            conn.outputStream.use { it.write(metadata) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val text = conn.errorStream?.bufferedReader()
                    ?.use { it.readText() }.orEmpty()
                throw driveError(code, text)
            }
            if (isCancelled()) throw CancelledException()
            return conn.getHeaderField("Location")?.takeIf { it.isNotBlank() }
                ?: throw DriveException(
                    "Google Drive did not return an upload session; " +
                        "nothing was backed up."
                )
        } catch (t: CancelledException) {
            conn.disconnect()
            throw t
        } catch (t: DriveException) {
            throw t
        } catch (t: IOException) {
            throw DriveException("Network error talking to Google Drive: ${t.message}")
        } finally {
            conn.disconnect()
        }
    }

    /** Download one backup's exact bytes, with progress and cancel. */
    fun download(
        token: String,
        file: DriveFile,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): ByteArray {
        val url = "$API/files/" + URLEncoder.encode(file.id, "UTF-8") + "?alt=media"
        return requestBytes(token, url, file.sizeBytes, onProgress, isCancelled)
    }

    /**
     * One full backup to Drive for the chosen account: collect, sign in
     * silently, upload. Used by automatic backup; interactive callers
     * that can show Google's consent step should drive [requestToken]
     * themselves. Returns null on success, an error message otherwise
     * (also recorded in prefs by the caller).
     */
    fun backupNow(
        context: Context,
        settings: Settings,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): String? {
        val account = Prefs(context).driveAccount()
            ?: return "no Google account chosen for Drive backup"
        return when (val auth = requestToken(context, account)) {
            is AuthResult.Token -> try {
                val text = Backup.collectFull(context, settings)
                upload(
                    auth.value, text.toByteArray(Charsets.UTF_8),
                    System.currentTimeMillis(), onProgress, isCancelled
                )
                null
            } catch (t: CancelledException) {
                "cancelled"
            } catch (t: DriveException) {
                if (t.httpCode == 401) invalidateToken(context, auth.value)
                t.message
            } catch (t: Throwable) {
                t.message ?: t.javaClass.simpleName
            }
            is AuthResult.NeedsUserAction ->
                "Google sign-in needs your confirmation; open Backup Manager " +
                    "and tap Back up to Drive once"
            AuthResult.Cancelled -> "Google sign-in was cancelled"
            is AuthResult.Failed -> auth.message
        }
    }

    // ---- HTTP plumbing ------------------------------------------------------

    private fun open(token: String, method: String, url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Accept", "application/json")
        return conn
    }

    private fun request(
        token: String,
        method: String,
        url: String,
        contentType: String?,
        writeBody: ((java.io.OutputStream) -> Unit)?,
        contentLength: Long?,
        isCancelled: () -> Boolean
    ): String {
        val conn = open(token, method, url)
        try {
            if (writeBody != null) {
                conn.doOutput = true
                if (contentType != null) {
                    conn.setRequestProperty("Content-Type", contentType)
                }
                if (contentLength != null && contentLength in 0..Int.MAX_VALUE) {
                    conn.setFixedLengthStreamingMode(contentLength.toInt())
                } else {
                    conn.setChunkedStreamingMode(64 * 1024)
                }
                conn.outputStream.use { out -> writeBody(out) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw driveError(code, text)
            if (isCancelled()) throw CancelledException()
            return text
        } catch (t: CancelledException) {
            conn.disconnect()
            throw t
        } catch (t: DriveException) {
            throw t
        } catch (t: IOException) {
            throw DriveException("Network error talking to Google Drive: ${t.message}")
        } finally {
            conn.disconnect()
        }
    }

    private fun requestBytes(
        token: String,
        url: String,
        expectedSize: Long,
        onProgress: (done: Long, total: Long) -> Unit,
        isCancelled: () -> Boolean
    ): ByteArray {
        val conn = open(token, "GET", url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val text = conn.errorStream?.bufferedReader()
                    ?.use { it.readText() }.orEmpty()
                throw driveError(code, text)
            }
            val total = if (conn.contentLengthLong > 0) {
                conn.contentLengthLong
            } else {
                expectedSize
            }
            val out = java.io.ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    if (isCancelled()) throw CancelledException()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    onProgress(done, total)
                }
            }
            return out.toByteArray()
        } catch (t: CancelledException) {
            conn.disconnect()
            throw t
        } catch (t: DriveException) {
            throw t
        } catch (t: IOException) {
            throw DriveException("Network error talking to Google Drive: ${t.message}")
        } finally {
            conn.disconnect()
        }
    }

    private fun driveError(code: Int, body: String): DriveException {
        val message = try {
            JSONObject(body).optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            null
        }
        return DriveException(
            when (code) {
                401 -> "Google rejected the sign-in token (401). " +
                    (message ?: "Sign in again from Backup Manager.")
                403 -> "Google Drive refused access (403). " +
                    (message ?: "") +
                    " This is what an unregistered app or a missing Drive " +
                    "permission looks like; see the setup note."
                404 -> "That backup is no longer in Drive (404)."
                429 -> "Google Drive rate limit (429); try again later."
                else -> "Google Drive error $code" +
                    if (message != null) ": $message" else ""
            },
            httpCode = code
        )
    }
}
