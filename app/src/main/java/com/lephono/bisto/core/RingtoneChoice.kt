package com.lephono.bisto.core

/**
 * 1.9.28 items 9 + 47: which ringtone / vibration pattern an incoming
 * call uses. One precedence for both, stated in the UI:
 *
 *     contact  >  group  >  SIM  >  system default
 *
 * The per-contact ringtone already exists (provider CUSTOM_RINGTONE +
 * ContactMeta mirror) and always wins; group and SIM choices are the
 * new layers under it. Pure so the precedence is unit-tested; the
 * stores (data/RingtonePrefs, data/VibrationPrefs) only persist maps.
 */
object RingtoneChoice {

    enum class Source { CONTACT, GROUP, SIM, DEFAULT }

    data class Resolved(
        /** Ringtone URI string, or null for the system default. */
        val uri: String?,
        val source: Source,
        /** Group hideKey when [source] is GROUP, else null. */
        val groupKey: String? = null
    )

    /**
     * Resolve from the candidate layers. [groupUris] is the caller's
     * groups that have a ringtone, in the order they should win (the
     * store passes them sorted by group key so the choice is stable
     * and explainable when a contact sits in several tuned groups).
     * Blank URIs count as unset at every layer.
     */
    fun resolve(
        contactUri: String?,
        groupUris: List<Pair<String, String>>,
        simUri: String?
    ): Resolved {
        contactUri?.takeIf { it.isNotBlank() }?.let {
            return Resolved(it, Source.CONTACT)
        }
        for ((key, uri) in groupUris) {
            if (uri.isNotBlank()) return Resolved(uri, Source.GROUP, key)
        }
        simUri?.takeIf { it.isNotBlank() }?.let {
            return Resolved(it, Source.SIM)
        }
        return Resolved(null, Source.DEFAULT)
    }
}

/**
 * Item 47: distinct, named vibration patterns. Timings are
 * Vibrator waveform arrays (wait, buzz, wait, buzz… in ms) meant to be
 * told apart in a pocket: one long, two short, three short, heartbeat,
 * SOS-ish, rising. [NONE] is an explicit "do not vibrate for this
 * layer" — different from unset, which falls through to the next
 * layer — so a contact can opt out of a group pattern.
 */
enum class VibrationPattern(val timings: LongArray) {
    NONE(longArrayOf()),
    SINGLE_LONG(longArrayOf(0, 700)),
    DOUBLE_SHORT(longArrayOf(0, 180, 140, 180)),
    TRIPLE_SHORT(longArrayOf(0, 140, 110, 140, 110, 140)),
    HEARTBEAT(longArrayOf(0, 120, 90, 260, 420)),
    SOS(longArrayOf(0, 120, 90, 120, 90, 120, 220, 380, 110, 380, 110, 380)),
    RISING(longArrayOf(0, 90, 120, 180, 120, 320, 120, 520));

    companion object {
        fun fromName(name: String?): VibrationPattern? =
            entries.firstOrNull { it.name == name }
    }
}

object VibrationChoice {

    enum class Source { CONTACT, GROUP, SIM, NONE }

    data class Resolved(
        val pattern: VibrationPattern?,
        val source: Source,
        val groupKey: String? = null
    )

    /** Same contact > group > SIM precedence as the ringtone. */
    fun resolve(
        contact: VibrationPattern?,
        groupPatterns: List<Pair<String, VibrationPattern>>,
        sim: VibrationPattern?
    ): Resolved {
        if (contact != null) return Resolved(contact, Source.CONTACT)
        if (groupPatterns.isNotEmpty()) {
            val (key, pattern) = groupPatterns.first()
            return Resolved(pattern, Source.GROUP, key)
        }
        if (sim != null) return Resolved(sim, Source.SIM)
        return Resolved(null, Source.NONE)
    }

    // AudioManager.RINGER_MODE_* mirrored so core stays Android-free.
    const val RINGER_SILENT = 0
    const val RINGER_VIBRATE = 1
    const val RINGER_NORMAL = 2

    /**
     * Silent mode is respected absolutely: in SILENT neither the
     * custom ringtone nor any pattern plays. In VIBRATE the ringtone
     * stays off and only the pattern plays. In NORMAL both may play
     * (the pattern was explicitly chosen by the owner).
     */
    fun mayRing(ringerMode: Int): Boolean = ringerMode == RINGER_NORMAL

    fun mayVibrate(ringerMode: Int): Boolean =
        ringerMode == RINGER_VIBRATE || ringerMode == RINGER_NORMAL
}
