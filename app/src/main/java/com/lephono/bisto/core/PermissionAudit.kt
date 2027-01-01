package com.lephono.bisto.core

/**
 * 1.9.28 item 42: classification behind the Permission Audit screen.
 *
 * The audit lists EVERY permission declared in AndroidManifest.xml (read
 * live from PackageManager, never a hand-kept copy of the list, so a
 * future manifest change cannot silently drop out of the audit), why
 * Lephono declares it, and its real granted state.
 *
 * Granted state is not one question on Android, and the audit must not
 * lie about it:
 *  - dangerous (runtime) permissions: checkSelfPermission decides;
 *  - normal permissions: granted at install, never prompted;
 *  - RECEIVE_MMS / RECEIVE_WAP_PUSH: delivered to the default Messages
 *    app by role, so checkSelfPermission can read denied while MMS
 *    delivery genuinely works - reported as ROLE_GRANTED when the SMS
 *    role is held;
 *  - USE_FULL_SCREEN_INTENT: an app-op on Android 14+, read through
 *    NotificationManager.canUseFullScreenIntent, not checkSelfPermission;
 *  - POST_NOTIFICATIONS before Android 13 and BLUETOOTH_CONNECT before
 *    Android 12 do not exist as runtime permissions; the honest state is
 *    the notifications-enabled switch / not-applicable, not "denied";
 *  - FOREGROUND_SERVICE_PHONE_CALL is an Android 14+ type permission.
 *
 * Pure: the screen gathers the raw facts, this decides the label.
 */
object PermissionAudit {

    enum class Status {
        /** Runtime permission, currently granted. */
        GRANTED,

        /** Runtime permission, currently denied (feature using it is off). */
        DENIED,

        /** Normal permission: granted at install, no prompt exists. */
        AUTO_GRANTED,

        /** Works through a default-app role, not a runtime grant. */
        ROLE_GRANTED,

        /** Special access (app-op / system switch), currently allowed. */
        SPECIAL_GRANTED,

        /** Special access (app-op / system switch), currently not allowed. */
        SPECIAL_DENIED,

        /** Declared for newer Android; this device does not know it. */
        NOT_APPLICABLE
    }

    // PermissionInfo.PROTECTION_* base values, duplicated as plain ints so
    // this stays pure and unit-testable (same pattern as ScreeningPrefs).
    const val PROTECTION_NORMAL = 0
    const val PROTECTION_DANGEROUS = 1
    const val PROTECTION_SIGNATURE = 2
    const val PROTECTION_SIGNATURE_OR_SYSTEM = 3

    /** Permissions whose delivery follows the default Messages role. */
    val SMS_ROLE_PERMISSIONS = setOf(
        "android.permission.RECEIVE_MMS",
        "android.permission.RECEIVE_WAP_PUSH"
    )

    /** First Android version where each permission exists as declared. */
    private val MIN_SDK: Map<String, Int> = mapOf(
        "android.permission.BLUETOOTH_CONNECT" to 31,
        "android.permission.POST_NOTIFICATIONS" to 33,
        "android.permission.FOREGROUND_SERVICE_PHONE_CALL" to 34
    )

    /**
     * Every permission the 1.9.28 manifest declares and the audit can
     * explain. A declared permission missing here still appears in the
     * audit, with the generic explanation - never omitted.
     */
    val EXPLAINED: Set<String> = setOf(
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.READ_PHONE_STATE",
        "android.permission.READ_PHONE_NUMBERS",
        "android.permission.CALL_PHONE",
        "android.permission.ANSWER_PHONE_CALLS",
        "android.permission.READ_SMS",
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.RECEIVE_MMS",
        "android.permission.RECEIVE_WAP_PUSH",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.RECEIVE_BOOT_COMPLETED",
        "android.permission.VIBRATE",
        "android.permission.MODIFY_AUDIO_SETTINGS",
        "android.permission.RECORD_AUDIO",
        "android.permission.MANAGE_OWN_CALLS",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_PHONE_CALL",
        "android.permission.USE_FULL_SCREEN_INTENT",
        "android.permission.WAKE_LOCK",
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.USE_BIOMETRIC",
        "android.permission.CAMERA"
    )

    fun shortName(permission: String): String =
        permission.substringAfterLast('.')

    fun classify(
        permission: String,
        protectionBase: Int,
        checkGranted: Boolean,
        sdkInt: Int,
        smsRoleHeld: Boolean,
        fullScreenAllowed: Boolean,
        notificationsEnabled: Boolean
    ): Status {
        // Android 14+ full-screen intent is an app-op, not a grant.
        if (permission == "android.permission.USE_FULL_SCREEN_INTENT") {
            // Before Android 14 it is a normal install-time permission.
            return if (sdkInt >= 34) {
                if (fullScreenAllowed) Status.SPECIAL_GRANTED
                else Status.SPECIAL_DENIED
            } else {
                Status.AUTO_GRANTED
            }
        }
        // Before Android 13 there is no notification runtime permission;
        // the system notifications switch is the real state.
        if (permission == "android.permission.POST_NOTIFICATIONS" && sdkInt < 33) {
            return if (notificationsEnabled) Status.SPECIAL_GRANTED
            else Status.SPECIAL_DENIED
        }
        // Declared for a newer Android than this device runs.
        val minSdk = MIN_SDK[permission]
        if (minSdk != null && sdkInt < minSdk) return Status.NOT_APPLICABLE

        // MMS/WAP-push delivery follows the default Messages role.
        if (permission in SMS_ROLE_PERMISSIONS) {
            return when {
                checkGranted -> Status.GRANTED
                smsRoleHeld -> Status.ROLE_GRANTED
                else -> Status.DENIED
            }
        }

        return when (protectionBase) {
            PROTECTION_NORMAL ->
                if (checkGranted) Status.AUTO_GRANTED else Status.NOT_APPLICABLE
            PROTECTION_DANGEROUS ->
                if (checkGranted) Status.GRANTED else Status.DENIED
            PROTECTION_SIGNATURE, PROTECTION_SIGNATURE_OR_SYSTEM ->
                if (checkGranted) Status.GRANTED else Status.DENIED
            else -> if (checkGranted) Status.GRANTED else Status.DENIED
        }
    }

    /** True when the feature behind this status can actually work. */
    fun isUsable(status: Status): Boolean = when (status) {
        Status.GRANTED, Status.AUTO_GRANTED, Status.ROLE_GRANTED,
        Status.SPECIAL_GRANTED -> true
        Status.DENIED, Status.SPECIAL_DENIED, Status.NOT_APPLICABLE -> false
    }
}
