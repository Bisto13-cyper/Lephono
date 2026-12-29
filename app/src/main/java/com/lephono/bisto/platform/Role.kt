package com.lephono.bisto.platform

import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telecom.TelecomManager

/**
 * Default-app roles: dialer, SMS and call screening.
 *
 * Audit notes for the dialer role (minSdk 29, so RoleManager always exists):
 *  - Qualification is the ACTION_DIAL handler plus an InCallService declaring
 *    IN_CALL_SERVICE_UI; both are in the manifest.
 *  - MANAGE_OWN_CALLS is deliberately NOT declared: it is only for self-managed
 *    (VoIP) ConnectionServices, which Lephono is not.
 *  - READ_PHONE_NUMBERS is declared (line numbers / dual-SIM labels).
 *  - FOREGROUND_SERVICE + FOREGROUND_SERVICE_PHONE_CALL + USE_FULL_SCREEN_INTENT +
 *    WAKE_LOCK back the in-call notification / full-screen incoming call and the
 *    proximity wake lock. Holding the dialer role is what qualifies the phoneCall
 *    foreground-service type and the full-screen intent on Android 14+.
 *  - A CallScreeningService is declared; Telecom binds it for the default dialer
 *    even without ROLE_CALL_SCREENING, and the role below covers the case where
 *    another app is the dialer but Lephono should still screen.
 *  - No visual-voicemail service: that needs carrier provisioning Lephono does not
 *    have, and it is not a dialer-role requirement. Voicemail stays a dialled number.
 */
object Role {

    private fun roleManager(context: Context): RoleManager? =
        try {
            context.getSystemService(RoleManager::class.java)
        } catch (t: Throwable) {
            null
        }

    private fun isHeld(context: Context, role: String): Boolean =
        try {
            roleManager(context)?.isRoleHeld(role) == true
        } catch (t: Throwable) {
            false
        }

    private fun isRoleAvailable(context: Context, role: String): Boolean =
        try {
            roleManager(context)?.isRoleAvailable(role) == true
        } catch (t: Throwable) {
            false
        }

    private fun roleRequestIntent(context: Context, role: String): Intent? =
        try {
            roleManager(context)?.createRequestRoleIntent(role)
        } catch (t: Throwable) {
            null
        }

    fun isDialer(context: Context): Boolean {
        if (isHeld(context, RoleManager.ROLE_DIALER)) return true
        // Belt and braces: some OEM builds report the role late but Telecom knows.
        return try {
            val tm = context.getSystemService(TelecomManager::class.java)
            tm?.defaultDialerPackage == context.packageName
        } catch (t: Throwable) {
            false
        }
    }

    fun isAvailable(context: Context): Boolean =
        isRoleAvailable(context, RoleManager.ROLE_DIALER)

    // ---- Call screening role --------------------------------------------------

    /**
     * True when Lephono will actually be asked to screen calls: either it holds
     * ROLE_CALL_SCREENING, or it is the default dialer (Telecom binds the dialer's
     * CallScreeningService too).
     */
    fun isCallScreeningActive(context: Context): Boolean =
        isCallScreeningHeld(context) || isDialer(context)

    fun isCallScreeningHeld(context: Context): Boolean =
        isHeld(context, RoleManager.ROLE_CALL_SCREENING)

    fun isCallScreeningAvailable(context: Context): Boolean =
        isRoleAvailable(context, RoleManager.ROLE_CALL_SCREENING)

    /** Intent to launch (for result) to request ROLE_CALL_SCREENING, or null. */
    fun callScreeningRequestIntent(context: Context): Intent? =
        roleRequestIntent(context, RoleManager.ROLE_CALL_SCREENING)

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
            roleRequestIntent(context, RoleManager.ROLE_DIALER)?.let { candidates.add(it) }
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

    /**
     * Default Messages state from Android's actual sources (1.9.26
     * item 1.4): RoleManager ROLE_SMS held state OR the legacy
     * Telephony.Sms default package — see core/SmsRoleState for the
     * root cause (only the legacy value was consulted, so a granted
     * role could keep reading as "not default" and re-offer the
     * request). Read live on every call; callers refresh on resume
     * and on return from the role screen.
     */
    fun smsRoleDecision(context: Context): com.lephono.bisto.core.SmsRoleState.Decision {
        val roleHeld: Boolean? = try {
            roleManager(context)?.isRoleHeld(RoleManager.ROLE_SMS)
        } catch (t: Throwable) {
            null
        }
        val defaultPackage = try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (t: Throwable) {
            null
        }
        return com.lephono.bisto.core.SmsRoleState.decide(
            roleHeld = roleHeld,
            defaultSmsPackage = defaultPackage,
            ownPackage = context.packageName,
            roleAvailable = smsRoleAvailable(context)
        )
    }

    fun isDefaultSms(context: Context): Boolean =
        smsRoleDecision(context).held

    fun smsRoleAvailable(context: Context): Boolean =
        isRoleAvailable(context, RoleManager.ROLE_SMS)

    fun smsRoleIntent(context: Context): Intent? =
        roleRequestIntent(context, RoleManager.ROLE_SMS)

    data class Report(
        val available: Boolean,
        val held: Boolean,
        val handlesDial: Boolean,
        val hasInCallService: Boolean,
        val callPermission: Boolean,
        val phoneStatePermission: Boolean,
        val callLogPermission: Boolean,
        val answerPermission: Boolean,
        // Extended diagnostics; defaults keep older construction sites compiling.
        val handlesViewTel: Boolean = false,
        val hasCallScreeningService: Boolean = false,
        val callScreeningAvailable: Boolean = false,
        val callScreeningHeld: Boolean = false,
        /** Screening will run (screening role held, or default dialer). */
        val callScreeningActive: Boolean = false,
        val phoneNumbersPermission: Boolean = false,
        val contactsPermission: Boolean = false,
        val notificationPermission: Boolean = false,
        /** Android 14+ full-screen-intent grant; true below API 34. */
        val fullScreenIntentAllowed: Boolean = false,
        val bluetoothConnectPermission: Boolean = false,
        val foregroundServiceDeclared: Boolean = false,
        val fullScreenIntentDeclared: Boolean = false,
        val manageOwnCallsDeclared: Boolean = false,
        /** Package Telecom currently thinks is the default dialer, if readable. */
        val defaultDialerPackage: String? = null,
        val systemDialerPackage: String? = null
    ) {
        val ready: Boolean
            get() = available && handlesDial && hasInCallService &&
                callPermission && phoneStatePermission && callLogPermission

        /** Everything true blocking needs: a screening service Telecom will bind. */
        val screeningReady: Boolean
            get() = hasCallScreeningService && callScreeningActive
    }

    /**
     * The dialer role is refused when any requirement is missing, and Android does not say
     * which one. This reports them one by one so the failure is visible instead of silent.
     */
    fun diagnose(context: Context): Report {
        val pm = context.packageManager

        fun handles(intent: Intent): Boolean = try {
            pm.queryIntentActivities(intent, 0).any {
                it.activityInfo.packageName == context.packageName
            }
        } catch (t: Throwable) {
            false
        }

        fun hasService(action: String): Boolean = try {
            pm.queryIntentServices(Intent(action), 0)
                .any { it.serviceInfo.packageName == context.packageName }
        } catch (t: Throwable) {
            false
        }

        fun granted(perm: String) = androidx.core.content.ContextCompat.checkSelfPermission(
            context, perm
        ) == PackageManager.PERMISSION_GRANTED

        val declaredPermissions: Set<String> = try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions?.toSet().orEmpty()
        } catch (t: Throwable) {
            emptySet()
        }

        val fullScreenAllowed = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.canUseFullScreenIntent() == true
            } else {
                true
            }
        } catch (t: Throwable) {
            false
        }

        val tm = try {
            context.getSystemService(TelecomManager::class.java)
        } catch (t: Throwable) {
            null
        }

        return Report(
            available = isAvailable(context),
            held = isDialer(context),
            handlesDial = handles(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:100"))),
            hasInCallService = hasService("android.telecom.InCallService"),
            callPermission = granted(android.Manifest.permission.CALL_PHONE),
            phoneStatePermission = granted(android.Manifest.permission.READ_PHONE_STATE),
            callLogPermission = granted(android.Manifest.permission.READ_CALL_LOG),
            answerPermission = granted(android.Manifest.permission.ANSWER_PHONE_CALLS),
            handlesViewTel = handles(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("tel:100"))),
            hasCallScreeningService = hasService("android.telecom.CallScreeningService"),
            callScreeningAvailable = isCallScreeningAvailable(context),
            callScreeningHeld = isCallScreeningHeld(context),
            callScreeningActive = isCallScreeningActive(context),
            phoneNumbersPermission = granted(android.Manifest.permission.READ_PHONE_NUMBERS),
            contactsPermission = granted(android.Manifest.permission.READ_CONTACTS),
            notificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                granted(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                true
            },
            fullScreenIntentAllowed = fullScreenAllowed,
            bluetoothConnectPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                granted(android.Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                true
            },
            foregroundServiceDeclared =
                declaredPermissions.contains(android.Manifest.permission.FOREGROUND_SERVICE),
            fullScreenIntentDeclared =
                declaredPermissions.contains(android.Manifest.permission.USE_FULL_SCREEN_INTENT),
            manageOwnCallsDeclared =
                declaredPermissions.contains(android.Manifest.permission.MANAGE_OWN_CALLS),
            defaultDialerPackage = try {
                tm?.defaultDialerPackage
            } catch (t: Throwable) {
                null
            },
            systemDialerPackage = try {
                tm?.systemDialerPackage
            } catch (t: Throwable) {
                null
            }
        )
    }
}
