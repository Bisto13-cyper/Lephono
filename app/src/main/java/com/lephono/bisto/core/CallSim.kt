package com.lephono.bisto.core

import java.security.MessageDigest

/**
 * 1.9.18: which SIM a past call used, resolved honestly from what the
 * call log actually recorded — never guessed.
 *
 * The call log gives (depending on device/OEM) a phone-account id and
 * component (CallLog.Calls.PHONE_ACCOUNT_ID / _COMPONENT_NAME), sometimes
 * a subscription id or slot column, sometimes the account address.
 * [CallSim.resolve] maps that reference onto known SIMs: currently
 * inserted lines plus stored identities of SIMs that are no longer
 * inserted, so a removed/swapped SIM still shows its own name/badge
 * instead of silently borrowing the SIM that now sits in its slot.
 *
 * Matching order (first step with exactly one match wins; a step with
 * several matches is ambiguous and resolves to unavailable):
 *  1. subscription id,
 *  2. phone-account handle id known for a current line,
 *  3. phone-account id equal to a subscription id (AOSP telephony),
 *  4. phone-account id whose SHA-256 equals a stored ICCID hash (some
 *     OEMs record the ICCID as the account id; it is hashed here and
 *     never stored or logged),
 *  5. account address equal to the SIM's own/manual number (unique),
 *  6. recorded slot only -> a plain "SIM n" slot label, explicitly not
 *     an identity (the SIM in that slot may have changed since).
 * A bare component name identifies the telephony service, not a SIM,
 * so it never resolves on its own. No match -> null (unavailable).
 */
data class CallSimRef(
    val phoneAccountId: String = "",
    val phoneAccountComponent: String = "",
    val subscriptionId: Int = -1,
    val phoneAccountAddress: String = "",
    /** Recorded SIM slot (0-based) when the provider exposes one, else -1. */
    val slot: Int = -1
) {
    val isEmpty: Boolean
        get() = phoneAccountId.isBlank() && subscriptionId < 0 &&
            phoneAccountAddress.isBlank() && slot < 0
}

/** One SIM a call could have used: a live line or a stored identity. */
data class CallSimCandidate(
    val subId: Int = -1,
    /** Current slot, or last known slot for a removed SIM; -1 unknown. */
    val slot: Int = -1,
    /** Owner identity name, else carrier/line label; may be blank. */
    val label: String = "",
    val carrier: String = "",
    /** The SIM's own number when the OS exposes it. */
    val number: String = "",
    /** Owner-entered number for the identity, label-grade only. */
    val manualNumber: String = "",
    val iccidHash: String = "",
    /** Phone-account handle ids mapped to this line (current SIMs). */
    val accountIds: Set<String> = emptySet(),
    val badgeShape: String = SimBadges.SHAPES[0],
    /** Owner-pinned text badge (SimBadges.LABELS), "" = none. */
    val badgeLabel: String = "",
    /** ARGB, 0 = use the slot colour. */
    val badgeColor: Int = 0,
    /** True when the SIM is inserted now; false for a stored identity. */
    val current: Boolean = true,
    val identityKey: String = ""
)

data class CallSimResult(
    /** Display label: identity name, else carrier, else "SIM n". */
    val label: String,
    /** Slot the label refers to (last known for removed), -1 unknown. */
    val slot: Int,
    val subId: Int,
    val badgeShape: String,
    /** Owner-pinned text badge (SimBadges.LABELS), "" = none. */
    val badgeLabel: String = "",
    /** ARGB, 0 = slot colour. */
    val badgeColor: Int,
    /** False when the SIM is no longer inserted (stored identity). */
    val current: Boolean,
    val source: Source
) {
    enum class Source { IDENTITY, SLOT_ONLY }
}

object CallSim {

    fun resolve(ref: CallSimRef, candidates: List<CallSimCandidate>): CallSimResult? {
        if (ref.isEmpty || candidates.isEmpty()) {
            // A recorded slot alone still earns its honest slot label.
            return slotOnly(ref.slot)
        }
        val accountId = ref.phoneAccountId.trim()

        // 1. Subscription id.
        if (ref.subscriptionId >= 0) {
            unique(candidates.filter { it.subId == ref.subscriptionId })
                ?.let { return it.toResult() }
            if (candidates.any { it.subId == ref.subscriptionId }) return null
        }
        // 2. Known phone-account handle id for a current line.
        if (accountId.isNotEmpty()) {
            val byHandle = candidates.filter { c ->
                c.accountIds.any { it.trim() == accountId }
            }
            unique(byHandle)?.let { return it.toResult() }
            if (byHandle.size > 1) return null
        }
        // 3. Account id is the subscription id (AOSP telephony accounts).
        val accountSubId = accountId.toIntOrNull()
        if (accountSubId != null && accountSubId >= 0) {
            val bySub = candidates.filter { it.subId == accountSubId }
            unique(bySub)?.let { return it.toResult() }
            if (bySub.size > 1) return null
        }
        // 4. Account id is (or hashes to) a stored ICCID hash.
        if (accountId.length >= 10) {
            val hash = sha256Hex(accountId)
            val byIccid = candidates.filter {
                it.iccidHash.isNotBlank() &&
                    (it.iccidHash.equals(accountId, ignoreCase = true) ||
                        it.iccidHash.equals(hash, ignoreCase = true))
            }
            unique(byIccid)?.let { return it.toResult() }
            if (byIccid.size > 1) return null
        }
        // 5. Account address is the SIM's own number (unique tail match).
        val addressDigits = ref.phoneAccountAddress.filter { it.isDigit() }
        if (addressDigits.length >= 7) {
            val byAddress = candidates.filter { c ->
                listOf(c.number, c.manualNumber).any { own ->
                    val digits = own.filter { it.isDigit() }
                    digits.length >= 7 &&
                        (digits == addressDigits ||
                            (digits.length >= 9 && addressDigits.length >= 9 &&
                                digits.takeLast(9) == addressDigits.takeLast(9)))
                }
            }
            unique(byAddress)?.let { return it.toResult() }
            if (byAddress.size > 1) return null
        }
        // 6. Recorded slot only: label the slot, claim no identity.
        return slotOnly(ref.slot)
    }

    /** Exactly one match, or null when zero/several (never pick one). */
    private fun unique(matches: List<CallSimCandidate>): CallSimCandidate? =
        if (matches.size == 1) matches[0] else null

    private fun slotOnly(slot: Int): CallSimResult? =
        if (slot < 0) null else CallSimResult(
            label = "SIM ${slot + 1}",
            slot = slot,
            subId = -1,
            badgeShape = SimBadges.SHAPES[0],
            badgeColor = 0,
            current = true,
            source = CallSimResult.Source.SLOT_ONLY
        )

    private fun CallSimCandidate.toResult(): CallSimResult = CallSimResult(
        label = label.ifBlank { carrier }
            .ifBlank { if (slot >= 0) "SIM ${slot + 1}" else "SIM" },
        slot = slot,
        subId = subId,
        badgeShape = SimBadges.normalize(badgeShape),
        badgeLabel = SimBadges.normalizeLabel(badgeLabel),
        badgeColor = badgeColor,
        current = current,
        source = CallSimResult.Source.IDENTITY
    )

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/**
 * 1.9.18: the exact value a contact-field copy puts on the clipboard —
 * the field's own value only, never its label, type, formatting or
 * localized digits. Pure, so the extraction rules are unit-tested.
 * Returns null when there is nothing worth copying.
 */
object ContactCopyValues {

    enum class Kind { PHONE, EMAIL, NAME, LINK, CUSTOM, OTHER }

    fun value(kind: Kind, raw: String?, label: String = ""): String? {
        var text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        // A "Label: value" rendering copies as the value alone.
        val cleanLabel = label.trim()
        if (cleanLabel.isNotEmpty() &&
            text.startsWith(cleanLabel, ignoreCase = true)
        ) {
            val rest = text.substring(cleanLabel.length).trimStart()
            if (rest.startsWith(":") || rest.startsWith("-")) {
                text = rest.drop(1).trim()
            }
        }
        if (text.isEmpty()) return null
        return when (kind) {
            Kind.PHONE -> {
                // Stored form: leading +, digits and dial symbols only;
                // spaces/brackets/dashes from display formatting go.
                val kept = text.filterIndexed { index, c ->
                    c.isDigit() || c == '*' || c == '#' ||
                        (c == '+' && index < text.indexOfFirst { it.isDigit() }.let { if (it < 0) text.length else it })
                }
                kept.takeIf { it.any { c -> c.isDigit() } }
            }
            Kind.EMAIL -> EMAIL.find(text)?.value
            Kind.LINK -> {
                var link = text
                if (link.startsWith("<") && link.endsWith(">") && link.length > 2) {
                    link = link.substring(1, link.length - 1).trim()
                }
                // First whitespace-free token: trailing prose is not the link.
                link.split(Regex("\\s+")).firstOrNull()
                    ?.trimEnd('.', ',', ';', ')', ']')
                    ?.takeIf { it.isNotEmpty() }
            }
            Kind.NAME -> text.replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }
            Kind.CUSTOM, Kind.OTHER -> text.takeIf { it.isNotEmpty() }
        }
    }

    private val EMAIL = Regex(
        "[A-Za-z0-9._%+-]+@[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z]{2,})+"
    )
}
