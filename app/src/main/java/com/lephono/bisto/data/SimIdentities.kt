package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.CallSimCandidate
import com.lephono.bisto.core.LineInfo
import com.lephono.bisto.core.SimIdentitiesCodec
import com.lephono.bisto.core.SimIdentity

/**
 * Batch 5 (spec §7.2): recognized SIM identities, app-private.
 *
 * An identity is keyed by the safest data Android exposes (ICCID hash when
 * readable, else subscription id + carrier — see [SimIdentity]); it is NOT
 * keyed by slot, so name/badge/description follow the SIM when it moves
 * slots as far as the OS data allows. Legacy per-subId label/colour/default
 * from Settings are seeded in on first sync and kept mirrored by the
 * Settings UI for backup compatibility.
 */
object SimIdentities {

    private const val PREFS = "lephono_sim_identities"
    private const val KEY = "identities_v1"

    fun all(context: Context): List<SimIdentity> =
        SimIdentitiesCodec.decode(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        )

    private fun save(context: Context, identities: List<SimIdentity>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, SimIdentitiesCodec.encode(identities)).apply()
    }

    fun forLine(context: Context, line: LineInfo): SimIdentity? =
        SimIdentitiesCodec.find(all(context), line.subId, line.iccidHash, line.carrier, line.number)

    fun forSubId(context: Context, subId: Int): SimIdentity? =
        all(context).firstOrNull { it.subId == subId }

    /**
     * Reconcile stored identities with the currently inserted lines:
     * create identities for new SIMs (seeded from legacy Settings
     * label/colour/default), refresh subId/carrier/ICCID hash and append
     * the slot to the history when it changed. Writes only on change.
     * Returns the identity for each line, keyed by subId.
     */
    fun sync(context: Context, lines: List<LineInfo>): Map<Int, SimIdentity> {
        if (lines.isEmpty()) return emptyMap()
        val settings = try {
            Prefs(context).load()
        } catch (t: Throwable) {
            null
        }
        var identities = all(context)
        var changed = false
        val bySubId = LinkedHashMap<Int, SimIdentity>()
        for (line in lines) {
            val found = SimIdentitiesCodec.find(
                identities, line.subId, line.iccidHash, line.carrier, line.number
            )
            val base = found ?: SimIdentity(
                key = SimIdentitiesCodec.keyFor(line.subId, line.iccidHash, line.carrier),
                displayName = settings?.simLabel(line.subId).orEmpty(),
                badgeColor = settings?.simColor(line.subId) ?: 0,
                isDefault = settings?.defaultSimSubId == line.subId
            ).also { changed = true }
            val updated = base.copy(
                key = if (line.iccidHash.isNotBlank() && base.iccidHash.isBlank()) {
                    SimIdentitiesCodec.keyFor(line.subId, line.iccidHash, line.carrier)
                } else {
                    base.key
                },
                subId = line.subId,
                iccidHash = line.iccidHash.ifBlank { base.iccidHash },
                carrier = line.carrier.ifBlank { base.carrier },
                slotHistory = if (line.slot >= 0 && base.slotHistory.lastOrNull() != line.slot) {
                    base.slotHistory + line.slot
                } else {
                    base.slotHistory
                }
            )
            if (updated != base) changed = true
            identities = identities.filter { it.key != base.key && it.key != updated.key } + updated
            bySubId[line.subId] = updated
        }
        if (changed) save(context, identities)
        return bySubId
    }

    /** Insert or replace one identity (matched by key). */
    fun put(context: Context, identity: SimIdentity) {
        save(context, all(context).filter { it.key != identity.key } + identity)
    }

    /** Mark [key] as the default identity (or clear with null); others cleared. */
    fun setDefault(context: Context, key: String?) {
        save(context, all(context).map { it.copy(isDefault = it.key == key) })
    }

    fun remove(context: Context, key: String) {
        save(context, all(context).filter { it.key != key })
    }

    /**
     * Stored identities whose SIM is not inserted now, as call-history
     * candidates (1.9.18): a past call on a removed/swapped SIM keeps
     * that SIM's own name/badge/slot instead of borrowing the identity
     * of whatever SIM now occupies the slot. [currentIdentityKeys] are
     * the identities matched to live lines by the caller.
     */
    fun removedCallSimCandidates(
        context: Context,
        currentIdentityKeys: Set<String>
    ): List<CallSimCandidate> =
        all(context)
            .filter { it.key !in currentIdentityKeys }
            .map { identity ->
                CallSimCandidate(
                    subId = identity.subId,
                    slot = identity.currentSlot,
                    label = identity.displayName,
                    carrier = identity.carrier,
                    manualNumber = identity.manualNumber,
                    iccidHash = identity.iccidHash,
                    badgeShape = identity.badgeShape,
                    badgeLabel = identity.badgeLabel,
                    badgeColor = identity.badgeColor,
                    current = false,
                    identityKey = identity.key
                )
            }
}
