package com.lephono.bisto.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-encrypted Lephono backup envelope (1.9.28 item 37). Pure JVM
 * (no Android imports) so it is unit-testable and reusable.
 *
 * Format (UTF-8 text, so it survives SAF / share sheets like the plain
 * JSON backup):
 *
 * ```
 * LEPHONO-ENCRYPTED-BACKUP v1
 * kdf=PBKDF2WithHmacSHA256 iterations=600000 salt=<b64> iv=<b64>
 * cipher=AES/GCM/NoPadding keyBits=256 tagBits=128
 * sha256=<hex of the plaintext backup>
 *
 * <base64 ciphertext, wrapped at 76 chars>
 * ```
 *
 * The whole plain backup JSON is the plaintext, so an encrypted backup
 * can carry the secrets section (codes vault + app-lock PIN hash) that a
 * plain backup must never contain silently. AES-GCM authenticates: a
 * wrong password and a tampered file are indistinguishable and both
 * fail as [DecryptResult.WrongPasswordOrCorrupt] — never a partial or
 * garbled restore. The header sha256 lets verification name a corrupt
 * file after a successful decrypt; it reveals nothing about content
 * beyond equality with a known file.
 *
 * There is no recovery: a forgotten password means the backup cannot be
 * opened by anyone, including Lephono. The UI must say so before export
 * (string i28b_encrypt_forgotten_warning).
 */
object BackupCrypto {

    const val MARKER = "LEPHONO-ENCRYPTED-BACKUP v1"
    const val FILE_EXTENSION = "lephonoenc"

    /** OWASP-recommended floor for PBKDF2-HMAC-SHA256. */
    const val ITERATIONS = 600_000
    private const val MIN_ACCEPTED_ITERATIONS = 100_000
    private const val MAX_ACCEPTED_ITERATIONS = 5_000_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128

    sealed interface DecryptResult {
        data class Ok(val plaintext: String) : DecryptResult

        /** Wrong password, or the file was altered/damaged. */
        data object WrongPasswordOrCorrupt : DecryptResult

        /** Not an encrypted Lephono backup at all. */
        data object NotEncryptedBackup : DecryptResult

        /** Encrypted backup from a newer Lephono (unknown version/kdf). */
        data object UnsupportedVersion : DecryptResult
    }

    fun isEncrypted(text: String): Boolean =
        text.trimStart().startsWith("LEPHONO-ENCRYPTED-BACKUP")

    /** SHA-256 hex of [text] as UTF-8. Also the plain-backup checksum hash. */
    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * Encrypt [plaintext] under [password]. The caller owns the password
     * array and should wipe it after use; this function does not retain it.
     * Throws IllegalArgumentException on an empty password.
     */
    fun encrypt(plaintext: String, password: CharArray): String {
        require(password.isNotEmpty()) { "empty backup password" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val key = deriveKey(password, salt, ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        // The header marker is authenticated data: swapping headers fails.
        cipher.updateAAD(MARKER.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        val body = encoder.encodeToString(ciphertext)
            .chunked(76).joinToString("\n")
        return buildString {
            append(MARKER).append('\n')
            append("kdf=PBKDF2WithHmacSHA256 iterations=").append(ITERATIONS)
            append(" salt=").append(encoder.encodeToString(salt))
            append(" iv=").append(encoder.encodeToString(iv)).append('\n')
            append("cipher=AES/GCM/NoPadding keyBits=").append(KEY_BITS)
            append(" tagBits=").append(TAG_BITS).append('\n')
            append("sha256=").append(sha256Hex(plaintext)).append("\n\n")
            append(body).append('\n')
        }
    }

    fun decrypt(text: String, password: CharArray): DecryptResult {
        val trimmed = text.trim()
        if (!isEncrypted(trimmed)) return DecryptResult.NotEncryptedBackup
        val lines = trimmed.lines()
        if (lines.firstOrNull()?.trim() != MARKER) {
            return DecryptResult.UnsupportedVersion
        }
        val header = HashMap<String, String>()
        var bodyStart = -1
        for (i in 1 until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty()) {
                bodyStart = i + 1
                break
            }
            for (token in line.split(' ')) {
                val eq = token.indexOf('=')
                if (eq > 0) header[token.substring(0, eq)] =
                    token.substring(eq + 1)
            }
        }
        if (bodyStart < 0) return DecryptResult.WrongPasswordOrCorrupt
        if (header["kdf"] != "PBKDF2WithHmacSHA256" ||
            header["cipher"] != "AES/GCM/NoPadding"
        ) {
            return DecryptResult.UnsupportedVersion
        }
        val iterations = header["iterations"]?.toIntOrNull()
            ?: return DecryptResult.WrongPasswordOrCorrupt
        // Refuse absurd work factors from a hostile/corrupt header.
        if (iterations !in MIN_ACCEPTED_ITERATIONS..MAX_ACCEPTED_ITERATIONS) {
            return DecryptResult.UnsupportedVersion
        }
        return try {
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(header["salt"] ?: return corrupt())
            val iv = decoder.decode(header["iv"] ?: return corrupt())
            if (salt.size < 8 || iv.size != IV_BYTES) return corrupt()
            val ciphertext = decoder.decode(
                lines.subList(bodyStart, lines.size)
                    .joinToString("") { it.trim() }
            )
            val key = deriveKey(password, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)
            )
            cipher.updateAAD(MARKER.toByteArray(Charsets.UTF_8))
            val plain = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            val expectedHash = header["sha256"]
            if (expectedHash != null && expectedHash != sha256Hex(plain)) {
                return corrupt()
            }
            DecryptResult.Ok(plain)
        } catch (t: AEADBadTagException) {
            DecryptResult.WrongPasswordOrCorrupt
        } catch (t: Throwable) {
            DecryptResult.WrongPasswordOrCorrupt
        }
    }

    private fun corrupt(): DecryptResult =
        DecryptResult.WrongPasswordOrCorrupt

    private fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        iterations: Int
    ): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            val bytes = SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}

/**
 * Scheduled-backup rotation planning (1.9.28 item 38), pure so the
 * keep-N rule is unit-testable without SAF. Only files Lephono itself
 * named as scheduled backups are ever candidates for deletion; anything
 * else in the owner's folder is untouchable.
 */
object BackupRotation {

    /** Default number of scheduled backups kept in the picked folder. */
    const val DEFAULT_KEEP = 5
    const val MIN_KEEP = 1
    const val MAX_KEEP = 50

    data class Candidate(
        val name: String,
        /** Last-modified epoch ms; 0 when the provider does not say. */
        val modifiedAt: Long = 0L
    )

    private val SCHEDULED_NAME = Regex(
        """lephono-backup-\d{8}-\d{4}(\d{2})?\.(json|lephonoenc)"""
    )

    fun isScheduledBackupName(name: String): Boolean =
        SCHEDULED_NAME.matches(name)

    fun clampKeep(keep: Int): Int = keep.coerceIn(MIN_KEEP, MAX_KEEP)

    /**
     * Names to delete so at most [keep] scheduled backups remain, newest
     * kept. Order: modifiedAt descending, then name descending (the
     * timestamped name breaks ties and covers providers that report no
     * modification time). Non-scheduled names are ignored entirely.
     */
    fun planDeletion(candidates: List<Candidate>, keep: Int): List<String> {
        val scheduled = candidates
            .filter { isScheduledBackupName(it.name) }
            .sortedWith(
                compareByDescending<Candidate> { it.modifiedAt }
                    .thenByDescending { it.name }
            )
        return scheduled.drop(clampKeep(keep)).map { it.name }
    }
}
