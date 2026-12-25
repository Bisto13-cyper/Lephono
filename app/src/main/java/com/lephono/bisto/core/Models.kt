package com.lephono.bisto.core

data class PhoneRow(
    val number: String,
    val normalized: String,
    val type: Int,
    val label: String
)

data class EmailRow(
    val address: String,
    val type: Int,
    val label: String
)

data class Contact(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val numbers: List<PhoneRow>,
    val starred: Boolean,
    val photoUri: String?,
    val groupIds: List<Long>,
    val sortKey: String,
    val keys: List<String>,
    val emails: List<EmailRow> = emptyList(),
    /** Provider LAST_TIME_CONTACTED / TIMES_CONTACTED (0 when unknown). */
    val lastContacted: Long = 0L,
    val timesContacted: Int = 0,
    val customRingtone: String? = null
) {
    val primary: PhoneRow? get() = numbers.firstOrNull()
    val initials: String
        get() {
            // First code point per part, never half a surrogate pair or
            // a lone combining mark split from its base letter.
            fun firstGlyph(part: String): String {
                val trimmed = part.trimStart { !it.isLetterOrDigit() }
                if (trimmed.isEmpty()) return ""
                val end = Character.offsetByCodePoints(trimmed, 0, 1)
                var stop = end
                while (stop < trimmed.length &&
                    Character.getType(trimmed.codePointAt(stop)) ==
                    Character.NON_SPACING_MARK.toInt()
                ) {
                    stop = Character.offsetByCodePoints(trimmed, stop, 1)
                }
                return trimmed.substring(0, stop)
            }
            val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val glyphs = parts.map(::firstGlyph).filter { it.isNotEmpty() }
            return when {
                glyphs.isEmpty() -> "#"
                glyphs.size == 1 -> glyphs[0]
                else -> glyphs[0] + glyphs[1]
            }
        }
}

/** Where a group actually lives (1.9): its origin account / store. */
enum class GroupSource { LEPHONO, GOOGLE, DEVICE, SIM, OTHER }

/**
 * A contact group. System groups carry the provider account they came from
 * ([accountName] / [accountType] / [dataSet] from ContactsContract.Groups)
 * so the UI can badge the source and say where the group is saved; Lephono's
 * own groups have no account and are saved in the app itself.
 */
data class Group(
    val id: Long,
    val title: String,
    val system: Boolean,
    val count: Int,
    val image: String? = null,
    val accountName: String? = null,
    val accountType: String? = null,
    val dataSet: String? = null
) {
    val source: GroupSource
        get() = classifySource(system, accountName, accountType)

    /** Stable hide/show key; system and Lephono ids live in different spaces. */
    val hideKey: String get() = (if (system) "sys:" else "my:") + id

    companion object {
        /**
         * Classify a provider account. Google is `com.google`; SIM stores
         * carry "sim"/"usim" in the type (stock and Samsung alike); a blank
         * account or a known local-phone type is the device itself; anything
         * else is another account, shown by name + type.
         */
        fun classifySource(
            system: Boolean,
            accountName: String?,
            accountType: String?
        ): GroupSource {
            if (!system) return GroupSource.LEPHONO
            val type = accountType?.trim()?.lowercase().orEmpty()
            val name = accountName?.trim().orEmpty()
            return when {
                type == "com.google" || type.startsWith("com.google.") ||
                    type.contains("google") -> GroupSource.GOOGLE
                type.split('.', '_', '-').any { it == "sim" || it == "usim" } ->
                    GroupSource.SIM
                type.isEmpty() && name.isEmpty() -> GroupSource.DEVICE
                type in DEVICE_TYPES -> GroupSource.DEVICE
                type.contains("localphone") || type.endsWith(".device") ||
                    type.contains("contact.phone") -> GroupSource.DEVICE
                else -> GroupSource.OTHER
            }
        }

        private val DEVICE_TYPES = setOf(
            "com.android.localphone",
            "vnd.sec.contact.phone",
            "com.samsung.android.contacts.device",
            "com.samsung.android.contacts.phone",
            "device",
            "phone",
            "local"
        )
    }
}

data class CallRow(
    val id: Long,
    val number: String,
    val name: String?,
    val date: Long,
    val duration: Long,
    val type: Int,
    val isNew: Boolean,
    val normalized: String,
    /**
     * Which SIM the call log recorded for this call (1.9.18): phone
     * account id/component, subscription/slot when the provider exposes
     * them. Empty when the log recorded nothing — the UI then says the
     * SIM is unavailable instead of guessing. See core.CallSim.
     */
    val simRef: CallSimRef = CallSimRef()
)

data class SmsThread(
    val threadId: Long,
    val address: String,
    val snippet: String,
    val date: Long,
    val count: Int,
    val name: String?,
    /** Unread inbox rows in this thread (provider READ = 0). */
    val unreadCount: Int = 0,
    /** Telephony.Sms.MESSAGE_TYPE_* of the newest row, 0 when unknown. */
    val lastType: Int = 0,
    /**
     * Subscription the newest row was received/sent on, or -1 when Android
     * recorded none. -1 means "unavailable", never guess a SIM from it.
     */
    val lastSubscriptionId: Int = -1
)

data class SmsMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val type: Int,
    /** Provider READ flag (incoming rows; outgoing rows are written read). */
    val read: Boolean = true,
    /** SMSC timestamp (provider DATE_SENT), 0 when the provider has none. */
    val dateSent: Long = 0L,
    /**
     * Provider STATUS (Telephony.Sms.STATUS_*): STATUS_COMPLETE only when a
     * delivery report confirmed receipt, STATUS_FAILED on failure,
     * STATUS_PENDING while sending, STATUS_NONE (-1) otherwise/unknown.
     */
    val status: Int = -1,
    /**
     * Subscription this message arrived on / was sent from (provider
     * SUBSCRIPTION_ID, or Lephono's own capture in MessageMetaStore when the
     * provider column is empty). -1 = Android provided none: show the SIM as
     * unavailable rather than guessing.
     */
    val subscriptionId: Int = -1
) {
    /** True only on a confirmed delivery report, never inferred from Sent. */
    val delivered: Boolean get() = status == 0 // Telephony.Sms.STATUS_COMPLETE
}

data class CodeEntry(
    val id: Long,
    val label: String,
    val kind: Int,
    val payload: String,
    val note: String,
    val created: Long,
    val lastUsed: Long,
    val uses: Int
) {
    companion object {
        const val KIND_USSD = 0
        const val KIND_PIN = 1
        const val KIND_DOOR = 2
        const val KIND_SEQUENCE = 3
        const val KIND_TEXT = 4
    }
}

data class ContactStyle(
    val lookupKey: String,
    val colour: Int,
    val ringMode: Int,
    val lineSubId: Int,
    val note: String
) {
    companion object {
        const val RING_DEFAULT = 0
        const val RING_RING = 1
        const val RING_VIBRATE = 2
        const val RING_SILENT = 3
    }
}

data class LineInfo(
    val subId: Int,
    val slot: Int,
    val label: String,
    val carrier: String,
    val number: String,
    /** SHA-256 hex of the ICCID when the OS exposes it, else "" (Batch 5). */
    val iccidHash: String = "",
    /** Batch D: OS says this subscription is an embedded SIM (eSIM). */
    val isEmbedded: Boolean = false,
    /**
     * Batch D: current data network label from the OS ("2G".."5G"/"LTE"),
     * "" when unknown/no permission. A momentary radio fact, not stored.
     */
    val networkLabel: String = ""
)
