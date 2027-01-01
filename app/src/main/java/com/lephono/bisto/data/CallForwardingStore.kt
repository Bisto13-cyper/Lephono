package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.CallForwarding

/**
 * 1.9.28 item 7 store: what forwarding code was last SENT per SIM and
 * kind, and when. Deliberately not "the forwarding state": Android
 * gives no public API to read that back and the network's answer is
 * shown by the system's MMI dialog, so anything stronger would be
 * invented. The UI labels this "last sent from Lephono — query to see
 * the network's answer".
 */
object CallForwardingStore {

    private const val PREFS = "lephono_call_forwarding"
    private const val SEP = "|"

    data class LastSent(
        val subId: Int,
        val kind: CallForwarding.Kind,
        val action: CallForwarding.Action,
        /** Forward-to number for activate/register, else "". */
        val target: String,
        val code: String,
        val sentAtMillis: Long
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(subId: Int, kind: CallForwarding.Kind) =
        "sim:$subId:${kind.name}"

    fun record(context: Context, sent: LastSent) {
        val value = listOf(
            sent.action.name,
            sent.target,
            sent.code,
            sent.sentAtMillis.toString()
        ).joinToString(SEP)
        prefs(context).edit()
            .putString(key(sent.subId, sent.kind), value)
            .apply()
    }

    fun lastSent(
        context: Context,
        subId: Int,
        kind: CallForwarding.Kind
    ): LastSent? {
        val raw = prefs(context).getString(key(subId, kind), null) ?: return null
        val parts = raw.split(SEP)
        if (parts.size != 4) return null
        val action = CallForwarding.Action.entries
            .firstOrNull { it.name == parts[0] } ?: return null
        return LastSent(
            subId = subId,
            kind = kind,
            action = action,
            target = parts[1],
            code = parts[2],
            sentAtMillis = parts[3].toLongOrNull() ?: 0L
        )
    }

    fun all(context: Context): List<LastSent> {
        val out = ArrayList<LastSent>()
        for (key in prefs(context).all.keys) {
            val parts = key.split(":")
            if (parts.size != 3 || parts[0] != "sim") continue
            val subId = parts[1].toIntOrNull() ?: continue
            val kind = CallForwarding.Kind.entries
                .firstOrNull { it.name == parts[2] } ?: continue
            lastSent(context, subId, kind)?.let { out += it }
        }
        return out.sortedWith(compareBy({ it.subId }, { it.kind.ordinal }))
    }

    // ---- Backup / wipe ----------------------------------------------------

    fun exportAll(context: Context): Map<String, String> =
        prefs(context).all.mapNotNull { (k, v) ->
            (v as? String)?.let { k to it }
        }.toMap()

    fun importAll(context: Context, values: Map<String, String>): Int {
        val clean = values.filterKeys { it.startsWith("sim:") }
        if (clean.isEmpty()) return 0
        prefs(context).edit().apply {
            for ((k, v) in clean) putString(k, v)
        }.apply()
        return clean.size
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
