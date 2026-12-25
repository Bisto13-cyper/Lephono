package com.lephono.bisto.core

import java.util.Base64

/**
 * Batch 5 (spec §7): pure SIM selection priority, badge catalogue and the
 * SIM-identity model/codec. No Android types, so the matrix is unit-tested.
 *
 * Selection priority, exactly as specified:
 *  1. explicit choice for this call (dialpad pill, recall same-SIM, in-call),
 *  2. contact-specific default SIM (when the call choice is Auto),
 *  3. app-wide default SIM (when the contact setting is Auto/unset),
 *  4. ask the user — never silently pick an arbitrary SIM.
 * A stale preference (SIM removed) is treated as Auto and falls through.
 * With zero/one available SIM there is nothing to ask about.
 */
object SimSelection {

    enum class Source { EXPLICIT, CONTACT, APP, ASK, SINGLE, NONE }

    data class Decision(val subId: Int?, val source: Source) {
        val ask: Boolean get() = source == Source.ASK
    }

    /**
     * [explicitSubId] null = Auto for this call. [contactSubId]/[appSubId]
     * < 0 = Auto/unset. [available] = currently inserted subscription ids.
     */
    fun resolve(
        explicitSubId: Int?,
        contactSubId: Int,
        appSubId: Int,
        available: List<Int>
    ): Decision {
        val lines = available.distinct().filter { it >= 0 }
        if (lines.isEmpty()) return Decision(null, Source.NONE)
        if (explicitSubId != null && explicitSubId in lines) {
            return Decision(explicitSubId, Source.EXPLICIT)
        }
        if (contactSubId in lines) return Decision(contactSubId, Source.CONTACT)
        if (appSubId in lines) return Decision(appSubId, Source.APP)
        if (lines.size == 1) return Decision(lines[0], Source.SINGLE)
        return Decision(null, Source.ASK)
    }
}

/** Badge shapes/styles offered for a SIM identity (spec: at least 20). */
object SimBadges {
    val SHAPES: List<String> = listOf(
        "circle", "ring", "square", "rounded", "diamond", "triangle",
        "pentagon", "hexagon", "octagon", "star", "heart", "shield",
        "leaf", "drop", "bolt", "moon", "sun", "cross", "pill",
        "ticket", "arch", "wave", "checker", "burst"
    )

    fun isValid(shape: String): Boolean = shape in SHAPES

    fun normalize(shape: String): String = if (isValid(shape)) shape else SHAPES[0]

    /**
     * Batch D item 10: text badge labels the owner can pin on a SIM
     * identity, shown as a pill next to the shape/colour badge. These are
     * owner-chosen labels, never claims: "5G"/"VoLTE"/"eSIM" here means
     * the owner labelled it so. What Android actually reports (embedded
     * SIM, current data network type) is shown separately in SIM Manager
     * from LineInfo and never overwrites this choice.
     */
    val LABELS: List<String> = listOf(
        "SIM", "eSIM", "Dual", "2G", "3G", "4G", "5G", "LTE", "VoLTE",
        "Calls", "Data", "Internet", "Personal", "Work", "Travel"
    )

    fun isValidLabel(label: String): Boolean = label in LABELS

    /** Unknown/blank label -> "" (no pill), never a guessed one. */
    fun normalizeLabel(label: String): String =
        LABELS.firstOrNull { it.equals(label.trim(), ignoreCase = true) } ?: ""

    /** Suggested label from OS facts only; "" when nothing is known. */
    fun detectedLabel(isEmbedded: Boolean, lineCount: Int): String = when {
        isEmbedded -> "eSIM"
        lineCount > 1 -> "Dual"
        else -> ""
    }
}

/**
 * Batch D item 10: TelephonyManager network-type constant -> short label.
 * Pure (the ints are the platform constants, copied here so core stays
 * Android-free): 1 GPRS, 2 EDGE, 3 UMTS, 4 CDMA, 5 EVDO_0, 6 EVDO_A,
 * 7 1xRTT, 8 HSDPA, 9 HSUPA, 10 HSPA, 11 iDEN, 12 EVDO_B, 13 LTE,
 * 14 eHRPD, 15 HSPAP, 16 GSM, 17 TD_SCDMA, 18 IWLAN, 19 LTE_CA, 20 NR.
 * Unknown / no service -> "" (shown as nothing, never guessed).
 */
object SimNetworkLabel {
    fun of(networkType: Int): String = when (networkType) {
        1, 2, 4, 7, 11, 16 -> "2G"
        3, 5, 6, 8, 9, 10, 12, 14, 15, 17 -> "3G"
        13, 19 -> "LTE"
        20 -> "5G"
        else -> ""
    }
}

/**
 * Batch D item 11: the owner's manual SIM number.
 *
 * The number Android reports for a subscription is often empty and
 * sometimes wrong (it is whatever the carrier wrote on the SIM), so a
 * manual number, once entered, is the display number and is never
 * overwritten by the OS value — not by identity sync, not by a backup
 * restore carrying a blank/older one. It is stored only in the
 * app-private SIM-identity store (and inside backups the owner exports,
 * like the rest of the identity).
 */
object SimManualNumber {
    /** Where a displayed SIM number came from; UI must label it. */
    enum class Source { MANUAL, OS, NONE }

    data class Effective(val number: String, val source: Source)

    /** Manual wins when present; the OS number is only a fallback. */
    fun effective(manualNumber: String, osNumber: String): Effective = when {
        manualNumber.isNotBlank() -> Effective(manualNumber.trim(), Source.MANUAL)
        osNumber.isNotBlank() -> Effective(osNumber.trim(), Source.OS)
        else -> Effective("", Source.NONE)
    }

    /**
     * Acceptable manual entry: blank (clearing) or 7–15 digits with an
     * optional leading + and spaces/dashes/parentheses as separators.
     * Arabic-Indic digits count as digits. Letters are refused so a
     * name typed into the wrong field is never stored as a "number".
     */
    fun isValid(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return true
        val digits = Phones.digits(t)
        if (digits.length !in 7..15) return false
        val body = if (t.startsWith("+")) t.drop(1) else t
        return body.all { c ->
            c.isDigit() || c in " -()." || c == '\u00A0'
        }
    }

    /**
     * Restore merge for one identity: a manual number already on this
     * device survives a restore whose copy is blank; a non-blank
     * restored manual number wins (it is the owner's newer statement
     * from the backup they chose). Same protection for the badge label.
     */
    fun mergeRestored(existing: SimIdentity?, restored: SimIdentity): SimIdentity {
        if (existing == null) return restored
        return restored.copy(
            manualNumber = restored.manualNumber.ifBlank { existing.manualNumber },
            badgeLabel = restored.badgeLabel.ifBlank { existing.badgeLabel }
        )
    }
}

/**
 * A recognized SIM, independent of the slot it currently sits in.
 *
 * Android does not expose a stable hardware identity to normal apps:
 * SubscriptionInfo.getIccId() needs privileged/carrier access on current
 * versions, and subscription ids are assigned by the system. The safest
 * available key is therefore, in order: a hash of the ICCID when the OS
 * lets us read it, else subscription id + carrier. [slotHistory] records
 * where the SIM has been seen so a slot move is visible, and matching
 * (see [SimIdentitiesCodec.find]) re-attaches the identity after a move
 * as far as that OS data allows. A manually entered [manualNumber] is a
 * label for the owner, never a guaranteed unique identifier.
 */
data class SimIdentity(
    val key: String,
    val subId: Int = -1,
    /** SHA-256 hex of the ICCID when readable, else "". Never the raw ICCID. */
    val iccidHash: String = "",
    val carrier: String = "",
    val slotHistory: List<Int> = emptyList(),
    val displayName: String = "",
    /** Owner-entered number, used only when the OS provides none. */
    val manualNumber: String = "",
    val description: String = "",
    val badgeShape: String = SimBadges.SHAPES[0],
    /** Owner-pinned text badge (SimBadges.LABELS), "" = none. */
    val badgeLabel: String = "",
    /** ARGB, 0 = slot colour. */
    val badgeColor: Int = 0,
    val isDefault: Boolean = false
) {
    val currentSlot: Int get() = slotHistory.lastOrNull() ?: -1
}

object SimIdentitiesCodec {

    /** Identity key from the safest data available for a line. */
    fun keyFor(subId: Int, iccidHash: String, carrier: String): String =
        if (iccidHash.isNotBlank()) "iccid:$iccidHash"
        else "sub:$subId:${carrier.trim().lowercase()}"

    /**
     * Find the stored identity for a live line: ICCID hash first (survives
     * slot and subscription-id changes), then subscription id, then
     * carrier + number (OS number or the owner's manual number).
     */
    fun find(
        identities: List<SimIdentity>,
        subId: Int,
        iccidHash: String,
        carrier: String,
        number: String
    ): SimIdentity? {
        if (iccidHash.isNotBlank()) {
            identities.firstOrNull { it.iccidHash == iccidHash }?.let { return it }
        }
        if (subId >= 0) {
            identities.firstOrNull { it.subId == subId }?.let { return it }
        }
        val digits = number.filter { it.isDigit() }
        if (carrier.isNotBlank() && digits.length >= 7) {
            return identities.firstOrNull {
                it.carrier.equals(carrier, ignoreCase = true) &&
                    it.manualNumber.filter { c -> c.isDigit() } == digits
            }
        }
        return null
    }

    // One identity per line; fields Base64 so names/descriptions may contain
    // any characters. Pure java.util.Base64 (API 26+, minSdk is 29).
    private fun enc(s: String): String =
        Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(s: String): String =
        try {
            String(Base64.getDecoder().decode(s), Charsets.UTF_8)
        } catch (t: Throwable) {
            ""
        }

    fun encode(identities: List<SimIdentity>): String =
        identities.joinToString("\n") { id ->
            listOf(
                enc(id.key),
                id.subId.toString(),
                enc(id.iccidHash),
                enc(id.carrier),
                id.slotHistory.joinToString(","),
                enc(id.displayName),
                enc(id.manualNumber),
                enc(id.description),
                enc(SimBadges.normalize(id.badgeShape)),
                id.badgeColor.toString(),
                if (id.isDefault) "1" else "0",
                // Field 12 (Batch D badge label); older decoders ignore
                // trailing fields, older files simply lack it.
                enc(SimBadges.normalizeLabel(id.badgeLabel))
            ).joinToString("\t")
        }

    fun decode(raw: String?): List<SimIdentity> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val f = line.split("\t")
            if (f.size < 11) return@mapNotNull null
            val key = dec(f[0])
            if (key.isBlank()) return@mapNotNull null
            SimIdentity(
                key = key,
                subId = f[1].toIntOrNull() ?: -1,
                iccidHash = dec(f[2]),
                carrier = dec(f[3]),
                slotHistory = f[4].split(",").mapNotNull { it.toIntOrNull() },
                displayName = dec(f[5]),
                manualNumber = dec(f[6]),
                description = dec(f[7]),
                badgeShape = SimBadges.normalize(dec(f[8])),
                badgeColor = f[9].toIntOrNull() ?: 0,
                isDefault = f[10] == "1",
                badgeLabel = if (f.size > 11) SimBadges.normalizeLabel(dec(f[11])) else ""
            )
        }
    }
}
