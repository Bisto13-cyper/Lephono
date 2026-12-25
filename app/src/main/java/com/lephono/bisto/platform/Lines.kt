package com.lephono.bisto.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.lephono.bisto.core.LineInfo
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.SimManualNumber
import com.lephono.bisto.core.SimNetworkLabel
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.SimIdentities
import java.security.MessageDigest

/**
 * SIM lines and the subId <-> PhoneAccountHandle mapping.
 *
 * There is no public `TelecomManager.getPhoneAccountHandleForSubscription()` (checked
 * against the API 35 android.jar), so [phoneAccountHandleFor] maps a subscription to a
 * call-capable account by, in order:
 *  1. `getSimCallManagerForSubscription(subId)` when that handle is actually in the
 *     call-capable list (authoritative on devices that have a SIM call manager),
 *  2. a subscription id carried in the PhoneAccount extras (some OEMs put one there),
 *  3. the account handle id equalling the subId (AOSP TelephonyConnectionService),
 *  4. the account address / subscription address equalling the line's own number,
 *  5. the account label equalling the subscription display/carrier name,
 *  6. slot order, but only when the number of SIM accounts equals the number of
 *     active subscriptions (otherwise guessing could dial on the wrong SIM).
 * Returns null when nothing matches confidently; callers then place the call without
 * an account handle and let the system use its default / ask the owner.
 */
object Lines {

    /** One selectable outgoing account, for account pickers (in-call and dialpad). */
    data class AccountOption(
        val handle: PhoneAccountHandle,
        val label: String,
        /** Subscription this account was mapped to, or -1 when unknown. */
        val subId: Int,
        /** SIM slot, or -1 when unknown. */
        val slot: Int,
        /** ARGB badge colour for [slot] (see [colourForSlot]). */
        val colourArgb: Int,
        val isSim: Boolean
    )

    /** Label + colour a UI needs to badge a line, without re-reading subscriptions. */
    data class LineBadge(
        val subId: Int,
        val slot: Int,
        val label: String,
        val shortLabel: String,
        val colourArgb: Int,
        /** Badge shape id from core.SimBadges (Batch 5 identity). */
        val shape: String = "circle",
        val description: String = "",
        /** Owner-pinned text badge (Batch D), "" = none. */
        val badgeLabel: String = "",
        /** Effective number: manual when set, else the OS number. */
        val number: String = "",
        /** True when [number] is the owner's manual entry, not the OS's. */
        val numberIsManual: Boolean = false
    )

    // Slot colours, chosen to stay readable on the app's dark and light themes.
    private val SLOT_COLOURS = intArrayOf(
        0xFF7CC4FF.toInt(), // slot 0 blue
        0xFFFFC98B.toInt(), // slot 1 amber
        0xFF9BE7B0.toInt(), // slot 2 green
        0xFFC9B6FF.toInt()  // slot 3 violet
    )

    fun colourForSlot(slot: Int): Int =
        if (slot < 0) 0xFF9AA2AE.toInt() else SLOT_COLOURS[slot % SLOT_COLOURS.size]

    /**
     * Badge colour for a line: the owner's custom SIM colour (Settings ->
     * SIM Manager, Settings.simColors) when set, else the slot colour. The
     * custom colour used to be saved but read nowhere outside Settings, so
     * picking one changed nothing on the dialpad or in-call badges.
     */
    fun colourFor(context: Context, subId: Int, slot: Int): Int =
        try {
            SimIdentities.forSubId(context, subId)?.badgeColor?.takeIf { it != 0 }
                ?: Prefs(context).load().simColor(subId)
                ?: colourForSlot(slot)
        } catch (t: Throwable) {
            colourForSlot(slot)
        }

    fun shortLabelForSlot(slot: Int): String = if (slot < 0) "SIM" else "SIM ${slot + 1}"

    fun list(context: Context): List<LineInfo> {
        val out = ArrayList<LineInfo>()
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_PHONE_STATE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return out
        }
        try {
            val sm = context.getSystemService(SubscriptionManager::class.java) ?: return out
            val infos = sm.activeSubscriptionInfoList ?: return out
            for (i in infos) {
                val carrier = i.carrierName?.toString().orEmpty()
                val display = i.displayName?.toString().orEmpty()
                var number = ""
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    number = try {
                        sm.getPhoneNumber(i.subscriptionId).orEmpty()
                    } catch (t: Throwable) {
                        ""
                    }
                }
                if (number.isEmpty()) {
                    number = try {
                        @Suppress("DEPRECATION")
                        i.number.orEmpty()
                    } catch (t: Throwable) {
                        ""
                    }
                }
                // ICCID is privileged on current Android; when readable we
                // keep only its hash, as the SIM-identity key (Batch 5).
                val iccidHash = try {
                    val icc = i.iccId.orEmpty()
                    if (icc.isBlank()) "" else MessageDigest.getInstance("SHA-256")
                        .digest(icc.toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }
                } catch (t: Throwable) {
                    ""
                }
                // Batch D item 10: what the OS actually reports — embedded
                // SIM and the current data network type. Both are shown
                // as detected facts in SIM Manager, separately from the
                // owner's pinned badge label; unknown stays blank.
                val isEmbedded = try {
                    i.isEmbedded
                } catch (t: Throwable) {
                    false
                }
                val networkLabel = try {
                    val tm = context.getSystemService(
                        android.telephony.TelephonyManager::class.java
                    )?.createForSubscriptionId(i.subscriptionId)
                    @Suppress("MissingPermission")
                    val type = tm?.dataNetworkType ?: 0
                    SimNetworkLabel.of(type)
                } catch (t: Throwable) {
                    ""
                }
                out.add(
                    LineInfo(
                        subId = i.subscriptionId,
                        slot = i.simSlotIndex,
                        label = display.ifBlank { carrier }
                            .ifBlank { shortLabelForSlot(i.simSlotIndex) },
                        carrier = carrier,
                        number = number,
                        iccidHash = iccidHash,
                        isEmbedded = isEmbedded,
                        networkLabel = networkLabel
                    )
                )
            }
        } catch (t: Throwable) {
        }
        val sorted = out.sortedBy { it.slot }
        // Keep SIM identities reconciled with what is inserted (slot moves
        // are recorded; identity follows the SIM, not the slot).
        try {
            SimIdentities.sync(context, sorted)
        } catch (t: Throwable) {
        }
        return sorted
    }

    fun lineFor(context: Context, subId: Int): LineInfo? =
        if (subId < 0) null else list(context).firstOrNull { it.subId == subId }

    /** Badge for a remembered per-contact line (ContactStyle.lineSubId), or null. */
    fun badge(context: Context, subId: Int): LineBadge? {
        val line = lineFor(context, subId) ?: return null
        return badgeFor(context, line)
    }

    /** Badge for a live line, consulting its SIM identity (Batch 5). */
    fun badgeFor(context: Context, line: LineInfo): LineBadge {
        val identity = try {
            SimIdentities.forLine(context, line)
        } catch (t: Throwable) {
            null
        }
        val legacyLabel = try {
            Prefs(context).load().simLabel(line.subId)
        } catch (t: Throwable) {
            null
        }
        return LineBadge(
            subId = line.subId,
            slot = line.slot,
            label = identity?.displayName?.ifBlank { null } ?: legacyLabel ?: line.label,
            shortLabel = shortLabelForSlot(line.slot),
            colourArgb = identity?.badgeColor?.takeIf { it != 0 }
                ?: colourFor(context, line.subId, line.slot),
            shape = identity?.badgeShape ?: "circle",
            description = identity?.description.orEmpty(),
            badgeLabel = identity?.badgeLabel.orEmpty(),
            number = SimManualNumber.effective(
                identity?.manualNumber.orEmpty(), line.number
            ).number,
            numberIsManual = SimManualNumber.effective(
                identity?.manualNumber.orEmpty(), line.number
            ).source == SimManualNumber.Source.MANUAL
        )
    }

    fun badges(context: Context): List<LineBadge> =
        list(context).map { line -> badgeFor(context, line) }

    /** "SIM 1 · Vodafone" style label, or [fallback] when the line is gone. */
    fun labelFor(context: Context, subId: Int, fallback: String = ""): String {
        val badge = badge(context, subId) ?: return fallback
        return if (badge.label.isBlank() || badge.label == badge.shortLabel) {
            badge.shortLabel
        } else {
            "${badge.shortLabel} · ${badge.label}"
        }
    }

    /** Default voice subscription, or -1 when the system has none / no permission. */
    @Suppress("UNUSED_PARAMETER") // context kept for API symmetry / future checks
    fun defaultSubId(context: Context): Int {
        return try {
            val id = SubscriptionManager.getDefaultVoiceSubscriptionId()
            if (SubscriptionManager.isValidSubscriptionId(id)) id else -1
        } catch (t: Throwable) {
            -1
        }
    }

    fun isDualSim(context: Context): Boolean = list(context).size > 1

    // ---- subId <-> PhoneAccountHandle ---------------------------------------

    fun phoneAccountHandleFor(context: Context, subId: Int): PhoneAccountHandle? {
        if (subId < 0) return null
        val tm = context.getSystemService(TelecomManager::class.java) ?: return null
        val accounts = callCapableAccounts(tm)
        if (accounts.isEmpty()) return null
        val simAccounts = accounts.filter { it.isSim }.ifEmpty { accounts }

        // 1. SIM call manager for this subscription, if it can place calls.
        try {
            val simCallManager = if (android.os.Build.VERSION.SDK_INT >= 30)
                tm.getSimCallManagerForSubscription(subId) else null
            if (simCallManager != null && accounts.any { it.handle == simCallManager }) {
                return simCallManager
            }
        } catch (t: Throwable) {
        }

        // 2. Subscription id in the account extras (OEM-dependent keys).
        for (option in simAccounts) {
            val extras = try {
                tm.getPhoneAccount(option.handle)?.extras
            } catch (t: Throwable) {
                null
            } ?: continue
            for (key in SUB_ID_EXTRA_KEYS) {
                @Suppress("DEPRECATION")
                val value = try {
                    extras.get(key)
                } catch (t: Throwable) {
                    null
                }
                val asInt = when (value) {
                    is Int -> value
                    is Long -> value.toInt()
                    is String -> value.toIntOrNull()
                    else -> null
                }
                if (asInt == subId) return option.handle
            }
        }

        // 3. Handle id is the subId (AOSP telephony accounts).
        simAccounts.firstOrNull { it.handle.id == subId.toString() }?.let { return it.handle }

        val line = lineFor(context, subId)

        // 4. Account address is the line's own number.
        if (line != null && line.number.isNotBlank()) {
            val wanted = Phones.digits(Phones.normalize(line.number))
            if (wanted.length >= 7) {
                for (option in simAccounts) {
                    val account = try {
                        tm.getPhoneAccount(option.handle)
                    } catch (t: Throwable) {
                        null
                    } ?: continue
                    val addresses = listOfNotNull(
                        account.address?.schemeSpecificPart,
                        account.subscriptionAddress?.schemeSpecificPart
                    )
                    if (addresses.any { Phones.digits(Phones.normalize(it)) == wanted }) {
                        return option.handle
                    }
                }
            }
        }

        // 5. Label equals the subscription display / carrier name (unique match only).
        if (line != null) {
            val names = setOf(line.label, line.carrier).filter { it.isNotBlank() }
            val matches = simAccounts.filter { option ->
                names.any { it.equals(option.label, ignoreCase = true) }
            }
            if (matches.size == 1) return matches[0].handle
        }

        // 6. Slot order, only when counts line up exactly.
        if (line != null) {
            val lines = list(context)
            if (lines.size == simAccounts.size) {
                val index = lines.indexOfFirst { it.subId == subId }
                if (index in simAccounts.indices) return simAccounts[index].handle
            }
        }
        return null
    }

    /** Reverse mapping for labelling a live call's account. -1 when unknown. */
    fun subIdForHandle(context: Context, handle: PhoneAccountHandle?): Int {
        if (handle == null) return -1
        val lines = list(context)
        if (lines.isEmpty()) return -1
        // Handle id is the subId on AOSP telephony accounts.
        handle.id?.toIntOrNull()?.let { id ->
            if (lines.any { it.subId == id }) return id
        }
        for (line in lines) {
            if (phoneAccountHandleFor(context, line.subId) == handle) return line.subId
        }
        return -1
    }

    /** Label for a live call's account handle, e.g. "SIM 2 · Orange". */
    fun labelForHandle(context: Context, handle: PhoneAccountHandle?): String {
        if (handle == null) return ""
        val subId = subIdForHandle(context, handle)
        if (subId >= 0) return labelFor(context, subId)
        return try {
            val tm = context.getSystemService(TelecomManager::class.java)
            tm?.getPhoneAccount(handle)?.label?.toString().orEmpty()
        } catch (t: Throwable) {
            ""
        }
    }

    /** All call-capable accounts with their mapped line, for account pickers. */
    fun accountOptions(context: Context): List<AccountOption> {
        val tm = context.getSystemService(TelecomManager::class.java) ?: return emptyList()
        val raw = callCapableAccounts(tm)
        if (raw.isEmpty()) return emptyList()
        val lines = list(context)
        return raw.map { option ->
            var subId = -1
            var slot = -1
            var label = option.label
            for (line in lines) {
                if (phoneAccountHandleFor(context, line.subId) == option.handle) {
                    subId = line.subId
                    slot = line.slot
                    if (label.isBlank()) label = line.label
                    break
                }
            }
            if (label.isBlank()) label = shortLabelForSlot(slot)
            // Identity name wins over the raw account label when set.
            val identityLabel = if (subId >= 0) {
                try {
                    SimIdentities.forSubId(context, subId)?.displayName?.ifBlank { null }
                } catch (t: Throwable) {
                    null
                }
            } else {
                null
            }
            AccountOption(
                handle = option.handle,
                label = identityLabel ?: label,
                subId = subId,
                slot = slot,
                colourArgb = if (subId >= 0) colourFor(context, subId, slot) else colourForSlot(slot),
                isSim = option.isSim
            )
        }
    }

    private data class RawAccount(
        val handle: PhoneAccountHandle,
        val label: String,
        val isSim: Boolean
    )

    @android.annotation.SuppressLint("MissingPermission")
    private fun callCapableAccounts(tm: TelecomManager): List<RawAccount> {
        val handles = try {
            tm.callCapablePhoneAccounts.orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }
        return handles.map { handle ->
            val account = try {
                tm.getPhoneAccount(handle)
            } catch (t: Throwable) {
                null
            }
            RawAccount(
                handle = handle,
                label = account?.label?.toString().orEmpty(),
                isSim = account?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == true
            )
        }
    }

    private val SUB_ID_EXTRA_KEYS = listOf(
        "android.telecom.extra.SUBSCRIPTION_ID",
        "android.telephony.extra.SUBSCRIPTION_ID",
        "subscription_id",
        "sub_id",
        "subscriptionId"
    )
}
