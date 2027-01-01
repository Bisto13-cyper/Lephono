package com.lephono.bisto.platform

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.VideoProfile
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.lephono.bisto.data.CallExtras
import com.lephono.bisto.data.PostCall
import kotlinx.coroutines.flow.asStateFlow

/**
 * Immutable view of one live call, for the in-call UI and the call notification.
 * [id] is Telecom's call id (falling back to an identity string) and is how UI
 * actions address a specific call among several: see the `*ById` helpers on
 * [LephonoInCallService].
 */
data class CallSnapshot(
    val id: String,
    /** Scheme-specific part of the handle; empty for private / conference calls. */
    val number: String,
    val displayName: String,
    /** android.telecom.Call.STATE_* */
    val state: Int,
    /** Call.Details.DIRECTION_* */
    val direction: Int,
    val isConference: Boolean,
    val childCount: Int,
    val conferenceableCount: Int,
    val canHold: Boolean,
    val canMerge: Boolean,
    val canSwap: Boolean,
    val canAddParticipant: Boolean,
    val connectTimeMillis: Long,
    val creationTimeMillis: Long,
    /** "SIM 1 · Vodafone" style label for the account this call is on, or "". */
    val lineLabel: String,
    val accountHandle: PhoneAccountHandle?,
    /** ARGB badge colour for the SIM slot this call is on (Lines.colourForSlot). */
    val lineColourArgb: Int = 0xFF9AA2AE.toInt(),
    /** Subscription id of the SIM this call is on, or -1 when unknown. */
    val simSubId: Int = -1,
    /** Contact lookup key for [number] (per-contact call background), or "". */
    val contactLookupKey: String = "",
    /** Contact photo URI for [number], or "" (avatar falls back to initials). */
    val contactPhotoUri: String = "",
    /** Contact's display name for [number], or "" when not a saved contact. */
    val contactName: String = "",
    /** "Mobile" / "Home" / custom label for this number, or "". */
    val numberTypeLabel: String = ""
) {
    val isRinging: Boolean get() = state == Call.STATE_RINGING
    val isActive: Boolean get() = state == Call.STATE_ACTIVE
    val isHolding: Boolean get() = state == Call.STATE_HOLDING
    val isDialingOrConnecting: Boolean
        get() = state == Call.STATE_DIALING || state == Call.STATE_CONNECTING ||
            state == Call.STATE_SELECT_PHONE_ACCOUNT
    val isDisconnected: Boolean
        get() = state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING

    /** What to show as the headline: name, else number, else a private label. */
    val headline: String
        get() = when {
            displayName.isNotBlank() -> displayName
            number.isNotBlank() -> number
            isConference -> "Conference"
            else -> "Private number"
        }
}

/**
 * Bound by Telecom only while Lephono holds the dialer role.
 *
 * Tracks *all* calls (call waiting, held calls, conferences), not just the most
 * recent one: [calls] / [snapshots] are StateFlows the in-call screen collects, and
 * every action the UI or the notification can take is a guarded companion helper
 * returning whether Telecom accepted it. [current] is kept for older call sites and
 * always points at the primary call (ringing first, then dialling, active, held).
 */
// Call.state / CallAudioState routes are deprecated on API 34+ in favour of
// CallEndpoint, but they are the only model that covers minSdk 29..33.
@Suppress("DEPRECATION")
class LephonoInCallService : InCallService() {

    private val callbacks = HashMap<Call, Call.Callback>()
    // Account -> "SIM 1 · carrier" is stable for a call's lifetime; resolving it
    // walks subscriptions, so do it once per account, not per snapshot refresh.
    private val lineLabelCache = HashMap<String, String>()
    private val lineInfoCache = HashMap<String, LineInfo>()
    private val contactInfoCache = HashMap<String, ContactInfo>()

    private data class LineInfo(val label: String, val colourArgb: Int, val subId: Int)
    private data class ContactInfo(
        val lookupKey: String,
        val photoUri: String,
        val name: String,
        val typeLabel: String
    )
    private var foregroundStarted = false

    /**
     * Per-call facts the post-call bar needs, accumulated while the call is
     * live because Telecom may drop the details the moment it is removed:
     * start/connect times, direction, SIM, whether it ever rang / was active,
     * whether it was a conference child, and the final disconnect cause.
     */
    private class TrackedCall(val firstSeenAt: Long) {
        var number: String = ""
        var name: String = ""
        var simLabel: String = ""
        var subId: Int = -1
        var startedAt: Long = 0L
        var connectAt: Long = 0L
        var direction: Int = Call.Details.DIRECTION_UNKNOWN
        var isConference: Boolean = false
        var hasParentEver: Boolean = false
        var sawRinging: Boolean = false
        var sawActiveOrDialing: Boolean = false
        var disconnectCode: Int = DisconnectCause.UNKNOWN
        var postCallHandled: Boolean = false
    }

    private val tracked = HashMap<Call, TrackedCall>()

    override fun onCreate() {
        super.onCreate()
        instance = this
        refresh()
    }

    override fun onDestroy() {
        for ((call, callback) in callbacks) {
            try {
                call.unregisterCallback(callback)
            } catch (t: Throwable) {
            }
        }
        callbacks.clear()
        // 1.9.28 items 9/47/11: no alert or guard timer outlives the service.
        try {
            IncomingAlertPlayer.stop(applicationContext)
        } catch (t: Throwable) {
        }
        try {
            CallDurationGuardWatcher.stopAll()
        } catch (t: Throwable) {
        }
        CallNotification.cancel(applicationContext)
        if (instance === this) {
            instance = null
            _calls.value = emptyList()
            _snapshots.value = emptyList()
            _audioState.value = null
            _canAddCall.value = false
            current = null
        }
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        register(call)
        refresh()
        launchInCallUi()
    }

    override fun onCallRemoved(call: Call) {
        callbacks.remove(call)?.let { callback ->
            try {
                call.unregisterCallback(callback)
            } catch (t: Throwable) {
            }
        }
        // Final details (above all the disconnect cause) may only be readable
        // now; capture them before refresh() decides on the post-call bar.
        trackCall(call, snapshotOf(call))
        refresh()
        if (_snapshots.value.isNotEmpty()) {
            tracked[call]?.postCallHandled = true
        }
        maybeShowPostCall()
        tracked.remove(call)
        localDisconnectIds.remove(idOf(call))
        super.onCallRemoved(call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        _audioState.value = audioState
        refreshNotification()
    }

    override fun onCanAddCallChanged(canAddCall: Boolean) {
        super.onCanAddCallChanged(canAddCall)
        _canAddCall.value = canAddCall
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        super.onBringToForeground(showDialpad)
        // Telecom explicitly wants the UI in front: always the full screen,
        // whatever the incoming style says.
        launchInCallUi(forceFullScreen = true)
    }

    override fun onSilenceRinger() {
        super.onSilenceRinger()
        // 1.9.28 items 9/47: the silence gesture also stops the custom
        // group/SIM ringtone and pattern for this call.
        try {
            IncomingAlertPlayer.silence(applicationContext, _snapshots.value)
        } catch (t: Throwable) {
        }
        refreshNotification()
    }

    private fun register(call: Call) {
        if (callbacks.containsKey(call)) return
        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) = refresh()
            override fun onDetailsChanged(call: Call, details: Call.Details) = refresh()
            override fun onConferenceableCallsChanged(call: Call, calls: List<Call>) = refresh()
            override fun onChildrenChanged(call: Call, children: List<Call>) = refresh()
            override fun onParentChanged(call: Call, parent: Call?) = refresh()
            override fun onCallDestroyed(call: Call) = refresh()
            override fun onPostDialWait(call: Call, remainingPostDialSequence: String) = refresh()
        }
        callbacks[call] = callback
        try {
            call.registerCallback(callback)
        } catch (t: Throwable) {
        }
        // Conference children are calls too; track them so the UI can list members.
        try {
            call.children?.forEach { register(it) }
        } catch (t: Throwable) {
        }
    }

    /** Re-read Telecom's call list into the flows. Safe from any callback. */
    fun refresh() {
        val live = try {
            calls.orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }
        // Drop disconnected calls Telecom has not removed yet, but keep a ringing /
        // active / held call even if its state is briefly odd.
        val visible = live.filter { it.state != Call.STATE_DISCONNECTED }
        for (call in visible) register(call)
        _calls.value = visible
        _snapshots.value = visible.map { snapshotOf(it) }
        for ((call, snapshot) in visible.zip(_snapshots.value)) {
            trackCall(call, snapshot)
        }
        // A disconnected call Telecom has not removed yet still carries its
        // disconnect cause; record it so the post-call bar can be built even
        // if onCallRemoved arrives after the UI has already finished.
        for (call in live) {
            if (call.state == Call.STATE_DISCONNECTED) {
                trackCall(call, snapshotOf(call))
                if (visible.isNotEmpty()) {
                    tracked[call]?.postCallHandled = true
                }
            }
        }
        current = primaryOf(visible)
        try {
            _audioState.value = callAudioState
        } catch (t: Throwable) {
        }
        try {
            _canAddCall.value = canAddCall()
        } catch (t: Throwable) {
        }
        if (visible.isEmpty()) {
            // A mic recording must never outlive the call it belongs to, even if
            // the in-call activity was already destroyed.
            CallMicRecorder.stop()?.let { file ->
                lastRecordingPath = file.absolutePath
                lastRecordingNumber = CallMicRecorder.lastNumber
            }
            maybeShowPostCall()
        }
        refreshNotification()
        // 1.9.28 items 9/47/11: group/SIM ringtone + vibration pattern
        // for the ringing call, and the duration-guard timer for the
        // connected one. Both reconcile from the same snapshots and
        // stop themselves when their call goes away.
        try {
            IncomingAlertPlayer.sync(applicationContext, _snapshots.value)
        } catch (t: Throwable) {
        }
        try {
            CallDurationGuardWatcher.sync(applicationContext, _snapshots.value)
        } catch (t: Throwable) {
        }
        maybeRunPendingRedial()
    }


    /** Fold one observation of [call] into its [TrackedCall] record. */
    private fun trackCall(call: Call, snapshot: CallSnapshot) {
        val record = tracked.getOrPut(call) { TrackedCall(System.currentTimeMillis()) }
        if (snapshot.number.isNotBlank()) record.number = snapshot.number
        val name = snapshot.contactName.ifBlank { snapshot.displayName }
        if (name.isNotBlank()) record.name = name
        if (snapshot.lineLabel.isNotBlank()) record.simLabel = snapshot.lineLabel
        if (snapshot.simSubId >= 0) record.subId = snapshot.simSubId
        if (record.startedAt <= 0L) {
            record.startedAt = when {
                snapshot.creationTimeMillis > 0L -> snapshot.creationTimeMillis
                snapshot.connectTimeMillis > 0L -> snapshot.connectTimeMillis
                else -> record.firstSeenAt
            }
        }
        if (snapshot.connectTimeMillis > 0L) {
            record.connectAt = snapshot.connectTimeMillis
        }
        if (snapshot.direction != Call.Details.DIRECTION_UNKNOWN) {
            record.direction = snapshot.direction
        }
        if (snapshot.isConference) record.isConference = true
        try {
            if (call.parent != null) record.hasParentEver = true
        } catch (t: Throwable) {
        }
        when (snapshot.state) {
            Call.STATE_RINGING -> record.sawRinging = true
            Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING,
            Call.STATE_HOLDING -> record.sawActiveOrDialing = true
        }
        if (snapshot.state == Call.STATE_ACTIVE && record.connectAt <= 0L) {
            record.connectAt = System.currentTimeMillis()
        }
        try {
            call.details?.disconnectCause?.code?.let { code ->
                if (code != DisconnectCause.UNKNOWN ||
                    record.disconnectCode == DisconnectCause.UNKNOWN
                ) {
                    record.disconnectCode = code
                }
            }
        } catch (t: Throwable) {
        }
    }

    /**
     * When the last call has gone, hand its summary to [PostCall] (which owns
     * the skip-short / skip-blocked / bar-enabled settings and the
     * notification). Skipped here, where only the service can know: a
     * conference child leaving, a change-SIM redial about to place the next
     * call, a ringing call the owner rejected themselves, and calls with no
     * number to act on (conference parent, private number). A missed incoming
     * call does show, subject to PostCall's own settings.
     */
    private fun maybeShowPostCall() {
        if (_snapshots.value.isNotEmpty()) return
        if (hasPendingRedial()) return
        val ended = tracked.entries
            .filter { !it.value.postCallHandled }
            .maxByOrNull { it.value.startedAt }
            ?: return
        val record = ended.value
        record.postCallHandled = true
        if (record.hasParentEver) return
        if (record.number.isBlank()) return
        val localHangup = consumeLocalDisconnect(ended.key)
        val wasIncoming = record.direction == Call.Details.DIRECTION_INCOMING ||
            (record.direction == Call.Details.DIRECTION_UNKNOWN && record.sawRinging)
        // Rejected by the owner while ringing: not a missed call, no bar.
        if (localHangup && wasIncoming && record.sawRinging &&
            !record.sawActiveOrDialing
        ) {
            return
        }
        val endedAt = System.currentTimeMillis()
        val durationSec = if (record.connectAt > 0L) {
            ((endedAt - record.connectAt) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        // Dropped = it was up (or dialling) and died of an explicit error
        // cause, not the owner hanging up (LOCAL, tracked in disconnect()),
        // not the other side ending it normally (REMOTE/BUSY/REJECTED…),
        // and not UNKNOWN (OEMs report that for ordinary remote hangups;
        // treating it as a drop would auto-redial after normal calls).
        val dropped = PostCall.isDropped(
            record.sawActiveOrDialing, localHangup, record.disconnectCode
        )
        val recordingPath = recordingPathFor(record.number)
        if (!recordingPath.isNullOrBlank()) {
            // Backfill callmarks taken while the file was still being written.
            try {
                CallExtras.setRecordingForCall(
                    applicationContext, record.number, record.startedAt, recordingPath
                )
            } catch (t: Throwable) {
            }
        }
        // Skip-blocked setting: a blocked number gets no bar, no
        // notification and does not become the redial-last call.
        if (PostCall.skipBlocked(applicationContext)) {
            val blocked = try {
                com.lephono.bisto.data.BlocklistRepo(
                    com.lephono.bisto.data.Db(applicationContext)
                ).all()
            } catch (t: Throwable) {
                emptySet()
            }
            if (com.lephono.bisto.core.Phones.normalize(record.number) in blocked) {
                return
            }
        }
        try {
            PostCall.show(
                applicationContext,
                PostCall.Info(
                    number = record.number,
                    name = record.name,
                    simLabel = record.simLabel,
                    subId = record.subId,
                    startedAt = record.startedAt,
                    endedAt = endedAt,
                    durationSec = durationSec,
                    dropped = dropped,
                    recordingPath = recordingPath.orEmpty(),
                    wasIncoming = wasIncoming,
                    disconnectCode = record.disconnectCode
                )
            )
        } catch (t: Throwable) {
        }
    }

    /** Recording already handed to a post-call summary; never reuse it
     *  for a later call to the same number. */
    private var handedRecordingPath: String? = null

    /** Finished recording for [number], from the recorder stop or the UI. */
    private fun recordingPathFor(number: String): String? {
        fun fresh(path: String?, owner: String): String? =
            path?.takeIf {
                it.isNotBlank() && it != handedRecordingPath &&
                    (owner.isBlank() ||
                        com.lephono.bisto.core.Phones.normalize(owner) ==
                        com.lephono.bisto.core.Phones.normalize(number))
            }
        val found = fresh(stoppedRecordingPath, stoppedRecordingNumber)
            ?: fresh(lastRecordingPath, lastRecordingNumber)
        if (found != null) handedRecordingPath = found
        return found
    }

    private fun snapshotOf(call: Call): CallSnapshot {
        val details = try {
            call.details
        } catch (t: Throwable) {
            null
        }
        val number = try {
            details?.handle?.schemeSpecificPart.orEmpty()
        } catch (t: Throwable) {
            ""
        }
        val name = listOf(
            try {
                if (android.os.Build.VERSION.SDK_INT >= 30) details?.contactDisplayName else null
            } catch (t: Throwable) {
                null
            },
            try {
                details?.callerDisplayName
            } catch (t: Throwable) {
                null
            }
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
        val capabilities = details?.callCapabilities ?: 0
        val properties = details?.callProperties ?: 0
        val account = try {
            details?.accountHandle
        } catch (t: Throwable) {
            null
        }
        return CallSnapshot(
            id = idOf(call),
            number = number,
            displayName = name,
            state = try {
                call.state
            } catch (t: Throwable) {
                Call.STATE_DISCONNECTED
            },
            direction = details?.callDirection ?: Call.Details.DIRECTION_UNKNOWN,
            isConference = Call.Details.hasProperty(properties, Call.Details.PROPERTY_CONFERENCE) ||
                Call.Details.hasProperty(properties, Call.Details.PROPERTY_GENERIC_CONFERENCE),
            childCount = try {
                call.children?.size ?: 0
            } catch (t: Throwable) {
                0
            },
            conferenceableCount = try {
                call.conferenceableCalls?.size ?: 0
            } catch (t: Throwable) {
                0
            },
            canHold = Call.Details.can(capabilities, Call.Details.CAPABILITY_SUPPORT_HOLD) ||
                Call.Details.can(capabilities, Call.Details.CAPABILITY_HOLD),
            canMerge = Call.Details.can(capabilities, Call.Details.CAPABILITY_MERGE_CONFERENCE),
            canSwap = Call.Details.can(capabilities, Call.Details.CAPABILITY_SWAP_CONFERENCE),
            canAddParticipant = Call.Details.can(
                capabilities, Call.Details.CAPABILITY_ADD_PARTICIPANT
            ),
            connectTimeMillis = details?.connectTimeMillis ?: 0L,
            creationTimeMillis = details?.creationTimeMillis ?: 0L,
            lineLabel = lineInfoFor(account).label,
            accountHandle = account,
            lineColourArgb = lineInfoFor(account).colourArgb,
            simSubId = lineInfoFor(account).subId,
            contactLookupKey = contactInfoFor(number).lookupKey,
            contactPhotoUri = contactInfoFor(number).photoUri,
            contactName = contactInfoFor(number).name,
            numberTypeLabel = contactInfoFor(number).typeLabel
        )
    }

    private fun lineLabelFor(account: PhoneAccountHandle?): String =
        lineInfoFor(account).label

    /** Label + badge colour + subId for a call's account, resolved once per account. */
    private fun lineInfoFor(account: PhoneAccountHandle?): LineInfo {
        if (account == null) return LineInfo("", Lines.colourForSlot(-1), -1)
        val key = account.toString()
        lineInfoCache[key]?.let { return it }
        val info = try {
            val subId = Lines.subIdForHandle(applicationContext, account)
            val badge = if (subId >= 0) Lines.badge(applicationContext, subId) else null
            LineInfo(
                label = Lines.labelForHandle(applicationContext, account),
                colourArgb = badge?.colourArgb ?: Lines.colourForSlot(-1),
                subId = subId
            )
        } catch (t: Throwable) {
            LineInfo("", Lines.colourForSlot(-1), -1)
        }
        lineInfoCache[key] = info
        lineLabelCache[key] = info.label
        return info
    }

    /**
     * Who [number] belongs to (lookup key for the per-contact call background,
     * photo for the avatar, number type for the "Mobile" label), via PhoneLookup.
     * Resolved once per number and cached; empty when unknown / no permission.
     * PhoneLookup is index-backed, so the one-off query on the callback thread
     * is cheap; every failure path returns empty rather than breaking the call.
     */
    private fun contactInfoFor(number: String): ContactInfo {
        val empty = ContactInfo("", "", "", "")
        val digits = com.lephono.bisto.core.Phones.digits(number)
        if (digits.length < 3) return empty
        contactInfoCache[digits]?.let { return it }
        val info = try {
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                empty
            } else {
                val uri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)
                )
                val projection = arrayOf(
                    ContactsContract.PhoneLookup.LOOKUP_KEY,
                    ContactsContract.PhoneLookup.PHOTO_URI,
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.TYPE,
                    ContactsContract.PhoneLookup.LABEL
                )
                contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) {
                        empty
                    } else {
                        val type = cursor.getInt(3)
                        ContactInfo(
                            lookupKey = cursor.getString(0).orEmpty(),
                            photoUri = cursor.getString(1).orEmpty(),
                            name = cursor.getString(2).orEmpty(),
                            typeLabel = try {
                                ContactsContract.CommonDataKinds.Phone
                                    .getTypeLabel(resources, type, cursor.getString(4))
                                    .toString()
                            } catch (t: Throwable) {
                                ""
                            }
                        )
                    }
                } ?: empty
            }
        } catch (t: Throwable) {
            empty
        }
        contactInfoCache[digits] = info
        return info
    }

    private fun launchInCallUi(forceFullScreen: Boolean = false) {
        try {
            // Incoming style (unlocked only; lock screen is always FULL):
            // TOP leaves the heads-up notification as the UI, SQUARE opens the
            // centered card, FULL is the in-call activity as before.
            if (!forceFullScreen && _snapshots.value.any { it.isRinging }) {
                when (CallNotification.effectiveStyle(applicationContext)) {
                    com.lephono.bisto.data.IncomingCallStyle.TOP -> {
                        // Heads-up is the UI; if notifications are off it would
                        // never appear, so fall through to the full screen.
                        val nm = getSystemService(
                            android.app.NotificationManager::class.java
                        )
                        if (nm?.areNotificationsEnabled() == true) return
                    }
                    com.lephono.bisto.data.IncomingCallStyle.SQUARE -> {
                        try {
                            startActivity(
                                com.lephono.bisto.ui.IncomingSquareActivity
                                    .intent(applicationContext)
                            )
                            return
                        } catch (t: Throwable) {
                            // Background-start refused the card: full screen
                            // (via its full-screen intent) is the fallback.
                        }
                    }
                    com.lephono.bisto.data.IncomingCallStyle.FULL -> Unit
                }
            }
            startActivity(inCallIntent(applicationContext))
        } catch (t: Throwable) {
            // Background-start restrictions: the full-screen notification is the
            // fallback that still puts Answer/Reject in front of the owner.
        }
    }

    private fun refreshNotification() {
        val snaps = _snapshots.value
        if (snaps.isEmpty()) {
            if (foregroundStarted) {
                foregroundStarted = false
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (t: Throwable) {
                }
            }
            CallNotification.cancel(applicationContext)
            return
        }
        val notification = try {
            CallNotification.build(applicationContext, snaps, _audioState.value?.isMuted == true)
        } catch (t: Throwable) {
            null
        } ?: return
        // Foreground with the phoneCall type keeps the process (and the call UI)
        // alive for the whole call. If the platform refuses (background start,
        // OEM policy), fall back to a plain ongoing notification.
        var posted = false
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                startForeground(
                    CallNotification.NOTIFICATION_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                )
            } else {
                startForeground(CallNotification.NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
            posted = true
        } catch (t: Throwable) {
            foregroundStarted = false
        }
        if (!posted) {
            CallNotification.post(applicationContext, notification)
        }
    }

    companion object {
        @Volatile
        var instance: LephonoInCallService? = null
            private set

        /** Primary call for older call sites; prefer [calls] / [snapshots]. */
        @Volatile
        var current: Call? = null

        private val _calls = MutableStateFlow<List<Call>>(emptyList())
        /** All live calls, Telecom's order. */
        val calls: StateFlow<List<Call>> = _calls.asStateFlow()

        private val _snapshots = MutableStateFlow<List<CallSnapshot>>(emptyList())
        /** All live calls as UI-ready snapshots, same order as [calls]. */
        val snapshots: StateFlow<List<CallSnapshot>> = _snapshots.asStateFlow()

        private val _audioState = MutableStateFlow<CallAudioState?>(null)
        val audioState: StateFlow<CallAudioState?> = _audioState.asStateFlow()

        private val _canAddCall = MutableStateFlow(false)
        val canAddCall: StateFlow<Boolean> = _canAddCall.asStateFlow()

        fun inCallIntent(context: Context): Intent =
            Intent(context, com.lephono.bisto.ui.InCallActivity::class.java)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )

        fun idOf(call: Call): String {
            val telecomId = try {
                if (android.os.Build.VERSION.SDK_INT >= 35) call.details?.id else null
            } catch (t: Throwable) {
                null
            }
            return if (!telecomId.isNullOrBlank()) telecomId
            else "call-${System.identityHashCode(call)}"
        }

        fun callById(id: String?): Call? {
            if (id.isNullOrBlank()) return current
            return _calls.value.firstOrNull { idOf(it) == id }
        }

        fun snapshotById(id: String?): CallSnapshot? =
            _snapshots.value.firstOrNull { it.id == id }

        /** Ringing > dialling/connecting > active > holding > anything else. */
        fun primaryOf(list: List<Call>): Call? {
            if (list.isEmpty()) return null
            fun rank(call: Call): Int = when (call.state) {
                Call.STATE_RINGING -> 0
                Call.STATE_SELECT_PHONE_ACCOUNT -> 1
                Call.STATE_DIALING, Call.STATE_CONNECTING -> 2
                Call.STATE_ACTIVE -> 3
                Call.STATE_HOLDING -> 4
                else -> 5
            }
            return list.minByOrNull { rank(it) }
        }

        fun primarySnapshot(): CallSnapshot? {
            val primary = primaryOf(_calls.value) ?: return _snapshots.value.firstOrNull()
            return snapshotById(idOf(primary)) ?: _snapshots.value.firstOrNull()
        }

        fun ringingCall(): Call? = _calls.value.firstOrNull { it.state == Call.STATE_RINGING }
        fun activeCall(): Call? = _calls.value.firstOrNull { it.state == Call.STATE_ACTIVE }
        fun holdingCall(): Call? = _calls.value.firstOrNull { it.state == Call.STATE_HOLDING }
        fun hasMultipleCalls(): Boolean = _calls.value.size > 1

        // ---- Call actions (all guarded; true means Telecom accepted) --------

        private fun act(block: () -> Unit): Boolean = try {
            block()
            instance?.refresh()
            true
        } catch (t: Throwable) {
            false
        }

        fun answer(call: Call? = ringingCall() ?: current): Boolean {
            val target = call ?: return false
            return act { target.answer(VideoProfile.STATE_AUDIO_ONLY) }
        }

        fun answerById(id: String?): Boolean = answer(callById(id))

        /** Flip-to-silence: TelecomManager.silenceRinger (default dialer may call it). */
        @android.annotation.SuppressLint("MissingPermission")
        fun silenceRinger(context: android.content.Context): Boolean = try {
            val tm = context.getSystemService(android.telecom.TelecomManager::class.java)
            tm?.silenceRinger()
            tm != null
        } catch (t: Throwable) {
            false
        }

        /**
         * Answer the waiting call, putting the current active call on hold first
         * when the network supports hold. (Most networks do this themselves; doing
         * it explicitly makes the result predictable.)
         */
        fun answerWaiting(holdCurrent: Boolean = true): Boolean {
            val ringing = ringingCall() ?: return answer()
            if (holdCurrent) {
                activeCall()?.takeIf { it !== ringing }?.let { active ->
                    try {
                        active.hold()
                    } catch (t: Throwable) {
                    }
                }
            }
            return answer(ringing)
        }

        fun reject(call: Call? = ringingCall() ?: current, withMessage: String? = null): Boolean {
            val target = call ?: return false
            markLocalDisconnect(target)
            return act {
                if (target.state == Call.STATE_RINGING) {
                    target.reject(!withMessage.isNullOrBlank(), withMessage)
                } else {
                    target.disconnect()
                }
            }
        }

        fun rejectById(id: String?): Boolean = reject(callById(id))
        fun rejectWaiting(): Boolean = reject(ringingCall())

        fun disconnect(call: Call? = current): Boolean {
            val target = call ?: return false
            markLocalDisconnect(target)
            return act { target.disconnect() }
        }

        /**
         * Calls the owner ended from Lephono itself (end button, notification,
         * reject, change-SIM), by call id. The post-call logic uses this to
         * tell a deliberate hangup/rejection from a dropped call even when
         * Telecom reports the cause as UNKNOWN. Entries are consumed when the
         * call's post-call summary is built, or dropped on removal.
         */
        private val localDisconnectIds: MutableSet<String> =
            java.util.Collections.synchronizedSet(HashSet<String>())

        private fun markLocalDisconnect(call: Call) {
            try {
                localDisconnectIds.add(idOf(call))
            } catch (t: Throwable) {
            }
        }

        private fun consumeLocalDisconnect(call: Call): Boolean =
            localDisconnectIds.remove(idOf(call))

        fun disconnectById(id: String?): Boolean = disconnect(callById(id))

        fun hold(call: Call? = activeCall() ?: current): Boolean {
            val target = call ?: return false
            return act { target.hold() }
        }

        fun unhold(call: Call? = holdingCall() ?: current): Boolean {
            val target = call ?: return false
            return act { target.unhold() }
        }

        fun toggleHold(call: Call? = current): Boolean {
            val target = call ?: return false
            return if (target.state == Call.STATE_HOLDING) unhold(target) else hold(target)
        }

        fun holdById(id: String?): Boolean = hold(callById(id))
        fun unholdById(id: String?): Boolean = unhold(callById(id))
        fun toggleHoldById(id: String?): Boolean = toggleHold(callById(id))

        /**
         * Merge the active and held calls into a conference. Prefers Telecom's
         * mergeConference on a call that advertises it, then conference(other) on a
         * conferenceable pair.
         */
        fun merge(): Boolean {
            val list = _calls.value
            if (list.size < 2) return false
            for (call in list) {
                val caps = try {
                    call.details?.callCapabilities ?: 0
                } catch (t: Throwable) {
                    0
                }
                if (Call.Details.can(caps, Call.Details.CAPABILITY_MERGE_CONFERENCE)) {
                    if (act { call.mergeConference() }) return true
                }
            }
            val active = activeCall() ?: list.firstOrNull { it.state != Call.STATE_HOLDING }
            val other = list.firstOrNull { it !== active }
            if (active != null && other != null) {
                return act { active.conference(other) }
            }
            return false
        }

        fun mergeCalls(a: Call?, b: Call?): Boolean {
            if (a == null || b == null || a === b) return false
            return act { a.conference(b) } || act { b.conference(a) }
        }

        /** Swap which of the two calls is active (conference swap, else hold/unhold). */
        fun swap(): Boolean {
            val list = _calls.value
            for (call in list) {
                val caps = try {
                    call.details?.callCapabilities ?: 0
                } catch (t: Throwable) {
                    0
                }
                if (Call.Details.can(caps, Call.Details.CAPABILITY_SWAP_CONFERENCE)) {
                    if (act { call.swapConference() }) return true
                }
            }
            val active = activeCall()
            val holding = holdingCall()
            if (active != null && holding != null) {
                val held = try {
                    active.hold()
                    true
                } catch (t: Throwable) {
                    false
                }
                val resumed = try {
                    holding.unhold()
                    true
                } catch (t: Throwable) {
                    false
                }
                instance?.refresh()
                return held || resumed
            }
            return false
        }

        fun splitFromConference(call: Call?): Boolean {
            val target = call ?: return false
            return act { target.splitFromConference() }
        }

        fun addConferenceParticipants(call: Call?, numbers: List<String>): Boolean {
            val target = call ?: activeCall() ?: current ?: return false
            val uris = numbers.mapNotNull { number ->
                val digits = com.lephono.bisto.core.Phones.digits(number)
                if (digits.isEmpty()) null else Uri.fromParts("tel", digits, null)
            }
            if (uris.isEmpty()) return false
            if (android.os.Build.VERSION.SDK_INT < 31) return false
            return act { target.addConferenceParticipants(uris) }
        }

        /** For STATE_SELECT_PHONE_ACCOUNT: pick the line this call goes out on. */
        fun selectPhoneAccount(
            call: Call?,
            handle: PhoneAccountHandle,
            setAsDefault: Boolean = false
        ): Boolean {
            val target = call ?: _calls.value.firstOrNull {
                it.state == Call.STATE_SELECT_PHONE_ACCOUNT
            } ?: return false
            return act { target.phoneAccountSelected(handle, setAsDefault) }
        }

        fun selectPhoneAccountById(
            id: String?,
            handle: PhoneAccountHandle,
            setAsDefault: Boolean = false
        ): Boolean = selectPhoneAccount(callById(id), handle, setAsDefault)

        fun postDialContinue(call: Call? = current, proceed: Boolean = true): Boolean {
            val target = call ?: return false
            return act { target.postDialContinue(proceed) }
        }

        // ---- DTMF -------------------------------------------------------------

        private val dtmfHandler = Handler(Looper.getMainLooper())

        /** Play one DTMF tone for ~180ms (keypad tap). */
        fun sendDtmf(digit: Char, call: Call? = activeCall() ?: current): Boolean {
            val target = call ?: return false
            val started = try {
                target.playDtmfTone(digit)
                true
            } catch (t: Throwable) {
                false
            }
            if (started) {
                dtmfHandler.postDelayed({
                    try {
                        target.stopDtmfTone()
                    } catch (t: Throwable) {
                    }
                }, 180)
            }
            return started
        }

        fun sendDtmfById(id: String?, digit: Char): Boolean = sendDtmf(digit, callById(id))

        fun dtmfStart(digit: Char, call: Call? = activeCall() ?: current): Boolean {
            val target = call ?: return false
            return try {
                target.playDtmfTone(digit)
                true
            } catch (t: Throwable) {
                false
            }
        }

        fun dtmfStop(call: Call? = activeCall() ?: current): Boolean {
            val target = call ?: return false
            return try {
                target.stopDtmfTone()
                true
            } catch (t: Throwable) {
                false
            }
        }

        // ---- Audio --------------------------------------------------------------

        fun setMuted(muted: Boolean) {
            try {
                instance?.setMuted(muted)
            } catch (t: Throwable) {
            }
        }

        fun isMuted(): Boolean = _audioState.value?.isMuted == true

        fun toggleMuted(): Boolean {
            val next = !isMuted()
            setMuted(next)
            return next
        }

        /** Route constants are CallAudioState.ROUTE_*; unsupported routes are ignored. */
        fun setAudioRoute(route: Int): Boolean {
            val service = instance ?: return false
            val supported = supportedRoutes()
            if (supported.isNotEmpty() && route !in supported &&
                route != CallAudioState.ROUTE_WIRED_OR_EARPIECE
            ) {
                return false
            }
            return try {
                service.setAudioRoute(route)
                true
            } catch (t: Throwable) {
                false
            }
        }

        fun setSpeaker(on: Boolean) {
            setAudioRoute(
                if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
            )
        }

        fun currentRoute(): Int =
            _audioState.value?.route ?: CallAudioState.ROUTE_EARPIECE

        /**
         * Routes the current call can actually use, from CallAudioState's supported
         * mask, in picker order. Empty when no call/audio state yet.
         */
        fun supportedRoutes(): List<Int> {
            val mask = _audioState.value?.supportedRouteMask ?: return emptyList()
            val order = listOf(
                CallAudioState.ROUTE_EARPIECE,
                CallAudioState.ROUTE_SPEAKER,
                CallAudioState.ROUTE_WIRED_HEADSET,
                CallAudioState.ROUTE_BLUETOOTH,
                CallAudioState.ROUTE_STREAMING
            )
            return order.filter { mask and it != 0 }
        }

        fun routeLabel(route: Int): String = when (route) {
            CallAudioState.ROUTE_EARPIECE -> "Earpiece"
            CallAudioState.ROUTE_SPEAKER -> "Speaker"
            CallAudioState.ROUTE_WIRED_HEADSET -> "Wired headset"
            CallAudioState.ROUTE_BLUETOOTH -> "Bluetooth"
            CallAudioState.ROUTE_STREAMING -> "Streaming"
            CallAudioState.ROUTE_WIRED_OR_EARPIECE -> "Earpiece"
            else -> "Audio"
        }

        fun bluetoothDevices(): List<BluetoothDevice> = try {
            _audioState.value?.supportedBluetoothDevices?.toList().orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }

        /** Name may need BLUETOOTH_CONNECT on API 31+; falls back to "Bluetooth". */
        fun bluetoothDeviceLabel(device: BluetoothDevice): String = try {
            @Suppress("MissingPermission")
            device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        } catch (t: Throwable) {
            "Bluetooth"
        }

        fun requestBluetooth(device: BluetoothDevice? = null): Boolean {
            val service = instance ?: return false
            val target = device ?: bluetoothDevices().firstOrNull()
            return try {
                if (target != null) {
                    service.requestBluetoothAudio(target)
                } else {
                    service.setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
                }
                true
            } catch (t: Throwable) {
                false
            }
        }

        // ---- Add call -------------------------------------------------------------

        /**
         * Intent that opens the dialpad to add a second call. As default dialer this
         * resolves to Lephono's own MainActivity; the live call stays up meanwhile.
         */
        fun addCallIntent(context: Context): Intent =
            Intent(Intent.ACTION_DIAL)
                // InCallService is only bound for the default dialer, i.e. us;
                // pinning the package avoids a chooser mid-call.
                .setPackage(context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun openAddCall(context: Context): Boolean = try {
            context.startActivity(addCallIntent(context))
            true
        } catch (t: Throwable) {
            false
        }

        /** Dial a second number directly (optionally on a specific line). */
        fun addCall(context: Context, number: String, subId: Int? = null): Boolean =
            Dialer.place(context, number, subId = subId)

        // ---- Change SIM (disconnect + auto-redial on the other line) ----------
        //
        // Android cannot move a live cellular call between SIMs, so "change SIM"
        // ends this call and immediately redials the same number on the chosen
        // subscription. The request is queued here (not in the activity, which
        // finishes when the call drops) and fired by refresh() once Telecom
        // reports no calls left.

        private data class PendingRedial(
            val appContext: Context,
            val number: String,
            val subId: Int,
            val fromCallId: String,
            val queuedAtMillis: Long
        )

        @Volatile
        private var pendingRedial: PendingRedial? = null

        private val redialHandler = Handler(Looper.getMainLooper())

        /** True while a change-SIM redial is waiting for the old call to drop. */
        fun hasPendingRedial(): Boolean = pendingRedial != null

        fun cancelPendingRedial() {
            pendingRedial = null
        }

        /**
         * Queue [number] to be redialled on [targetSubId] once [fromCallId] (and
         * any other call) has disconnected, then disconnect [fromCallId].
         * Returns false when there is nothing sensible to redial.
         */
        fun requestSimChange(
            context: Context,
            fromCallId: String,
            number: String,
            targetSubId: Int
        ): Boolean {
            if (number.isBlank() || targetSubId < 0) return false
            pendingRedial = PendingRedial(
                appContext = context.applicationContext,
                number = number,
                subId = targetSubId,
                fromCallId = fromCallId,
                queuedAtMillis = System.currentTimeMillis()
            )
            val disconnected = disconnectById(fromCallId)
            if (!disconnected) {
                // The call would not drop; do not redial over a live call later.
                pendingRedial = null
                return false
            }
            // If Telecom already cleared the call, refresh() may have run before
            // the queue was visible to it; check once more from here.
            instance?.maybeRunPendingRedial()
            return true
        }

        /** Path of the most recent finished mic recording, until the UI files it. */
        @Volatile
        var lastRecordingPath: String? = null
            private set

        @Volatile
        var lastRecordingNumber: String = ""
            private set

        /**
         * Recording the UI stopped mid-call (so [lastRecordingPath], which is
         * only set when the service stops the recorder at call end, never
         * sees it). The post-call bar's recording button reads this.
         */
        @Volatile
        private var stoppedRecordingPath: String? = null

        @Volatile
        private var stoppedRecordingNumber: String = ""

        /** UI hook: a recording for [number] finished at [path]. */
        fun noteRecordingFinished(number: String, path: String) {
            if (path.isBlank()) return
            stoppedRecordingPath = path
            stoppedRecordingNumber = number
        }

        /** Take (and clear) the finished recording path + its call's number. */
        fun consumeLastRecording(): Pair<String, String>? {
            val path = lastRecordingPath ?: return null
            lastRecordingPath = null
            val number = lastRecordingNumber
            lastRecordingNumber = ""
            return path to number
        }

        private const val REDIAL_EXPIRY_MS = 45_000L
        private const val REDIAL_DELAY_MS = 900L
    }

    /**
     * Fire a queued change-SIM redial when the old call is gone. Called from
     * [refresh]; a short delay lets the radio release the first call before the
     * second is placed on the other SIM.
     */
    private fun maybeRunPendingRedial() {
        val pending = pendingRedial ?: return
        if (System.currentTimeMillis() - pending.queuedAtMillis > REDIAL_EXPIRY_MS) {
            pendingRedial = null
            return
        }
        val snaps = _snapshots.value
        if (snaps.any { it.id == pending.fromCallId } || snaps.isNotEmpty()) return
        pendingRedial = null
        redialHandler.postDelayed({
            try {
                Dialer.place(pending.appContext, pending.number, subId = pending.subId)
            } catch (t: Throwable) {
            }
        }, REDIAL_DELAY_MS)
    }
}

/**
 * Mic-side call recording, honestly labelled: since Android 10 a normal app
 * cannot capture the far side of a cellular call, so this records the
 * microphone (your voice, plus whatever the earpiece/speaker leaks into it)
 * to an app-private WAV in `files/recordings/`. The UI must show that
 * disclosure before starting; see InCallActivity.
 *
 * Every failure is swallowed into a null/false return: recording must never
 * crash or disturb the call. Needs RECORD_AUDIO (runtime permission; the
 * manifest entry is the integration slice's to add).
 */
object CallMicRecorder {

    private const val SAMPLE_RATE = 16_000

    @Volatile
    var isRecording: Boolean = false
        private set

    @Volatile
    var startedAtMillis: Long = 0L
        private set

    /** Number of the call being recorded (for filing the result afterwards). */
    @Volatile
    var lastNumber: String = ""
        private set

    private var recorder: AudioRecord? = null
    private var thread: Thread? = null
    private var outputFile: File? = null

    /** File currently being written, or null; callmarks link to it live. */
    @Volatile
    var currentPath: String? = null
        private set
    @Volatile
    private var stopRequested = false

    /** Start recording; returns the file being written, or null on any failure. */
    @Synchronized
    fun start(context: Context, number: String): File? {
        if (isRecording) return outputFile
        return try {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return null
            }
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) return null
            val dir = File(context.applicationContext.filesDir, "recordings")
                .apply { mkdirs() }
            val file = File(dir, "call_${System.currentTimeMillis()}.wav")
            @Suppress("MissingPermission") // checked above
            val audio = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, SAMPLE_RATE) // ~0.5s of 16-bit mono
            )
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                try { audio.release() } catch (t: Throwable) {}
                return null
            }
            recorder = audio
            outputFile = file
            currentPath = file.absolutePath
            lastNumber = number
            stopRequested = false
            audio.startRecording()
            if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                cleanupLocked()
                return null
            }
            isRecording = true
            startedAtMillis = System.currentTimeMillis()
            thread = Thread({ writeLoop(audio, file) }, "lephono-call-recorder")
                .apply { isDaemon = true; start() }
            file
        } catch (t: Throwable) {
            cleanupLocked()
            null
        }
    }

    /** Stop and finalise the WAV header; returns the finished file, or null. */
    @Synchronized
    fun stop(): File? {
        if (!isRecording && recorder == null) return null
        stopRequested = true
        val audio = recorder
        val file = outputFile
        try { audio?.stop() } catch (t: Throwable) {}
        try { thread?.join(1500) } catch (t: Throwable) {}
        cleanupLocked()
        isRecording = false
        startedAtMillis = 0L
        if (file == null || !file.isFile || file.length() <= WAV_HEADER_BYTES) {
            try { file?.delete() } catch (t: Throwable) {}
            return null
        }
        patchWavHeader(file)
        return file
    }

    private fun cleanupLocked() {
        try { recorder?.release() } catch (t: Throwable) {}
        recorder = null
        thread = null
        outputFile = null
        currentPath = null
        isRecording = false
    }

    private fun writeLoop(audio: AudioRecord, file: File) {
        try {
            FileOutputStream(file).use { out ->
                out.write(ByteArray(WAV_HEADER_BYTES)) // patched on stop
                val buffer = ByteArray(4096)
                while (!stopRequested) {
                    val read = try {
                        audio.read(buffer, 0, buffer.size)
                    } catch (t: Throwable) {
                        -1
                    }
                    if (read > 0) {
                        out.write(buffer, 0, read)
                    } else if (read < 0) {
                        break
                    }
                }
            }
        } catch (t: Throwable) {
            // Disk full / IO error: keep whatever was written; stop() finalises it.
        }
    }

    private const val WAV_HEADER_BYTES = 44

    private fun patchWavHeader(file: File) {
        try {
            val dataBytes = (file.length() - WAV_HEADER_BYTES).coerceAtLeast(0)
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0)
                raf.writeBytes("RIFF")
                raf.writeIntLe((36 + dataBytes).toInt())
                raf.writeBytes("WAVE")
                raf.writeBytes("fmt ")
                raf.writeIntLe(16) // PCM fmt chunk
                raf.writeShortLe(1) // PCM
                raf.writeShortLe(1) // mono
                raf.writeIntLe(SAMPLE_RATE)
                raf.writeIntLe(SAMPLE_RATE * 2) // byte rate (16-bit mono)
                raf.writeShortLe(2) // block align
                raf.writeShortLe(16) // bits per sample
                raf.writeBytes("data")
                raf.writeIntLe(dataBytes.toInt())
            }
        } catch (t: Throwable) {
        }
    }

    private fun RandomAccessFile.writeIntLe(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }

    private fun RandomAccessFile.writeShortLe(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
    }
}
