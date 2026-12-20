package com.lephono.bisto.data

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Settings
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Surfaces the 1.8 app lock can gate. */
enum class AppLockGate { CONTACTS, MESSAGES, VAULT }

/**
 * Biometric + PIN app lock (1.8), framework BiometricPrompt only — no new
 * dependency. The PIN is stored as a salted SHA-256 hash in its own prefs
 * file and is never included in backups (Backup.kt does not read this file).
 *
 * INTEGRATION (parent, MainActivity / CodesScreen — not this slice):
 *  - Before showing the contacts tab, messages tab or codes vault, check
 *    [shouldLock] with the current Settings; if true show [AppLockGateScreen]
 *    instead and only render the surface after onUnlocked.
 *  - [Settings.hideContacts] also gates CONTACTS (see [shouldLock]).
 *  - Call [lockAll] when the app goes to background (onStop) so returning
 *    re-locks; unlock state is in-memory only and dies with the process.
 */
object AppLock {

    private const val PREFS = "lephono_app_lock"
    private const val KEY_SALT = "pin_salt"
    private const val KEY_HASH = "pin_hash"
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 12

    // In-memory unlock session, per gate.
    private val unlocked = mutableSetOf<AppLockGate>()

    fun isUnlocked(gate: AppLockGate): Boolean = gate in unlocked

    fun markUnlocked(gate: AppLockGate) {
        unlocked.add(gate)
    }

    fun lockAll() {
        unlocked.clear()
    }

    /** True when [gate] must be unlocked before its surface is shown. */
    fun shouldLock(settings: Settings, gate: AppLockGate): Boolean {
        if (isUnlocked(gate)) return false
        if (gate == AppLockGate.CONTACTS && settings.hideContacts) return true
        if (!settings.appLockEnabled) return false
        return when (gate) {
            AppLockGate.CONTACTS -> settings.appLockContacts
            AppLockGate.MESSAGES -> settings.appLockMessages
            AppLockGate.VAULT -> settings.appLockVault
        }
    }

    // ---- PIN ---------------------------------------------------------------

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasPin(context: Context): Boolean =
        !prefs(context).getString(KEY_HASH, null).isNullOrBlank()

    /** Set/replace the PIN. Digits only, [MIN_PIN_LENGTH]..[MAX_PIN_LENGTH]. */
    fun setPin(context: Context, pin: String): Boolean {
        if (pin.length !in MIN_PIN_LENGTH..MAX_PIN_LENGTH || !pin.all { it.isDigit() }) {
            return false
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hash(salt, pin)
        prefs(context).edit()
            .putString(KEY_SALT, Base64.getEncoder().encodeToString(salt))
            .putString(KEY_HASH, Base64.getEncoder().encodeToString(hash))
            .apply()
        return true
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        val sp = prefs(context)
        val saltB64 = sp.getString(KEY_SALT, null) ?: return false
        val hashB64 = sp.getString(KEY_HASH, null) ?: return false
        return try {
            val salt = Base64.getDecoder().decode(saltB64)
            val expected = Base64.getDecoder().decode(hashB64)
            MessageDigest.isEqual(expected, hash(salt, pin))
        } catch (t: Throwable) {
            false
        }
    }

    fun clearPin(context: Context) {
        prefs(context).edit().remove(KEY_SALT).remove(KEY_HASH).apply()
        lockAll()
    }

    private fun hash(salt: ByteArray, pin: String): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        // A few thousand rounds: cheap for one unlock, costly for guessing.
        var digest = md.digest(pin.toByteArray(Charsets.UTF_8))
        repeat(4096) { digest = MessageDigest.getInstance("SHA-256").digest(digest) }
        return digest
    }

    // ---- Biometrics (framework) ---------------------------------------------

    enum class BiometricStatus { AVAILABLE, NONE_ENROLLED, NO_HARDWARE, UNAVAILABLE }

    fun biometricStatus(context: Context): BiometricStatus {
        return try {
            val manager = context.getSystemService(BiometricManager::class.java)
                ?: return BiometricStatus.UNAVAILABLE
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            } else {
                @Suppress("DEPRECATION")
                manager.canAuthenticate()
            }
            when (result) {
                BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.AVAILABLE
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricStatus.NONE_ENROLLED
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricStatus.NO_HARDWARE
                else -> BiometricStatus.UNAVAILABLE
            }
        } catch (t: Throwable) {
            BiometricStatus.UNAVAILABLE
        }
    }

    /**
     * Show the system fingerprint/face prompt. The negative button is the
     * "use PIN" escape hatch: [onError] fires and the caller shows PIN entry.
     * Must be called with an Activity context.
     */
    fun authenticate(
        activity: Activity,
        title: String,
        subtitle: String,
        negativeText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val executor = activity.mainExecutor
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton(negativeText, executor) { _, _ -> onError(negativeText) }
                .build()
            prompt.authenticate(
                CancellationSignal(),
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult
                    ) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        onError(errString.toString())
                    }
                    // onAuthenticationFailed (one bad read) keeps the prompt
                    // open for another try; nothing to do.
                }
            )
        } catch (t: Throwable) {
            onError(t.message.orEmpty())
        }
    }
}

/**
 * Full-surface lock gate: fingerprint first (when available), PIN always as
 * the fallback. Fails OPEN with an explanation only when no credential
 * exists at all (lock switched on but no PIN and no biometrics) — otherwise
 * the owner could lock themselves out of their own contacts forever; the
 * Settings manager prevents enabling the lock in that state.
 */
@Composable
fun AppLockGateScreen(
    gate: AppLockGate,
    title: String,
    onUnlocked: () -> Unit,
    onCancel: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val hasPin = remember { AppLock.hasPin(context) }
    val biometricReady = remember {
        AppLock.biometricStatus(context) == AppLock.BiometricStatus.AVAILABLE
    }
    val promptTitle = stringResource(R.string.s18_lock_prompt_title)
    val promptSubtitle = stringResource(R.string.s18_lock_prompt_subtitle)
    val usePinText = stringResource(R.string.s18_lock_use_pin)
    val wrongPinText = stringResource(R.string.s18_lock_wrong_pin)

    fun succeed() {
        AppLock.markUnlocked(gate)
        onUnlocked()
    }

    fun tryBiometric() {
        if (activity == null || !biometricReady) return
        AppLock.authenticate(
            activity = activity,
            title = promptTitle,
            subtitle = promptSubtitle,
            negativeText = usePinText,
            onSuccess = { succeed() },
            onError = { /* PIN field below is the fallback; stay quiet. */ }
        )
    }

    LaunchedEffect(Unit) { tryBiometric() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.size(48.dp))
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.size(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.s18_lock_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(24.dp))

        if (!hasPin && !biometricReady) {
            Text(
                stringResource(R.string.s18_lock_no_credential),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.size(16.dp))
            Button(onClick = { succeed() }) {
                Text(stringResource(R.string.s18_lock_continue))
            }
        } else {
            if (hasPin) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v ->
                        pin = v.filter { it.isDigit() }.take(AppLock.MAX_PIN_LENGTH)
                        error = null
                    },
                    singleLine = true,
                    isError = error != null,
                    label = { Text(stringResource(R.string.s18_lock_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Spacer(Modifier.size(6.dp))
                    Text(
                        error ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.size(16.dp))
                Button(
                    onClick = {
                        if (AppLock.verifyPin(context, pin)) succeed() else error = wrongPinText
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.s18_lock_unlock))
                }
            }
            if (biometricReady) {
                Spacer(Modifier.size(8.dp))
                TextButton(onClick = { tryBiometric() }) {
                    Text(stringResource(R.string.s18_lock_use_biometric))
                }
            }
        }
        if (onCancel != null) {
            Spacer(Modifier.size(8.dp))
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.s18_cancel))
            }
        }
    }
}
