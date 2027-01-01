package com.lephono.bisto.platform

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.lephono.bisto.core.RingtoneChoice
import com.lephono.bisto.core.VibrationChoice
import com.lephono.bisto.core.VibrationPattern
import com.lephono.bisto.data.RingtonePrefs
import com.lephono.bisto.data.VibrationPrefs

/**
 * 1.9.28 items 9/47 playback: the group/SIM ringtone and the chosen
 * vibration pattern for a ringing call.
 *
 * What Telecom already does stays Telecom's: the system default
 * ringtone and the per-contact CUSTOM_RINGTONE are played by Telecom's
 * ringer, so this player only sounds when the resolved layer is GROUP
 * or SIM (core/RingtoneChoice precedence contact > group > SIM >
 * default) — playing the contact/default tone ourselves would double
 * it. Honest limit: Android exposes no API to silence Telecom's own
 * ringer, so on some builds the default tone may be audible under the
 * group/SIM tone; the device round must confirm per-OEM behaviour.
 *
 * Silent mode is absolute (no ring, no pattern), vibrate mode is
 * pattern-only, and an active Do-Not-Disturb filter suppresses the
 * custom alert entirely rather than guessing bypass rules. The
 * owner's silence-ringer gesture ([silence]) stops this call's alert
 * and it does not restart for that call.
 */
object IncomingAlertPlayer {

    private var playingCallId: String? = null
    private var silencedCallId: String? = null
    private var ringtone: Ringtone? = null
    private var vibrating = false

    /**
     * Reconcile playback with the live calls: start for the ringing
     * call, stop when nothing rings. Called from the in-call service's
     * refresh; cheap when the ringing call has not changed.
     */
    @Synchronized
    fun sync(context: Context, snapshots: List<CallSnapshot>) {
        val ringing = snapshots.firstOrNull { it.isRinging }
        if (ringing == null) {
            stopLocked(context)
            silencedCallId = null
            return
        }
        if (ringing.id == playingCallId || ringing.id == silencedCallId) return
        stopLocked(context)
        startLocked(context, ringing)
    }

    /** Owner pressed silence (volume/power): stop, don't restart this call. */
    @Synchronized
    fun silence(context: Context, snapshots: List<CallSnapshot>) {
        silencedCallId = snapshots.firstOrNull { it.isRinging }?.id
            ?: playingCallId
        stopLocked(context)
    }

    @Synchronized
    fun stop(context: Context) {
        stopLocked(context)
        silencedCallId = null
    }

    private fun startLocked(context: Context, snapshot: CallSnapshot) {
        val app = context.applicationContext
        val ringerMode = try {
            app.getSystemService(AudioManager::class.java)?.ringerMode
                ?: AudioManager.RINGER_MODE_NORMAL
        } catch (t: Throwable) {
            AudioManager.RINGER_MODE_NORMAL
        }
        if (dndSuppresses(app)) {
            // Still mark the call handled so sync() does not re-resolve
            // (provider/DB reads) on every refresh while it rings.
            playingCallId = snapshot.id
            return
        }

        // Vibration first: it is the layer that also applies when the
        // ringtone itself is Telecom's (contact/default).
        try {
            val resolved = VibrationPrefs.resolveForCall(
                app, snapshot.contactLookupKey, snapshot.number,
                snapshot.simSubId
            )
            val pattern = resolved.pattern
            if (pattern != null && pattern != VibrationPattern.NONE &&
                VibrationChoice.mayVibrate(ringerMode)
            ) {
                vibrator(app)?.vibrate(
                    VibrationEffect.createWaveform(pattern.timings, 0)
                )
                vibrating = true
            }
        } catch (t: Throwable) {
        }

        try {
            val resolved = RingtonePrefs.resolveForCall(
                app, snapshot.contactLookupKey, snapshot.number,
                snapshot.simSubId
            )
            val uri = resolved.uri
            if (uri != null &&
                (resolved.source == RingtoneChoice.Source.GROUP ||
                    resolved.source == RingtoneChoice.Source.SIM) &&
                VibrationChoice.mayRing(ringerMode)
            ) {
                val player = RingtoneManager.getRingtone(app, Uri.parse(uri))
                if (player != null) {
                    player.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    // Ringtone.isLooping is API 28+; minSdk is 29.
                    player.isLooping = true
                    player.play()
                    ringtone = player
                }
            }
        } catch (t: Throwable) {
            ringtone = null
        }
        playingCallId = snapshot.id
    }

    private fun stopLocked(context: Context) {
        try {
            ringtone?.stop()
        } catch (t: Throwable) {
        }
        ringtone = null
        if (vibrating) {
            try {
                vibrator(context.applicationContext)?.cancel()
            } catch (t: Throwable) {
            }
            vibrating = false
        }
        playingCallId = null
    }

    private fun vibrator(context: Context): Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    } catch (t: Throwable) {
        null
    }

    /**
     * True when Do Not Disturb is filtering interruptions. Telecom
     * applies its own bypass rules to its ringer; for the custom
     * alert the safe direction is silence rather than ringing through
     * a DND the owner set.
     */
    private fun dndSuppresses(context: Context): Boolean = try {
        val nm = context.getSystemService(NotificationManager::class.java)
        when (nm?.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE,
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> true
            else -> false
        }
    } catch (t: Throwable) {
        false
    }
}
