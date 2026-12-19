package com.lephono.bisto.platform

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony
import android.telecom.TelecomManager

object Role {

    fun isDialer(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                rm != null && rm.isRoleHeld(RoleManager.ROLE_DIALER)
            } else {
                val tm = context.getSystemService(TelecomManager::class.java)
                tm?.defaultDialerPackage == context.packageName
            }
        } catch (t: Throwable) {
            false
        }
    }

    fun isAvailable(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)
            } else {
                true
            }
        } catch (t: Throwable) {
            false
        }
    }

    /** Some OEM builds hide the role prompt; the default-apps screen always exists. */
    fun openDefaultApps(context: Context) {
        val tries = listOf(
            Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(android.provider.Settings.ACTION_SETTINGS)
        )
        for (intent in tries) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (t: Throwable) {
            }
        }
    }

    /**
     * The role prompt is an Intent the system has to resolve. When it cannot be resolved
     * the old default-dialer screen is used, and when that is missing too the caller
     * falls back to the default-apps screen.
     */
    fun requestIntent(context: Context): Intent? {
        val candidates = ArrayList<Intent>(2)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                rm?.createRequestRoleIntent(RoleManager.ROLE_DIALER)?.let { candidates.add(it) }
            }
            @Suppress("DEPRECATION")
            candidates.add(
                Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                    .putExtra(
                        TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,
                        context.packageName
                    )
            )
        } catch (t: Throwable) {
        }
        for (intent in candidates) {
            if (intent.resolveActivity(context.packageManager) != null) return intent
        }
        return candidates.firstOrNull()
    }

    fun isDefaultSms(context: Context): Boolean {
        return try {
            Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
        } catch (t: Throwable) {
            false
        }
    }

    fun smsRoleAvailable(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)
            } else {
                true
            }
        } catch (t: Throwable) {
            false
        }
    }

    fun smsRoleIntent(context: Context): Intent? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                rm?.createRequestRoleIntent(RoleManager.ROLE_SMS)
            } else {
                null
            }
        } catch (t: Throwable) {
            null
        }
    }

    data class Report(
        val available: Boolean,
        val held: Boolean,
        val handlesDial: Boolean,
        val hasInCallService: Boolean,
        val callPermission: Boolean,
        val phoneStatePermission: Boolean,
        val callLogPermission: Boolean,
        val answerPermission: Boolean
    ) {
        val ready: Boolean
            get() = available && handlesDial && hasInCallService &&
                callPermission && phoneStatePermission && callLogPermission
    }

    /**
     * The dialer role is refused when any requirement is missing, and Android does not say
     * which one. This reports them one by one so the failure is visible instead of silent.
     */
    fun diagnose(context: Context): Report {
        val pm = context.packageManager
        val dialIntent = Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:100"))
        val handlesDial = try {
            pm.queryIntentActivities(dialIntent, 0).any {
                it.activityInfo.packageName == context.packageName
            }
        } catch (t: Throwable) {
            false
        }
        val inCall = try {
            pm.queryIntentServices(Intent("android.telecom.InCallService"), 0)
                .any { it.serviceInfo.packageName == context.packageName }
        } catch (t: Throwable) {
            false
        }
        fun granted(perm: String) = androidx.core.content.ContextCompat.checkSelfPermission(
            context, perm
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return Report(
            available = isAvailable(context),
            held = isDialer(context),
            handlesDial = handlesDial,
            hasInCallService = inCall,
            callPermission = granted(android.Manifest.permission.CALL_PHONE),
            phoneStatePermission = granted(android.Manifest.permission.READ_PHONE_STATE),
            callLogPermission = granted(android.Manifest.permission.READ_CALL_LOG),
            answerPermission = granted(android.Manifest.permission.ANSWER_PHONE_CALLS)
        )
    }
}
