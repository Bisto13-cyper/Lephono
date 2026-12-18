package com.lephono.bisto.platform

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/**
 * Bound by Telecom only while Lephono holds the dialer role. It does one thing: put the
 * in-call screen on top when a call appears, and keep a handle to the call for it.
 */
class LephonoInCallService : InCallService() {

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        current = call
        val intent = Intent(applicationContext, com.lephono.bisto.ui.InCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        try {
            startActivity(intent)
        } catch (t: Throwable) {
        }
    }

    override fun onCallRemoved(call: Call) {
        if (current === call) current = null
        super.onCallRemoved(call)
    }

    companion object {
        @Volatile
        var instance: LephonoInCallService? = null
            private set

        @Volatile
        var current: Call? = null

        fun setMuted(muted: Boolean) {
            try {
                instance?.setMuted(muted)
            } catch (t: Throwable) {
            }
        }

        fun setSpeaker(on: Boolean) {
            try {
                instance?.setAudioRoute(
                    if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
                )
            } catch (t: Throwable) {
            }
        }
    }
}
