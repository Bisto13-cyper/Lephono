package com.lephono.bisto.data

import android.content.Context
import android.provider.VoicemailContract
import android.telephony.TelephonyManager

data class VoicemailRow(
    val id: Long,
    val number: String,
    val date: Long,
    val durationSeconds: Long,
    val isRead: Boolean
)

/**
 * Visual-voicemail access, best effort.
 *
 * [VoicemailContract] is effectively restricted: READ_VOICEMAIL /
 * ADD_VOICEMAIL are signature-level permissions and the provider only serves
 * the default dialer, the carrier's voicemail app, or a system app. A normal
 * install therefore gets a SecurityException or an empty cursor, and there is
 * no runtime permission the user can grant to change that. So [load] tries,
 * swallows every failure, and the UI falls back to calling the carrier
 * voicemail number. If Lephono ever becomes the default dialer with the
 * voicemail source-package rows present, the same query starts returning rows
 * with no code change.
 */
object VoicemailRepo {

    fun load(context: Context, limit: Int = 20): List<VoicemailRow> {
        val out = ArrayList<VoicemailRow>()
        val projection = arrayOf(
            VoicemailContract.Voicemails._ID,
            VoicemailContract.Voicemails.NUMBER,
            VoicemailContract.Voicemails.DATE,
            VoicemailContract.Voicemails.DURATION,
            VoicemailContract.Voicemails.IS_READ
        )
        try {
            context.contentResolver.query(
                VoicemailContract.Voicemails.CONTENT_URI, projection, null, null,
                "${VoicemailContract.Voicemails.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out.add(
                        VoicemailRow(
                            id = c.getLong(0),
                            number = c.getString(1) ?: "",
                            date = c.getLong(2),
                            durationSeconds = c.getLong(3),
                            isRead = c.getInt(4) == 1
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            // Expected on most phones; see the class doc.
            return emptyList()
        }
        return out
    }

    /**
     * The carrier voicemail number from the SIM, when the platform allows
     * reading it. Needs READ_PHONE_STATE / READ_PHONE_NUMBERS or carrier
     * privileges and throws SecurityException without them; also null on
     * many carriers that simply never provisioned it.
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun carrierNumber(context: Context): String? {
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            tm?.voiceMailNumber?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            null
        }
    }
}
