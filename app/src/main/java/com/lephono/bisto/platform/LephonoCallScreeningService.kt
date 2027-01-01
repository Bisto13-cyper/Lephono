package com.lephono.bisto.platform

import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.PhoneNumberUtils
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.BlocklistRepo
import com.lephono.bisto.data.Db

/**
 * True call blocking. Telecom binds this service when Lephono holds
 * ROLE_CALL_SCREENING, and also when it is the default dialer. This is what makes the
 * in-app blocklist stop a call from ringing instead of only hiding it afterwards.
 *
 * Contract with Telecom: [respondToCall] must be called for every screened call, and
 * quickly. So the whole body is guarded, every lookup is best-effort, and any failure
 * at all answers ALLOW — a screening bug must never swallow a real call. Private /
 * withheld callers arrive with a null handle and are handled as a normal case.
 */
class LephonoCallScreeningService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        var response: CallResponse
        try {
            response = screen(details)
        } catch (t: Throwable) {
            response = allowResponse()
        }
        try {
            respondToCall(details, response)
        } catch (t: Throwable) {
            // Telecom has already given up on us; nothing else can be done.
        }
    }

    private fun screen(details: Call.Details): CallResponse {
        // Outgoing calls are also offered for screening on some Android versions.
        // Never block the owner's own dialling here (the UI already refuses blocked
        // numbers, and emergency dialling must be untouchable).
        if (details.callDirection == Call.Details.DIRECTION_OUTGOING) {
            return allowResponse()
        }

        // 1.9.28 item 1: the Call screening feature toggle is the master
        // gate above the screening rules. While it is off every call is
        // allowed and nothing is logged, whatever ScreeningPrefs says
        // (blocklist included); the rules themselves are left untouched
        // so turning it back on restores them exactly. A prefs read
        // failure fails open to the rules, never to blocking.
        val featureOn = try {
            com.lephono.bisto.data.Prefs(this).load()
                .featureEnabled(com.lephono.bisto.core.Settings.FEATURE_SCREENING)
        } catch (t: Throwable) {
            true
        }
        val config = ScreeningPrefs.load(this)
        if (!com.lephono.bisto.core.FeatureTogglesAudit.screeningActive(
                featureOn, config.enabled
            )
        ) {
            return allowResponse()
        }

        val handle: Uri? = try {
            details.handle
        } catch (t: Throwable) {
            null
        }
        val rawNumber = handle?.schemeSpecificPart?.trim().orEmpty()
        val presentation = try {
            details.handlePresentation
        } catch (t: Throwable) {
            ScreeningPrefs.PRESENTATION_UNKNOWN
        }

        // Emergency callbacks and voicemail must always get through.
        if (rawNumber.isNotEmpty() && isEmergencyOrVoicemail(rawNumber)) {
            log(rawNumber, ScreeningAction.ALLOW, "emergency-or-voicemail")
            return allowResponse()
        }

        val blocked = loadBlocklist()
        val isContact = rawNumber.isNotEmpty() && config.allowContacts && isInContacts(rawNumber)
        val recent = recentCallers(config)

        val decision = ScreeningPrefs.decide(
            config = config,
            rawNumber = rawNumber.ifEmpty { null },
            presentation = presentation,
            blocked = blocked,
            isContact = isContact,
            recentCallers = recent
        )
        log(rawNumber, decision.action, decision.reason)
        return responseFor(decision.action)
    }

    private fun responseFor(action: ScreeningAction): CallResponse = when (action) {
        ScreeningAction.ALLOW -> allowResponse()
        ScreeningAction.SILENCE -> CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSilenceCall(true)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
        ScreeningAction.REJECT -> CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSilenceCall(false)
            // Keep the call-log entry and a notification: the owner should be able
            // to see that a blocked number tried, just not hear it ring.
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
    }

    private fun allowResponse(): CallResponse = CallResponse.Builder()
        .setDisallowCall(false)
        .setRejectCall(false)
        .setSilenceCall(false)
        .setSkipCallLog(false)
        .setSkipNotification(false)
        .build()

    private fun loadBlocklist(): Set<String> {
        var db: Db? = null
        return try {
            db = Db(applicationContext)
            BlocklistRepo(db).all()
        } catch (t: Throwable) {
            emptySet()
        } finally {
            try {
                db?.close()
            } catch (t: Throwable) {
            }
        }
    }

    private fun isInContacts(number: String): Boolean {
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number)
            )
            contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup._ID),
                null, null, null
            )?.use { cursor -> cursor.moveToFirst() } ?: false
        } catch (t: Throwable) {
            // No READ_CONTACTS, provider hiccup, ... -> treat as not a contact.
            false
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun isEmergencyOrVoicemail(number: String): Boolean {
        return try {
            @Suppress("DEPRECATION")
            if (PhoneNumberUtils.isEmergencyNumber(number)) return true
            val tm = getSystemService(android.telecom.TelecomManager::class.java)
            val accounts = try {
                tm?.callCapablePhoneAccounts.orEmpty()
            } catch (t: Throwable) {
                emptyList()
            }
            accounts.any { handle ->
                try {
                    tm?.isVoiceMailNumber(handle, number) == true
                } catch (t: Throwable) {
                    false
                }
            }
        } catch (t: Throwable) {
            false
        }
    }

    private fun recentCallers(config: ScreeningConfig): Set<String> {
        if (config.repeatAllowMinutes <= 0) return emptySet()
        val since = System.currentTimeMillis() - config.repeatAllowMinutes * 60_000L
        return try {
            ScreeningPrefs.log(this)
                .filter { it.timeMillis >= since && it.normalized.isNotEmpty() }
                .map { it.normalized }
                .toSet()
        } catch (t: Throwable) {
            emptySet()
        }
    }

    private fun log(rawNumber: String, action: ScreeningAction, reason: String) {
        ScreeningPrefs.appendLog(
            this,
            ScreeningLogEntry(
                timeMillis = System.currentTimeMillis(),
                number = rawNumber,
                normalized = if (rawNumber.isEmpty()) "" else Phones.normalize(rawNumber),
                action = action,
                reason = reason
            )
        )
    }
}
