package com.lephono.bisto.platform

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.VideoProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
    val accountHandle: PhoneAccountHandle?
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
    private var foregroundStarted = false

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
        refresh()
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
        launchInCallUi()
    }

    override fun onSilenceRinger() {
        super.onSilenceRinger()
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
        current = primaryOf(visible)
        try {
            _audioState.value = callAudioState
        } catch (t: Throwable) {
        }
        try {
            _canAddCall.value = canAddCall()
        } catch (t: Throwable) {
        }
        refreshNotification()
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
            lineLabel = lineLabelFor(account),
            accountHandle = account
        )
    }

    private fun lineLabelFor(account: PhoneAccountHandle?): String {
        if (account == null) return ""
        val key = account.toString()
        lineLabelCache[key]?.let { return it }
        val label = try {
            Lines.labelForHandle(applicationContext, account)
        } catch (t: Throwable) {
            ""
        }
        lineLabelCache[key] = label
        return label
    }

    private fun launchInCallUi() {
        try {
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
            return act { target.disconnect() }
        }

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
    }
}
